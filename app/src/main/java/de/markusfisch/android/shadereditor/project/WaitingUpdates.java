package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

/**
 * Where the updates of a project's libraries wait (HalfUpdate): in app data,
 * beside the journals of the project, so in no Git, list or share of the
 * folder, whose storage may not write a file as a whole. Each lies in a
 * folder that has the path of the copy, and follows that as the journals do.
 * An update is there once its ZIP is, which is written last and goes first.
 * The rest are its choices and a file for each text, which has the user's
 * file it was made of and the text itself, so the two are always a pair.
 * Beside it lies what is being written, see UpdateLog.
 */
public final class WaitingUpdates implements FileTexts.Kept {
	/** Where the editor finds the texts, in the copy: no storage has it. */
	static final String FOLDER = ".shadereditor-update";
	static final String ZIP = "zip";
	static final String CHOICES = "choices";
	static final String KEEP = "keep";
	// What an app of before was writing, see writing.
	static final String WRITING = "writing";
	static final String MARK = "mark";
	static final String LOG = "log";
	// Stays when the rest goes: what a library of one's own was as a merge
	// with it was done, and the copy before.
	static final String MERGED = "merged";
	private static final String TEXT = "text-";

	/** A text with the user's file it was made of. */
	record Draft(byte[] yours, byte[] merged) {
		byte[] bytes() {
			return ByteBuffer.allocate(4 + yours.length + merged.length)
					.putInt(yours.length).put(yours).put(merged).array();
		}
	}

	private final File root;
	private final Disk disk;

	WaitingUpdates(File root, Disk disk) {
		this.root = root;
		this.disk = disk;
	}

	private File folder(ProjectPath copy) {
		return new File(new File(root, copy.toString()), FOLDER);
	}

	boolean waits(ProjectPath copy) {
		return disk.isFile(new File(folder(copy), ZIP));
	}

	private boolean isIn(File folder) {
		return disk.isFile(new File(folder, ZIP)) ||
				disk.isFile(new File(folder, LOG));
	}

	/** Whether one waits for copy or is being written. */
	boolean isIn(ProjectPath copy) {
		return isIn(folder(copy));
	}

	/** As {@link #isIn}, for path or for what is in it. */
	boolean waitsIn(ProjectPath path) {
		return waitsIn(path != null ? new File(root, path.toString()) : root);
	}

	private boolean waitsIn(File folder) {
		File[] files = disk.list(folder);
		for (File file : files != null ? files : new File[0]) {
			if (file.getName().equals(FOLDER)
					? isIn(file) : waitsIn(file)) {
				return true;
			}
		}
		return false;
	}

	/** Null where it is not there. */
	byte[] read(ProjectPath copy, String name) throws IOException {
		File file = new File(folder(copy), name);
		return disk.isFile(file)
				? Disk.whole(disk, file, Integer.MAX_VALUE) : null;
	}

	/** In one rename. */
	void write(ProjectPath copy, String name, byte[] bytes)
			throws IOException {
		write(copy, name, (ProjectStore.Source) out -> out.write(bytes));
	}

	void write(ProjectPath copy, String name, ProjectStore.Source source)
			throws IOException {
		if (!Journal.replace(disk, folder(copy), name, source, null)) {
			throw new IOException("the app's storage cannot be written");
		}
	}

	/** Null where there is none, or no update waits. */
	Draft draft(ProjectPath copy, String file) throws IOException {
		byte[] bytes = waits(copy) ? read(copy, name(file)) : null;
		if (bytes == null) {
			return null;
		}
		int yours = 4 + ByteBuffer.wrap(bytes).getInt();
		return new Draft(Arrays.copyOfRange(bytes, 4, yours),
				Arrays.copyOfRange(bytes, yours, bytes.length));
	}

	void write(ProjectPath copy, String file, Draft draft)
			throws IOException {
		write(copy, name(file), draft.bytes());
	}

