package de.markusfisch.android.shadereditor.project;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.git.GitFeature;


/**
 * A project root that is a directory of the file system. Names are
 * matched exactly in Unicode NFC by listing each folder, also where the
 * file system folds case or normalizes names, so a path finds the same
 * entries everywhere. Symbolic links are refused, and nothing outside
 * the root is read or written. A file is replaced in one rename, so a
 * crash leaves the old or the new bytes. Revisions are content digests.
 * Checking a revision and writing are not one step against other
 * writers. Use it off the main thread.
 */
public final class DirectoryProjectFiles implements ProjectStore {
	private static final String TEMP_PREFIX = ".shadereditor-";
	private static final String TEMP_SUFFIX = ".tmp";
	// Where a new folder is filled before it appears. The name of each is its
	// own, so that whoever knows it made it, and may delete it.
	private static final String UNPACKING = ".shadereditor-unpacking-";
	// The names of the temporary files being written now. Every writer is
	// in this process, as the folders are in the app's own storage, so any
	// other such file is left by a write cut short.
	private static final Set<String> WRITING = new HashSet<>();

	// For a name two entries have; no entry has a slash.
	private static final String TWICE = "/";

	private final File root;
	// By folder, the entry each NFC name names, as each was listed first;
	// null where every look-up lists again.
	private final Map<File, Map<String, String>> listed;
	// In a walk, the folders it found, by their paths: each is looked up
	// and checked once, not for every file in it.
	private final Map<String, File> found = new HashMap<>();

	private final String noProject;

	public DirectoryProjectFiles(File root) {
		this(root, null, null);
	}

	private DirectoryProjectFiles(File root,
			Map<File, Map<String, String>> listed, String noProject) {
		this.root = root;
		this.listed = listed;
		this.noProject = noProject;
	}

	// The top of the app's own storage, which is no project.
	static DirectoryProjectFiles own(File root) {
		return new DirectoryProjectFiles(root, null, ProjectManifest.NONE);
	}

	// A folder below userFiles, the app's own storage, or that itself.
	static DirectoryProjectFiles of(File folder, File userFiles) {
		try {
			return folder.getCanonicalFile().equals(
					userFiles.getCanonicalFile())
					? own(folder)
					: new DirectoryProjectFiles(folder);
		} catch (IOException e) {
			// Its files cannot be read either.
			return new DirectoryProjectFiles(folder);
		}
	}

	@Override
	public String noProject() {
		return noProject;
	}

	@Override
	public ProjectStore walk() {
		return listed != null ? this
				: new DirectoryProjectFiles(root, new HashMap<>(), noProject);
	}

	@Override
	public Read read(ProjectPath path) {
		return read(path, Long.MAX_VALUE);
	}

	@Override
	public Read read(ProjectPath path, long limit) {
		try {
			File file = find(path);
			if (file == null) {
				return null;
			} else if (file.isDirectory()) {
				return new Failed(Said.of(Said.Kind.IS_A_FOLDER));
			}
			byte[] bytes = readBytes(file, limit);
			return bytes != null
					? new Content(bytes, ProjectFiles.revision(bytes))
					: new Failed(TOO_LARGE);
		} catch (IOException e) {
			return new Failed(said(e));
		} catch (OutOfMemoryError e) {
			return new Failed(NO_MEMORY);
		}
	}

	@Override
	public byte[] head(ProjectPath path, int count) {
		try {
			File file = find(path);
			if (file == null || file.isDirectory()) {
				return null;
			}
			try (InputStream in = new FileInputStream(file)) {
				return head(in, count);
			}
		} catch (IOException e) {
			return null;
		}
	}

	@Override
	public String digest(ProjectPath path) {
		try {
			File file = find(path);
			return file == null || file.isDirectory() ? null : revision(file);
		} catch (IOException e) {
			return null;
		}
	}

	@Override
	public void copy(ProjectPath path, OutputStream out) throws IOException {
		File file = find(path);
		if (file == null) {
			throw new StoreProblem(Refusal.ABSENT, Said.Kind.NOTHING_THERE,
					path.toString());
		}
		copy(file, out);
	}

