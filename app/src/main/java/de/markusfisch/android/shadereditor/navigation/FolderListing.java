package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * The sections a level of a folder opened before lists, from what is
 * known of it, with nothing read and nothing kept: the sections the
 * folder's README gives it, then the rest (All files, or Other files
 * after a README's sections), in pages. Each row has its face, line,
 * marks and menu. A heading is shown only when a section stands above
 * it.
 */
public final class FolderListing {
	/** The words a listing says, in the user's language. */
	public interface Words {
		String allFiles();

		String otherFiles();

		String readmeOrders();

		String showMore();

		/** Like "%1$d of %2$d". */
		String shownOf();

		/** "Cannot be opened here · 2.1 MB". */
		String cannotOpen(long bytes);

		/** "Runs main.frag". */
		String runs(String entry);

		/** "Default shader". */
		String defaultShader();

		/** What the default shader's row says: "Tap to run it". */
		String defaultShaderLine();

		/** When a file was changed, from milliseconds since the epoch. */
		String changed(long time);

		/** The heading of unsaved text whose file is gone. */
		String notInFolder();
	}

	/** Whether a file of the folder can run, as far as it is known. */
	public interface Runs {
		OpenProject.Runs of(String key, String name);
	}

	/**
	 * What is known of a level: its reading, the pictures by path, the
	 * file the wallpaper shows, the manifest's line (what it runs or
	 * why not), the file that runs by the rule of SPEC 1 before it was
	 * built here, offered as the default shader, the README's
	 * sections, the files the running shader's last build read, whose
	 * passes show as passes, the file that runs, whether the
	 * folder can be changed, the paths of the folders read that can be
	 * changed ("" for the root) and of those whose files can be moved,
	 * the files with unsaved text, those of
	 * them another app changed or deleted, those of them whose file
	 * storage was last found not to hold, and the rows of other folders
	 * that stand among its own at the root: in place of the entry with
	 * the key, or beside the entries when there is none.
	 */
	public record Facts(Level level, Order order, Reading reading,
			Map<String, byte[]> pictures, String wallpaper,
			String manifestLine, String defaultShader,
			List<Readme.Section> readme,
			List<OpenProject.Used> used, String running,
			Runs runs, boolean writable, Set<String> writableFolders,
			Set<String> movableFolders,
			Set<String> unsaved, Set<String> outside, Set<String> gone,
			Set<String> failed, List<Row> mounts) {
		public Facts {
			mounts = level.path() == null ? mounts : List.of();
		}
	}

	private FolderListing() {
	}

