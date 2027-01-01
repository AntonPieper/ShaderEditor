package de.markusfisch.android.shadereditor.project;

import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import de.markusfisch.android.shadereditor.editor.Text;

/**
 * The files of one opened project root, keyed by logical path, as a
 * build reads them. Nothing throws: every outcome, also bad input and
 * I/O trouble, is a value. What lists and changes files is
 * {@link ProjectStore}.
 */
public interface ProjectFiles {
	interface Read {
	}

	/**
	 * revision is opaque and changes whenever the bytes do; text is what
	 * the bytes were written from, so that every build of a file in the
	 * editor shares its lines, or null. whole is null, but where bytes are
	 * only the first of the file: then it reads all of them, on any thread.
	 */
	record Content(byte[] bytes, String revision, Text text, Whole whole)
			implements Read {
		public Content(byte[] bytes, String revision) {
			this(bytes, revision, null);
		}

		public Content(byte[] bytes, String revision, Text text) {
			this(bytes, revision, text, null);
		}

		/** Of the whole file: this, or what reading it now gives. */
		public Read all() {
			Read all = this;
			while (all instanceof Content content && content.whole != null) {
				all = content.whole.read();
			}
			return all;
		}
	}

	interface Whole {
		// As ProjectFiles.read.
		Read read();
	}

	/** said tells the user why, such as lost permission. */
	record Failed(Said said) implements Read {
		public Failed(String reason) {
			this(Said.reason(reason));
		}

		// In English, for logs and for what is said around it.
		public String reason() {
			return said.english();
		}
	}

	/** Why a file was not read: it is larger than the limit asked. */
	Said TOO_LARGE = Said.of(Said.Kind.TOO_LARGE);
	// This device has not the memory for it.
	Said NO_MEMORY = Said.of(Said.Kind.TOO_LARGE_FOR_DEVICE);

	/** Whether it was not read for lack of memory: it may be there. */
	static boolean isNoMemory(Read read) {
		return read instanceof Failed failed &&
				NO_MEMORY.equals(failed.said());
	}

	// Why the root is no project folder whatever it holds (SPEC 1), or
	// null. Every store that wraps another hands this on.
	default String noProject() {
		return null;
	}

	/**
	 * These files to read many files with, by one thread, in time linear in
	 * them where each read would list its folder again. It may not see a
	 * change made to a folder after it read in it, so it is made anew for
	 * each walk, and it changes nothing. The walk of a walk goes on with what
	 * that one listed.
	 */
	default ProjectFiles walk() {
		return this;
	}

	// null when there is no file at path.
	Read read(ProjectPath path);

	// Whether a file is at path, whether or not it can be read; a store
	// that reads a stream reads no more than a buffer of it.
	default boolean exists(ProjectPath path) {
		return read(path, 0) != null;
	}

	// As exists, but not for a folder, which some stores find there too.
	default boolean isFile(ProjectPath path) {
		Read read = read(path, 0);
		return read != null && !(read instanceof Failed failed &&
				failed.said().kind() == Said.Kind.IS_A_FOLDER);
	}

	// As exists, for a file that then marks a project folder of the build.
	default boolean marks(ProjectPath path) {
		return exists(path);
	}

	// Fails with TOO_LARGE past limit bytes; a store that reads a stream
	// stops after limit bytes and a buffer.
	default Read read(ProjectPath path, long limit) {
		Read read = read(path);
		return read instanceof Content content &&
				content.bytes().length > limit
				? new Failed(TOO_LARGE)
				: read;
	}

	/**
	 * Return at most the first count bytes of the file at path, or null
	 * when there is no such file or it cannot be read. A store that reads
	 * a stream stops after them; one that cannot answers only for a file
	 * of no more than count bytes, so nothing larger is read whole.
	 */
	default byte[] head(ProjectPath path, int count) {
		return read(path, count) instanceof Content content
				? content.bytes()
				: null;
	}

	/**
	 * The revision of the file at path, or null when there is none or it
	 * cannot be read. A store that reads a stream never holds all of it.
	 */
	default String digest(ProjectPath path) {
		return read(path) instanceof Content file ? file.revision() : null;
	}

	/**
	 * Write the file at path to out. A store that reads a stream never holds
	 * all of it.
	 */
	default void copy(ProjectPath path, OutputStream out) throws IOException {
		if (!(read(path) instanceof Content file)) {
			throw new StoreProblem(ProjectStore.Refusal.FAILED,
					Said.Kind.NOT_READ, path.toString());
		}
		out.write(file.bytes());
	}

	/** The file text is saved as; its lines are shared. */
	static Content content(Text text) {
		byte[] bytes = TextBytes.of(text, Integer.MAX_VALUE);
		return new Content(bytes, revision(bytes), text);
	}

	// Every Java platform has it.
	static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}

	static String revision(byte[] bytes) {
		MessageDigest digest = sha256();
		digest.update(bytes);
		return revision(digest);
	}

	// Of the bytes a SHA-256 digest was updated with.
	static String revision(MessageDigest digest) {
		StringBuilder sb = new StringBuilder("sha256:");
		for (byte b : digest.digest()) {
			sb.append(Character.forDigit((b >> 4) & 15, 16))
					.append(Character.forDigit(b & 15, 16));
		}
		return sb.toString();
	}
}