	static void copy(File file, OutputStream out) throws IOException {
		try (InputStream in = new FileInputStream(file)) {
			copy(in, out);
		}
	}

	public static void copy(InputStream in, OutputStream out)
			throws IOException {
		byte[] buffer = new byte[8192];
		for (int n; (n = in.read(buffer)) > -1; ) {
			out.write(buffer, 0, n);
		}
	}

	static byte[] head(InputStream in, int count) throws IOException {
		byte[] head = new byte[count];
		int total = 0;
		for (int n; total < count &&
				(n = in.read(head, total, count - total)) > -1; ) {
			total += n;
		}
		return java.util.Arrays.copyOf(head, total);
	}

	@Override
	public Listing list(ProjectPath folder) {
		try {
			File dir = folder != null ? find(folder) : root();
			if (dir == null) {
				return null;
			} else if (!dir.isDirectory()) {
				return new Unlisted(Said.of(Said.Kind.NOT_A_FOLDER));
			}
			List<Entry> entries = new ArrayList<>();
			for (String name : names(dir)) {
				File file = new File(dir, name);
				if (!Asides.is(name) && !isLink(file)) {
					boolean isFolder = file.isDirectory();
					long modified = file.lastModified();
					entries.add(new Entry(StoreProblem.nfc(name), isFolder,
							isFolder ? UNKNOWN : file.length(),
							modified > 0 ? modified : UNKNOWN));
				}
			}
			return new Entries(entries);
		} catch (IOException e) {
			return new Unlisted(said(e));
		}
	}

	// Writing a file or creating in a folder it may write; renaming, moving
	// and deleting what is in a folder it may write.
	@Override
	public Offers offers(ProjectPath path) {
		try {
			File file = path != null ? find(path) : root();
			if (file == null) {
				return Offers.NONE;
			}
			boolean folder = file.isDirectory();
			boolean writable = file.canWrite();
			boolean movable = path != null &&
					file.getParentFile().canWrite();
			return new Offers(!folder && writable, folder && writable,
					movable, movable, movable);
		} catch (IOException e) {
			return Offers.NONE;
		}
	}

	@Override
	public Change write(ProjectPath path, byte[] bytes,
			String expectedRevision) {
		return write(path, out -> out.write(bytes), expectedRevision);
	}

	@Override
	public Change write(ProjectPath path, Source source,
			String expectedRevision) {
		try {
			changes();
			String[] segments = StoreProblem.segments(path);
			File file = find(segments, segments.length);
			if (file != null && file.isDirectory()) {
				throw new StoreProblem(Refusal.FAILED, Said.Kind.IS_A_FOLDER);
			}
			String revision = file != null ? revision(file) : null;
			if (revision == null ? expectedRevision != null
					: !revision.equals(expectedRevision)) {
				throw new StoreProblem(Refusal.CONFLICT, file == null
						? Said.Kind.FILE_DELETED
						: expectedRevision == null
								? Said.Kind.FILE_EXISTS
								: Said.Kind.FILE_CHANGED);
			}
			File folder = folders(segments, segments.length - 1);
			String name = file != null
					? file.getName()
					: newName(folder, segments[segments.length - 1]);
			return new Done(replace(folder, name, source, expectedRevision));
		} catch (IOException e) {
			return refused(e);
		}
	}

	@Override
	public boolean replaces() {
		return true;
	}

	@Override
	public String undecided(ProjectPath path) {
		return GitFeature.undecided(root, path);
	}

	@Override
	public boolean isMerging(ProjectPath path) {
		return GitFeature.isMerging(root, path);
	}

	@Override
	public boolean endsWithCr(ProjectPath path) throws IOException {
		LineEnds ends = new LineEnds();
		File file = find(path);
		if (file != null) {
			try (InputStream in = new FileInputStream(file)) {
				byte[] buffer = new byte[8192];
				for (int n; (n = in.read(buffer)) > -1; ) {
					ends.write(buffer, 0, n);
				}
			}
		}
		return ends.withCr();
	}

