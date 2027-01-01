package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * An update of a library that waits for its user, as both changed the same
 * places (SPEC 8.1). The copy stays as it is until all is decided: what is
 * decided lies in the app's own storage (WaitingUpdates), with the version the
 * copy is of and all of the new one. For the editor each text is a file in a
 * folder of the copy that no storage has, with Git's marks where nobody
 * decided yet. On the projects' queue.
 */
public final class HalfUpdate {
	// The first entry: the versions, and the name of the library.
	private static final String FIRST = "shadereditor-update";
	/**
	 * What a copy and a library of one's own are, in place of the versions, as
	 * the two are merged into the copy: no id begins so. Nothing is known of
	 * before both.
	 */
	static final String COPY = ".mine/library@0";
	static final String LIBRARY = ".mine/library@1";
	/** What updates the folder of a shader by another ZIP, likewise. */
	static final String BY_ZIP = ".zip/update@1";
	private static final LibraryArchive.Limits LIMITS =
			new LibraryArchive.Limits(LibraryArchive.Limits.DEFAULT.entries(),
					3 * ZipProjectFiles.LIMITS.bytes());

	/** What is said of a file that is not decided in its text. */
	public enum Choice {
		YOURS,
		THEIRS,
		/** The marks that are left in it belong to the text. */
		TEXT
	}

	/**
	 * A file that both changed. merged is its text, with marks where open, or
	 * null for one that is taken whole; open is how many conflicts are left.
	 * yours and theirs are null where there is no such file.
	 */
	public record Clash(String file, byte[] yours, byte[] theirs,
			byte[] merged, int open, Choice choice) {
		public boolean isText() {
			return merged != null;
		}

		// What the copy gets, with the user's side where it is open.
		byte[] result(String name) {
			if (!isText()) {
				return choice == Choice.THEIRS ? theirs : yours;
			}
			Text text = Text.of(text(merged));
			byte[] result = open > 0 ? Conflicts.of(text, name).ours(text)
					.toString().getBytes(StandardCharsets.UTF_8) : merged;
			return LineMerge.same(result, yours) ? yours
					: LineMerge.ended(result, theirs);
		}
	}

	/**
	 * A text whose conflicts are decided in the editor: what both come from,
	 * the two sides, the text as the merge wrote it, whether marks that are
	 * left are text, those that are of a side, or null for any, and the next
	 * file that has conflicts, or null.
	 */
	public record Shown(String base, String yours, String theirs,
			String marked, String name, int version, boolean settled,
			Set<String> own, ProjectPath next) {
		/** Whether it is with a library of one's own, which has none. */
		public boolean isOwn() {
			return name.equals(LIBRARY);
		}

		public boolean isZip() {
			return name.equals(BY_ZIP);
		}
	}

	/** The new version, with the libraries it needs. */
	public final LibraryAdding.Source source;
	// What the manifest said of the copy, and the files of that version.
	final String was;
	final Map<String, byte[]> base;
	/**
	 * Of one's own, what the manifest said of the copy when this began: it
	 * says the folder of source once this is done, unless another came since.
	 */
	String line;
	private final ProjectPath copy;
	private final Map<String, String> choices = new LinkedHashMap<>();
	private Map<String, byte[]> theirs;
	// All of it, as it is written; null: it is made then.
	private byte[] zip;
	private boolean begun;
	private boolean replaces;
	// What the person ticked of keeping the old files, else null.
	private Boolean keeps;

	// theirs: the files of source as they were looked at, as one's own may
	// change until this is written; null: they are read once needed.
	HalfUpdate(ProjectPath copy, String was, LibraryAdding.Source source,
			Map<String, byte[]> base, Map<String, byte[]> theirs) {
		this.copy = copy;
		this.was = was;
		this.source = source;
		this.base = base;
		this.theirs = theirs;
	}

	/**
	 * One with library, my own, which theirs are the files of: with what that
	 * is now, also what it needs, whatever it becomes.
	 */
	static HalfUpdate ofOwn(ProjectPath copy, LibraryAdding.Source library,
			String line, Map<String, byte[]> theirs)
			throws LibraryAdding.Refused {
		HalfUpdate live = new HalfUpdate(copy, COPY, library, Map.of(),
				theirs);
		live.line = line;
		return of(copy, live.zip());
	}