	/**
	 * The sections of the level, as the class says; at the root first
	 * the files with unsaved text that no listing leads to, wherever
	 * they were, so that no unsaved text is out of reach.
	 */
	public static List<Listing.Section> sections(Facts facts, Words words) {
		List<Listing.Section> sections = new ArrayList<>();
		String level = facts.level().path();
		List<String> keys = unlisted(facts);
		if ((level == null || level.isEmpty()) && !keys.isEmpty()) {
			List<Row> rows = new ArrayList<>(keys.size());
			for (String key : keys) {
				String name = key.substring(key.lastIndexOf('/') + 1);
				rows.add(fileRow(facts, key,
						FileKind.hint(name, null) == FileKind.PICTURE
								? Row.Kind.IMAGE
								: Row.Kind.TEXT));
			}
			sections.add(new Listing.Section(words.notInFolder(),
					marked(rows, facts)));
		}
		if (facts.defaultShader() != null &&
				facts.pictures().get(facts.defaultShader()) == null) {
			// It was not built here yet, as it has no picture: what
			// would run comes first, also from a folder below, as a
			// manifest's "passes/main.frag", named by its path then.
			List<Row> named = facts.defaultShader().indexOf('/') < 0
					? files(facts, words, facts.reading().rowsNamed(
							facts.level(), List.of(facts.defaultShader())))
					: List.of(fileRow(facts, facts.defaultShader(),
							Row.Kind.TEXT));
			for (Row row : named) {
				sections.add(new Listing.Section(words.defaultShader(),
						List.of(withDetail(row, words.defaultShaderLine()))));
			}
		}
		// The entries the README takes leave the pages to the rest.
		Set<String> linked = new LinkedHashSet<>();
		for (Readme.Section section : facts.readme()) {
			for (Readme.Linked entry : section.entries()) {
				linked.add(entry.name());
			}
		}
		Reading reading = facts.reading();
		Map<String, Row> named = new HashMap<>();
		for (Row row : files(facts, words, reading.rowsNamed(facts.level(),
				new ArrayList<>(linked)))) {
			named.put(row.name(), row);
		}
		// What the README links that is not there stays in the pages.
		Set<String> taken = new HashSet<>(named.keySet());
		List<Row> rest = new ArrayList<>(files(facts, words, reading.rows(
				facts.level(), words.showMore(), words.shownOf(),
				facts.order(), taken)));
		mount(rest, named.values(), facts);
		List<Row> untitled = new ArrayList<>();
		List<Listing.Section> described = new ArrayList<>();
		for (Readme.Section section : facts.readme()) {
			List<Row> rows = new ArrayList<>();
			for (Readme.Linked entry : section.entries()) {
				Row row = named.get(entry.name());
				if (row != null) {
					rows.add(entry.line() != null
							? withDetail(row, entry.line())
							: Readme.is(row.name())
							? withDetail(row, words.readmeOrders())
							: row);
				}
			}
			if (rows.isEmpty()) {
				continue;
			} else if (section.heading() != null) {
				described.add(new Listing.Section(section.heading(), rows));
			} else {
				untitled.addAll(rows);
			}
		}
		if (!described.isEmpty() || !untitled.isEmpty()) {
			// The README says that it orders the list.
			rest = ordering(rest, words);
		}
		// Links before the first heading: first, when nothing stands
		// above them; else at the start of the rest, which has a heading.
		if (!untitled.isEmpty() && sections.isEmpty()) {
			sections.add(new Listing.Section(null, untitled));
		} else {
			rest.addAll(0, untitled);
		}
		sections.addAll(described);
		if (!rest.isEmpty() || sections.isEmpty()) {
			sections.add(new Listing.Section(sections.isEmpty()
					? null
					: !described.isEmpty() || !untitled.isEmpty()
					? words.otherFiles()
					: words.allFiles(), rest));
		}
		return sections;
	}

	// The rows of files of the folder with their faces, lines, marks and
	// menus.
	private static List<Row> files(Facts facts, Words words,
			List<Row> rows) {
		Map<String, Long> sizes = new HashMap<>();
		for (Reading.Entry entry : facts.reading().entries()) {
			sizes.put(entry.name(), entry.size());
		}
		Set<String> passes = passes(facts.used());
		List<Row> dressed = new ArrayList<>(rows.size());
		Map<String, OpenProject.Runs> runs = new HashMap<>();
		for (Row row : rows) {
			if (row.kind() == Row.Kind.MORE) {
				dressed.add(row);
				continue;
			}
			byte[] picture = facts.pictures().get(row.key());
			if (row.kind() == Row.Kind.FOLDER) {
				dressed.add(dressed(row, picture, false, false,
						words.changed(row.changed())));
				continue;
			}
			OpenProject.Runs known = facts.runs().of(row.key(), row.name());
			if (known != null) {
				runs.put(row.key(), known);
			}
			Long size = sizes.get(row.name());
			// An image's line is its format and size, once read.
			String detail = row.kind() == Row.Kind.IMAGE
					? null
					: row.kind() == Row.Kind.OTHER
					? words.cannotOpen(size != null ? size : 0)
					: facts.manifestLine() != null &&
					row.key().equals(ProjectManifest.FILE.toString())
					? facts.manifestLine()
					: words.changed(row.changed());
			dressed.add(dressed(row, picture, passes.contains(row.key()),
					row.key().equals(facts.wallpaper()), detail));
		}
		List<Row> offered = marked(FileActions.of(dressed, facts.running(),
				runs, facts.writable(), facts.movableFolders().contains(
						facts.level().path() != null
								? facts.level().path()
								: "")), facts);
		for (Row mount : facts.mounts()) {
			for (int i = 0; i < offered.size(); ++i) {
				Row row = offered.get(i);
				if (row.key().equals(mount.key())) {
					offered.set(i, new Row(mount.key(), mount.kind(),
							mount.picture(), mount.name(), mount.detail(),
							row.changed(), mount.enters(), mount.marks(),
							mount.actions()));
				}
			}
		}
		return offered;
	}

