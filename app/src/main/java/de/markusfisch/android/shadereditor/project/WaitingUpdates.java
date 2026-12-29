package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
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
 * file it was made of and the text itself, so the two are always a pair, and
 * what the last Update or Undo of it was to write.
 */
public final class WaitingUpdates implements FileTexts.Kept {
	/** Where the editor finds the texts, in the copy: no storage has it. */
	static final String FOLDER = ".shadereditor-update";
	static final String ZIP = "zip";
	static final String CHOICES = "choices";
	private static final String WRITING = "writing";
	// Stays when the rest goes: what a library of one's own was as a merge
	// with it was done, and the copy before.
	static final String MERGED = "merged";
	// Stays too: what the mark in the copy says, see LibraryUpdate.UPDATING,
	// whole also where a storage cuts that one off.
	static final String MARK = "mark";
	private static final String TEXT = "text-";

	/** A text with the user's file it was made of. */
	record Draft(byte[] yours, byte[] merged) {
		byte[] bytes() {
			return ByteBuffer.allocate(4 + yours.length + merged.length)
					.putInt(yours.length).put(yours).put(merged).array();
		}
	}

	/**
	 * A file that is written over another: the two, whole, and what was there
	 * in truth, which a kill may have cut off. Null where there is none.
	 */
	record Writing(byte[] before, byte[] after, byte[] there) {
		/**
		 * Whether is was left by a kill, and is neither of the two. No write
		 * leaves none: the user deleted that. One the user cut short is not
		 * told from it.
		 */
		boolean isCut(byte[] is) {
			return is != null && !Arrays.equals(is, before) &&
					!Arrays.equals(is, after) && (Arrays.equals(is, there) ||
							begins(before, is) || begins(after, is));
		}

		/**
		 * Whether text, which the user changed, may be of what a kill left.
		 * Its end does not say it, as any lines may stand there twice: it is
		 * told of each that does not begin with the whole of one of the two.
		 */
		boolean lacksEnd(byte[] text) {
			byte[] is = LineMerge.plain(text);
			byte[] old = LineMerge.plain(before);
			byte[] now = LineMerge.plain(after);
			return LineMerge.isText(text) && !Arrays.equals(is, old) &&
					!Arrays.equals(is, now) && !isWhole(old, now, is) &&
					!isWhole(now, old, is);
		}

		// Whether is begins with one, and is no part of the longer other.
		private static boolean isWhole(byte[] one, byte[] other, byte[] is) {
			return one != null && LibraryUpdate.begins(is, one) &&
					(other == null || one.length >= other.length ||
							!LibraryUpdate.begins(other, one));
		}

		private static boolean begins(byte[] whole, byte[] is) {
			return whole != null && LibraryUpdate.begins(whole, is);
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

	/** Whether one waits for path or for what is in it. */
	boolean waitsIn(ProjectPath path) {
		return waitsIn(path != null ? new File(root, path.toString()) : root);
	}

	private boolean waitsIn(File folder) {
		File[] files = disk.list(folder);
		for (File file : files != null ? files : new File[0]) {
			if (file.getName().equals(FOLDER)
					? disk.isFile(new File(file, ZIP)) : waitsIn(file)) {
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
		if (!Journal.replace(disk, folder(copy), name,
				out -> out.write(bytes), null)) {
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

	/** Before the first of them is written; by their paths in the copy. */
	void writing(ProjectPath copy, Map<String, Writing> files)
			throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeInt(files.size());
		for (Map.Entry<String, Writing> file : files.entrySet()) {
			out.writeUTF(file.getKey());
			for (byte[] one : new byte[][]{file.getValue().before(),
					file.getValue().after(), file.getValue().there()}) {
				out.writeInt(one != null ? one.length : -1);
				out.write(one != null ? one : new byte[0]);
			}
		}
		write(copy, WRITING, bytes.toByteArray());
	}

	Map<String, Writing> writing(ProjectPath copy) throws IOException {
		Map<String, Writing> files = new TreeMap<>();
		byte[] bytes = read(copy, WRITING);
		if (bytes != null) {
			DataInputStream in = new DataInputStream(
					new ByteArrayInputStream(bytes));
			for (int i = in.readInt(); i-- > 0; ) {
				files.put(in.readUTF(), new Writing(one(in), one(in),
						one(in)));
			}
		}
		return files;
	}

	private static byte[] one(DataInputStream in) throws IOException {
		int length = in.readInt();
		if (length < 0) {
			return null;
		}
		byte[] bytes = new byte[length];
		in.readFully(bytes);
		return bytes;
	}

	// Any path is a name, whatever the storage takes for one.
	private static String name(String file) {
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

	/** It is done: all but MERGED and MARK goes. */
	void end(ProjectPath copy) throws IOException {
		if (!disk.delete(new File(folder(copy), ZIP))) {
			throw new IOException("the app's storage cannot be written");
		}
		// What stays is nothing without it.
		File[] files = disk.list(folder(copy));
		for (File file : files != null ? files : new File[0]) {
			if (!file.getName().equals(MERGED) &&
					!file.getName().equals(MARK)) {
				disk.delete(file);
			}
		}
	}

	/** One of those that stay. */
	void forget(ProjectPath copy, String name) {
		disk.delete(new File(folder(copy), name));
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
				if (is == null) {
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
