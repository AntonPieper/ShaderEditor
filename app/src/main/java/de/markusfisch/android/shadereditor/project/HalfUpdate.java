package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * An update of a library that waits for its user, as both changed the same
 * places (SPEC 8.1). It lies in lib/.name beside the copy, which stays as it
 * is until all is decided:
 *
 * <pre>
 * .gitignore       what is here is of no commit
 * .update.zip      the version the copy is of, and all of the new one
 * name/a.frag      a file with Git's marks where nobody decided yet
 * .yours/a.frag    the user's file that was made of
 * .choices         what is said of files that are taken whole
 * </pre>
 *
 * The ZIP makes it an update: it is written first and goes last, so whatever
 * a kill leaves is one, with files to be made again, or none. A marked file is
 * written before the user's it was made of: where these are not a pair, making
 * it again gives the same. On the projects' queue.
 */
public final class HalfUpdate {
	private static final String ZIP = ".update.zip";
	private static final String CHOICES = ".choices";
	private static final String YOURS = ".yours/";
	private static final String IGNORE = ".gitignore";
	private static final byte[] ALL = "*\n".getBytes(StandardCharsets.UTF_8);
	// The first entry, whose name tells the app's ZIP from any other.
	private static final String FIRST = "shadereditor-update";
	private static final int NAME_AT = 30;
	private static final byte[] LOCAL = {'P', 'K', 3, 4};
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
			Text text = Text.of(SourceText.decode(merged));
			byte[] result = open > 0 ? Conflicts.of(text, name).ours(text)
					.toString().getBytes(StandardCharsets.UTF_8) : merged;
			return LineMerge.same(result, yours) ? yours
					: LineMerge.ended(result, theirs);
		}
	}

	/**
	 * A text whose conflicts are decided in the editor: what both come from,
	 * the two sides, whether marks that are left are text, and the next file
	 * that has some, or null.
	 */
	public record Shown(String base, String yours, String theirs, String name,
			int version, boolean settled, ProjectPath next) {
		/** The text as the merge wrote it. */
		public String marked() {
			return new String(LineMerge.marked(bytes(base), bytes(yours),
					bytes(theirs), name), StandardCharsets.UTF_8);
		}

		private static byte[] bytes(String text) {
			return text.getBytes(StandardCharsets.UTF_8);
		}
	}

	/** The new version, with the libraries it needs. */
	public final LibraryAdding.Source source;
	// What the manifest said of the copy, and the files of that version.
	final String was;
	final Map<String, byte[]> base;
	private final ProjectPath at;
	private final Map<String, String> choices = new LinkedHashMap<>();
	private boolean begun;

	HalfUpdate(ProjectPath copy, String was, LibraryAdding.Source source,
			Map<String, byte[]> base) {
		at = folder(copy);
		this.was = was;
		this.source = source;
		this.base = base;
	}

	/** Where the update of the library in the folder copy waits. */
	static ProjectPath folder(ProjectPath copy) {
		return ProjectPath.of(copy.getFolder() + "/." + copy.getFileName());
	}

	/** Whether folder, hidden in a lib/, holds an update that waits. */
	static boolean is(ProjectFiles files, ProjectPath folder) {
		return ProjectPath.isHidden(folder.getFileName()) &&
				LibraryUpdate.manifestOf(folder) != null &&
				files.exists(below(folder, ZIP));
	}

	/** Whether an update of the library in the folder copy waits. */
	public static boolean waits(ProjectFiles files, ProjectPath copy) {
		return is(files, folder(copy));
	}

	/** The library whose update waits in folder, one that {@link #is}. */
	public static ProjectPath library(ProjectPath folder) {
		return ProjectPath.of(folder.getFolder() + "/" +
				folder.getFileName().substring(1));
	}

	/** The copy whose update the file at path belongs to, or null. */
	public static ProjectPath copyOf(ProjectPath path) {
		String[] parts = path.toString().split("/");
		for (int i = 0; i + 3 < parts.length; ++i) {
			if (parts[i].equals("lib") && parts[i + 1].length() > 1 &&
					ProjectPath.isHidden(parts[i + 1]) &&
					!ProjectPath.isHidden(parts[i + 2])) {
				return ProjectPath.of(String.join("/", Arrays.copyOf(parts,
						i + 1)) + "/" + parts[i + 1].substring(1));
			}
		}
		return null;
	}

	/** The file of the copy that the one at path becomes. */
	public static ProjectPath target(ProjectPath path) {
		ProjectPath copy = copyOf(path);
		String inside = path.toString().substring(
				folder(copy).toString().length() + 1);
		return below(copy, inside.substring(inside.indexOf('/') + 1));
	}

	/** Whether it is written, so that Abort has something to lose. */
	public boolean begun() {
		return begun;
	}

	/** What ends its marks: no text of a library says it. */
	private String name() {
		return source.value();
	}

	/** The one that waits beside copy, or null. */
	static HalfUpdate read(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		ProjectPath at = folder(copy);
		byte[] zip = bytes(files, below(at, ZIP));
		if (zip == null || !isOurs(zip)) {
			return null;
		}
		ZipProjectFiles all;
		try {
			all = ZipProjectFiles.of(zip, LIMITS);
		} catch (ZipProjectFiles.Unusable e) {
			// Cut off while it was written: nothing was begun.
			return null;
		}
		byte[] first = bytes(all, ProjectPath.of(FIRST));
		String[] says = first != null ? text(first).split("\n")
				: new String[0];
		if (says.length != 3) {
			return null;
		}
		Map<String, byte[]> base = new TreeMap<>();
		for (ProjectPath path : all.paths()) {
			if (path.toString().startsWith("base/")) {
				base.put(path.toString().substring(5), bytes(all, path));
			}
		}
		HalfUpdate half = new HalfUpdate(copy, says[0],
				new LibraryAdding.Source(all, ProjectPath.of("new/" + says[2]),
						says[2], says[1], false, Set.of()), base);
		half.begun = true;
		byte[] choices = bytes(files, below(at, CHOICES));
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
	 * Whether all of it is in copy, of which the manifest says now, and only
	 * the end of taking it away was cut off.
	 */
	boolean isDone(ProjectStore files, ProjectPath copy, String now)
			throws LibraryAdding.Refused {
		if (!now.equals(source.value())) {
			return false;
		}
		for (String file : texts(files)) {
			byte[] merged = bytes(files, merged(file));
			if (merged != null && !LineMerge.same(merged,
					bytes(files, below(copy, file)))) {
				return false;
			}
		}
		return true;
	}

	// The files decided in their text.
	private List<String> texts(ProjectFiles files)
			throws LibraryAdding.Refused {
		List<String> texts = new ArrayList<>();
		for (String file : theirs().keySet()) {
			if (files.exists(yours(file))) {
				texts.add(file);
			}
		}
		return texts;
	}

	private Map<String, byte[]> theirs() throws LibraryAdding.Refused {
		return new TreeMap<>(LibraryAdding.files(source, source.folder(), true,
				new long[]{ZipProjectFiles.LIMITS.bytes()}));
	}

	/** Where the file is decided, for one of the library's. */
	public ProjectPath merged(String file) {
		return below(at, source.name() + "/" + file);
	}

	private ProjectPath yours(String file) {
		return below(at, YOURS + file);
	}

	/**
	 * How far file is, which both changed, from edited, the files as the
	 * editor has them. One the user changed in the copy since takes that
	 * along, or begins anew where that touches what was decided, see
	 * {@link #dropped}.
	 */
	Clash clash(ProjectFiles edited, String file, byte[] yours,
			byte[] theirs) throws LibraryAdding.Refused {
		byte[] is = LineMerge.plain(yours);
		byte[] fresh = marked(file, is, theirs);
		if (fresh == null) {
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
		byte[] merged = begun ? plain(edited, merged(file)) : null;
		byte[] of = begun ? plain(edited, yours(file)) : null;
		if (merged == null || of == null) {
			merged = fresh;
		} else if (!Arrays.equals(of, is)) {
			byte[] both = LineMerge.merge(of, merged, is);
			merged = both != null ? both : fresh;
		}
		Conflicts left = Conflicts.of(Text.of(text(merged)), isSettled(file,
				text(is), text(LineMerge.plain(theirs))) ? name() : "");
		return new Clash(file, yours, theirs, merged,
				left.count() + (left.left() < 0 ? 0 : 1), null);
	}

	// As the merge writes it, or null where file is taken whole.
	private byte[] marked(String file, byte[] yours, byte[] theirs) {
		return yours == null || theirs == null ? null
				: LineMerge.marked(LineMerge.plain(base.containsKey(file)
						? base.get(file) : new byte[0]), yours,
						LineMerge.plain(theirs), name());
	}

	// Whether the merged file of file is other than the merge wrote it.
	private boolean isDecided(ProjectFiles files, String file)
			throws LibraryAdding.Refused {
		byte[] merged = plain(files, merged(file));
		return merged != null && !Arrays.equals(merged, marked(file,
				plain(files, yours(file)), theirs().get(file)));
	}

	/**
	 * The files of which something was decided that is not in plan, as the
	 * user changed them in the copy since.
	 */
	Set<String> dropped(ProjectFiles edited, LibraryThreeWay.Plan plan)
			throws LibraryAdding.Refused {
		Set<String> dropped = new TreeSet<>();
		if (!begun) {
			return dropped;
		}
		Map<String, Clash> open = new HashMap<>();
		for (Clash clash : plan.clashes()) {
			open.put(clash.file(), clash);
			if (!clash.isText() && clash.choice() == null &&
					choices.containsKey(clash.file())) {
				dropped.add(clash.file());
			}
		}
		for (String file : texts(edited)) {
			Clash clash = open.get(file);
			byte[] of = plain(edited, yours(file));
			byte[] is = clash != null ? LineMerge.plain(clash.yours()) : null;
			byte[] merged = plain(edited, merged(file));
			if (isDecided(edited, file) && (clash == null || !clash.isText()
					? !LineMerge.same(merged, plan.files().get(file))
					: !Arrays.equals(of, is) &&
							LineMerge.merge(of, merged, is) == null)) {
				dropped.add(file);
			}
		}
		return dropped;
	}

	byte[] result(Clash clash) {
		return clash.result(name());
	}

	/** What was decided of file, where its hash is made, or null. */
	byte[] wrote(ProjectFiles edited, String file, byte[] theirs, String made)
			throws LibraryAdding.Refused {
		byte[] merged = begun && theirs != null
				? plain(edited, merged(file)) : null;
		merged = merged != null ? LineMerge.ended(merged, theirs) : null;
		return merged != null && LibraryThreeWay.hash(file, merged)
				.equals(made) ? merged : null;
	}

	// A file that has marks of its own, as a text about Git, keeps them.
	private boolean isSettled(String file, String yours, String theirs) {
		return Choice.TEXT.name().equals(choices.get(file)) ||
				hasMarks(yours) || hasMarks(theirs);
	}

	private static boolean hasMarks(String text) {
		Conflicts found = Conflicts.of(Text.of(text));
		return found.count() > 0 || found.left() > -1;
	}

	/**
	 * What the editor needs of the file at path, or null where that is none
	 * of an update that waits.
	 */
	public static Shown shown(ProjectStore files, ProjectPath path)
			throws LibraryAdding.Refused {
		ProjectPath copy = copyOf(path);
		HalfUpdate half = copy != null ? read(files, copy) : null;
		if (half == null) {
			return null;
		}
		String file = target(path).toString().substring(
				copy.toString().length() + 1);
		byte[] theirs = half.theirs().get(file);
		byte[] yours = bytes(files, half.yours(file));
		if (theirs == null || yours == null ||
				!path.equals(half.merged(file))) {
			return null;
		}
		ProjectPath next = null;
		for (String other : half.texts(files)) {
			byte[] of = bytes(files, half.yours(other));
			if (next == null && !other.equals(file) && half.clash(files, other,
					of, half.theirs().get(other)).open() > 0) {
				next = half.merged(other);
			}
		}
		String its = text(LineMerge.plain(theirs));
		byte[] base = half.base.get(file);
		return new Shown(base != null ? text(LineMerge.plain(base)) : "",
				text(yours), its, half.name(),
				LibraryAdding.version(half.source.value()),
				half.isSettled(file, text(yours), its), next);
	}

	/**
	 * Write what is not there yet, or not as clashes say; return the files
	 * that are others now. What is there and is not the app's stays, and
	 * nothing is begun. One made of the same file of the user stays too:
	 * clashes may be older than what was decided in it.
	 */
	public List<ProjectPath> write(ProjectStore files, List<Clash> clashes)
			throws LibraryAdding.Refused {
		if (!begun && !isFree(files)) {
			throw new LibraryAdding.Refused(at + " is not of the app; give " +
					"it another name");
		}
		List<ProjectPath> written = new ArrayList<>();
		try {
			if (!begun) {
				put(files, below(at, IGNORE), ALL);
				put(files, below(at, ZIP), zip());
			}
			List<String> over = texts(files);
			for (Clash clash : clashes) {
				if (!clash.isText()) {
					continue;
				}
				ProjectPath merged = merged(clash.file());
				byte[] yours = LineMerge.plain(clash.yours());
				if (over.remove(clash.file()) && files.exists(merged) &&
						Arrays.equals(yours, bytes(files,
								yours(clash.file())))) {
					continue;
				}
				if (put(files, merged, clash.merged())) {
					written.add(merged);
				}
				put(files, yours(clash.file()), yours);
			}
			// Those that only one side changed by now.
			for (String file : over) {
				if (!isDecided(files, file)) {
					put(files, merged(file), null);
					put(files, yours(file), null);
				}
			}
		} catch (LibraryAdding.Refused | OutOfMemoryError e) {
			if (!begun) {
				delete(files);
			}
			throw e;
		}
		begun = true;
		return written;
	}

	/** Say what becomes of the file of clash, or, for null, nothing yet. */
	public static void choose(ProjectStore files, ProjectPath copy,
			String file, byte[] yours, Choice choice)
			throws LibraryAdding.Refused {
		HalfUpdate half = read(files, copy);
		if (half == null) {
			throw new LibraryAdding.Refused(folder(copy) + " is gone");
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
		put(files, below(half.at, CHOICES), all.toString().getBytes(
				StandardCharsets.UTF_8));
	}

	/** Whether the marks left in the file at path belong to its text. */
	public static void settle(ProjectStore files, ProjectPath path,
			boolean settled) throws LibraryAdding.Refused {
		ProjectPath copy = copyOf(path);
		choose(files, copy, target(path).toString().substring(
				copy.toString().length() + 1), null,
				settled ? Choice.TEXT : null);
	}

	// Of a file that is another by now nothing was said.
	private static String said(Choice choice, byte[] yours) {
		return choice == Choice.TEXT ? choice.name() : choice + ":" +
				(yours != null ? LibraryThreeWay.hash("", yours) : "");
	}

	/** Take away what the app wrote; return it, to have it back. */
	Map<ProjectPath, byte[]> delete(ProjectStore files)
			throws LibraryAdding.Refused {
		Map<ProjectPath, byte[]> gone = new LinkedHashMap<>();
		List<ProjectPath> paths = new ArrayList<>();
		// Also one whose other half was not written any more.
		for (String file : theirs().keySet()) {
			paths.add(merged(file));
			paths.add(yours(file));
		}
		paths.add(below(at, CHOICES));
		paths.add(below(at, IGNORE));
		paths.add(below(at, ZIP));
		for (ProjectPath path : paths) {
			try {
				byte[] is = bytes(files, path);
				if (put(files, path, null)) {
					gone.put(path, is);
				}
			} catch (LibraryAdding.Refused e) {
				// It is still an update that waits, which can be given up.
				break;
			}
		}
		return gone;
	}

	/** Whether another update waits beside copy than gone was of. */
	static boolean isOther(ProjectStore files, ProjectPath copy,
			Map<ProjectPath, byte[]> gone) throws LibraryAdding.Refused {
		ProjectPath zip = below(folder(copy), ZIP);
		byte[] is = bytes(files, zip);
		// Part of its own is what an Undo that failed left.
		return is != null && !gone.isEmpty() && (gone.get(zip) == null ||
				!LibraryUpdate.begins(gone.get(zip), is));
	}

	/** Write what {@link #delete} took, the ZIP first. */
	static void restore(ProjectStore files, Map<ProjectPath, byte[]> gone)
			throws LibraryAdding.Refused {
		List<ProjectPath> paths = new ArrayList<>(gone.keySet());
		for (int i = paths.size(); i-- > 0; ) {
			put(files, paths.get(i), gone.get(paths.get(i)));
		}
	}

	/** Give up what waits beside copy. */
	public static void abort(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		HalfUpdate half = read(files, copy);
		if (half != null) {
			half.delete(files);
			if (waits(files, copy)) {
				throw new LibraryAdding.Refused(half.at +
						" cannot be deleted");
			}
		}
	}

	// Whether nothing is there, or what a kill left of the first two files.
	private boolean isFree(ProjectStore files) throws LibraryAdding.Refused {
		if (!(files.list(at) instanceof ProjectStore.Entries entries)) {
			return !files.exists(at);
		}
		for (ProjectStore.Entry entry : entries.entries()) {
			byte[] is = entry.folder() ? null
					: bytes(files, below(at, entry.name()));
			if (is == null || !(entry.name().equals(IGNORE)
					? LibraryUpdate.begins(ALL, is)
					: entry.name().equals(ZIP) && isOurs(is))) {
				return false;
			}
		}
		return true;
	}

	private static boolean isOurs(byte[] zip) {
		byte[] name = FIRST.getBytes(StandardCharsets.US_ASCII);
		return zip.length < NAME_AT + name.length
				? LibraryUpdate.begins(LOCAL, Arrays.copyOf(zip,
						Math.min(zip.length, LOCAL.length)))
				: Arrays.equals(name, Arrays.copyOfRange(zip, NAME_AT,
						NAME_AT + name.length));
	}

	private byte[] zip() throws LibraryAdding.Refused {
		Map<String, byte[]> all = new LinkedHashMap<>();
		all.put(FIRST, (was + "\n" + source.value() + "\n" + source.name() +
				"\n").getBytes(StandardCharsets.UTF_8));
		Map<String, byte[]> whole = new TreeMap<>();
		List<String> missing = new ArrayList<>();
		Sharing.add(source.files(), source.folder(), whole, missing,
				Integer.MAX_VALUE, null);
		String folder = source.folder() + "/";
		for (String path : whole.keySet()) {
			byte[] bytes = bytes(source.files(), ProjectPath.of(path));
			if (bytes == null) {
				throw new LibraryAdding.Refused(path + " cannot be read");
			}
			all.put("new/" + source.name() + "/" +
					path.substring(folder.length()), bytes);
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
			throw new LibraryAdding.Refused(e.getMessage());
		}
		return out.toByteArray();
	}

	// Whether it was not so before; null for no file.
	private static boolean put(ProjectStore files, ProjectPath path,
			byte[] bytes) throws LibraryAdding.Refused {
		if (Arrays.equals(bytes, bytes(files, path))) {
			return false;
		}
		String lib = path.toString();
		lib = lib.substring(0, ("/" + lib).lastIndexOf("/lib/.") + 3);
		LibraryUpdate.write(files, path, bytes, ProjectPath.of(lib),
				Set.of());
		return true;
	}

	private static byte[] plain(ProjectFiles files, ProjectPath path)
			throws LibraryAdding.Refused {
		return LineMerge.plain(bytes(files, path));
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