	@Override
	public Change createFolder(ProjectPath folder) {
		try {
			changes();
			String[] segments = StoreProblem.segments(folder);
			if (find(segments, segments.length) != null) {
				throw new StoreProblem(Refusal.EXISTS, Said.Kind.IT_EXISTS);
			}
			folders(segments, segments.length);
			return new Done(null);
		} catch (IOException e) {
			return refused(e);
		}
	}

	/**
	 * It is filled under a hidden name in the root and appears whole, in one
	 * rename. Its files are not forced to the disk one by one, which takes
	 * most of a minute for some thousand.
	 */
	@Override
	public NewFolder newFolder(ProjectPath folder) {
		ProjectPath at = ProjectPath.of(UNPACKING + UUID.randomUUID());
		return new NewFolder() {
			private File work;
			// When it got its name, 0 before, or a later time that a file
			// was given.
			private long ended;
			private long latest;

			@Override
			public Change begin() {
				try {
					changes();
					if (find(folder) != null) {
						throw new StoreProblem(Refusal.EXISTS,
								Said.Kind.NAME_EXISTS, folder.toString());
					}
					work = new File(root(), at.toString());
					if (!work.mkdir()) {
						throw new StoreProblem(Refusal.FAILED,
								Said.Kind.CANNOT_CREATE_FOLDER,
								folder.toString());
					}
					return new Done(null);
				} catch (IOException e) {
					return refused(e);
				}
			}

			@Override
			public ProjectPath at() {
				return at;
			}

			@Override
			public Change write(ProjectPath inside, Source source,
					long modified) {
				try {
					File file = new File(work, inside.toString());
					makeFolder(file.getParentFile());
					Disk.REAL.write(file, source, false);
					if (modified >= 0) {
						//noinspection ResultOfMethodCallIgnored
						file.setLastModified(modified);
						latest = Math.max(latest, modified);
					}
					return new Done(null);
				} catch (IOException e) {
					return refused(e);
				}
			}

			@Override
			public Change createFolder(ProjectPath inside) {
				try {
					makeFolder(new File(work, inside.toString()));
					return new Done(null);
				} catch (IOException e) {
					return refused(e);
				}
			}

			private void makeFolder(File made) throws IOException {
				if (!made.isDirectory() && !made.mkdirs()) {
					throw new StoreProblem(Refusal.FAILED,
							Said.Kind.CANNOT_CREATE_FOLDER, made.getName());
				}
			}

			@Override
			public Change end() {
				Change change = rename(at, folder);
				if (change instanceof Done) {
					ended = Math.max(latest, System.currentTimeMillis());
				}
				return change;
			}

			@Override
			public Change undo() {
				if (ended == 0) {
					return work.exists() ? delete(at) : new Done(null);
				}
				try {
					// It can be seen since, and be somebody else's.
					File file = find(folder);
					List<File> tree = new ArrayList<>();
					if (file != null) {
						tree(file, tree);
					}
					for (File each : tree) {
						if (each.lastModified() > ended) {
							throw new StoreProblem(Refusal.FAILED,
									Said.Kind.FILE_CHANGED);
						}
					}
					return file != null ? delete(folder) : new Done(null);
				} catch (IOException e) {
					return refused(e);
				}
			}
		};
	}

	@Override
	public Change deleteUnfinished(ProjectPath at, String mark,
			Map<String, String> made) {
		try {
			return find(at) != null ? delete(at) : new Done(null);
		} catch (IOException e) {
			return refused(e);
		}
	}