	/**
	 * One of folder from the ZIP it came in to another one, zip: what waits
	 * of that, or one that did not begin. was tells these two from others. Only
	 * the texts of which both can be asked lie there with it.
	 */
	static HalfUpdate byZip(ProjectStore files, ProjectPath folder,
			String was, ZipRecord came, ZipRecord zip)
			throws LibraryAdding.Refused {
		boolean replaces = false;
		try {
			HalfUpdate half = read(files, folder);
			if (half != null && half.was.equals(was)) {
				return half;
			}
			replaces = half != null && half.hasDecided(files);
		} catch (LibraryAdding.Refused e) {
			if (e.said().kind() != Said.Kind.UPDATE_DAMAGED) {
				throw e;
			}
		}
		Map<String, byte[]> had = new TreeMap<>();
		Map<String, byte[]> comes = new TreeMap<>();
		for (Map.Entry<String, byte[]> file : zip.texts().entrySet()) {
			byte[] old = came.texts().get(file.getKey());
			// Also one the user has none of now: it may be a text again.
			if ((old != null || !came.files().containsKey(file.getKey())) &&
					!Arrays.equals(old, file.getValue())) {
				comes.put(file.getKey(), file.getValue());
				if (old != null) {
					had.put(file.getKey(), old);
				}
			}
		}
		HalfUpdate half = new HalfUpdate(folder, was, new LibraryAdding.Source(
				files, folder, "zip", BY_ZIP, false, Set.of()), had, comes);
		half.replaces = replaces;
		return half;
	}

	private boolean hasDecided(ProjectStore files)
			throws LibraryAdding.Refused {
		for (String file : texts(files)) {
			if (isDecided(files, file)) {
				return true;
			}
		}
		return !choices.isEmpty();
	}

	/** Whether what is decided of another ZIP goes once this is written. */
	public boolean replaces() {
		return replaces && !begun;
	}

	/** Whether an update of the library in the folder copy waits. */
	public static boolean waits(ProjectStore files, ProjectPath copy) {
		return files.updates() != null && files.updates().waits(copy);
	}

	/** Whether one waits for copy, or was cut off while it was written. */
	public static boolean isIn(ProjectStore files, ProjectPath copy) {
		return files.updates() != null && files.updates().isIn(copy);
	}

	/** Whether that is so of a library in folder, or of folder. */
	static boolean waitsIn(ProjectStore files, ProjectPath folder) {
		return files.updates() != null && files.updates().waitsIn(folder);
	}

	/** Where the editor finds the texts of the update of copy. */
	public static ProjectPath folder(ProjectPath copy) {
		return below(copy, WaitingUpdates.FOLDER);
	}

	/** The copy whose update the text at path is of, or null. */
	public static ProjectPath copyOf(ProjectPath path) {
		String all = path.toString();
		int at = all.indexOf("/" + WaitingUpdates.FOLDER + "/");
		return at > 0 ? ProjectPath.of(all.substring(0, at)) : null;
	}

	// The path in the library of the text at path.
	static String file(ProjectPath path) {
		return path.toString().substring(
				folder(copyOf(path)).toString().length() + 1);
	}

	/** The file of the copy that the one at path becomes. */
	public static ProjectPath target(ProjectPath path) {
		return below(copyOf(path), file(path));
	}

	/** Where the file at path lies for the user: that, or itself. */
	public static ProjectPath place(ProjectPath path) {
		return copyOf(path) != null ? target(path) : path;
	}

	/** Whether it merges a copy with the library of one's own it is of. */
	boolean isOwn() {
		return source.value().equals(LIBRARY);
	}

	private boolean isZip() {
		return source.value().equals(BY_ZIP);
	}

	/** Whether it is written, so that Abort has something to lose. */
	public boolean begun() {
		return begun;
	}

	/** What ends its marks: no text of a library says it. */
	private String name() {
		return source.value();
	}

	interface Storage<T> {
		T ask(WaitingUpdates updates) throws IOException;
	}

