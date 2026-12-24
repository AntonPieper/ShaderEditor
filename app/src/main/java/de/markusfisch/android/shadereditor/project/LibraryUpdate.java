package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Compares the copy of a library of one's own, in the lib/ of a project,
 * with the library, and puts either into the place of the other (SPEC 8.1).
 * The library's manifest, main.frag and lib/ take no part. On the projects'
 * queue.
 */
public final class LibraryUpdate {
	public enum State {
		CHANGES,
		NEW,
		GOES
	}

	// A file that will be another or go: what it reads as, unsaved text
	// included, and what is stored.
	private record Old(byte[] text, byte[] stored) {
	}

	/**
	 * One of the two put into the place of the other, target. refused is why
	 * that cannot be, else null. changed is when what is put there was
	 * changed last, or {@link ProjectStore#UNKNOWN}. keep is the free folder
	 * for the old files; needed are the libraries that come along, names
	 * what the manifest has to say of them.
	 */
	public record Side(ProjectPath target, String refused, long changed,
			Map<String, State> files, ProjectPath keep, List<String> needed,
			LibraryCalls.Calls calls, Map<String, String> names,
			Map<ProjectPath, byte[]> written, Map<ProjectPath, Old> old) {
		private Side(ProjectPath target, String refused) {
			this(target, refused, ProjectStore.UNKNOWN, Map.of(), target,
					List.of(), new LibraryCalls.Calls(List.of(), List.of()),
					Map.of(), Map.of(), Map.of());
		}

		public boolean changes() {
			return !written.isEmpty();
		}
	}

	/** take puts the library's files into the copy, put the copy's there. */
	public record Compared(ProjectPath copy, ProjectPath library,
			ProjectPath manifest, Side take, Side put) {
		public boolean same() {
			return take.refused() == null && put.refused() == null &&
					!take.changes() && !put.changes();
		}

		/** What the manifest has to say of the copy. */
		public Map<String, String> origin() {
			return Map.of(copy.getFileName(),
					LibraryAdding.path(manifest, library));
		}

		/** The side whose files were changed later, or null. */
		public Side later() {
			long a = take.changed();
			long b = put.changed();
			Side later = a == ProjectStore.UNKNOWN ||
					b == ProjectStore.UNKNOWN || a == b ? null
					: a > b ? take : put;
			return later != null && later.refused() == null &&
					later.changes() ? later : null;
		}
	}

	/** The folder the manifest names is not there any more. */
	public static final class Gone extends Exception {
		public final String path;

		Gone(String path) {
			super(path);
			this.path = path;
		}
	}

	// The store as it was compared, with what each folder holds.
	private record Folder(ProjectPath at, Map<String, byte[]> files,
			long changed) {
	}

	private LibraryUpdate() {
	}

	/**
	 * What the manifest text says a folder of lib/ is a copy of: the path of
	 * a library of one's own, or null.
	 */
	public static String origin(String manifest, String folder) {
		ProjectManifest read = manifest != null
				? ProjectManifest.parse(manifest).value() : null;
		String value = read != null ? read.libraries().get(folder) : null;
		return value != null && value.startsWith("../") ? value : null;
	}

	/** The manifest that may name folder, a folder in a lib/, else null. */
	public static ProjectPath manifestOf(ProjectPath folder) {
		return ProjectManifest.ofLibrary(folder, folder);
	}

	/**
	 * Compare the copy with library, or, for null, with the folder its
	 * manifest names. stored are the files as stored, folder their texts as
	 * the editor has them, now the time.
	 */
	public static Compared compare(ProjectStore stored,
			OpenProject.FolderTexts folder, Builtins builtins,
			ProjectPath copy, ProjectPath library, long now)
			throws LibraryAdding.Refused, Gone {
		ProjectStore files = folder.files();
		ProjectPath manifest = manifestOf(copy);
		if (library == null) {
			String value = files.read(manifest)
					instanceof ProjectFiles.Content content
					? origin(SourceText.decode(content.bytes()),
							copy.getFileName()) : null;
			if (value == null) {
				throw new LibraryAdding.Refused(manifest +
						" names no library of yours for it");
			}
			library = ProjectPath.resolve(manifest, value).value();
			if (library == null || !(files.list(library)
					instanceof ProjectStore.Entries)) {
				throw new Gone(value);
			}
		}
		if (library.equals(copy) ||
				LibraryAdding.path(manifest, library) == null) {
			throw new LibraryAdding.Refused(library +
					" is not a folder beside the project");
		}
		String name = copy.getFileName();
		LibraryAdding.Source source = source(files, library, name);
		Folder mine = folder(stored, source, now);
		Folder its = folder(stored, source(files, copy, name), now);
		// What lay above the library goes into a copy, and never back.
		Map<String, byte[]> whole = LibraryAdding.files(source, library, true,
				limit());
		LibraryAdding.entry(name, whole.keySet());
		return new Compared(copy, library, manifest,
				take(stored, folder, builtins, source, manifest, whole, mine,
						its),
				put(stored, folder, builtins, source, whole, mine, its));
	}