	@Override
	public Change rename(ProjectPath from, ProjectPath to) {
		try {
			changes();
			File source = find(from);
			if (source == null) {
				throw new StoreProblem(Refusal.ABSENT, Said.Kind.NOTHING_THERE,
						from.toString());
			} else if (from.equals(to)) {
				return new Done(null);
			} else if (to.toString().startsWith(from + "/")) {
				throw new StoreProblem(Refusal.FAILED,
						Said.Kind.INTO_ITSELF);
			}
			String[] segments = StoreProblem.segments(to);
			if (find(segments, segments.length) != null) {
				throw new StoreProblem(Refusal.EXISTS, Said.Kind.NAME_EXISTS,
						to.toString());
			}
			int there = segments.length - 1;
			while (find(segments, there) == null) {
				--there;
			}
			File folder = folders(segments, segments.length - 1);
			String name = segments[segments.length - 1];
			// A case-insensitive file system finds the source itself under a name
			// that differs only in case.
			if (!folder.equals(source.getParentFile()) ||
					!StoreProblem.nfc(source.getName()).equalsIgnoreCase(name)) {
				name = newName(folder, name);
			}
			if (!source.renameTo(new File(folder, name))) {
				// The folders made for it go again.
				for (int i = segments.length - 1; i > there; --i) {
					//noinspection ResultOfMethodCallIgnored
					folder.delete();
					folder = folder.getParentFile();
				}
				throw new StoreProblem(Refusal.FAILED, Said.Kind.CANNOT_RENAME,
						from.toString());
			}
			return new Done(null);
		} catch (IOException e) {
			return refused(e);
		}
	}

	@Override
	public Change delete(ProjectPath path) {
		try {
			changes();
			File file = find(path);
			if (file == null) {
				throw new StoreProblem(Refusal.ABSENT, Said.Kind.NOTHING_THERE,
						path.toString());
			}
			List<File> tree = new ArrayList<>();
			tree(file, tree);
			for (File each : tree) {
				if (!each.delete()) {
					Said problem = whyStays(each);
					throw each == tree.get(0)
							? new StoreProblem(Refusal.FAILED, problem)
							: new StoreProblem(Refusal.PARTIAL,
									Said.of(Said.Kind.PART_IS_GONE,
											problem));
				}
			}
			return new Done(null);
		} catch (IOException e) {
			return refused(e);
		}
	}

	// Never what is in it: the file system refuses a folder that is not
	// empty, whatever came into it or is in no list.
	@Override
	public Change delete(ProjectPath path, String expectedRevision) {
		boolean folder = expectedRevision == null;
		try {
			changes();
			File file = find(path);
			if (file != null && file.isDirectory() == folder && (folder ||
					revision(file).equals(expectedRevision))) {
				if (file.delete()) {
					return new Done(null);
				} else if (folder ? names(file).length == 0 : file.isFile()) {
					throw new StoreProblem(Refusal.FAILED, whyStays(file));
				}
			}
			throw new StoreProblem(Refusal.CONFLICT,
					Said.Kind.CHANGED_SINCE, path.toString());
		} catch (IOException e) {
			return refused(e);
		}
	}

	// What keeps it, where that is a folder of the project.
	private Said whyStays(File file) throws IOException {
		File parent = file.getParentFile();
		return !parent.canWrite() && !parent.equals(root())
				? Said.of(Said.Kind.NAME_READ_ONLY_FOLDER, parent.getName())
				: Said.of(Said.Kind.CANNOT_DELETE, file.getName());
	}

	// As the file system resolves it.
	File root() throws IOException {
		File dir = root.getCanonicalFile();
		if (!dir.isDirectory()) {
			throw new StoreProblem(Refusal.FAILED,
					Said.Kind.NO_PROJECT_FOLDER);
		}
		return dir;
	}

	// Null when there is none. Throws for a link, for two entries with one
	// name, and when a folder cannot be listed.
	File find(ProjectPath path) throws IOException {
		String[] segments = StoreProblem.segments(path);
		int last = segments.length - 1;
		if (listed == null) {
			return find(segments, last + 1);
		}
		File folder = found.get(path.getFolder());
		if (folder == null) {
			folder = find(segments, last);
			if (folder == null || !folder.isDirectory()) {
				return null;
			}
			found.put(path.getFolder(), folder);
		}
		return child(folder, segments[last]);
	}

	private File find(String[] segments, int count) throws IOException {
		File file = root();
		for (int i = 0; i < count; ++i) {
			if (!file.isDirectory() || (file = child(file,
					segments[i])) == null) {
				return null;
			}
		}
		return file;
	}