	// Adds the rows of other folders that stand for no entry to the rest,
	// ordered with it; the row that shows more stays the last.
	private static void mount(List<Row> rest, Collection<Row> named,
			Facts facts) {
		List<Row> listed = new ArrayList<>(named);
		listed.addAll(rest);
		Set<String> keys = new HashSet<>();
		for (Row row : listed) {
			keys.add(row.key());
		}
		int last = rest.size() - 1;
		Row more = last > -1 && rest.get(last).kind() == Row.Kind.MORE
				? rest.remove(last)
				: null;
		for (Row mount : facts.mounts()) {
			if (keys.add(mount.key())) {
				rest.add(mount);
			}
		}
		List<Row> sorted = facts.order().sort(rest);
		rest.clear();
		rest.addAll(sorted);
		if (more != null) {
			rest.add(more);
		}
	}

	// The files with unsaved text that are gone, and those in a folder
	// whose row leads into another one's level.
	private static List<String> unlisted(Facts facts) {
		Set<String> unlisted = new HashSet<>(facts.gone());
		for (Row mount : facts.mounts()) {
			for (String path : facts.unsaved()) {
				if (path.startsWith(mount.key() + "/")) {
					unlisted.add(path);
				}
			}
		}
		List<String> sorted = new ArrayList<>(unlisted);
		Collections.sort(sorted);
		return sorted;
	}

	private static List<Row> marked(List<Row> rows, Facts facts) {
		return FileMarks.failed(FileMarks.outside(FileMarks.unsaved(rows,
				facts.unsaved()), facts.outside()), facts.failed());
	}

	// The row with its face, its line and the mark of the wallpaper's file.
	static Row dressed(Row row, byte[] picture, boolean pass,
			boolean wallpaper, String detail) {
		Set<Row.Mark> marks = EnumSet.noneOf(Row.Mark.class);
		marks.addAll(row.marks());
		if (wallpaper) {
			marks.add(Row.Mark.WALLPAPER);
		}
		return new Row(row.key(), row.kind(), pass
				? Face.of(Face.Of.PASS, row.name(), picture, true)
				: Face.of(row.kind(), row.name(), picture), row.name(),
				detail, row.changed(), row.enters(), marks, row.actions());
	}

	/** The files of used that are passes of what runs, by their paths. */
	public static Set<String> passes(List<OpenProject.Used> used) {
		Set<String> passes = new HashSet<>();
		for (OpenProject.Used file : used) {
			if (isPass(file.role())) {
				passes.add(file.path().toString());
			}
		}
		return passes;
	}

	private static boolean isPass(FileRole role) {
		return role != null && (role.kind() == FileRole.Kind.PASS ||
				role.kind() == FileRole.Kind.FIRST_FRAME);
	}

	// The row of the file at key, a path from the root, shown at a level
	// that may not be its folder, named by that path: its face, and its
	// menu as in its own folder, with changes only where that folder was
	// read and can be changed.
	private static Row fileRow(Facts facts, String key, Row.Kind kind) {
		int slash = key.lastIndexOf('/');
		String name = key.substring(slash + 1);
		Row row = new Row(key, kind, Face.of(kind, name,
				facts.pictures().get(key)), key, null, 0,
				null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
		Map<String, OpenProject.Runs> runs = new HashMap<>();
		OpenProject.Runs known = facts.runs().of(key, name);
		if (known != null) {
			runs.put(key, known);
		}
		String folder = slash > -1 ? key.substring(0, slash) : "";
		return FileActions.of(List.of(row), facts.running(), runs,
				facts.writableFolders().contains(folder),
				facts.movableFolders().contains(folder)).get(0);
	}

	// The rows, a README among them saying that it orders the list.
	private static List<Row> ordering(List<Row> rows, Words words) {
		List<Row> said = new ArrayList<>(rows.size());
		for (Row row : rows) {
			said.add(Readme.is(row.name())
					? withDetail(row, words.readmeOrders())
					: row);
		}
		return said;
	}

	private static Row withDetail(Row row, String detail) {
		return new Row(row.key(), row.kind(), row.picture(), row.name(),
				detail, row.changed(), row.enters(), row.marks(),
				row.actions());
	}
}