	private static LibraryAdding.Source source(ProjectStore files,
			ProjectPath folder, String name) {
		return new LibraryAdding.Source(files, folder, name, null, true,
				Set.of());
	}

	private static long[] limit() {
		return new long[]{ZipProjectFiles.LIMITS.bytes()};
	}

	private static Folder folder(ProjectStore stored,
			LibraryAdding.Source source, long now)
			throws LibraryAdding.Refused {
		Map<String, byte[]> files = LibraryAdding.files(source,
				source.folder(), false, limit());
		long changed = ProjectStore.UNKNOWN;
		ProjectStore walk = stored.walk();
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			ProjectPath path = below(source.folder(), file.getKey());
			if (!Arrays.equals(bytes(walk, path), file.getValue())) {
				// Not saved yet.
				changed = now;
				break;
			}
			ProjectPath in = ProjectPath.of(path.getFolder());
			if (walk.list(in) instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					if (entry.name().equals(path.getFileName()) &&
							entry.modified() > 0) {
						changed = Math.max(changed, entry.modified());
					}
				}
			}
		}
		return new Folder(source.folder(), files, changed);
	}

	private static Side take(ProjectStore stored,
			OpenProject.FolderTexts folder, Builtins builtins,
			LibraryAdding.Source source, ProjectPath manifest,
			Map<String, byte[]> whole, Folder mine, Folder its) {
		try {
			LibraryAdding.Into into = LibraryAdding.into(folder.files(),
					manifest);
			Map<ProjectPath, byte[]> written = changes(its, whole);
			List<String> needed = new ArrayList<>();
			Map<String, String> names = new LinkedHashMap<>();
			List<LibraryAdding.Found> found = LibraryAdding.found(source,
					manifest);
			for (LibraryAdding.Found one : found.subList(1, found.size())) {
				if (into.there(one.name()) != null) {
					LibraryAdding.requireSame(folder.files(), one, into);
					continue;
				}
				needed.add(one.name());
				if (one.value() != null) {
					names.put(one.name(), one.value());
				}
				for (Map.Entry<String, byte[]> file : one.files().entrySet()) {
					ProjectPath path = below(ProjectPath.of(into.lib() + "/" +
							one.name()), file.getKey());
					written.put(path, sent(path, file.getValue()));
				}
			}
			return side(stored, folder, builtins, its, mine.changed(),
					written, needed, names);
		} catch (LibraryAdding.Refused e) {
			return new Side(its.at(), e.getMessage());
		}
	}

	private static Side put(ProjectStore stored,
			OpenProject.FolderTexts folder, Builtins builtins,
			LibraryAdding.Source source, Map<String, byte[]> whole,
			Folder mine, Folder its) {
		try {
			String name = source.name();
			LibraryAdding.entry(name, its.files().keySet());
			Map<String, byte[]> files = new TreeMap<>(its.files());
			for (String above : whole.keySet()) {
				if (!mine.files().containsKey(above)) {
					files.remove(above);
				}
			}
			List<String> wanted = new ArrayList<>();
			LibraryAdding.check(name, files, wanted);
			for (String need : wanted) {
				if (!need.equalsIgnoreCase(name) && !(source.files().list(
						below(mine.at(), "lib/" + need))
						instanceof ProjectStore.Entries)) {
					throw new LibraryAdding.Refused(name + " needs " + need +
							". Open " + mine.at() + " and add " + need +
							" to it first");
				}
			}
			return side(stored, folder, builtins, mine, its.changed(),
					changes(mine, files), List.of(), Map.of());
		} catch (LibraryAdding.Refused e) {
			return new Side(mine.at(), e.getMessage());
		}
	}

	private static Side side(ProjectStore stored,
			OpenProject.FolderTexts folder, Builtins builtins, Folder target,
			long changed, Map<ProjectPath, byte[]> written,
			List<String> needed, Map<String, String> names)
			throws LibraryAdding.Refused {
		if (!stored.offers(target.at()).create()) {
			throw new LibraryAdding.Refused("this folder cannot be changed");
		}
		Map<ProjectPath, Old> old = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> file : target.files().entrySet()) {
			ProjectPath path = below(target.at(), file.getKey());
			old.put(path, new Old(file.getValue(), bytes(stored, path)));
		}
		Map<String, State> files = new LinkedHashMap<>();
		int top = target.at().toString().length() + 1;
		for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
			String path = file.getKey().toString();
			if (path.startsWith(target.at() + "/")) {
				files.put(path.substring(top), file.getValue() == null
						? State.GOES : old.containsKey(file.getKey())
						? State.CHANGES : State.NEW);
			}
		}
		String parent = target.at().getFolder();
		List<String> taken = new ArrayList<>();
		if (stored.list(parent.isEmpty() ? null : ProjectPath.of(parent))
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				taken.add(entry.name());
			}
		}
		ProjectPath keep = ProjectPath.of((parent.isEmpty() ? ""
				: parent + "/") + new Naming(taken).unused(
				target.at().getFileName(), ""));
		return new Side(target.at(), null, changed, files, keep, needed,
				written.isEmpty() ? new LibraryCalls.Calls(List.of(), List.of())
						: LibraryCalls.of(folder, old.keySet(), written,
						builtins), names, written, old);
	}

	// What has to be written so that target holds files; null for one that
	// goes.
	private static Map<ProjectPath, byte[]> changes(Folder target,
			Map<String, byte[]> files) {
		Map<ProjectPath, byte[]> written = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			ProjectPath path = below(target.at(), file.getKey());
			byte[] is = target.files().get(file.getKey());
			byte[] bytes = sent(path, file.getValue());
			if (is == null || !Arrays.equals(sent(path, is), bytes)) {
				written.put(path, bytes);
			}
		}
		for (String file : target.files().keySet()) {
			if (!files.containsKey(file)) {
				written.put(below(target.at(), file), null);
			}
		}
		return written;
	}

	// A manifest below is copied without the paths to one's own libraries.
	private static byte[] sent(ProjectPath path, byte[] bytes) {
		return Sharing.isManifest(path.toString()) ? Sharing.sent(bytes)
				: bytes;
	}

	private static ProjectPath below(ProjectPath folder, String file) {
		return ProjectPath.of(folder + "/" + file);
	}

	private static byte[] bytes(ProjectFiles files, ProjectPath path) {
		return files.read(path) instanceof ProjectFiles.Content content
				? content.bytes() : null;
	}

	/** What was done: the bytes before and after, null where no file is. */
	public static final class Applied {
		private final Side side;
		private final Map<ProjectPath, byte[]> before = new LinkedHashMap<>();
		private final Map<ProjectPath, byte[]> after = new LinkedHashMap<>();

		private Applied(Side side) {
			this.side = side;
		}

		/** The unsaved text that was at each path that was changed. */
		public Map<ProjectPath, String> unsaved() {
			Map<ProjectPath, String> unsaved = new LinkedHashMap<>();
			for (ProjectPath path : side.written().keySet()) {
				Old old = side.old().get(path);
				if (old != null && !Arrays.equals(old.text(), old.stored())) {
					unsaved.put(path, SourceText.decode(old.text()));
				}
			}
			return unsaved;
		}

		public boolean wrote(ProjectPath path) {
			return after.containsKey(path);
		}

		/**
		 * Puts all back, or returns the file that was changed since, or
		 * cannot be written, and why.
		 */
		public String takeBack(ProjectStore files) {
			for (Map.Entry<ProjectPath, byte[]> file : after.entrySet()) {
				if (!is(files, file.getKey(), file.getValue())) {
					return file.getKey().toString();
				}
			}
			return restore(files);
		}

		private String restore(ProjectStore files) {
			String problem = null;
			List<ProjectPath> paths = new ArrayList<>(before.keySet());
			for (int i = paths.size(); i-- > 0; ) {
				String failed = write(files, paths.get(i),
						before.get(paths.get(i)), side.target());
				problem = failed != null ? paths.get(i) + ": " + failed
						: problem;
			}
			return problem;
		}

		private void put(ProjectStore files, ProjectPath path, byte[] bytes)
				throws LibraryAdding.Refused {
			before.put(path, bytes(files, path));
			after.put(path, bytes);
			String problem = write(files, path, bytes, side.target());
			if (problem != null) {
				String left = restore(files);
				throw new LibraryAdding.Refused(path +
						" cannot be written: " + problem +
						(left != null ? "; " + left : ""));
			}
		}
	}

	/**
	 * Do what side says, all of it or nothing; keep: the old files first go
	 * into a folder of their own. A kill between two files loses none of
	 * them where they are kept, and comparing again goes on from there.
	 */
	public static Applied apply(ProjectStore files, Side side, boolean keep)
			throws LibraryAdding.Refused {
		for (Map.Entry<ProjectPath, Old> old : side.old().entrySet()) {
			// Saved meanwhile is not changed.
			if (!is(files, old.getKey(), old.getValue().stored()) &&
					!is(files, old.getKey(), old.getValue().text())) {
				throw changed(old.getKey());
			}
		}
		for (ProjectPath path : side.written().keySet()) {
			if (!side.old().containsKey(path) && files.exists(path)) {
				throw changed(path);
			}
		}
		if (keep && files.exists(side.keep())) {
			throw changed(side.keep());
		}
		Applied applied = new Applied(side);
		if (keep) {
			for (Map.Entry<ProjectPath, Old> old : side.old().entrySet()) {
				applied.put(files, ProjectPath.of(side.keep() +
						old.getKey().toString().substring(
								side.target().toString().length())),
						old.getValue().text());
			}
		}
		// Those that go are last, but for one whose name comes again in
		// other case, which a storage may take for the same.
		for (int pass = 0; pass < 3; ++pass) {
			for (Map.Entry<ProjectPath, byte[]> file :
					side.written().entrySet()) {
				int turn = file.getValue() != null ? 1
						: comesAgain(side, file.getKey()) ? 0 : 2;
				if (turn == pass) {
					applied.put(files, file.getKey(), file.getValue());
				}
			}
		}
		return applied;
	}

	private static boolean comesAgain(Side side, ProjectPath gone) {
		for (Map.Entry<ProjectPath, byte[]> file : side.written().entrySet()) {
			if (file.getValue() != null && file.getKey().toString()
					.equalsIgnoreCase(gone.toString())) {
				return true;
			}
		}
		return false;
	}

	private static LibraryAdding.Refused changed(ProjectPath path) {
		return new LibraryAdding.Refused(path +
				" was changed since; compare again");
	}

	private static boolean is(ProjectStore files, ProjectPath path,
			byte[] bytes) {
		return bytes == null ? !files.exists(path)
				: Arrays.equals(bytes(files, path), bytes);
	}

	// Null for bytes: no file there, nor the folders that leaves empty, but
	// for stays. Returns why not, or null.
	private static String write(ProjectStore files, ProjectPath path,
			byte[] bytes, ProjectPath stays) {
		ProjectFiles.Read read = files.read(path);
		ProjectStore.Change change = null;
		if (bytes != null) {
			change = files.write(path, bytes,
					read instanceof ProjectFiles.Content content
							? content.revision() : null);
		} else if (files.exists(path)) {
			change = files.delete(path);
		}
		if (change instanceof ProjectStore.Refused refused) {
			return refused.reason();
		}
		String folder = path.getFolder();
		while (bytes == null && !folder.isEmpty() &&
				!folder.equals(stays.toString()) &&
				!folder.equals(stays.getFolder()) &&
				files.list(ProjectPath.of(folder))
						instanceof ProjectStore.Entries entries &&
				entries.entries().isEmpty()) {
			files.delete(ProjectPath.of(folder));
			folder = ProjectPath.of(folder).getFolder();
		}
		return null;
	}
}