	// Creating the missing ones.
	private File folders(String[] segments, int count) throws IOException {
		File folder = root();
		for (int i = 0; i < count; ++i) {
			File next = child(folder, segments[i]);
			if (next == null) {
				next = new File(folder, newName(folder, segments[i]));
				if (!next.mkdir()) {
					throw new StoreProblem(Refusal.FAILED,
							Said.Kind.CANNOT_CREATE_FOLDER, segments[i]);
				}
			} else if (!next.isDirectory()) {
				throw new StoreProblem(Refusal.FAILED,
						Said.Kind.NAME_NOT_A_FOLDER, segments[i]);
			}
			folder = next;
		}
		return folder;
	}

	// A walk keeps what it listed, so what it reads stays as it listed.
	private void changes() throws IOException {
		if (listed != null) {
			throw new StoreProblem(Refusal.UNSUPPORTED,
					Said.reason("a walk changes nothing"));
		}
	}

	private File child(File folder, String name) throws IOException {
		Map<String, String> byName = listed != null ? listed.get(folder) : null;
		if (byName == null) {
			byName = new HashMap<>();
			for (String entry : names(folder)) {
				String nfc = StoreProblem.nfc(entry);
				byName.put(nfc, byName.containsKey(nfc) ? TWICE : entry);
			}
			if (listed != null) {
				listed.put(folder, byName);
			}
		}
		String entry = byName.get(name);
		if (TWICE.equals(entry)) {
			throw new StoreProblem(Refusal.FAILED,
					Said.Kind.TWO_NAMED, name);
		}
		File found = entry != null ? new File(folder, entry) : null;
		if (found != null && isLink(found)) {
			// Deleted since a walk listed it, unless it is a dangling link.
			// Its folder may have gone too, and cannot be listed then.
			if (listed != null && !found.exists() && (!folder.isDirectory() ||
					!Arrays.asList(names(folder)).contains(entry))) {
				return null;
			}
			throw new StoreProblem(Refusal.FAILED, Said.Kind.IS_A_LINK, name);
		}
		return found;
	}

	// A name the file system would take for an existing entry with another
	// name, for example one that differs in case.
	private static String newName(File folder, String name)
			throws IOException {
		if (new File(folder, name).exists()) {
			throw new StoreProblem(Refusal.EXISTS,
					Said.Kind.NAME_TAKEN_ALIKE, name);
		}
		return name;
	}

	// Returns its revision.
	private static String replace(File folder, String name, Source source,
			String expectedRevision) throws IOException {
		MessageDigest digest = ProjectFiles.sha256();
		File temp;
		// Made and marked as one step against removeDead. A name a write
		// still holds is drawn again.
		synchronized (WRITING) {
			do {
				temp = File.createTempFile(TEMP_PREFIX, TEMP_SUFFIX, folder);
			} while (!WRITING.add(temp.getName()));
		}
		try {
			try (FileOutputStream file = new FileOutputStream(temp)) {
				OutputStream out = new DigestOutputStream(
						new BufferedOutputStream(file), digest);
				source.writeTo(out);
				out.flush();
				file.getFD().sync();
			}
			// Check again right before publishing, so a change made while the text
			// was written is a conflict. This narrows the window to the rename; it
			// cannot make other writers transactional.
			File target = new File(folder, name);
			String revision = target.exists()
					? revision(target)
					: null;
			if (revision == null ? expectedRevision != null
					: !revision.equals(expectedRevision)) {
				throw new StoreProblem(Refusal.CONFLICT, revision == null
						? Said.Kind.FILE_DELETED
						: Said.Kind.CHANGED_WHILE_WRITTEN);
			}
			if (!temp.renameTo(target)) {
				throw new StoreProblem(Refusal.FAILED, Said.Kind.CANNOT_REPLACE, name);
			}
			removeDead(folder);
			return ProjectFiles.revision(digest);
		} finally {
			if (temp.exists()) {
				//noinspection ResultOfMethodCallIgnored
				temp.delete();
			}
			synchronized (WRITING) {
				WRITING.remove(temp.getName());
			}
		}
	}

