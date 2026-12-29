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
	}

	/** The new version, with the libraries it needs. */
	public final LibraryAdding.Source source;
	// What the manifest said of the copy, and the files of that version.
	final String was;
	final Map<String, byte[]> base;
	private final ProjectPath copy;
	private final Map<String, String> choices = new LinkedHashMap<>();
	private Map<String, byte[]> theirs;
	private boolean begun;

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

	/** Whether an update of the library in the folder copy waits. */
	public static boolean waits(ProjectStore files, ProjectPath copy) {
		return files.updates() != null && files.updates().waits(copy);
	}

	/** Whether one of a library in folder waits, or of folder. */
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

	/** Whether it is written, so that Abort has something to lose. */
	public boolean begun() {
		return begun;
	}

	/** What ends its marks: no text of a library says it. */
	private String name() {
		return source.value();
	}

	private interface Storage<T> {
		T ask(WaitingUpdates updates) throws IOException;
	}

	// updates may be null for files that nothing can wait for.
	private static <T> T ask(ProjectStore files, ProjectPath copy,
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
		ZipProjectFiles all;
		try {
			all = ZipProjectFiles.of(ask(files, copy, updates ->
					updates.read(copy, WaitingUpdates.ZIP)), LIMITS);
		} catch (ZipProjectFiles.Unusable e) {
			throw new LibraryAdding.Refused(
					Said.of(Said.Kind.UPDATE_DAMAGED));
		}
		String[] says = text(bytes(all, ProjectPath.of(FIRST))).split("\n");
		Map<String, byte[]> base = new TreeMap<>();
		for (ProjectPath path : all.paths()) {
			if (says.length < 4 && path.toString().startsWith("base/")) {
				base.put(path.toString().substring(5), bytes(all, path));
			}
		}
		HalfUpdate half = new HalfUpdate(copy, says[0],
				// One of one's own lies where it was: its paths lead from there.
				new LibraryAdding.Source(all, ProjectPath.of(says.length > 3
						? says[3] : "new/" + says[2]), says[2], says[1],
						says.length > 3, Set.of()), base, null);
		half.begun = true;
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

	/**
	 * Whether all that was decided is in the copy, of which the manifest says
	 * now, null for a merge that no manifest tells of, and only the end of
	 * taking it away was cut off.
	 */
	boolean isDone(ProjectStore files, String now)
			throws LibraryAdding.Refused {
		if (!source.value().equals(now != null ? now : LIBRARY)) {
			return false;
		}
		for (String file : texts(files)) {
			if (isDecided(files, file) && !isIn(files, file,
					bytes(files, below(copy, file)))) {
				return false;
			}
		}
		for (Map.Entry<String, String> one : choices.entrySet()) {
			byte[] is = bytes(files, below(copy, one.getKey()));
			if (one.getValue().startsWith(Choice.YOURS + ":")
					? !one.getValue().equals(said(Choice.YOURS, is))
					: one.getValue().startsWith(Choice.THEIRS + ":") &&
							!LineMerge.same(theirs().get(one.getKey()), is)) {
				return false;
			}
		}
		return true;
	}

	// Whether is has what was decided of file, with what the user had changed
	// in the copy when it was written.
	private boolean isIn(ProjectStore files, String file, byte[] is)
			throws LibraryAdding.Refused {
		WaitingUpdates.Draft draft = draft(files, file);
		if (LineMerge.same(draft.merged(), is)) {
			return true;
		}
		WaitingUpdates.Writing written = writing(files, copy).get(file);
		return written != null && written.before() != null &&
				LineMerge.isText(written.before()) &&
				LineMerge.same(rebased(file, draft,
						LineMerge.plain(written.before())), is);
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
					!isIn(files, file, plan.files().get(file))) {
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
		if (!begun && waits(files, copy)) {
			// Another window began it.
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
		byte[] zip = begun ? null : zip();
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

	/** Say what becomes of the file of clash, or, for null, nothing yet. */
	public static void choose(ProjectStore files, ProjectPath copy,
			String file, byte[] yours, Choice choice)
			throws LibraryAdding.Refused {
		HalfUpdate half = read(files, copy);
		if (half == null) {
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

	/** What the mark in folder says, whole, or null: nobody wrote one here. */
	static byte[] mark(ProjectStore files, ProjectPath folder) {
		try {
			return files.updates() == null ? null
					: files.updates().read(folder, WaitingUpdates.MARK);
		} catch (IOException e) {
			return null;
		}
	}

	/** Before the mark itself is written; null: after it went. */
	static void mark(ProjectStore files, ProjectPath folder, byte[] says)
			throws LibraryAdding.Refused {
		if (files.updates() != null) {
			ask(files, folder, updates -> {
				if (says != null) {
					updates.write(folder, WaitingUpdates.MARK, says);
				} else {
					updates.forget(folder, WaitingUpdates.MARK);
				}
				return null;
			});
		}
	}

	/** What is to be written of copy, before the first file is. */
	static void writing(ProjectStore files, ProjectPath copy,
			Map<String, WaitingUpdates.Writing> writing)
			throws LibraryAdding.Refused {
		ask(files, copy, updates -> {
			updates.writing(copy, writing);
			return null;
		});
	}

	/** The files of copy that the last Update or Undo was to write. */
	static Map<String, WaitingUpdates.Writing> writing(ProjectStore files,
			ProjectPath copy) throws LibraryAdding.Refused {
		return ask(files, copy, updates -> updates.writing(copy));
	}

	/**
	 * Keep of my library what it was as this was done, and what the copy was
	 * before, or nothing of that where it is the same still.
	 */
	void remember(ProjectStore files) throws LibraryAdding.Refused {
		Map<String, byte[]> is = LibraryAdding.files(new LibraryAdding.Source(
				files, copy, copy.getFileName(), null, true, Set.of()), copy,
				false, new long[]{ZipProjectFiles.LIMITS.bytes()});
		Map<String, byte[]> was = new TreeMap<>(is);
		for (Map.Entry<String, WaitingUpdates.Writing> file :
				writing(files, copy).entrySet()) {
			if (file.getValue().before() != null) {
				was.put(file.getKey(), file.getValue().before());
			} else {
				was.remove(file.getKey());
			}
		}
		String before = hash(was);
		String all = hash(theirs()) + "\n" +
				(before.equals(hash(is)) ? "" : before);
		ask(files, copy, updates -> {
			updates.write(copy, WaitingUpdates.MERGED,
					all.getBytes(StandardCharsets.UTF_8));
			return null;
		});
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

	/** It is in the copy: what waits goes, but for what it was done with. */
	void end(ProjectStore files) throws LibraryAdding.Refused {
		ask(files, copy, updates -> {
			updates.end(copy);
			return null;
		});
	}

	/** Its Undo begins: it is not done any more. */
	static void undo(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		ask(files, copy, updates -> {
			updates.forget(copy, WaitingUpdates.MERGED);
			return null;
		});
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
				"\n" + (isOwn() ? to + "\n" : "")).getBytes(
				StandardCharsets.UTF_8));
		Map<String, byte[]> whole = new TreeMap<>();
		List<String> missing = new ArrayList<>();
		Sharing.add(source.files(), source.folder(), whole, missing,
				Integer.MAX_VALUE, null);
		String folder = source.folder() + "/";
		for (String path : whole.keySet()) {
			String file = path.substring(folder.length());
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
				zip.putNextEntry(new ZipEntry(file.getKey()));
				zip.write(file.getValue());
				zip.closeEntry();
			}
		} catch (IOException e) {
			throw new LibraryAdding.Refused(StoreProblem.said(e));
		}
		try {
			// A folder of one's own may hold what no ZIP is read with.
			ZipProjectFiles.of(out.toByteArray(), LIMITS);
		} catch (ZipProjectFiles.Unusable e) {
			throw new LibraryAdding.Refused(e.said());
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