	// updates may be null for files that nothing can wait for.
	static <T> T ask(ProjectStore files, ProjectPath copy,
			Storage<T> storage) throws LibraryAdding.Refused {
		try {
			if (files.updates() == null) {
				throw new LibraryAdding.Refused(
						Said.of(Said.Kind.READ_ONLY_FOLDER));
			}
			return storage.ask(files.updates());
		} catch (IOException e) {
			throw new LibraryAdding.Refused(Said.of(Said.Kind.NAMED,
					copy.toString(), StoreProblem.said(e)));
		}
	}

	/** The one that waits for copy, or null. */
	static HalfUpdate read(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		if (!waits(files, copy)) {
			return null;
		}
		HalfUpdate half;
		try {
			half = of(copy, ask(files, copy, updates ->
					updates.read(copy, WaitingUpdates.ZIP)));
		} catch (LibraryAdding.Refused e) {
			throw e.said().kind() == Said.Kind.NAMED ? e
					: new LibraryAdding.Refused(
							Said.of(Said.Kind.UPDATE_DAMAGED));
		}
		half.begun = true;
		byte[] keeps = ask(files, copy, updates ->
				updates.read(copy, WaitingUpdates.KEEP));
		if (keeps != null) {
			half.keeps = Boolean.valueOf(text(keeps));
		}
		byte[] choices = ask(files, copy, updates ->
				updates.read(copy, WaitingUpdates.CHOICES));
		for (String line : choices != null ? text(choices).split("\n")
				: new String[0]) {
			String[] parts = line.split(" ", 2);
			if (parts.length == 2) {
				half.choices.put(parts[1], parts[0]);
			}
		}
		return half;
	}

	private static HalfUpdate of(ProjectPath copy, byte[] zip)
			throws LibraryAdding.Refused {
		ZipProjectFiles all;
		try {
			// A folder of one's own may hold what no ZIP is read with.
			all = ZipProjectFiles.of(zip, LIMITS);
		} catch (ZipProjectFiles.Unusable e) {
			throw new LibraryAdding.Refused(e.said());
		}
		byte[] first = bytes(all, ProjectPath.of(FIRST));
		String[] says = (first != null ? text(first) : "").split("\n");
		if (says.length < 3) {
			throw new LibraryAdding.Refused(
					Said.of(Said.Kind.UPDATE_DAMAGED));
		}
		Map<String, byte[]> base = new TreeMap<>();
		Map<String, byte[]> theirs = says[1].equals(BY_ZIP)
				? new TreeMap<>() : null;
		for (ProjectPath path : all.paths()) {
			if (theirs != null && path.toString().startsWith("new/zip/")) {
				theirs.put(path.toString().substring(8), bytes(all, path));
			}
			if (says.length < 4 && path.toString().startsWith("base/")) {
				base.put(path.toString().substring(5), bytes(all, path));
			}
		}
		HalfUpdate half = new HalfUpdate(copy, says[0],
				// One of one's own lies where it was: its paths lead from there.
				new LibraryAdding.Source(all, ProjectPath.of(says.length > 3
						? says[3] : "new/" + says[2]), says[2], says[1],
						says.length > 3, Set.of()), base, theirs);
		half.line = says.length > 4 ? says[4] : null;
		half.zip = zip;
		return half;
	}

	/**
	 * What is decided of the texts that is not in waited, all of one that
	 * waited: the texts by their files.
	 */
	Map<String, byte[]> since(ProjectStore files, Map<String, byte[]> waited)
			throws LibraryAdding.Refused {
		Map<String, byte[]> since = new TreeMap<>();
		for (String file : texts(files)) {
			WaitingUpdates.Draft draft = draft(files, file);
			if (isDecided(draft, file) && !Arrays.equals(draft.bytes(),
					waited.get(WaitingUpdates.name(file)))) {
				since.put(file, draft.merged());
			}
		}
		return since;
	}

	// draft for is, the user's file as it is now.
	private byte[] rebased(String file, WaitingUpdates.Draft draft, byte[] is)
			throws LibraryAdding.Refused {
		return LineMerge.rebased(draft.yours(), marked(file, draft.yours(),
				theirs().get(file)), draft.merged(), is, name());
	}

