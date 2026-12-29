package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;

/**
 * Storage of one opened project root that lists and may change its
 * files. A store that cannot change files refuses every change as
 * {@link Refusal#UNSUPPORTED}, which is what the defaults do.
 */
public interface ProjectStore extends ProjectFiles {
	interface Listing {
	}

	// For example because permission was lost; said tells the user why.
	record Unlisted(Said said) implements Listing {
		public Unlisted(String reason) {
			this(Said.reason(reason));
		}

		// In English, for logs and for what is said around it.
		public String reason() {
			return said.english();
		}
	}

	// In no particular order, without what was set aside (Asides).
	record Entries(List<Entry> entries) implements Listing {
		public Entries {
			entries = List.copyOf(entries);
		}
	}

	long UNKNOWN = -1;

	/**
	 * name is in Unicode NFC; modified is milliseconds since the epoch;
	 * size and modified as the listing told them, or {@link #UNKNOWN}. Two
	 * entries whose names normalize alike both appear; a path to either
	 * fails to read.
	 */
	record Entry(String name, boolean folder, long size, long modified) {
		public Entry(String name, boolean folder) {
			this(name, folder, UNKNOWN, UNKNOWN);
		}
	}

	record Offers(boolean write, boolean create, boolean rename,
			boolean move, boolean delete) {
		public static final Offers NONE = new Offers(false, false, false,
				false, false);

		public boolean any() {
			return write || create || rename || move || delete;
		}
	}

	interface Change {
	}

	// revision: of the bytes written, null when no file was written.
	record Done(String revision) implements Change {
	}

	// said tells the user why. It changed nothing, unless PARTIAL.
	record Refused(Refusal refusal, Said said) implements Change {
		public Refused(Refusal refusal, String reason) {
			this(refusal, Said.reason(reason));
		}

		public String reason() {
			return said.english();
		}
	}

	// Produced into a stream, so that a store that can stream never holds
	// all of them at once.
	interface Source {
		void writeTo(OutputStream out) throws IOException;
	}

	enum Refusal {
		// The file is not at the revision the caller expected.
		CONFLICT,
		// The target exists, or the storage cannot tell them apart.
		EXISTS,
		ABSENT,
		UNSUPPORTED,
		// The storage failed, or the path is not usable here.
		FAILED,
		// The storage failed while changing the file, which may hold part of
		// the new bytes or be left behind: read it again before changing it.
		// Of a folder being deleted, part may be gone.
		PARTIAL
	}

	// The root when null; null when there is no such folder.
	default Listing list(ProjectPath folder) {
		return new Unlisted(Said.of(Said.Kind.NO_LISTING));
	}

	// The root when null; none when there is no such file or folder. A
	// change it does not offer is refused; one it offers can still fail.
	default Offers offers(ProjectPath path) {
		return Offers.NONE;
	}

	// So that the next call looks up every path in storage again, to see
	// changes made elsewhere.
	default void forgetListings() {
	}

	/**
	 * This store to read many files with, by one thread, in time linear in
	 * them where each read would list its folder again. It may not see a
	 * change made to a folder after it read in it, so it is made anew for
	 * each walk, and it changes nothing.
	 */
	default ProjectStore walk() {
		return this;
	}

	/**
	 * Write a file if it is still at expectedRevision, or still absent when
	 * that is null. Missing folders are created. A file at another revision
	 * is refused as {@link Refusal#CONFLICT} and left as it is.
	 */
	default Change write(ProjectPath path, byte[] bytes,
			String expectedRevision) {
		return unsupported();
	}

	// A store that cannot stream collects the bytes first; a source that
	// throws writes nothing and is refused as FAILED.
	default Change write(ProjectPath path, Source source,
			String expectedRevision) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			source.writeTo(out);
		} catch (IOException e) {
			return new Refused(Refusal.FAILED, StoreProblem.said(e));
		}
		return write(path, out.toByteArray(), expectedRevision);
	}

	/**
	 * Which conflicts in the text of path are open, in a merge that is, as
	 * {@code Conflicts.of} takes it: "" for all, or null outside of one.
	 */
	default String undecided(ProjectPath path) {
		return null;
	}

	/**
	 * Whether a merge that is open there has the file at path in conflict, or
	 * had it and it is settled: that merge decides it.
	 */
	default boolean isMerging(ProjectPath path) {
		return false;
	}

	/** The storage itself, where this adds something to it. */
	default ProjectStore stored() {
		return this;
	}

	/** Where updates of its libraries wait, or null: it has none. */
	default WaitingUpdates updates() {
		return null;
	}

	/** Whether the file at path is one of "\r\n", as {@link LineEnds} says. */
	default boolean endsWithCr(ProjectPath path) throws IOException {
		LineEnds ends = new LineEnds();
		Read read = read(path);
		if (read instanceof Failed failed) {
			throw new StoreProblem(Refusal.FAILED, failed.said());
		} else if (read instanceof Content content) {
			ends.write(content.bytes());
		}
		return ends.withCr();
	}

	// And any missing folders above it.
	default Change createFolder(ProjectPath folder) {
		return unsupported();
	}

	/**
	 * A folder that is made with everything in it, by one thread: begun,
	 * filled, and ended or undone. What is in it was checked before, so
	 * nothing is looked up for each file and the time is linear in them.
	 */
	interface NewFolder {
		// Refused as EXISTS where the path is taken.
		Change begin();

		/**
		 * Where it is until {@link #end}: what to delete when the process
		 * ended before.
		 */
		ProjectPath at();

		/**
		 * The name of a file no other folder has, which is in it until
		 * {@link #end}, or "" where {@link #at} alone tells it from all else.
		 */
		default String mark() {
			return "";
		}

		// inside is its path in the folder; the folders above it are made.
		// modified is milliseconds since the epoch, or UNKNOWN. Done has what
		// proves later that the file is still as it was written, or null.
		Change write(ProjectPath inside, Source source, long modified);

		Change createFolder(ProjectPath inside);

		Change end();

		// Remove it with what was written, also after end.
		Change undo();
	}

	// Null where the store makes none.
	default NewFolder newFolder(ProjectPath folder) {
		return null;
	}

	/**
	 * Remove what a process that ended left at {@link NewFolder#at}, and
	 * nothing else that is there by now. made are the paths in it with what
	 * {@link NewFolder#write} gave for each, "" where the process ended
	 * within it; a folder has a slash at the end. Refused where something
	 * stays.
	 */
	default Change deleteUnfinished(ProjectPath at, String mark,
			Map<String, String> made) {
		return unsupported();
	}

	// To a path that is not taken.
	default Change rename(ProjectPath from, ProjectPath to) {
		return unsupported();
	}

	// A folder with everything in it.
	default Change delete(ProjectPath path) {
		return unsupported();
	}

	/**
	 * The file at path if it is at expectedRevision, or, for null, the folder
	 * there if it is empty; else it is refused as {@link Refusal#CONFLICT}.
	 */
	default Change delete(ProjectPath path, String expectedRevision) {
		boolean is = expectedRevision != null
				? read(path) instanceof Content content &&
						content.revision().equals(expectedRevision)
				: list(path) instanceof Entries entries &&
						entries.entries().isEmpty();
		return is ? delete(path) : new Refused(Refusal.CONFLICT, Said.of(
						Said.Kind.CHANGED_SINCE, path.toString()));
	}

	private static Change unsupported() {
		return new Refused(Refusal.UNSUPPORTED,
				Said.of(Said.Kind.READ_ONLY_STORAGE));
	}
}