	/**
	 * What an app of before was writing when it was cut off, by the paths in
	 * the copy: each file before and after. Null where it says nothing.
	 */
	Map<String, byte[][]> writing(ProjectPath copy) throws IOException {
		byte[] bytes = read(copy, WRITING);
		if (bytes == null) {
			return null;
		}
		Map<String, byte[][]> files = new TreeMap<>();
		DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes));
		for (int i = in.readInt(); i-- > 0; ) {
			files.put(in.readUTF(), new byte[][]{one(in), one(in)});
			// What was there in truth.
			one(in);
		}
		return files;
	}

	static byte[] one(DataInputStream in) throws IOException {
		int length = in.readInt();
		if (length < 0) {
			return null;
		} else if (length > in.available()) {
			throw new EOFException();
		}
		byte[] bytes = new byte[length];
		in.readFully(bytes);
		return bytes;
	}

	// Any path is a name, whatever the storage takes for one.
	static String name(String file) {
		return TEXT + ProjectFiles.revision(file.getBytes(
				StandardCharsets.UTF_8)).substring("sha256:".length());
	}

	/** All of the one that waits for copy, for {@link #restore}. */
	Map<String, byte[]> all(ProjectPath copy) throws IOException {
		Map<String, byte[]> all = new TreeMap<>();
		File[] files = waits(copy) ? disk.list(folder(copy)) : null;
		for (File file : files != null ? files : new File[0]) {
			String name = file.getName();
			if (name.equals(ZIP) || name.equals(CHOICES) ||
					name.equals(KEEP) ||
					name.startsWith(TEXT)) {
				all.put(name, read(copy, name));
			}
		}
		return all;
	}

	/** None waits until its ZIP is written: what a kill left goes. */
	void restore(ProjectPath copy, Map<String, byte[]> all)
			throws IOException {
		end(copy);
		for (Map.Entry<String, byte[]> file : all.entrySet()) {
			if (!file.getKey().equals(ZIP)) {
				write(copy, file.getKey(), file.getValue());
			}
		}
		write(copy, ZIP, all.get(ZIP));
	}

	void delete(ProjectPath copy) throws IOException {
		end(copy);
		deleteAll(folder(copy));
	}

	/** It is done: all but MERGED and LOG goes. */
	void end(ProjectPath copy) throws IOException {
		if (!disk.delete(new File(folder(copy), ZIP))) {
			throw new IOException("the app's storage cannot be written");
		}
		// What stays is nothing without it.
		File[] files = disk.list(folder(copy));
		for (File file : files != null ? files : new File[0]) {
			if (!file.getName().equals(MERGED) &&
					!file.getName().equals(LOG)) {
				disk.delete(file);
			}
		}
	}

	/** One of those that stay. */
	void forget(ProjectPath copy, String name) throws IOException {
		if (!disk.delete(new File(folder(copy), name))) {
			throw new IOException("the app's storage cannot be written");
		}
	}

	void deleteAll() {
		deleteAll(root);
	}

	private boolean deleteAll(File file) {
		File[] files = disk.list(file);
		boolean gone = true;
		for (File one : files != null ? files : new File[0]) {
			gone &= deleteAll(one);
		}
		return gone && disk.delete(file);
	}

	@Override
	public boolean follow(Journal.Move move) {
		File from = new File(root, move.from().toString());
		if (!disk.exists(from)) {
			// None, or it followed before a kill.
			return true;
		} else if (move.to() == null) {
			return deleteAll(from);
		}
		File to = new File(root, move.to().toString());
		// Nothing was at that path: what is left there is of nobody.
		if (disk.exists(to) && !to.getPath().equalsIgnoreCase(from.getPath())
				&& !deleteAll(to)) {
			return false;
		}
		File in = to.getParentFile();
		return (in.isDirectory() || in.mkdirs()) && disk.rename(from, to);
	}

	/**
	 * files with the texts that wait where the editor looks for them: to be
	 * read and written, and in no list. The updates are where files cannot
	 * be changed too, so files is what there is of them.
	 */
	static ProjectStore in(ProjectStore files, WaitingUpdates updates) {
		return new Files(files, updates);
	}

	private record Files(ProjectStore stored, WaitingUpdates updates)
			implements ProjectStore {
		// Null for one of the project; else the text at path or why not.
		private Read text(ProjectPath path) {
			ProjectPath copy = HalfUpdate.copyOf(path);
			try {
				Draft draft = updates.draft(copy, HalfUpdate.file(path));
				return draft != null ? new Content(draft.merged(),
						ProjectFiles.revision(draft.merged())) : null;
			} catch (IOException e) {
				return new Failed(StoreProblem.said(e));
			}
		}

		private static boolean isText(ProjectPath path) {
			return path != null && HalfUpdate.copyOf(path) != null;
		}

		@Override
		public Read read(ProjectPath path) {
			return isText(path) ? text(path) : stored.read(path);
		}

		@Override
		public Read read(ProjectPath path, long limit) {
			return !isText(path) ? stored.read(path, limit)
					: text(path) instanceof Content content &&
							content.bytes().length > limit
							? new Failed(TOO_LARGE) : text(path);
		}

		@Override
		public boolean exists(ProjectPath path) {
			return isText(path) ? text(path) != null : stored.exists(path);
		}

		@Override
		public boolean marks(ProjectPath path) {
			return !isText(path) && stored.marks(path);
		}

		@Override
		public byte[] head(ProjectPath path, int count) {
			if (!isText(path)) {
				return stored.head(path, count);
			}
			return text(path) instanceof Content content
					? Arrays.copyOf(content.bytes(), Math.min(count,
							content.bytes().length)) : null;
		}

		@Override
		public Offers offers(ProjectPath path) {
			return isText(path)
					? new Offers(true, false, false, false, false)
					: stored.offers(path);
		}

		@Override
		public Change write(ProjectPath path, byte[] bytes,
				String expectedRevision) {
			if (!isText(path)) {
				return stored.write(path, bytes, expectedRevision);
			}
			ProjectPath copy = HalfUpdate.copyOf(path);
			String file = HalfUpdate.file(path);
			try {
				Draft is = updates.draft(copy, file);
				if (is == null || updates.read(copy, LOG) != null) {
					// What an update writes was read by it: what is typed
					// since is for the library's file, OpenProject.carry.
					return new Refused(Refusal.ABSENT,
							Said.of(Said.Kind.IS_GONE));
				} else if (!ProjectFiles.revision(is.merged())
						.equals(expectedRevision)) {
					return new Refused(Refusal.CONFLICT, Said.of(
							Said.Kind.CHANGED_SINCE, path.toString()));
				}
				updates.write(copy, file, new Draft(is.yours(), bytes));
				return new Done(ProjectFiles.revision(bytes));
			} catch (IOException e) {
				return new Refused(Refusal.FAILED, StoreProblem.said(e));
			}
		}

		@Override
		public Change write(ProjectPath path, Source source,
				String expectedRevision) {
			return isText(path)
					? ProjectStore.super.write(path, source, expectedRevision)
					: stored.write(path, source, expectedRevision);
		}

		@Override
		public boolean endsWithCr(ProjectPath path) throws IOException {
			return !isText(path) && stored.endsWithCr(path);
		}

		@Override
		public Change createFolder(ProjectPath folder) {
			return stored.createFolder(folder);
		}

		@Override
		public NewFolder newFolder(ProjectPath folder) {
			return stored.newFolder(folder);
		}

		@Override
		public Change deleteUnfinished(ProjectPath at, String mark,
				Map<String, String> made) {
			return stored.deleteUnfinished(at, mark, made);
		}

		@Override
		public Change rename(ProjectPath from, ProjectPath to) {
			return isText(from) || isText(to)
					? ProjectStore.super.rename(from, to)
					: stored.rename(from, to);
		}

		@Override
		public Change delete(ProjectPath path) {
			return isText(path) ? ProjectStore.super.delete(path)
					: stored.delete(path);
		}

		@Override
		public Change delete(ProjectPath path, String expectedRevision) {
			return isText(path)
					? ProjectStore.super.delete(path, expectedRevision)
					: stored.delete(path, expectedRevision);
		}

		@Override
		public Listing list(ProjectPath folder) {
			return stored.list(folder);
		}

		@Override
		public String undecided(ProjectPath path) {
			return isText(path) ? null : stored.undecided(path);
		}

		@Override
		public boolean isMerging(ProjectPath path) {
			return !isText(path) && stored.isMerging(path);
		}

		@Override
		public void forgetListings() {
			stored.forgetListings();
		}

		@Override
		public ProjectStore walk() {
			return new Files(stored.walk(), updates);
		}

		@Override
		public String noProject() {
			return stored.noProject();
		}
	}
}