	// The files decided in their text.
	private List<String> texts(ProjectStore files)
			throws LibraryAdding.Refused {
		List<String> texts = new ArrayList<>();
		for (String file : begun ? theirs().keySet() : Set.<String>of()) {
			if (draft(files, file) != null) {
				texts.add(file);
			}
		}
		return texts;
	}

	private WaitingUpdates.Draft draft(ProjectStore files, String file)
			throws LibraryAdding.Refused {
		return begun ? ask(files, copy, updates -> updates.draft(copy, file))
				: null;
	}

	private Map<String, byte[]> theirs() throws LibraryAdding.Refused {
		if (theirs == null) {
			theirs = new TreeMap<>(LibraryAdding.files(source,
					source.folder(), true,
					new long[]{ZipProjectFiles.LIMITS.bytes()}));
		}
		return theirs;
	}

	/** Where the editor finds file, one of the library's. */
	public ProjectPath merged(String file) {
		return below(folder(copy), file);
	}

	/**
	 * How far file is, which both changed. One the user changed in the copy
	 * since takes that along; where that touches what was decided, both are
	 * asked for, there alone.
	 */
	Clash clash(ProjectStore files, String file, byte[] yours,
			byte[] theirs) throws LibraryAdding.Refused {
		byte[] is = LineMerge.plain(yours);
		byte[] merged = marked(file, is, theirs);
		if (merged == null) {
			String said = choices.get(file);
			Choice choice = null;
			for (Choice one : Choice.values()) {
				if (one != Choice.TEXT && said(one, yours).equals(said)) {
					choice = one;
				}
			}
			return new Clash(file, yours, theirs, null, choice != null ? 0 : 1,
					choice);
		}
		WaitingUpdates.Draft draft = draft(files, file);
		if (isDecided(draft, file)) {
			merged = Arrays.equals(draft.yours(), is) ? draft.merged()
					: rebased(file, draft, is);
		}
		return counted(file, yours, theirs, merged);
	}

	// How many conflicts merged, a text of file, has left.
	private Clash counted(String file, byte[] yours, byte[] theirs,
			byte[] merged) {
		byte[] is = LineMerge.plain(yours);
		boolean settled = isSettled(file, merged);
		String mine = text(is);
		String its = text(LineMerge.plain(theirs));
		Conflicts left = Conflicts.of(Text.of(text(merged)),
				settled || hasMarks(mine) || hasMarks(its) ? name() : "",
				settled ? null : marks(mine, its));
		return new Clash(file, yours, theirs, merged,
				left.count() + (left.left() < 0 ? 0 : 1), null);
	}

	/**
	 * What the copy gets of the file of clash with typed for its text, which
	 * was made of the user's file was.
	 */
	byte[] result(Clash clash, byte[] was, byte[] typed) {
		byte[] is = LineMerge.plain(clash.yours());
		byte[] merged = Arrays.equals(was, is) ? typed
				: LineMerge.rebased(was, marked(clash.file(), was,
						clash.theirs()), typed, is, name());
		return result(counted(clash.file(), clash.yours(), clash.theirs(),
				merged));
	}

	/** The user's file the text of file was made of, or null. */
	byte[] was(ProjectStore files, String file) throws LibraryAdding.Refused {
		WaitingUpdates.Draft draft = draft(files, file);
		return draft != null ? draft.yours() : null;
	}

	// As the merge writes it, or null where file is taken whole: it is no
	// text, or one no editor opens.
	private byte[] marked(String file, byte[] yours, byte[] theirs) {
		byte[] marked = yours == null || theirs == null ? null
				: isOwn() ? LineMerge.apart(yours, LineMerge.plain(theirs),
						name())
				: LineMerge.marked(LineMerge.plain(base.containsKey(file)
						? base.get(file) : new byte[0]), yours,
						LineMerge.plain(theirs), name());
		return marked != null && marked.length <= Document.MAX_BYTES
				? marked : null;
	}

	/** Whether file has a text that is other than the merge wrote it. */
	boolean isDecided(ProjectStore files, String file)
			throws LibraryAdding.Refused {
		return isDecided(draft(files, file), file);
	}

