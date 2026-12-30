package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Compares the copy of a library of one's own, in the lib/ of a project,
 * with the library, and puts either into the place of the other (SPEC 8.1).
 * The library's manifest, main.frag and lib/ take no part. On the projects'
 * queue, but for {@link Compared#looked}.
 */
public final class LibraryUpdate {
	/**
	 * KEPT and MERGED: what the user changed stays in the file. ONLY: my
	 * library has no such file, and it stays.
	 */
	public enum State {
		CHANGES,
		NEW,
		GOES,
		KEPT,
		MERGED,
		ONLY
	}

	/**
	 * In a folder while its files are replaced, hidden, and empty: it says
	 * that they are of two versions to an app that does not know which, as
	 * UpdateLog lies in the one that was cut off alone.
	 */
	static final String UPDATING = ".updating";
	private static final String END = "\nend";
	/** Hidden in a folder of old files kept: the app laid it aside. */
	static final String ASIDE = ".aside";

	/**
	 * One of the two, from, put into the place of the other, target. refused
	 * is why that cannot be, else null. changed is when what is put there was
	 * changed last, or {@link ProjectStore#UNKNOWN}. keep is a free folder
	 * for the old files, called by pattern; needed are the libraries that
	 * come along, names what the manifest has to say, "" for the copy itself,
	 * older those that stay in an older version. lost are the files whose
	 * changes by the user go, stands what each file of target reads as now.
	 * calls is null until they are looked at. clashes are the files that both
	 * changed, which the user decides; dropped those of which something
	 * decided goes.
	 */
	public record Side(ProjectPath target, ProjectPath from, Said refused,
			long changed, Map<String, State> files, Set<String> lost,
			ProjectPath keep, String pattern, List<String> needed,
			List<LibraryAdding.Older> older, LibraryCalls.Calls calls,
			Map<String, UpdateLog.Line> names,
			Map<ProjectPath, byte[]> written, Map<ProjectPath, byte[]> stands,
			List<HalfUpdate.Clash> clashes, Set<String> dropped) {
		private Side(ProjectPath target, Said refused) {
			this(target, target, refused, ProjectStore.UNKNOWN, Map.of(),
					Set.of(), target, "", List.of(), List.of(),
					LibraryCalls.NONE, Map.of(), Map.of(), Map.of(),
					List.of(), Set.of());
		}

		private Side looked(OpenProject.FolderTexts folder,
				ProjectFiles files, Builtins builtins,
				OpenProject.Wanted wanted, Set<String> yours) {
			// What the user wrote and stays calls the library as a shader does.
			Set<ProjectPath> library = new HashSet<>(stands.keySet());
			Set<ProjectPath> merged = new HashSet<>();
			Set<String> open = new HashSet<>();
			for (HalfUpdate.Clash clash : clashes) {
				if (clash.open() > 0) {
					open.add(clash.file());
				}
			}
			for (String file : yours) {
				ProjectPath path = below(target, file);
				if (open.contains(file)) {
					// What it calls is not decided yet.
					continue;
				} else if (!written.containsKey(path)) {
					library.remove(path);
				} else if (this.files.get(file) == State.MERGED) {
					merged.add(path);
				}
			}
			return new Side(target, from, refused, changed, this.files, lost,
					keep, pattern, needed, older, !changes()
							? LibraryCalls.NONE
							: LibraryCalls.of(folder, files, target, library,
							merged, written, builtins, wanted), names, written,
					stands, clashes, dropped);
		}

		public boolean changes() {
			return !written.isEmpty() || !clashes.isEmpty() ||
					!dropped.isEmpty();
		}

		/** Whether the manifest has to say something else. */
		public boolean says() {
			for (UpdateLog.Line line : names.values()) {
				if (!line.now().equals(line.was())) {
					return true;
				}
			}
			return false;
		}

		/** Whether one of its files is not decided yet. */
		public boolean isOpen() {
			for (HalfUpdate.Clash clash : clashes) {
				if (clash.open() > 0) {
					return true;
				}
			}
			return false;
		}

		// Whether both do the same to the same files.
		private boolean is(Side other) {
			if (!files.equals(other.files) ||
					!Objects.equals(lost, other.lost) ||
					!dropped.equals(other.dropped)) {
				return false;
			}
			return names.equals(other.names) && same(written, other.written) &&
					same(stands, other.stands);
		}

		private static boolean same(Map<ProjectPath, byte[]> files,
				Map<ProjectPath, byte[]> others) {
			for (Map.Entry<ProjectPath, byte[]> file : files.entrySet()) {
				if (!Arrays.equals(file.getValue(),
						others.get(file.getKey()))) {
					return false;
				}
			}
			return files.keySet().equals(others.keySet());
		}
	}

	/**
	 * take puts the library's files into the copy, put the copy's there. Of
	 * a published library, published is what the manifest says of it once
	 * it is taken, else null, was what it says now, and nothing is put.
	 * base is what the site has of the version the copy is of, else null;
	 * unknown: what the user changed cannot be told, as the site has that no
	 * more, or the files are of several versions. half is where the files
	 * that both changed are decided, or null: there is no base. merge is, for
	 * a library of one's own, what putting both into the copy does, or null:
	 * one of the two has all there is, or that merge is this, as it waits.
	 * cut: the files of one of them are of two versions, and what was written
	 * there is not known.
	 */
	public record Compared(ProjectPath copy, ProjectPath library,
			ProjectPath manifest, Side take, Side put, String was,
			String published, Set<String> yours, LibraryAdding.Source base,
			boolean unknown, HalfUpdate half, boolean cut, Compared merge) {
		public Compared(ProjectPath copy, ProjectPath library,
				ProjectPath manifest, Side take, Side put, String was,
				String published, Set<String> yours,
				LibraryAdding.Source base, boolean unknown, HalfUpdate half,
				boolean cut) {
			this(copy, library, manifest, take, put, was, published, yours,
					base, unknown, half, cut, null);
		}

		/** Whether take puts what my library has into the copy, beside it. */
		public boolean merges() {
			return isMerge(was);
		}

		/** The one of which side is: this, or merge. */
		public Compared of(Side side) {
			return merge != null && merge.take == side ? merge : this;
		}

		public boolean same() {
			return take.refused() == null && put.refused() == null &&
					!take.changes() && !put.changes();
		}

		/** Whether an update waits that can be given up. */
		public boolean canAbort() {
			return half != null && half.begun();
		}

		/**
		 * With the calls of both sides, or null once they are not wanted;
		 * files reads what is no text of folder. On any one thread.
		 */
		public Compared looked(OpenProject.FolderTexts folder,
				ProjectFiles files, Builtins builtins,
				OpenProject.Wanted wanted) {
			Side taken = take.looked(folder, files, builtins, wanted, yours);
			Side given = taken.calls() == null ? null
					: put.looked(folder, files, builtins, wanted, Set.of());
			Compared both = merge == null || given == null ? null
					: merge.looked(folder, files, builtins, wanted);
			return given == null || given.calls() == null ||
					merge != null && both == null ? null
					: new Compared(copy, library, manifest, taken, given, was,
							published, yours, base, unknown, half, cut, both);
		}

		/**
		 * The side of now, compared later, that does what side of this one
		 * was shown to do; refused where the files are others since.
		 */
		public Side again(Side side, Compared now)
				throws LibraryAdding.Refused {
			Side again = side.target().equals(copy) ? now.take : now.put;
			if (!Objects.equals(was, now.was) || again.refused() != null ||
					!side.is(again)) {
				throw changed(copy);
			}
			return again;
		}

		/** The side whose files were changed later, or null. */
		public Side later() {
			long a = take.changed();
			long b = put.changed();
			Side later = cut || a == ProjectStore.UNKNOWN ||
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

	/** What the manifest names was published: only the site knows more. */
	public static final class Published extends Exception {
		/** The id and the version that the files are of. */
		public final String value;
		/** Whether its files are of two versions, see {@link #UPDATING}. */
		public final boolean cut;
		/** Whether the manifest does not say value yet. */
		public final boolean unsaid;
		/** The version the copy is of, the base of a merge, or 0 for none. */
		public final int base;
		/** The update of it that waits, or null. */
		public final HalfUpdate half;
		/** Whether that is of another version than the copy is by now. */
		public final boolean stale;

		Published(String value, boolean unsaid, boolean cut,
				HalfUpdate half) {
			super(value);
			this.value = value;
			this.unsaid = unsaid;
			this.cut = cut;
			base = cut ? 0 : LibraryAdding.version(value);
			this.half = half;
			stale = half != null && !half.was.equals(value);
		}

		public String id() {
			return value.substring(0, value.lastIndexOf('@'));
		}
	}

	/** Not done, and not all could be put back. */
	public static final class Half extends Exception {
		private final Said said;

		Half(Said said) {
			super(said.english());
			this.said = said;
		}

		public Said said() {
			return said;
		}
	}

	// A folder with its files, as they are stored but for what is not saved,
	// and when they were changed last.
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
		String value = named(manifest, folder);
		return value != null && value.startsWith("../") ? value : null;
	}

	/**
	 * What the manifest text says of a folder of lib/ that is a published
	 * library or one the app brings, its id and version, or null.
	 */
	public static String published(String manifest, String folder) {
		String value = named(manifest, folder);
		return value == null || value.startsWith("../") ? null : value;
	}

	/** What the manifest text says of a folder of lib/, or null. */
	public static String named(String manifest, String folder) {
		ProjectManifest read = manifest != null
				? ProjectManifest.parse(manifest).value() : null;
		return read != null ? read.libraries().get(folder) : null;
	}

	/** The manifest that may name folder, a folder in a lib/, else null. */
	public static ProjectPath manifestOf(ProjectPath folder) {
		return ProjectManifest.ofLibrary(folder, folder);
	}

	/**
	 * Compare the copy with library, or, for null, with the folder its
	 * manifest names. stored are the files as stored, folder their texts as
	 * the editor has them, now the time, old the name of the folder that
	 * keeps the old files, %s the name of the folder they are from.
	 */
	public static Compared compare(ProjectStore stored,
			OpenProject.FolderTexts folder, ProjectPath copy,
			ProjectPath library, long now, String old)
			throws LibraryAdding.Refused, Gone, Published {
		ProjectStore files = folder.files();
		ProjectPath manifest = manifestOf(copy);
		String text = manifest != null ? text(files, manifest) : null;
		if (origin(text, copy.getFileName()) != null &&
				HalfUpdate.waits(stored, copy)) {
			if (!HalfUpdate.read(stored, copy).isOwn()) {
				// Of a version that the manifest named before.
				throw new LibraryAdding.Refused(Said.of(
						Said.Kind.LATER_UPDATE, copy.getFileName()));
			}
			return merging(stored, folder, copy, library, now, old);
		}
		if (library == null) {
			String published = published(text, copy.getFileName());
			if (published == null && HalfUpdate.waits(stored, copy)) {
				// Moved, or its line went: nothing says what it goes on with.
				throw new LibraryAdding.Refused(Said.of(Said.Kind.NOT_NAMED,
						copy.getFileName()));
			}
			if (published != null) {
				String is = version(stored, copy, published);
				throw new Published(is, !is.equals(published),
						isCut(stored, copy), HalfUpdate.read(stored, copy));
			}
			String value = origin(text, copy.getFileName());
			if (value == null) {
				throw new LibraryAdding.Refused(Said.of(
						Said.Kind.NAMES_NO_LIBRARY, manifest.toString()));
			}
			library = ProjectPath.resolve(manifest, value).value();
			if (library == null || !(files.list(library)
					instanceof ProjectStore.Entries)) {
				throw new Gone(value);
			}
		}
		if (library.equals(copy) ||
				LibraryAdding.path(manifest, library) == null) {
			throw new LibraryAdding.Refused(Said.of(Said.Kind.NOT_BESIDE));
		}
		String name = copy.getFileName();
		LibraryAdding.Source source = source(files, library, name);
		Folder mine = folder(stored, source, now);
		Folder its = folder(stored, source(files, copy, name), now);
		// What lay above the library goes into a copy, and never back.
		Map<String, byte[]> whole = whole(source);
		for (Map.Entry<String, byte[]> file : whole.entrySet()) {
			byte[] is = mine.files().get(file.getKey());
			if (is != null && LineMerge.same(is, file.getValue())) {
				file.setValue(is);
			}
		}
		LibraryAdding.entry(name, whole.keySet());
		// Where it was chosen, the manifest says it once one of them is done.
		Map<String, UpdateLog.Line> names = new LinkedHashMap<>();
		String says = named(text, name);
		if (says == null ||
				!library.equals(ProjectPath.resolve(manifest, says).value())) {
			names.put("", new UpdateLog.Line(says, LibraryAdding.path(manifest,
					library)));
		}
		boolean cut = isCut(stored, copy) || isCut(stored, library);
		Compared compared = new Compared(copy, library, manifest,
				take(stored, folder, source, manifest, whole, mine, its, 0,
						null, names, old, null),
				put(stored, source, whole, mine, its, names, old), null, null,
				Set.of(), null, false, null, cut,
				!cut && add(whole, its.files()) && add(its.files(), whole) &&
				!HalfUpdate.isMerged(stored, copy, whole, its.files())
						? offered(stored, folder, copy, library, now, old)
						: null);
		if (compared.same()) {
			unmark(stored, copy);
			unmark(stored, library);
		}
		return compared;
	}

	// The files of library as a copy has them.
	private static Map<String, byte[]> whole(LibraryAdding.Source library)
			throws LibraryAdding.Refused {
		Map<String, byte[]> whole = LibraryAdding.files(library,
				library.folder(), true, limit());
		for (Map.Entry<String, byte[]> file : whole.entrySet()) {
			file.setValue(sent(ProjectPath.of(file.getKey()),
					file.getValue()));
		}
		return whole;
	}

	// Whether files have a file or a line that others have not.
	private static boolean add(Map<String, byte[]> files,
			Map<String, byte[]> others) {
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			if (LineMerge.adds(file.getValue(), others.get(file.getKey()))) {
				return true;
			}
		}
		return false;
	}

	// Where it cannot be, the sheet says why, as of the other two.
	private static Compared offered(ProjectStore stored,
			OpenProject.FolderTexts folder, ProjectPath copy,
			ProjectPath library, long now, String old) {
		try {
			return merging(stored, folder, copy, library, now, old);
		} catch (LibraryAdding.Refused e) {
			return new Compared(copy, library, manifestOf(copy),
					new Side(copy, e.said()), new Side(copy, null),
					HalfUpdate.COPY, null, Set.of(), null, false, null, false);
		}
	}

	/**
	 * What putting both into the copy does: library is the one of one's own
	 * it is of, and stays. Where such a merge waits, it goes on with what the
	 * library was as it began, and library may be null.
	 */
	public static Compared merging(ProjectStore stored,
			OpenProject.FolderTexts folder, ProjectPath copy,
			ProjectPath library, long now, String old)
			throws LibraryAdding.Refused {
		HalfUpdate half = HalfUpdate.read(stored, copy);
		if (half == null && library == null) {
			// Another window gave it up.
			throw changed(copy);
		}
		return comparePublished(stored, folder, copy, HalfUpdate.COPY,
				half != null && half.isOwn() ? half.source
						: new LibraryAdding.Source(folder.files(), library,
						copy.getFileName(), HalfUpdate.LIBRARY, true,
						Set.of()), null, null, now, old);
	}

	/** Whether was, of {@link Compared}, is that of a merge. */
	public static boolean isMerge(String was) {
		return HalfUpdate.COPY.equals(was);
	}

	// The version of the copy that the manifest says value of, unless its files
	// are known to be of another, or what stands for one where it is of a
	// library of one's own; null for none.
	static String version(ProjectStore stored, ProjectPath copy,
			String value) {
		String made = value != null ? made(stored, copy) : null;
		return made != null ? made
				: value != null && value.startsWith("../") ? HalfUpdate.COPY
				: value;
	}

	/** The version the stored files of copy are of, or null. */
	static String was(ProjectStore stored, ProjectPath copy)
			throws LibraryAdding.Refused {
		ProjectPath manifest = manifestOf(copy);
		return manifest == null ? null : version(stored, copy,
				named(text(stored, manifest), copy.getFileName()));
	}

	/**
	 * Compare the copy with library, the published one it is a copy of, as
	 * the site has it now. What is put into its place is that alone. came is
	 * the version the copy is of as the site has it, of one the app does not
	 * bring, or null where it has it no more. asked is what the manifest said
	 * of the copy when the two were asked for. Where the update waits,
	 * library is its source, and its base is that of the merge. See
	 * {@link #merging} for one of one's own.
	 */
	public static Compared comparePublished(ProjectStore stored,
			OpenProject.FolderTexts folder, ProjectPath copy, String asked,
			LibraryAdding.Source library, LibraryAdding.Source came,
			ProjectStore earlier, long now, String old)
			throws LibraryAdding.Refused {
		ProjectStore files = folder.files();
		ProjectPath manifest = manifestOf(copy);
		String says = named(text(files, manifest), copy.getFileName());
		String was = version(stored, copy, says);
		if (was == null || !was.equals(asked)) {
			throw changed(manifest);
		}
		HalfUpdate half = HalfUpdate.read(stored, copy);
		if (half != null && !(half.was.equals(was) &&
				half.source.value().equals(library.value()))) {
			// Another window began it since.
			throw new LibraryAdding.Refused(Said.of(Said.Kind.LATER_UPDATE,
					copy.getFileName()));
		}
		Map<String, byte[]> whole = whole(library);
		Folder its = folder(stored, source(files, copy, copy.getFileName()),
				now);
		// The version the copy is of is the base of a merge. An empty copy
		// takes all, and what was decided goes.
		boolean empty = its.files().isEmpty();
		boolean cut = isCut(stored, copy);
		boolean bundled = LibraryAdding.isBundled(was);
		boolean own = library.value().equals(HalfUpdate.LIBRARY);
		if (own && half == null && !empty) {
			half = HalfUpdate.ofOwn(copy, library, says, whole);
			library = half.source;
		}
		Map<String, byte[]> base = empty ? null : half != null ? half.base
				: cut ? null : bundled
				? BundledVersions.base(library.name(),
						LibraryAdding.version(was), whole, earlier)
				: came != null && LibraryAdding.version(came.value()) ==
						LibraryAdding.version(was)
				? LibraryAdding.files(came, came.folder(), true, limit())
				: null;
		// Whether what the user changed cannot be told.
		boolean unknown = base == null && !empty;
		if (half == null && base != null) {
			half = new HalfUpdate(copy, was, library, base, whole);
		}
		Map<String, UpdateLog.Line> names = new LinkedHashMap<>();
		if (!own) {
			names.put("", new UpdateLog.Line(says, library.value()));
		} else if (half != null && Objects.equals(half.line, says) &&
				!library.folder().equals(ProjectPath.resolve(manifest, says)
						.value()) && files.list(library.folder())
				instanceof ProjectStore.Entries) {
			// It was chosen anew as the merge began.
			names.put("", new UpdateLog.Line(says, LibraryAdding.path(
					manifest, library.folder())));
		}
		ProjectPath from = own ? library.folder()
				: ProjectPath.of(library.value());
		int version = LibraryAdding.version(was);
		// No version of a published library has the hashes of the app's.
		Side take = take(stored, folder, library, manifest, whole,
				new Folder(from, whole, ProjectStore.UNKNOWN), its,
				bundled ? version : 0, base, names, old, half);
		room(files, copy, its.files(), take);
		Compared compared = new Compared(copy, from, manifest, take,
				new Side(copy, null), was, own ? null : library.value(),
				bundled ? yours(take, copy, library.name(), version)
						: unknown ? Set.of()
						: yours(take, copy, base != null ? base : whole),
				came, unknown, half, cut);
		if (compared.same()) {
			unmark(stored, copy);
		}
		return compared;
	}

	/**
	 * What Update would do now with the one that waits for copy, or null
	 * where none does, or none that goes on with the copy as it is.
	 */
	static Compared waiting(ProjectStore stored,
			OpenProject.FolderTexts folder, ProjectPath copy, long now)
			throws LibraryAdding.Refused {
		HalfUpdate half = HalfUpdate.read(stored, copy);
		ProjectPath manifest = manifestOf(copy);
		String was = manifest == null ? null
				: version(stored, copy, named(text(folder.files(), manifest),
						copy.getFileName()));
		if (half == null || !half.was.equals(was) ||
				UpdateLog.lies(stored, copy)) {
			return null;
		}
		Compared compared = comparePublished(stored, folder, copy, was,
				half.source, null, null, now, "%s");
		return compared.take().refused() == null ? compared : null;
	}

	// A merge keeps the user's files beside the new ones: nothing is written
	// where the next look could not read them all.
	private static void room(ProjectStore files, ProjectPath copy,
			Map<String, byte[]> there, Side take)
			throws LibraryAdding.Refused {
		Set<ProjectPath> then = new HashSet<>();
		long bytes = 0;
		for (Map.Entry<String, byte[]> file : there.entrySet()) {
			ProjectPath path = below(copy, file.getKey());
			then.add(path);
			bytes += take.written().containsKey(path) ? 0
					: file.getValue().length;
		}
		for (ProjectPath own : List.of(below(copy, "main.frag"), below(copy,
				ProjectManifest.FILE.toString()))) {
			if (files.exists(own)) {
				then.add(own);
			}
		}
		for (Map.Entry<ProjectPath, byte[]> file : take.written().entrySet()) {
			if (file.getValue() == null) {
				then.remove(file.getKey());
			} else if (file.getKey().toString().startsWith(copy + "/")) {
				then.add(file.getKey());
				if (files.list(file.getKey())
						instanceof ProjectStore.Entries in &&
						in.entries().isEmpty()) {
					throw new LibraryAdding.Refused(Said.of(
							Said.Kind.NAME_TAKEN_ALIKE,
							file.getKey().toString()));
				}
				bytes += file.getValue().length;
			}
		}
		if (bytes > ZipProjectFiles.LIMITS.bytes()) {
			throw new LibraryAdding.Refused(Said.of(Said.Kind.NAMED,
					copy.toString(), Said.of(Said.Kind.TOO_LARGE)));
		}
		if (then.size() > ZipProjectFiles.LIMITS.entries()) {
			throw new LibraryAdding.Refused(Said.of(Said.Kind.TOO_MANY_FILES,
					String.valueOf(ZipProjectFiles.LIMITS.entries()),
					copy.getFileName()));
		}
	}

	// The files of copy that are not those of base: what its user wrote.
	private static Set<String> yours(Side take, ProjectPath copy,
			Map<String, byte[]> base) {
		Set<String> yours = new HashSet<>();
		for (Map.Entry<ProjectPath, byte[]> file :
				take.stands().entrySet()) {
			String path = file.getKey().toString()
					.substring(copy.toString().length() + 1);
			byte[] was = base.get(path);
			byte[] is = file.getValue();
			if (was == null || !LineMerge.same(sent(file.getKey(), was),
					sent(file.getKey(), is))) {
				yours.add(path);
			}
		}
		return yours;
	}

	// The files of copy that are none that version of the library name has had:
	// what its user wrote.
	private static Set<String> yours(Side take, ProjectPath copy,
			String name, int version) {
		Set<String> yours = new HashSet<>();
		for (Map.Entry<ProjectPath, byte[]> file :
				take.stands().entrySet()) {
			String path = file.getKey().toString()
					.substring(copy.toString().length() + 1);
			if (!BundledVersions.shipped(name, version, path,
					file.getValue())) {
				yours.add(path);
			}
		}
		return yours;
	}

	private static String text(ProjectStore files, ProjectPath path)
			throws LibraryAdding.Refused {
		ProjectFiles.Content content = content(files, path);
		return content != null ? SourceText.decode(content.bytes()) : null;
	}

	/** Whether nobody knows of which versions the files of folder are. */
	static boolean isCut(ProjectStore files, ProjectPath folder) {
		return isMarked(files, folder) && made(files, folder) == null;
	}

	// An app of before said in the mark, and in its storage, what it was doing:
	// from which version to which, and what each file was, by its hash, and
	// was to be. Where each is one of the two, they are of the version this
	// returns, and what is new in them is as if the user had written it; else
	// null. Where all are as they were to be, that is the new one, whatever
	// the manifest says yet.
	private static String made(ProjectStore files, ProjectPath folder) {
		try {
			ProjectPath manifest = manifestOf(folder);
			String mark = isMarked(files, folder) && manifest != null
					? text(files, below(folder, UPDATING)) : null;
			if (mark != null && !mark.endsWith(END) &&
					files.updates() != null) {
				byte[] whole = HalfUpdate.ask(files, folder, updates ->
						updates.read(folder, WaitingUpdates.MARK));
				String all = whole != null ? SourceText.decode(whole) : null;
				// Else it is of another update.
				mark = all != null && all.startsWith(mark) ? all : null;
			}
			if (mark == null || !mark.endsWith(END)) {
				return null;
			}
			String says = named(text(files, manifest), folder.getFileName());
			String[] lines = mark.split("\n");
			String[] versions = lines[1].split(" ");
			if (says == null || versions.length != 2) {
				return null;
			}
			for (String version : versions) {
				if (!ProjectManifest.isPublished(version) ||
						!LibraryAdding.unversioned(version).equals(
								LibraryAdding.unversioned(says))) {
					return null;
				}
			}
			boolean named = versions[1].equals(says);
			if (!named && !versions[0].equals(says)) {
				return null;
			}
			HalfUpdate half = HalfUpdate.read(files, folder);
			if (half != null && half.was.equals(versions[1])) {
				// It began once all was written: that is what it is based on.
				return half.was;
			}
			// It names no folder where it was undone, so what waits is back.
			boolean done = named && !lines[0].isEmpty() || half == null;
			Set<String> stay = new HashSet<>();
			for (int i = 2; i < lines.length - 1; ++i) {
				String[] file = lines[i].split(" ", 4);
				byte[] is = bytes(files, below(folder, file[3]));
				String hash = is != null
						? LibraryThreeWay.hash(file[3], is) : "-";
				if (!hash.equals(file[0]) && !hash.equals(file[2])) {
					return null;
				}
				done &= hash.equals(file[0]);
				stay.add(file[3]);
			}
			// It does not name those that were still to go.
			done &= named || stay.containsAll(LibraryAdding.files(source(files,
					folder, folder.getFileName()), folder, false, limit())
					.keySet());
			return versions[done ? 1 : 0];
		} catch (LibraryAdding.Refused | IndexOutOfBoundsException e) {
			return null;
		}
	}

	/** Whether folder says that somebody replaces, or did, its files. */
	static boolean isMarked(ProjectStore files, ProjectPath folder) {
		ProjectPath mark = below(folder, UPDATING);
		return files.exists(mark) &&
				!(files.list(mark) instanceof ProjectStore.Entries);
	}

	private static void unmark(ProjectStore files, ProjectPath folder) {
		if (isMarked(files, folder)) {
			files.delete(below(folder, UPDATING));
		}
	}

	/**
	 * Whether something waits for copy that can be given up where it cannot
	 * be compared: not what is to be finished, unless nobody can read it.
	 */
	public static boolean canAbort(ProjectStore files, ProjectPath copy) {
		try {
			if (UpdateLog.lies(files, copy)) {
				return false;
			}
			HalfUpdate.read(files, copy);
			return HalfUpdate.isIn(files, copy);
		} catch (LibraryAdding.Refused e) {
			return true;
		}
	}

	/** Give up what waits for copy. */
	public static void abort(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		if (!canAbort(files, copy)) {
			throw changed(copy);
		}
		HalfUpdate.abort(files, copy);
	}

	/**
	 * A free place beside folder, called by pattern, %s its name; taken are
	 * names that are not free, too.
	 */
	static ProjectPath beside(ProjectStore files, ProjectPath folder,
			Collection<String> taken, String pattern)
			throws LibraryAdding.Refused {
		String parent = folder.getFolder();
		List<String> names = new ArrayList<>(taken);
		List<ProjectStore.Entry> there = list(files, parent.isEmpty() ? null
				: ProjectPath.of(parent));
		for (ProjectStore.Entry entry : there != null ? there
				: List.<ProjectStore.Entry>of()) {
			names.add(entry.name());
		}
		return ProjectPath.of((parent.isEmpty() ? "" : parent + "/") +
				new Naming(names).copyOf(folder.getFileName(), true, pattern));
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
		Set<String> looked = new HashSet<>();
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			ProjectPath path = below(source.folder(), file.getKey());
			byte[] is = bytes(walk, path);
			if (is != null && LineMerge.same(is, file.getValue())) {
				// The editor has it without its line ends.
				file.setValue(is);
			} else {
				// Not saved yet.
				changed = now;
			}
			if (changed == now) {
				continue;
			}
			ProjectPath in = ProjectPath.of(path.getFolder());
			if (looked.add(in.toString()) &&
					walk.list(in) instanceof ProjectStore.Entries entries) {
				String prefix = in.toString().substring(Math.min(
						in.toString().length(),
						source.folder().toString().length() + 1));
				for (ProjectStore.Entry entry : entries.entries()) {
					if (files.containsKey(prefix.isEmpty() ? entry.name()
							: prefix + "/" + entry.name()) &&
							entry.modified() > 0) {
						changed = Math.max(changed, entry.modified());
					}
				}
			}
		}
		return new Folder(source.folder(), files, changed);
	}

	// mine is the library, its the copy; base: what both come from, of
	// version, or null; line: what the manifest has to say of the copy.
	private static Side take(ProjectStore stored,
			OpenProject.FolderTexts folder, LibraryAdding.Source source,
			ProjectPath manifest, Map<String, byte[]> whole, Folder mine,
			Folder its, int version, Map<String, byte[]> base,
			Map<String, UpdateLog.Line> line, String old, HalfUpdate half) {
		try {
			ProjectStore files = folder.files();
			LibraryAdding.Into into = LibraryAdding.into(files,
					manifest);
			LibraryThreeWay.Plan plan = base != null
					? LibraryThreeWay.of(source.name(), version, its.files(),
							base, whole, half, stored) : null;
			Map<ProjectPath, byte[]> written = changes(its,
					plan != null ? plan.files() : whole, plan == null);
			List<String> needed = new ArrayList<>();
			List<LibraryAdding.Older> older = new ArrayList<>();
			Map<String, UpdateLog.Line> names = new LinkedHashMap<>(line);
			List<LibraryAdding.Found> found = LibraryAdding.found(source,
					manifest);
			for (LibraryAdding.Found one : found.subList(1, found.size())) {
				String there = into.there(one.name());
				String says = into.entry(there != null ? there : one.name());
				if (there != null && !(says == null
						? LibraryAdding.unfinished(files, one, into)
						: LibraryAdding.isEmpty(files, into, there))) {
					LibraryAdding.requireSame(files, one, into);
					LibraryAdding.older(one, into, older);
					if (one.value() != null && says == null) {
						names.put(there, new UpdateLog.Line(null, one.value()));
					}
					continue;
				}
				needed.add(one.name());
				if (one.value() != null) {
					names.put(one.name(), new UpdateLog.Line(says,
							one.value()));
				}
				ProjectPath at = ProjectPath.of(into.lib() + "/" + one.name());
				for (Map.Entry<String, byte[]> file : one.files().entrySet()) {
					ProjectPath path = below(at, file.getKey());
					// What was cut off may have left some.
					if (!(files.read(path)
							instanceof ProjectFiles.Content content &&
							Arrays.equals(content.bytes(), file.getValue()))) {
						written.put(path, sent(path, file.getValue()));
					}
				}
			}
			Map<String, State> told = Map.of();
			Set<String> lost = null;
			if (plan != null) {
				// Deleted by the user and not changed since: it stays so,
				// unless a file that stays includes it.
				Map<ProjectPath, byte[]> deleted = new LinkedHashMap<>();
				for (Map.Entry<String, byte[]> file : whole.entrySet()) {
					ProjectPath path = below(its.at(), file.getKey());
					if (!plan.files().containsKey(file.getKey())) {
						deleted.put(path, file.getValue());
					}
				}
				LibraryThreeWay.include(folder, written, deleted);
				told = plan.told();
				lost = plan.lost();
			}
			Set<String> dropped = half != null ? half.dropped(stored,
					plan != null ? plan : new LibraryThreeWay.Plan(whole,
							Map.of(), Set.of(), List.of())) : Set.of();
			return side(stored, its, mine, written, needed, older, names,
					told, lost, old, plan != null ? plan.clashes() : List.of(),
					dropped);
		} catch (LibraryAdding.Refused e) {
			return new Side(its.at(), e.said());
		}
	}

	private static Side put(ProjectStore stored,
			LibraryAdding.Source source, Map<String, byte[]> whole,
			Folder mine, Folder its, Map<String, UpdateLog.Line> names,
			String old) {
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
					throw new LibraryAdding.Refused(Said.of(
							Said.Kind.NEEDS_FIRST, name, need,
							mine.at().toString()));
				}
			}
			return side(stored, mine, its, changes(mine, files, true),
					List.of(), List.of(), names, Map.of(), Set.of(), old,
					List.of(), Set.of());
		} catch (LibraryAdding.Refused e) {
			return new Side(mine.at(), e.said());
		}
	}

	private static Side side(ProjectStore stored, Folder target,
			Folder from, Map<ProjectPath, byte[]> written, List<String> needed,
			List<LibraryAdding.Older> older, Map<String, UpdateLog.Line> names,
			Map<String, State> told, Set<String> lost, String pattern,
			List<HalfUpdate.Clash> clashes, Set<String> dropped)
			throws LibraryAdding.Refused {
		if (!stored.offers(target.at()).create()) {
			throw new LibraryAdding.Refused(
					Said.of(Said.Kind.READ_ONLY_FOLDER));
		}
		Map<ProjectPath, byte[]> stands = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> file : target.files().entrySet()) {
			stands.put(below(target.at(), file.getKey()), file.getValue());
		}
		Map<String, State> files = new LinkedHashMap<>();
		int top = target.at().toString().length() + 1;
		for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
			String path = file.getKey().toString();
			if (path.startsWith(target.at() + "/")) {
				files.put(path.substring(top), file.getValue() == null
						? State.GOES : stands.containsKey(file.getKey())
						? State.CHANGES : State.NEW);
			}
		}
		if (!told.isEmpty()) {
			// What stays is named too, in the order of the folder.
			Map<String, State> all = new TreeMap<>(files);
			all.putAll(told);
			files = new LinkedHashMap<>(all);
		}
		// Those that come along lie beside it too.
		return new Side(target.at(), from.at(), null, from.changed(), files,
				lost, beside(stored, target.at(), needed, pattern), pattern,
				needed, older, null, names, written, stands, clashes,
				dropped);
	}

	// What has to be written so that target holds files; null for one that
	// goes. sends: they are those of the other, not merged, see sent.
	private static Map<ProjectPath, byte[]> changes(Folder target,
			Map<String, byte[]> files, boolean sends) {
		Map<ProjectPath, byte[]> written = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			ProjectPath path = below(target.at(), file.getKey());
			byte[] is = target.files().get(file.getKey());
			byte[] bytes = sends ? sent(path, file.getValue())
					: file.getValue();
			if (is == null || !Arrays.equals(sends ? sent(path, is) : is,
					bytes)) {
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

	static ProjectPath below(ProjectPath folder, String file) {
		return ProjectPath.of(folder + "/" + file);
	}

	static byte[] bytes(ProjectFiles files, ProjectPath path)
			throws LibraryAdding.Refused {
		ProjectFiles.Content content = content(files, path);
		if (content != null && StoredMerge.isOpen(content)) {
			throw new LibraryAdding.Refused(Said.of(
					Said.Kind.CHANGED_ELSEWHERE, path.toString()));
		}
		return content != null ? content.bytes() : null;
	}

	// Null where no file is, which one that cannot be read is not.
	static ProjectFiles.Content content(ProjectFiles files,
			ProjectPath path) throws LibraryAdding.Refused {
		ProjectFiles.Read read = files.read(path);
		if (read instanceof ProjectFiles.Failed failed) {
			throw new LibraryAdding.Refused(CapturedFiles.said(path, failed));
		}
		return (ProjectFiles.Content) read;
	}

	// Null where no folder is, which one that cannot be listed is not; folder
	// is null for the root.
	static List<ProjectStore.Entry> list(ProjectStore files,
			ProjectPath folder) throws LibraryAdding.Refused {
		ProjectStore.Listing listing = files.list(folder);
		if (listing instanceof ProjectStore.Unlisted unlisted) {
			throw new LibraryAdding.Refused(folder == null ? unlisted.said()
					: Said.of(Said.Kind.NAMED, folder.toString(),
							unlisted.said()));
		}
		return listing instanceof ProjectStore.Entries entries
				? entries.entries() : null;
	}

	/** Why nothing is done: path is another since it was looked at. */
	public static LibraryAdding.Refused changed(ProjectPath path) {
		return new LibraryAdding.Refused(Said.of(Said.Kind.CHANGED_SINCE,
				path.toString()));
	}

	static boolean begins(byte[] whole, byte[] part) {
		return part.length <= whole.length && Arrays.equals(part,
				Arrays.copyOf(whole, part.length));
	}
}