	/**
	 * Remove the temporary files of writes cut short, as by a kill or a
	 * crash: by their name, when no write holds it. Nothing else has such a
	 * name; its number is negative where the platform draws an int.
	 */
	private static void removeDead(File folder) {
		String[] names = folder.list();
		for (String name : names != null ? names : new String[0]) {
			File file = new File(folder, name);
			synchronized (WRITING) {
				if (name.startsWith(TEMP_PREFIX) &&
						name.endsWith(TEMP_SUFFIX) &&
						name.substring(TEMP_PREFIX.length(), name.length() -
								TEMP_SUFFIX.length()).matches("-?[0-9]+") &&
						!WRITING.contains(name) && file.isFile()) {
					//noinspection ResultOfMethodCallIgnored
					file.delete();
				}
			}
		}
	}

	// What a folder holds in front of it.
	private static void tree(File file, List<File> tree) throws IOException {
		if (!isLink(file) && file.isDirectory()) {
			for (String name : names(file)) {
				tree(new File(file, name), tree);
			}
		}
		tree.add(file);
	}

	// A listed name that does not exist is a dangling one.
	static boolean isLink(File file) throws IOException {
		return !file.exists() || !file.getCanonicalFile().equals(file);
	}

	private static String[] names(File folder) throws IOException {
		String[] names = folder.list();
		if (names == null) {
			throw new StoreProblem(Refusal.FAILED, Said.Kind.CANNOT_LIST,
					folder.getName());
		}
		return names;
	}

	// A buffer at a time.
	private static String revision(File file) throws IOException {
		try (InputStream in = new FileInputStream(file)) {
			return revision(in);
		}
	}

	static String revision(InputStream in) throws IOException {
		MessageDigest digest = ProjectFiles.sha256();
		byte[] buffer = new byte[8192];
		for (int n; (n = in.read(buffer)) > -1; ) {
			digest.update(buffer, 0, n);
		}
		return ProjectFiles.revision(digest);
	}

	// Null as soon as there are more than limit, whatever its length said.
	private static byte[] readBytes(File file, long limit)
			throws IOException {
		long length = file.length();
		if (length > limit) {
			return null;
		}
		try (InputStream in = new FileInputStream(file)) {
			return readBytes(in, length, limit);
		}
	}

	// length is about; null as soon as there are more than limit.
	static byte[] readBytes(InputStream in, long length, long limit)
			throws IOException {
		// A known length is read into one array of that size, so a file is held
		// once and not about twice.
		int size = 0 < length && length <= Math.min(limit,
				Integer.MAX_VALUE - 8) ? (int) length : 0;
		byte[] bytes = Room.whole(size, () -> new byte[size]);
		int read = 0;
		for (int n; read < size &&
				(n = in.read(bytes, read, size - read)) > -1; ) {
			read += n;
		}
		if (read < size) {
			return Arrays.copyOf(bytes, read);
		}
		// The length was unknown, or the file has more than it said.
		ByteArrayOutputStream out = null;
		byte[] buffer = new byte[8192];
		Room room = new Room();
		long total = size;
		for (int n; (n = in.read(buffer)) > -1; ) {
			total += n;
			if (total > limit) {
				return null;
			}
			// As much again once it grows, and once more to hand it on.
			room.take(4 * n);
			if (out == null) {
				out = new ByteArrayOutputStream(size + 8192);
				out.write(bytes, 0, size);
			}
			out.write(buffer, 0, n);
		}
		return out != null ? out.toByteArray() : bytes;
	}

	private static Said said(IOException e) {
		if (e instanceof StoreProblem problem) {
			return problem.said();
		}
		Said system = Said.system(e);
		if (system != null) {
			return system;
		}
		String message = e.getMessage();
		return message != null
				? Said.of(Said.Kind.IO_ERROR_SAYS, message)
				: Said.of(Said.Kind.IO_ERROR);
	}

	private static Change refused(IOException e) {
		return StoreProblem.refused(e, said(e));
	}
}