	private boolean isDecided(WaitingUpdates.Draft draft, String file)
			throws LibraryAdding.Refused {
		return draft != null && !Arrays.equals(draft.merged(),
				marked(file, draft.yours(), theirs().get(file)));
	}

	/**
	 * The files of which something was decided that is not in plan, as the
	 * user deleted or changed them in the copy since.
	 */
	Set<String> dropped(ProjectStore files, LibraryThreeWay.Plan plan)
			throws LibraryAdding.Refused {
		Set<String> dropped = new TreeSet<>();
		Set<String> asked = new HashSet<>();
		for (Clash clash : plan.clashes()) {
			if (clash.isText()) {
				asked.add(clash.file());
			} else if (clash.choice() == null &&
					choices.containsKey(clash.file())) {
				dropped.add(clash.file());
			}
		}
		for (Map.Entry<String, String> one : choices.entrySet()) {
			// It goes on being theirs without a word, or is the user's still.
			if (!asked.contains(one.getKey()) &&
					one.getValue().startsWith(Choice.YOURS + ":") &&
					!one.getValue().equals(said(Choice.YOURS,
							plan.files().get(one.getKey())))) {
				dropped.add(one.getKey());
			}
		}
		for (String file : texts(files)) {
			if (!asked.contains(file) && isDecided(files, file) &&
					!LineMerge.same(draft(files, file).merged(),
							plan.files().get(file))) {
				dropped.add(file);
			}
		}
		return dropped;
	}

	byte[] result(Clash clash) {
		return clash.result(name());
	}

	// Said of this text: with others in it, it is asked again.
	private boolean isSettled(String file, byte[] merged) {
		return said(Choice.TEXT, merged).equals(choices.get(file));
	}

	// The lines of both sides that look like marks: these belong to the text,
	// as in one about Git.
	private static Set<String> marks(String yours, String theirs) {
		Set<String> marks = new HashSet<>();
		for (String line : (yours + "\n" + theirs).split("\n")) {
			if (Conflicts.mark(line) != 0) {
				marks.add(line);
			}
		}
		return marks;
	}

	private static boolean hasMarks(String text) {
		Conflicts found = Conflicts.of(Text.of(text));
		return found.count() > 0 || found.left() > -1;
	}

	/**
	 * What the editor needs of the text at path, or null where that is none
	 * of an update that waits.
	 */
	public static Shown shown(ProjectStore files, ProjectPath path)
			throws LibraryAdding.Refused {
		ProjectPath copy = copyOf(path);
		HalfUpdate half = copy != null ? read(files, copy) : null;
		String file = half != null ? file(path) : null;
		WaitingUpdates.Draft draft = half != null ? half.draft(files, file)
				: null;
		byte[] theirs = draft != null ? half.theirs().get(file) : null;
		if (theirs == null) {
			return null;
		}
		ProjectPath next = null;
		for (String other : half.texts(files)) {
			if (!other.equals(file) && half.clash(files, other,
					half.draft(files, other).yours(),
					half.theirs().get(other)).open() > 0) {
				next = half.merged(other);
				break;
			}
		}
		String yours = text(draft.yours());
		String its = text(LineMerge.plain(theirs));
		byte[] base = half.base.get(file);
		boolean settled = half.isSettled(file, draft.merged());
		return new Shown(base != null ? text(LineMerge.plain(base)) : "",
				yours, its, text(half.marked(file, draft.yours(), theirs)),
				half.name(), LibraryAdding.version(half.source.value()),
				settled || hasMarks(yours) || hasMarks(its),
				settled ? null : marks(yours, its), next);
	}

