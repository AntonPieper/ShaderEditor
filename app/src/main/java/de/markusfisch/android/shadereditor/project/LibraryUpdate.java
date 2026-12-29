package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
	 * KEPT and MERGED: what the user changed stays in the file. CUT: so does
	 * what they typed after a kill cut it off, but its end may be missing.
	 * ONLY: my library has no such file, and it stays. PART: what is there is
	 * the start of what a kill cut off, or was shortened since: it is whole
	 * then.
	 */
	public enum State {
		CHANGES,
		NEW,
		GOES,
		KEPT,
		MERGED,
		CUT,
		ONLY,
		PART
	}

	// In a folder while its files are replaced, hidden: what a kill left has
	// the date of today, so it would pass for the later one. It goes where
	// the folder goes, and names the folder the files are from; nothing there
	// is an Undo, or a merge of which the manifest says the version already.
	// Of a merge a line more has the version it is from and the one it goes
	// to, then each file has one, see LibraryThreeWay.Made; an empty copy has
	// none of these. END is the last; it stays until the manifest is stored.
	// A library that comes along has one that ends in NEEDED where the manifest
	// names an older version of it, until its files are there.
	// Where a published one is replaced, as its base is unknown, a line end is
	// all that follows.
	private static final String UPDATING = ".updating";
	/** Hidden in a folder of old files kept: the app laid it aside. */
	static final String ASIDE = ".aside";
	private static final String END = "end";
	private static final String NEEDED = "needed";

	// A file that will be another or go: what it reads as, unsaved text
	// included, and what is stored; there is what is in its place, which is
	// another where a kill cut it off.
	private record Old(byte[] text, byte[] stored, byte[] there) {
	}

	/**
	 * One of the two, from, put into the place of the other, target. refused
	 * is why that cannot be, else null. changed is when what is put there was
	 * changed last, or {@link ProjectStore#UNKNOWN}. keep is a free folder
	 * for the old files, mark what a kill left in target, or null; needed are
	 * the libraries that come along, names what the manifest has to say of
	 * them, older those that stay in an older version. lost are the files whose
	 * changes by the user go. note is what the mark in target says while it
	 * is written, one line where nothing is merged. calls is null until they
	 * are looked at. clashes are the files that both changed, which the user
	 * decides; dropped those of which something decided goes.
	 */
	public record Side(ProjectPath target, ProjectPath from, Said refused,
			long changed, Map<String, State> files, Set<String> lost,
			ProjectPath keep, String mark, String note, List<String> needed,
			List<LibraryAdding.Older> older,
			LibraryCalls.Calls calls, Map<String, String> names,
			Map<ProjectPath, byte[]> written,
			Map<ProjectPath, Old> old, List<HalfUpdate.Clash> clashes,
			Set<String> dropped) {
		private Side(ProjectPath target, Said refused) {
			this(target, target, refused, ProjectStore.UNKNOWN, Map.of(),
					Set.of(), target, null, "", List.of(), List.of(),
					LibraryCalls.NONE, Map.of(), Map.of(), Map.of(),
					List.of(), Set.of());
		}

		private Side looked(OpenProject.FolderTexts folder,
				ProjectFiles files, Builtins builtins,
				OpenProject.Wanted wanted, Set<String> yours) {
			// What the user wrote and stays calls the library as a shader does.
			Set<ProjectPath> library = new HashSet<>(old.keySet());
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
				} else if (this.files.get(file) == State.MERGED ||
						this.files.get(file) == State.CUT ||
						this.files.get(file) == State.PART) {
					merged.add(path);
				}
			}
			return new Side(target, from, refused, changed, this.files, lost,
					keep, mark, note, needed, older, !changes()
							? LibraryCalls.NONE
							: LibraryCalls.of(folder, files, target, library,
							merged, written, builtins, wanted), names, written,
					old, clashes, dropped);
		}

		public boolean changes() {
			// What is only told is told before the mark goes too.
			return !written.isEmpty() || !clashes.isEmpty() ||
					!dropped.isEmpty() || files.containsValue(State.CUT);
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

		// The mark of a merge stays until the manifest is stored.
		private boolean merges() {
			return note.indexOf('\n') >= 0;
		}

		// What the mark says while it is undone: no folder.
		private String undoing() {
			return merges() ? note.substring(note.indexOf('\n')) : "";
		}

		// Whether both do the same to the same files.
		private boolean is(Side other) {
			if (!files.equals(other.files) ||
					!Objects.equals(lost, other.lost) ||
					!dropped.equals(other.dropped) || !names.equals(other.names) ||
					!written.keySet().equals(other.written.keySet()) ||
					!old.keySet().equals(other.old.keySet())) {
				return false;
			}
			for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
				if (!Arrays.equals(file.getValue(),
						other.written.get(file.getKey()))) {
					return false;
				}
			}
			for (Map.Entry<ProjectPath, Old> file : old.entrySet()) {
				if (!Arrays.equals(file.getValue().text(),
						other.old.get(file.getKey()).text())) {
					return false;
				}
			}
			return true;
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
	 */
	public record Compared(ProjectPath copy, ProjectPath library,
			ProjectPath manifest, Side take, Side put, String was,
			String published, Set<String> yours, LibraryAdding.Source base,
			boolean unknown, HalfUpdate half, Compared merge) {
		public Compared(ProjectPath copy, ProjectPath library,
				ProjectPath manifest, Side take, Side put, String was,
				String published, Set<String> yours,
				LibraryAdding.Source base, boolean unknown, HalfUpdate half) {
			this(copy, library, manifest, take, put, was, published, yours,
					base, unknown, half, null);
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

		/** Whether an update, or its undo, was cut off halfway. */
		public boolean cut() {
			return !same() && (take.mark() != null || put.mark() != null);
		}

		/**
		 * Whether an update waits that can be given up: not once files are
		 * written, as only the update makes the copy whole again.
		 */
		public boolean canAbort() {
			return half != null && half.begun() && !cut();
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
							published, yours, base, unknown, half, both);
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

		/** What the manifest has to say of the copy. */
		public Map<String, String> origin() {
			return Map.of(copy.getFileName(), published != null ? published
					: LibraryAdding.path(manifest, library));
		}

		/**
		 * The side whose files were changed later, or null; after a kill only
		 * the one that was cut off.
		 */
		public Side later() {
			long a = take.changed();
			long b = put.changed();
			Side cut = put.mark() == null ? take : take.mark() == null ? put
					: null;
			Side later = take.mark() != null || put.mark() != null
					? cut != null && cut.from().toString().equals(cut.mark())
							? cut : null
					: a == ProjectStore.UNKNOWN || b == ProjectStore.UNKNOWN ||
					a == b ? null : a > b ? take : put;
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
		/** As the manifest says it: the id and the version. */
		public final String value;
		/** Whether an update of it, or its undo, was cut off halfway. */
		public final boolean cut;
		/** The version the copy is of, the base of a merge, or 0 for none. */
		public final int base;
		/** The version an update that was cut off was going to, or 0. */
		public final int to;
		/** The update of it that waits, or null. */
		public final HalfUpdate half;
		/** Whether that is of another version than the copy is by now. */
		public final boolean stale;

		Published(String value, boolean cut, int base, int to,
				HalfUpdate half, boolean stale) {
			super(value);
			this.value = value;
			this.cut = cut;
			this.base = base;
			this.to = to;
			this.half = half;
			this.stale = stale;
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

	// A folder with its files, and when they were changed last; cut are those
	// that a kill cut off, of which files has the whole ones of before, typed
	// those that the user may have typed in then: their ends may be missing.
	private record Folder(ProjectPath at, Map<String, byte[]> files,
			long changed, Set<String> cut, Set<String> typed) {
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
				String mark = marked(stored, copy);
				Merging merging = Merging.read(mark, published);
				if (merging.done()) {
					// All was done, but for the mark.
					unmark(stored, copy);
					mark = null;
				}
				HalfUpdate half = HalfUpdate.read(stored, copy);
				merging = merging.of(half, mark, published);
				boolean stale = half != null &&
						!half.was.equals(merging.of());
				if (stale && half.isDone(stored, published)) {
					HalfUpdate.abort(stored, copy);
					half = null;
				}
				throw new Published(published, mark != null,
						merging.all() || merging.mixed() ? 0
								: LibraryAdding.version(merging.of()),
						merging.to() != null
								? LibraryAdding.version(merging.to()) : 0,
						half, half != null && stale);
			}
			String value = origin(text, copy.getFileName());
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
			throw new LibraryAdding.Refused(Said.of(Said.Kind.NOT_BESIDE));
		}
		String mark = marked(stored, copy);
		if (Merging.read(mark, HalfUpdate.COPY).to() != null) {
			// Cut off, of one that had nothing to decide.
			return merging(stored, folder, copy, library, now, old);
		}
		String name = copy.getFileName();
		LibraryAdding.Source source = source(files, library, name);
		Folder mine = folder(stored, source, now);
		Folder its = folder(stored, source(files, copy, name), now);
		// What lay above the library goes into a copy, and never back.
		Map<String, byte[]> whole = LibraryAdding.files(source, library, true,
				limit());
		LibraryAdding.entry(name, whole.keySet());
		Compared compared = new Compared(copy, library, manifest,
				take(stored, folder, source, manifest, whole, mine, its, 0,
						null, Map.of(), null, old, false, null),
				put(stored, source, whole, mine, its, old), null, null,
				Set.of(), null, false, null,
				(mark == null || mark.isEmpty()) &&
				marked(stored, library) == null &&
				add(whole, its.files()) && add(its.files(), whole) &&
				!HalfUpdate.isMerged(stored, copy, whole, its.files())
						? offered(stored, folder, copy, library, now, old)
						: null);
		if (compared.same()) {
			unmark(stored, copy);
			unmark(stored, library);
		}
		return compared;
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
					HalfUpdate.COPY, null, Set.of(), null, false, null);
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

	// The version that the manifest names, or what stands for one of a copy
	// of a library of one's own; null for none.
	private static String version(ProjectStore files, ProjectPath manifest,
			ProjectPath copy) {
		String value = named(text(files, manifest), copy.getFileName());
		return value != null && value.startsWith("../") ? HalfUpdate.COPY
				: value;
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
		String was = version(files, manifest, copy);
		if (was == null || !was.equals(asked)) {
			throw changed(manifest);
		}
		Map<String, byte[]> whole = LibraryAdding.files(library,
				library.folder(), true, limit());
		for (Map.Entry<String, byte[]> file : whole.entrySet()) {
			file.setValue(sent(ProjectPath.of(file.getKey()),
					file.getValue()));
		}
		// What an update that is cut off says it was doing.
		ProjectPath from = ProjectPath.of(library.value());
		// One that is cut off holds what goes beside what came.
		Folder mine = folder(stored, source(files, copy, copy.getFileName()),
				now, 2 * ZipProjectFiles.LIMITS.entries());
		// The version the copy is of is the base of a merge. An empty copy
		// takes all.
		boolean bundled = LibraryAdding.isBundled(was);
		boolean own = library.value().equals(HalfUpdate.LIBRARY);
		Map<String, byte[]> base = null;
		Map<String, LibraryThreeWay.Made> made = Map.of();
		String of = was;
		// Whether what the user changed cannot be told.
		boolean unknown = false;
		HalfUpdate half = HalfUpdate.read(stored, copy);
		if (!mine.files().isEmpty()) {
			String mark = marked(stored, copy);
			Merging merging = Merging.read(mark, was).of(half, mark, was);
			// Cut off on the way to a version that does not come now.
			boolean elsewhere = merging.to() != null && LibraryAdding.version(
					merging.to()) != LibraryAdding.version(library.value());
			if (!elsewhere) {
				of = merging.of();
				made = merging.made();
			}
			if (merging.done()) {
				// All was done, but for the mark.
				unmark(stored, copy);
				mark = null;
			}
			if (merging.all()) {
				// An empty copy that was cut off is still one that takes all.
				of = library.value();
			} else if (half != null && half.was.equals(of) &&
					half.source.value().equals(library.value())) {
				base = half.base;
				if (mark != null) {
					// Also where the mark was cut off itself.
					mend(stored, copy, mine);
				}
			} else if (own) {
				base = Map.of();
			} else if (bundled) {
				base = BundledVersions.base(library.name(),
						LibraryAdding.version(of), whole, earlier);
			} else {
				// Of such a cut, what the files are of is not known.
				if (!elsewhere && !merging.mixed() && came != null && LibraryAdding.version(
						came.value()) == LibraryAdding.version(of)) {
					base = LibraryAdding.files(came, came.folder(), true,
							limit());
				}
				unknown = base == null;
			}
		}
		// Of an empty copy nothing is merged: all that was decided goes.
		boolean goes = mine.files().isEmpty() && half != null &&
				half.was.equals(of) &&
				half.source.value().equals(library.value());
		half = goes || half != null && base != null && base == half.base
				? half : base == null ? null
				: new HalfUpdate(copy, of, library, base, whole);
		int version = LibraryAdding.version(of);
		// No version of a published library has the hashes of the app's.
		Side take = take(stored, folder, library, manifest, whole,
				new Folder(from, whole, ProjectStore.UNKNOWN, Set.of(),
						Set.of()),
				mine,
				bundled ? version : 0, base, made, base != null
						? of + " " + library.value() : unknown ? "" : END, old,
				was.equals(library.value()), half);
		room(files, copy, mine.files(), take);
		String origin = origin(text(files, manifest), copy.getFileName());
		if (own && take.refused() == null && !isFolder(files,
				ProjectPath.resolve(manifest, origin).value()) &&
				isFolder(files, library.folder())) {
			// It was chosen anew, and the merge waited since.
			take.names().put(copy.getFileName(), LibraryAdding.path(manifest,
					library.folder()));
		}
		Compared compared = new Compared(copy, own ? library.folder() : from,
				manifest, take,
				new Side(copy, null), was, own ? null : library.value(),
				bundled ? yours(take, copy, library.name(), version)
						: unknown ? Set.of()
						: yours(take, copy, base != null ? base : whole),
				came, unknown, half);
		if (compared.same() && was.equals(library.value()) &&
				take.names().isEmpty()) {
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
				: version(folder.files(), manifest, copy);
		if (half == null || was == null) {
			return null;
		}
		Compared compared = comparePublished(stored, folder, copy, was,
				half.source, null, null, now, "%s");
		return compared.take().refused() == null && compared.half() != null &&
				compared.half().was.equals(half.was) ? compared : null;
	}

	// Puts the whole files of before in the place of those that a kill cut off
	// while an Update or an Undo wrote them.
	private static void mend(ProjectStore stored, ProjectPath copy,
			Folder mine) throws LibraryAdding.Refused {
		for (Map.Entry<String, WaitingUpdates.Writing> file :
				HalfUpdate.writing(stored, copy).entrySet()) {
			byte[] text = mine.files().get(file.getKey());
			byte[] is = bytes(stored, below(copy, file.getKey()));
			// Unsaved text is not of the kill.
			if (file.getValue().before() != null && file.getValue().isCut(is) &&
					LineMerge.same(text, is)) {
				mine.files().put(file.getKey(), file.getValue().before());
				mine.cut().add(file.getKey());
			} else if (file.getValue().before() != null && text != null &&
					file.getValue().lacksEnd(text)) {
				mine.typed().add(file.getKey());
			}
		}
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
		for (Map.Entry<ProjectPath, Old> file : take.old().entrySet()) {
			String path = file.getKey().toString()
					.substring(copy.toString().length() + 1);
			byte[] was = base.get(path);
			byte[] is = file.getValue().text();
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
		for (Map.Entry<ProjectPath, Old> file : take.old().entrySet()) {
			String path = file.getKey().toString()
					.substring(copy.toString().length() + 1);
			if (!BundledVersions.shipped(name, version, path,
					file.getValue().text())) {
				yours.add(path);
			}
		}
		return yours;
	}

	private static String text(ProjectStore files, ProjectPath path) {
		return files.read(path) instanceof ProjectFiles.Content content
				? SourceText.decode(content.bytes()) : null;
	}

	private static ProjectPath mark(ProjectPath folder) {
		return below(folder, UPDATING);
	}

	private static boolean isFolder(ProjectStore files, ProjectPath path) {
		return path != null &&
				files.list(path) instanceof ProjectStore.Entries;
	}

	// What the mark in folder says, or null: none, or no file of the app. One
	// that was cut off itself says what the app was writing.
	private static String marked(ProjectStore files, ProjectPath folder) {
		if (!(files.read(mark(folder))
				instanceof ProjectFiles.Content content)) {
			return null;
		}
		byte[] whole = HalfUpdate.mark(files, folder);
		return String.valueOf(SourceText.decode(whole != null &&
				begins(whole, content.bytes()) ? whole : content.bytes()));
	}

	// says is null once it goes.
	private static void mark(ProjectStore files, ProjectPath folder,
			byte[] says, Set<String> stood) throws LibraryAdding.Refused {
		HalfUpdate.mark(files, folder, says);
		write(files, mark(folder), says, folder, stood);
	}

	// What the mark of a merge says of the copy, of which the manifest says
	// was: of is the version the files are of, to where they were going, or
	// null; all: an empty copy that takes all; done: nothing is left to do;
	// mixed: it was being replaced, or nobody can read what it says, as with
	// the lines of Git in it, so its files are of several versions.
	private record Merging(String of, String to, boolean all, boolean done,
			boolean mixed, Map<String, LibraryThreeWay.Made> made) {
		static Merging read(String mark, String was) {
			String[] lines = (mark != null ? mark : "").split("\n", -1);
			boolean ended = lines.length > 1 &&
					lines[lines.length - 1].equals(END);
			// An app of before there was a merge wrote no line end.
			boolean replaced = mark != null && (lines.length == 1 ||
					lines.length == 2 && (lines[1].isEmpty() ||
							lines[1].equals(NEEDED)));
			if ((ended || replaced && lines.length == 2) &&
					lines[0].equals(was)) {
				return new Merging(was, null, false, true, false, Map.of());
			} else if (mark != null && !ended) {
				return new Merging(was, null, false, false, true, Map.of());
			} else if (ended && lines.length == 2) {
				return new Merging(was, null, true, false, false, Map.of());
			}
			String[] line = ended ? lines[1].split(" ") : new String[0];
			// The manifest may say the new version where an Undo was cut off.
			if (line.length != 2 || !(line[0].equals(was) ||
					line[1].equals(was))) {
				return new Merging(was, null, false, false, false, Map.of());
			}
			Map<String, LibraryThreeWay.Made> made = new HashMap<>();
			for (int i = 2; i < lines.length - 1; ++i) {
				String[] parts = lines[i].split(" ", 4);
				if (parts.length < 4 || !parts[1].matches("[0-9]{1,9}")) {
					return new Merging(was, null, false, false, true, Map.of());
				}
				made.put(parts[3], new LibraryThreeWay.Made(parts[0],
						Integer.parseInt(parts[1]), parts[2]));
			}
			return new Merging(line[0], line[1], false, false, false, made);
		}

		// A mark that was cut off itself is of half, the one that waits: only
		// that makes the copy whole again.
		Merging of(HalfUpdate half, String mark, String was) {
			return half == null || mark == null || to != null || all || done ||
					!was.equals(half.was) &&
							!was.equals(half.source.value()) ? this
					: new Merging(half.was, half.source.value(), false, false,
							false, Map.of());
		}
	}

	/**
	 * Whether an update of copy waits that can be given up where it cannot be
	 * compared: also one that was cut off while it wrote, if it is known what
	 * each file was. See {@link Compared#canAbort}.
	 */
	public static boolean canAbort(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		return HalfUpdate.waits(files, copy) && (marked(files, copy) == null ||
				!HalfUpdate.writing(files, copy).isEmpty());
	}

	/** Give up what waits for copy; the files it wrote are put back first. */
	public static void abort(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		if (!canAbort(files, copy)) {
			throw changed(copy);
		}
		if (marked(files, copy) != null) {
			for (Map.Entry<String, WaitingUpdates.Writing> file :
					HalfUpdate.writing(files, copy).entrySet()) {
				ProjectPath path = below(copy, file.getKey());
				byte[] is = bytes(files, path);
				if (Arrays.equals(is, file.getValue().after()) ||
						file.getValue().isCut(is)) {
					write(files, path, file.getValue().before(), copy,
							Set.of());
				}
			}
			unmark(files, copy);
		}
		HalfUpdate.abort(files, copy);
	}

	private static void unmark(ProjectStore files, ProjectPath folder) {
		if (marked(files, folder) != null) {
			files.delete(mark(folder));
			try {
				HalfUpdate.mark(files, folder, null);
			} catch (LibraryAdding.Refused e) {
				// It says nothing without the other.
			}
		}
	}

	// Whether folder was being written as one that comes along; a mark of its
	// own update says something else, and stays.
	private static boolean comes(ProjectStore files, ProjectPath folder) {
		String mark = marked(files, folder);
		return mark != null && mark.endsWith("\n" + NEEDED);
	}

	private static void arrived(ProjectStore files, ProjectPath folder) {
		if (comes(files, folder)) {
			unmark(files, folder);
		}
	}

	/**
	 * The manifest says now that the files of copy are of version, by
	 * applied, or null: no file was another. What waited for that is over,
	 * but for what was decided since and is in no file.
	 */
	public static void named(ProjectStore files, ProjectPath copy,
			String version, Applied applied) {
		try {
			HalfUpdate half = HalfUpdate.read(files, copy);
			boolean done = half != null && (applied != null
					? HalfUpdate.seen(applied.half).equals(
					HalfUpdate.seen(files, copy))
					: half.isDone(files, version));
			if (done && half.isOwn()) {
				// Its manifest does not say it, so this comes first.
				half.remember(files);
			}
			if (done) {
				half.end(files);
			}
		} catch (LibraryAdding.Refused | OutOfMemoryError e) {
			// The next compare takes it away.
		}
		// Last: while it is there, what waits is known to be written.
		unmark(files, copy);
	}

	private static ProjectPath beside(ProjectPath folder, String name) {
		String parent = folder.getFolder();
		return ProjectPath.of((parent.isEmpty() ? "" : parent + "/") + name);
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
		return folder(stored, source, now, ZipProjectFiles.LIMITS.entries());
	}

	private static Folder folder(ProjectStore stored,
			LibraryAdding.Source source, long now, int most)
			throws LibraryAdding.Refused {
		Map<String, byte[]> files = LibraryAdding.files(source,
				source.folder(), false, limit(), most);
		long changed = ProjectStore.UNKNOWN;
		ProjectStore walk = stored.walk();
		Set<String> looked = new HashSet<>();
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			ProjectPath path = below(source.folder(), file.getKey());
			if (!Arrays.equals(bytes(walk, path), file.getValue())) {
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
		return new Folder(source.folder(), files, changed, new HashSet<>(),
				new HashSet<>());
	}

	// mine is the library, its the copy; base: what both come from, of
	// version, or null; made: see LibraryThreeWay, note: the second line of the
	// mark, or null; says: the manifest names the version that comes already.
	private static Side take(ProjectStore stored,
			OpenProject.FolderTexts folder, LibraryAdding.Source source,
			ProjectPath manifest, Map<String, byte[]> whole, Folder mine,
			Folder its, int version, Map<String, byte[]> base,
			Map<String, LibraryThreeWay.Made> made, String note,
			String old, boolean says, HalfUpdate half) {
		try {
			ProjectStore files = folder.files();
			LibraryAdding.Into into = LibraryAdding.into(files,
					manifest);
			LibraryThreeWay.Plan plan = base != null
					? LibraryThreeWay.of(source.name(), version, its.files(),
							base, whole, made, half, stored) : null;
			Map<ProjectPath, byte[]> written = changes(its,
					plan != null ? plan.files() : whole, plan == null);
			for (String file : its.cut()) {
				ProjectPath path = below(its.at(), file);
				if (plan != null && plan.files().containsKey(file) &&
						!written.containsKey(path)) {
					// As it was, but that is not there.
					written.put(path, plan.files().get(file));
				}
			}
			List<String> needed = new ArrayList<>();
			List<LibraryAdding.Older> older = new ArrayList<>();
			Map<String, String> names = new LinkedHashMap<>();
			List<LibraryAdding.Found> found = LibraryAdding.found(source,
					manifest);
			for (LibraryAdding.Found one : found.subList(1, found.size())) {
				String there = into.there(one.name());
				// One that is named was only cut off where the mark says so.
				boolean cut = marked(stored, its.at()) != null;
				if (there != null && !(into.entry(there) == null || cut
						? LibraryAdding.unfinished(files, one, into, cut,
						comes(stored, ProjectPath.of(into.lib() + "/" +
								there)))
						: LibraryAdding.isEmpty(files, into, there))) {
					LibraryAdding.requireSame(files, one, into);
					LibraryAdding.older(one, into, older);
					if (one.value() != null &&
							one.value().equals(into.entry(there))) {
						// Its line says it.
						arrived(stored, ProjectPath.of(into.lib() + "/" +
								there));
					}
					// A kill came between the files and their line.
					if (one.value() != null && into.entry(there) == null) {
						names.put(there, one.value());
					}
					continue;
				}
				needed.add(one.name());
				if (one.value() != null) {
					names.put(one.name(), one.value());
				}
				ProjectPath at = ProjectPath.of(into.lib() + "/" + one.name());
				Map<ProjectPath, byte[]> missing = new LinkedHashMap<>();
				for (Map.Entry<String, byte[]> file : one.files().entrySet()) {
					ProjectPath path = below(at, file.getKey());
					// What was cut off may have left some.
					if (!(files.read(path)
							instanceof ProjectFiles.Content content &&
							Arrays.equals(content.bytes(), file.getValue()))) {
						missing.put(path, sent(path, file.getValue()));
					}
				}
				String line = into.entry(there != null ? there : one.name());
				if (missing.isEmpty()) {
					arrived(stored, at);
				} else if (line != null && (!line.equals(one.value()) ||
						comes(stored, at))) {
					// Else what a kill leaves passes for the version named.
					written.put(mark(at), (one.value() + "\n" + NEEDED)
							.getBytes(StandardCharsets.UTF_8));
				}
				written.putAll(missing);
			}
			Map<String, State> told = Map.of();
			Set<String> lost;
			StringBuilder noted = new StringBuilder();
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
				noted.append("\n").append(note);
				Map<String, byte[]> all = new TreeMap<>(plan.files());
				for (Map.Entry<String, byte[]> file : whole.entrySet()) {
					// A file that comes back.
					if (written.get(below(its.at(), file.getKey())) != null &&
							!all.containsKey(file.getKey())) {
						all.put(file.getKey(), file.getValue());
					}
				}
				for (Map.Entry<String, byte[]> file : all.entrySet()) {
					byte[] is = its.files().get(file.getKey());
					String before = is != null ? LibraryThreeWay.hash(
							file.getKey(), is) : "-";
					LibraryThreeWay.Made one = made.get(file.getKey());
					if (one != null && is != null && one.isPart(is, before)) {
						before = one.before();
					}
					noted.append("\n").append(LibraryThreeWay.hash(
							file.getKey(), file.getValue())).append(" ")
							.append(LineMerge.length(file.getValue()))
							.append(" ")
							.append(before).append(" ").append(file.getKey());
				}
				noted.append("\n").append(END);
			} else {
				lost = null;
				if (note != null) {
					noted.append("\n").append(note);
				}
			}
			Set<String> dropped = half != null ? half.dropped(stored,
					plan != null ? plan : new LibraryThreeWay.Plan(whole,
							Map.of(), Set.of(), List.of())) : Set.of();
			for (String file : its.cut()) {
				if (plan.files().containsKey(file)) {
					told.put(file, State.PART);
				}
			}
			for (String file : its.typed()) {
				if (!lost.contains(file)) {
					told.put(file, State.CUT);
				}
			}
			return side(stored, its, mine, written, needed, older, names,
					told, lost, noted.toString(), says, old,
					plan != null ? plan.clashes() : List.of(), dropped);
		} catch (LibraryAdding.Refused e) {
			return new Side(its.at(), e.said());
		}
	}

	private static Side put(ProjectStore stored,
			LibraryAdding.Source source, Map<String, byte[]> whole,
			Folder mine, Folder its, String old) {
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
					List.of(), List.of(), Map.of(), Map.of(), Set.of(), "",
					false, old, List.of(), Set.of());
		} catch (LibraryAdding.Refused e) {
			return new Side(mine.at(), e.said());
		}
	}

	private static Side side(ProjectStore stored, Folder target,
			Folder from, Map<ProjectPath, byte[]> written, List<String> needed,
			List<LibraryAdding.Older> older, Map<String, String> names,
			Map<String, State> told, Set<String> lost, String note,
			boolean says, String pattern, List<HalfUpdate.Clash> clashes,
			Set<String> dropped)
			throws LibraryAdding.Refused {
		if (!stored.offers(target.at()).create()) {
			throw new LibraryAdding.Refused(
					Said.of(Said.Kind.READ_ONLY_FOLDER));
		}
		Map<ProjectPath, Old> old = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> file : target.files().entrySet()) {
			ProjectPath path = below(target.at(), file.getKey());
			byte[] there = bytes(stored, path);
			old.put(path, new Old(file.getValue(), target.cut().contains(
					file.getKey()) ? file.getValue() : there, there));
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
		if (!told.isEmpty()) {
			// What stays is named too, in the order of the folder.
			Map<String, State> all = new TreeMap<>(files);
			all.putAll(told);
			files = new LinkedHashMap<>(all);
		}
		String parent = target.at().getFolder();
		List<String> taken = new ArrayList<>();
		if (stored.list(parent.isEmpty() ? null : ProjectPath.of(parent))
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				taken.add(entry.name());
			}
		}
		// Those that come along lie beside it too.
		taken.addAll(needed);
		String mark = marked(stored, target.at());
		mark = mark != null ? mark.split("\n", -1)[0] : null;
		return new Side(target.at(), from.at(), null, from.changed(), files,
				lost, beside(target.at(), new Naming(taken).copyOf(
						target.at().getFileName(), true, pattern)), mark,
				(says ? "" : from.at()) + note,
				needed, older, null, names, written, old, clashes, dropped);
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

	private static ProjectPath below(ProjectPath folder, String file) {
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
	private static ProjectFiles.Content content(ProjectFiles files,
			ProjectPath path) throws LibraryAdding.Refused {
		ProjectFiles.Read read = files.read(path);
		if (read instanceof ProjectFiles.Failed failed) {
			throw new LibraryAdding.Refused(CapturedFiles.said(path, failed));
		}
		return (ProjectFiles.Content) read;
	}

	/** What was done: the bytes before and after, null where no file is. */
	public static final class Applied {
		private final Side side;
		private final Map<ProjectPath, byte[]> before = new LinkedHashMap<>();
		private final Map<ProjectPath, byte[]> after = new LinkedHashMap<>();
		// Where it was decided, which goes on once it is undone.
		private Map<String, byte[]> half = Map.of();
		// What one that was cut off before wrote of it.
		private Map<String, WaitingUpdates.Writing> earlier = Map.of();
		// The folders that were there: putting back leaves them.
		private final Set<String> stood = new HashSet<>();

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
		 * Puts all back, or returns why not: a file was changed since, or
		 * cannot be read or written; then it may be asked again.
		 */
		public Said takeBack(ProjectStore files) {
			try {
				for (Map.Entry<ProjectPath, byte[]> file : after.entrySet()) {
					ProjectPath path = file.getKey();
					if (!is(files, path, file.getValue()) &&
							!is(files, path, before.get(path))) {
						return Said.of(Said.Kind.CHANGED_AFTER,
								path.toString());
					}
				}
				boolean waits = HalfUpdate.waits(files, side.target());
				// Its own is there where this failed before, or a change of it
				// kept it.
				if (waits && !half.isEmpty() && !HalfUpdate.seen(half).equals(
						HalfUpdate.seen(files, side.target()))) {
					return Said.of(Said.Kind.LATER_UPDATE,
							side.target().toString());
				}
				mark(files, side.target(), side.undoing().getBytes(
						StandardCharsets.UTF_8), stood);
				for (ProjectPath mark : marks()) {
					write(files, mark, side.written().get(mark),
							side.target(), stood);
				}
				if (!half.isEmpty()) {
					HalfUpdate.undo(files, side.target());
				}
				if (!waits && !half.isEmpty()) {
					HalfUpdate.restore(files, side.target(), half);
				}
				if (!half.isEmpty()) {
					writing(files);
				}
			} catch (LibraryAdding.Refused e) {
				return e.said();
			} catch (OutOfMemoryError e) {
				return ProjectFiles.NO_MEMORY;
			}
			return restore(files, side.merges(), true);
		}

		/** After takeBack, once the manifest says what it said. */
		public void named(ProjectStore files) {
			try {
				mark(files, side.target(), before.get(mark(side.target())),
						stood);
			} catch (LibraryAdding.Refused e) {
				// It tells of an Undo that was cut off, which merges as well.
			}
		}

		// Those of the libraries that come along.
		private List<ProjectPath> marks() {
			List<ProjectPath> marks = new ArrayList<>();
			for (ProjectPath path : side.written().keySet()) {
				if (path.getFileName().equals(UPDATING)) {
					marks.add(path);
				}
			}
			return marks;
		}

		// marked: the mark stays, as it does with a mix. later: what is there
		// without a file that came was made since.
		private Said restore(ProjectStore files, boolean marked,
				boolean later) {
			Said problem = null;
			List<ProjectPath> paths = new ArrayList<>(before.keySet());
			// The first is the mark.
			for (int i = paths.size(); i-- >
					(problem == null && !marked ? 0 : 1); ) {
				try {
					ProjectPath path = paths.get(i);
					if (problem != null &&
							path.getFileName().equals(UPDATING)) {
						// Its folder is not as it was.
						continue;
					}
					if (i == 0) {
						mark(files, side.target(), before.get(path), stood);
					} else if (!later || before.get(path) != null ||
							files.exists(path)) {
						write(files, path, before.get(path), side.target(),
								stood);
					}
				} catch (LibraryAdding.Refused e) {
					problem = e.said();
				} catch (OutOfMemoryError e) {
					problem = Said.of(Said.Kind.NAMED,
							paths.get(i).toString(), ProjectFiles.NO_MEMORY);
				}
			}
			return problem;
		}

		private void put(ProjectStore files, ProjectPath path, byte[] bytes)
				throws LibraryAdding.Refused {
			before.put(path, was(files, path));
			after.put(path, bytes);
			write(files, path, bytes, side.target(), Set.of());
		}

		// What a kill cut off is whole again once this is undone.
		private byte[] was(ProjectStore files, ProjectPath path)
				throws LibraryAdding.Refused {
			byte[] is = bytes(files, path);
			Old old = side.old().get(path);
			return old != null && Arrays.equals(is, old.there())
					? old.stored() : is;
		}

		// Says what is to be written, as after a kill nothing else tells a
		// file that was cut off from one the user changed.
		private void writing(ProjectStore files)
				throws LibraryAdding.Refused {
			Map<String, WaitingUpdates.Writing> writing =
					new TreeMap<>(earlier);
			String in = side.target() + "/";
			for (Map.Entry<ProjectPath, byte[]> file :
					side.written().entrySet()) {
				ProjectPath path = file.getKey();
				if (path.toString().startsWith(in)) {
					writing.put(path.toString().substring(in.length()),
							new WaitingUpdates.Writing(before.containsKey(path)
									? before.get(path) : was(files, path),
									file.getValue(), bytes(files, path)));
				}
			}
			HalfUpdate.writing(files, side.target(), writing);
		}

		private void run(ProjectStore files, boolean keep)
				throws LibraryAdding.Refused {
			ProjectPath mark = mark(side.target());
			Set<String> looked = new HashSet<>();
			for (ProjectPath path : side.written().keySet()) {
				for (String folder = path.getFolder(); !folder.isEmpty() &&
						looked.add(folder);
						folder = ProjectPath.of(folder).getFolder()) {
					if (files.list(ProjectPath.of(folder))
							instanceof ProjectStore.Entries) {
						stood.add(folder);
					}
				}
			}
			if (!half.isEmpty()) {
				writing(files);
			}
			before.put(mark, bytes(files, mark));
			mark(files, side.target(), side.note().getBytes(
					StandardCharsets.UTF_8), Set.of());
			if (keep) {
				put(files, below(side.keep(), ASIDE), new byte[0]);
			}
			for (Map.Entry<ProjectPath, Old> old : keep
					? side.old().entrySet()
					: Set.<Map.Entry<ProjectPath, Old>>of()) {
				put(files, ProjectPath.of(side.keep() + old.getKey().toString()
						.substring(side.target().toString().length())),
						old.getValue().text());
			}
			// Those that go are last, but for one whose name, or that of a
			// folder it is in, comes again in other case, which a storage may
			// take for the same.
			for (int pass = 0; pass < 3; ++pass) {
				for (Map.Entry<ProjectPath, byte[]> file :
						side.written().entrySet()) {
					int turn = file.getValue() != null ? 1
							: comesAgain(side, file.getKey()) ? 0 : 2;
					if (turn == pass) {
						put(files, file.getKey(), file.getValue());
					}
				}
			}
			for (ProjectPath path : marks()) {
				write(files, path, null, side.target(), Set.of());
				after.remove(path);
			}
			// Both are the same now, whatever was cut off before.
			if (marked(files, side.from()) != null) {
				put(files, mark(side.from()), null);
			}
			if (!side.merges()) {
				mark(files, side.target(), null, Set.of());
			}
		}
	}

	/**
	 * Do what side says, all of it or nothing; keep: the old files first go
	 * into a folder of their own. A kill between two files loses none of
	 * them where they are kept, and the next compare tells of it.
	 */
	public static Applied apply(ProjectStore files, Side side, boolean keep)
			throws LibraryAdding.Refused, Half {
		if (side.isOpen()) {
			// Another window gave up what was decided.
			throw changed(side.target());
		}
		for (Map.Entry<ProjectPath, Old> old : side.old().entrySet()) {
			// Saved meanwhile is not changed.
			if (!is(files, old.getKey(), old.getValue().there()) &&
					!is(files, old.getKey(), old.getValue().text())) {
				throw changed(old.getKey());
			}
		}
		for (Map.Entry<ProjectPath, byte[]> file : side.written().entrySet()) {
			ProjectPath path = file.getKey();
			// Of a needed library that was cut off, part of a file may be there.
			// What a mark says is the app's own.
			if (!path.getFileName().equals(UPDATING) &&
					!side.old().containsKey(path) && files.exists(path) &&
					(path.toString().startsWith(side.target() + "/") ||
							!begins(file.getValue(), bytes(files, path)))) {
				throw changed(path);
			}
		}
		if (keep && files.exists(side.keep())) {
			throw changed(side.keep());
		}
		Applied applied = new Applied(side);
		applied.half = HalfUpdate.all(files, side.target());
		if (side.mark() != null && !applied.half.isEmpty()) {
			applied.earlier = HalfUpdate.writing(files, side.target());
		}
		Said problem;
		try {
			applied.run(files, keep);
			return applied;
		} catch (LibraryAdding.Refused e) {
			problem = e.said();
		} catch (OutOfMemoryError e) {
			problem = ProjectFiles.NO_MEMORY;
		}
		Said left = applied.restore(files, false, false);
		if (left != null) {
			throw new Half(Said.of(Said.Kind.ALSO, problem, left));
		}
		throw new LibraryAdding.Refused(problem);
	}

	private static boolean comesAgain(Side side, ProjectPath gone) {
		String[] names = gone.toString().split("/");
		for (Map.Entry<ProjectPath, byte[]> file : side.written().entrySet()) {
			String[] others = file.getKey().toString().split("/");
			for (int i = 0; file.getValue() != null && i < names.length &&
					i < others.length && names[i].equalsIgnoreCase(others[i]);
					++i) {
				if (!names[i].equals(others[i])) {
					return true;
				}
			}
		}
		return false;
	}

	private static LibraryAdding.Refused changed(ProjectPath path) {
		return new LibraryAdding.Refused(Said.of(Said.Kind.CHANGED_SINCE,
				path.toString()));
	}

	static boolean begins(byte[] whole, byte[] part) {
		return part.length <= whole.length && Arrays.equals(part,
				Arrays.copyOf(whole, part.length));
	}

	private static boolean is(ProjectStore files, ProjectPath path,
			byte[] bytes) throws LibraryAdding.Refused {
		return bytes == null ? !files.exists(path)
				: Arrays.equals(bytes(files, path), bytes);
	}

	// Null for bytes: no file there, nor the folders that leaves empty, but
	// for stays and kept. They go with it: a kill leaves no empty one, which a
	// storage may take for that of a new file in other case.
	static void write(ProjectStore files, ProjectPath path,
			byte[] bytes, ProjectPath stays, Set<String> kept)
			throws LibraryAdding.Refused {
		ProjectStore.Change change = null;
		if (bytes != null) {
			ProjectFiles.Content is = content(files, path);
			change = files.write(path, bytes, is != null ? is.revision()
					: null);
		} else {
			ProjectPath goes = files.exists(path) ? path : null;
			String folder = path.getFolder();
			while (!folder.isEmpty() && !folder.equals(stays.toString()) &&
					!folder.equals(stays.getFolder()) &&
					!kept.contains(folder) &&
					files.list(ProjectPath.of(folder))
							instanceof ProjectStore.Entries entries &&
					entries.entries().size() == (goes != null ? 1 : 0) &&
					files.offers(ProjectPath.of(folder)).delete()) {
				goes = ProjectPath.of(folder);
				folder = goes.getFolder();
			}
			change = goes != null ? files.delete(goes) : null;
		}
		if (change instanceof ProjectStore.Refused refused) {
			throw new LibraryAdding.Refused(Said.of(Said.Kind.NOT_WRITTEN,
					path.toString(), refused.said()));
		}
	}
}