	/**
	 * Write what is not there yet, or not as clashes say; return the files
	 * that are others now. One made of the same file of the user stays.
	 */
	public List<ProjectPath> write(ProjectStore files, List<Clash> clashes)
			throws LibraryAdding.Refused {
		if (begun ? UpdateLog.lies(files, copy)
				: !isZip() && isIn(files, copy)) {
			// Another window began it, or writes it.
			throw new LibraryAdding.Refused(Said.of(
					Said.Kind.CHANGED_SINCE, copy.toString()));
		}
		List<ProjectPath> written = new ArrayList<>();
		Map<String, WaitingUpdates.Draft> drafts = new LinkedHashMap<>();
		for (Clash clash : clashes) {
			if (!clash.isText()) {
				continue;
			}
			WaitingUpdates.Draft is = draft(files, clash.file());
			byte[] yours = LineMerge.plain(clash.yours());
			if (is != null && Arrays.equals(yours, is.yours())) {
				continue;
			}
			drafts.put(clash.file(), new WaitingUpdates.Draft(yours,
					clash.merged()));
			written.add(merged(clash.file()));
		}
		byte[] zip = begun ? null : this.zip != null ? this.zip : zip();
		ask(files, copy, updates -> {
			if (zip != null) {
				updates.end(copy);
			}
			for (Map.Entry<String, WaitingUpdates.Draft> one :
					drafts.entrySet()) {
				updates.write(copy, one.getKey(), one.getValue());
			}
			if (zip != null) {
				updates.write(copy, WaitingUpdates.ZIP, zip);
			}
			return null;
		});
		begun = true;
		return written;
	}

	/** Whether the person ticked keeping the old files; null: neither. */
	public Boolean keeps() {
		return keeps;
	}

	/** Keep what the person ticked with what waits for copy. */
	public static void keep(ProjectStore files, ProjectPath copy,
			boolean keep) throws LibraryAdding.Refused {
		ask(files, copy, updates -> {
			updates.write(copy, WaitingUpdates.KEEP, String.valueOf(keep)
					.getBytes(StandardCharsets.UTF_8));
			return null;
		});
	}

	/** Say what becomes of the file of clash, or, for null, nothing yet. */
	public static void choose(ProjectStore files, ProjectPath copy,
			String file, byte[] yours, Choice choice)
			throws LibraryAdding.Refused {
		HalfUpdate half = read(files, copy);
		if (half == null || UpdateLog.lies(files, copy)) {
			throw new LibraryAdding.Refused(Said.of(
					Said.Kind.CHANGED_SINCE, copy.toString()));
		}
		half.choices.remove(file);
		if (choice != null) {
			half.choices.put(file, said(choice, yours));
		}
		StringBuilder all = new StringBuilder();
		for (Map.Entry<String, String> one : half.choices.entrySet()) {
			all.append(one.getValue()).append(" ").append(one.getKey())
					.append("\n");
		}
		ask(files, copy, updates -> {
			updates.write(copy, WaitingUpdates.CHOICES, all.toString()
					.getBytes(StandardCharsets.UTF_8));
			return null;
		});
	}

	/** Whether the marks left in the text at path belong to it. */
	public static void settle(ProjectStore files, ProjectPath path,
			boolean settled) throws LibraryAdding.Refused {
		choose(files, copyOf(path), file(path), bytes(files, path),
				settled ? Choice.TEXT : null);
	}

	// Of a file that is another by now nothing was said.
	private static String said(Choice choice, byte[] is) {
		return choice + ":" + (is != null ? LibraryThreeWay.hash("", is) : "");
	}

	/** All that waits for copy, to be put back by {@link #restore}. */
	static Map<String, byte[]> all(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		return waits(files, copy) ? ask(files, copy, updates ->
				updates.all(copy)) : Map.of();
	}

	/**
	 * What tells all that waits for copy, the new version and every decision,
	 * from any other; empty where nothing does. Who acts on what a sheet or a
	 * dialog showed names it, as another window may have begun, decided or
	 * given up since.
	 */
	public static String seen(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		return seen(all(files, copy));
	}

	static String seen(Map<String, byte[]> all) {
		StringBuilder seen = new StringBuilder();
		for (Map.Entry<String, byte[]> one : all.entrySet()) {
			seen.append(one.getKey()).append(" ").append(
					ProjectFiles.revision(one.getValue())).append("\n");
		}
		return seen.toString();
	}

	static void restore(ProjectStore files, ProjectPath copy,
			Map<String, byte[]> all) throws LibraryAdding.Refused {
		ask(files, copy, updates -> {
			updates.restore(copy, all);
			return null;
		});
	}

	/**
	 * What is kept of a merge that is done: what my library was, and the copy
	 * before, or nothing of that where it is the same still.
	 */
	byte[] merged(Map<String, byte[]> was, Map<String, byte[]> now)
			throws LibraryAdding.Refused {
		String before = hash(was);
		return (hash(theirs()) + "\n" + (before.equals(hash(now)) ? ""
				: before)).getBytes(StandardCharsets.UTF_8);
	}

	/**
	 * Whether that was done with library, the files of mine, and the copy,
	 * which has the files is, was not put back since.
	 */
	static boolean isMerged(ProjectStore files, ProjectPath copy,
			Map<String, byte[]> library, Map<String, byte[]> is)
			throws LibraryAdding.Refused {
		byte[] merged = files.updates() == null ? null : ask(files, copy,
				updates -> updates.read(copy, WaitingUpdates.MERGED));
		String all = merged != null ? text(merged) : "";
		String with = hash(library) + "\n";
		return all.startsWith(with) &&
				!all.substring(with.length()).equals(hash(is));
	}

	private static String hash(Map<String, byte[]> files) {
		StringBuilder all = new StringBuilder();
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			all.append(LibraryThreeWay.hash("", file.getValue())).append(" ")
					.append(file.getKey()).append("\n");
		}
		return all.toString();
	}

	/** Give up what waits for copy, whatever it is. */
	public static void abort(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		ask(files, copy, updates -> {
			updates.delete(copy);
			return null;
		});
	}

	private byte[] zip() throws LibraryAdding.Refused {
		Map<String, byte[]> all = new LinkedHashMap<>();
		String to = isOwn() ? source.folder().toString()
				: "new/" + source.name();
		all.put(FIRST, (was + "\n" + source.value() + "\n" + source.name() +
				"\n" + (isOwn() ? to + "\n" + line + "\n" : "")).getBytes(
				StandardCharsets.UTF_8));
		Map<String, byte[]> whole = new TreeMap<>();
		List<String> missing = new ArrayList<>();
		if (!isZip()) {
			Sharing.add(source.files(), source.folder(), whole, missing,
					Integer.MAX_VALUE, null);
		}
		String folder = source.folder() + "/";
		for (String path : whole.keySet()) {
			String file = path.startsWith(folder)
					? path.substring(folder.length())
					// It went.
					: ProjectManifest.FILE.toString();
			if (!file.startsWith("lib/") &&
					!file.equals(ProjectManifest.FILE.toString())) {
				// As it was looked at, below: another may have come since.
				continue;
			}
			byte[] bytes = bytes(source.files(), ProjectPath.of(path));
			if (bytes == null) {
				throw new LibraryAdding.Refused(Said.of(
						Said.Kind.NAMED, path,
						Said.of(Said.Kind.CANNOT_BE_READ)));
			}
			all.put(to + "/" + file, bytes);
		}
		for (Map.Entry<String, byte[]> file : theirs().entrySet()) {
			// Also a licence from above it.
			all.put(to + "/" + file.getKey(), file.getValue());
		}
		for (Map.Entry<String, byte[]> file : base.entrySet()) {
			all.put("base/" + file.getKey(), file.getValue());
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			for (Map.Entry<String, byte[]> file : all.entrySet()) {
				ZipEntry entry = new ZipEntry(file.getKey());
				// The same files are the same bytes.
				entry.setTime(0);
				zip.putNextEntry(entry);
				zip.write(file.getValue());
				zip.closeEntry();
			}
		} catch (IOException e) {
			throw new LibraryAdding.Refused(StoreProblem.said(e));
		}
		return out.toByteArray();
	}

	// Null where no file is: one that cannot be read is not decided anew.
	private static byte[] bytes(ProjectFiles files, ProjectPath path)
			throws LibraryAdding.Refused {
		return LibraryUpdate.bytes(files, path);
	}

	private static String text(byte[] bytes) {
		return Objects.toString(SourceText.decode(bytes), "");
	}

	private static ProjectPath below(ProjectPath folder, String file) {
		return ProjectPath.of(folder + "/" + file);
	}
}
