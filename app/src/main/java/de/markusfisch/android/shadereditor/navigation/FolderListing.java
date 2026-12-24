package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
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
 * folder's README gives it, then the rest in pages: the folders, the
 * shaders and whatever is neither. Each row has its face, line, marks
 * and menu.
 */
public final class FolderListing {
	/** The words a listing says, in the user's language. */
	public interface Words extends Latest.Words {
		/** The heading of what was changed last. */
		String recent();

		/** At its end: "All 39", the level of all shaders. */
		String allLink(int count);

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

		/** The folders of the first level. */
		String myFolders();

		/** Its shaders beside them. */
		String inNoFolder();

		/** Its shaders where there is no folder. */
		String myShaders();

		/** The folders of any other level. */
		String folders();

		/** And its shaders. */
		String shaders();

		/** The line of a folder: "14 shaders", those below it too. */
		String holdsShaders(int count);

		/** The heading over the places of Explore. */
		String explore();

		/** "7 files", of one shader, or where there is no shader. */
		String holdsFiles(int count);

		/** The line of a folder that is a library, whatever it holds. */
		String library();

		/** Of one without a file. */
		String holdsNothing();

		/** The line of the main.frag of a folder that is one shader. */
		String mainShader();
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
	 * at the root: mounts above everything, places after its own folders;
	 * and what its folders hold, or null where nothing is read of a
	 * folder before it is entered.
	 */
	public record Facts(Level level, Order order, Reading reading,
			Map<String, byte[]> pictures, String wallpaper,
			String manifestLine, String defaultShader,
			List<Readme.Section> readme,
			List<OpenProject.Used> used, String running,
			Runs runs, boolean writable, Set<String> writableFolders,
			Set<String> movableFolders,
			Set<String> unsaved, Set<String> outside, Set<String> gone,
			Set<String> failed, List<Row> mounts, List<Row> places,
			Holdings holdings) {
		public Facts {
			mounts = level.path() == null ? mounts : List.of();
			places = level.path() == null ? places : List.of();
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
		List<String> keys = new ArrayList<>(facts.gone());
		Collections.sort(keys);
		if ((level == null || level.isEmpty()) && !keys.isEmpty()) {
			List<Row> rows = new ArrayList<>(keys.size());
			for (String key : keys) {
				String name = key.substring(key.lastIndexOf('/') + 1);
				rows.add(fileRow(facts, key,
						FileKind.hint(name, null) == FileKind.PICTURE
								? Row.Kind.IMAGE
								: Row.Kind.TEXT));
			}
			sections.add(Listing.Section.listed(words.notInFolder(),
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
				sections.add(Listing.Section.listed(words.defaultShader(),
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
			// By the name of the file, whatever a folder is called.
			named.put(row.key().substring(row.key().lastIndexOf('/') + 1),
					row);
		}
		// A folder that is one shader shows it first, whatever the order.
		boolean one = isOneShader(facts);
		// What the README links that is not there stays in the pages, and
		// its other languages are no files beside it.
		Set<String> taken = new HashSet<>(named.keySet());
		Set<String> orderers = new HashSet<>(readmes(facts, words, taken));
		List<Row> rest = files(facts, words, reading.rows(
				facts.level(), words.showMore(), words.shownOf(),
				one ? Order.MAIN_FIRST : facts.order(), taken));
		List<Row> untitled = new ArrayList<>();
		List<Listing.Section> described = new ArrayList<>();
		for (Readme.Section section : facts.readme()) {
			List<Row> rows = new ArrayList<>();
			for (Readme.Linked entry : section.entries()) {
				Row row = named.get(entry.name());
				if (row != null) {
					rows.add(entry.line() != null
							? row.says(entry.line())
							: orderers.contains(row.name())
							? withDetail(row, words.readmeOrders())
							: row);
				}
			}
			if (rows.isEmpty()) {
				continue;
			} else if (section.heading() != null) {
				described.add(section(section.heading(), rows.size(), false,
						rows));
			} else {
				untitled.addAll(rows);
			}
		}
		boolean orders = !described.isEmpty() || !untitled.isEmpty();
		if (orders) {
			// The README says that it orders the list.
			rest = ordering(rest, orderers, words);
		}
		// Links before the first heading: first, when nothing stands
		// above them; else under a heading of their own.
		if (!untitled.isEmpty()) {
			sections.add(sections.isEmpty()
					? new Listing.Section(null, untitled)
					: section(words.otherFiles(), untitled.size(), false,
							untitled));
		}
		sections.addAll(described);
		List<Listing.Section> groups = groups(facts, words, rest,
				reading.counts(taken), !one, orders
						? words.otherFiles()
						: words.allFiles());
		sections.addAll(one && sections.isEmpty() && !leadsOn(rest)
				? List.of(together(groups))
				: groups);
		Listing.Section recent = recent(facts, words);
		if (recent != null) {
			sections.add(0, recent);
		}
		if (!facts.mounts().isEmpty()) {
			// Above everything: the places of Explore.
			sections.add(0, Listing.Section.listed(words.explore(),
					facts.mounts()));
		}
		return sections;
	}

	// What was changed last, wherever it lies, under the other folders'
	// rows of the first level: only where a folder holds a shader. Until
	// that is read its place is kept for it, if there is a folder.
	private static Listing.Section recent(Facts facts, Words words) {
		Holdings holdings = facts.holdings();
		if (holdings == null || facts.mounts().isEmpty()) {
			return null;
		}
		Latest latest = holdings.latest();
		if (latest == null) {
			for (Reading.Entry entry : facts.reading().entries()) {
				if (entry.folder()) {
					return new Listing.Section(words.recent(),
							Latest.waiting());
				}
			}
			return null;
		}
		if (holdings.opened().isEmpty() && !latest.inFolder()) {
			return null;
		}
		List<Row> rows = new ArrayList<>();
		Map<String, byte[]> pictures = holdings.pictures();
		Map<String, Contents.Entry> mine = new HashMap<>();
		for (Contents.Entry entry : latest.all()) {
			mine.put(entry.path(), entry);
		}
		List<LastOpened> order = LastOpened.order(holdings.opened(),
				latest.all(), "");
		for (LastOpened one : order.subList(0,
				Math.min(Latest.FIRST, order.size()))) {
			if (one.from() == null) {
				Contents.Entry entry = mine.get(one.path());
				byte[] png = pictures.get(one.path());
				rows.addAll(dress(facts, List.of(Latest.row(entry,
						png != null ? png : one.png(),
						Latest.line(entry, null, words)))));
			} else {
				Contents.Entry entry = new Contents.Entry(one.path(), false,
						0);
				Row row = Latest.row(entry, one.png(),
						words.in(one.from()));
				// What was opened ran: a shader, however it is named.
				rows.add(new Row(one.rowKey(), Row.Kind.SHADER, row.picture(),
						one.name() != null ? one.name() : row.name(),
						row.detail(), 0, null, row.marks(), row.actions()));
			}
		}
		return rows.isEmpty()
				? null
				: new Listing.Section(words.recent(), -1, false, false, rows,
				latest.all().isEmpty()
						? null
						: words.allLink(latest.all().size()));
	}

	/**
	 * The rows of Recent and All shaders dressed as those of the folder
	 * the shader lies in: its menu (that of its own folder, where that
	 * can be changed; a folder with parts, called by its folder, only
	 * runs), the mark of the wallpaper, unsaved text, a change by another
	 * app, and the warning of one that failed to build.
	 */
	public static List<Row> dress(Facts facts, List<Row> rows) {
		List<Row> dressed = new ArrayList<>(rows.size());
		Holdings holdings = facts.holdings();
		for (Row row : rows) {
			if (row.kind() == Row.Kind.MORE || row.key().isEmpty()) {
				dressed.add(row);
				continue;
			}
			int slash = row.key().lastIndexOf('/');
			String folder = slash < 0 ? "" : row.key().substring(0, slash);
			String file = row.key().substring(slash + 1);
			OpenProject.Runs known = facts.runs().of(row.key(), file);
			Row offered = FileActions.of(List.of(row), facts.running(),
					known != null ? Map.of(row.key(), known) : Map.of(),
					facts.writableFolders().contains(folder) ||
							holdings != null && holdings.writes(folder),
					facts.movableFolders().contains(folder) ||
							holdings != null && holdings.moves(folder)).get(0);
			Set<Row.Action> actions = offered.actions();
			if (slash > 0 && Order.isMain(file)) {
				// Of its folder's actions only Run: Rename would be of main.frag.
				actions = EnumSet.noneOf(Row.Action.class);
				if (offered.actions().contains(Row.Action.RUN)) {
					actions.add(Row.Action.RUN);
				}
			}
			Set<Row.Mark> marks = EnumSet.noneOf(Row.Mark.class);
			marks.addAll(row.marks());
			if (row.key().equals(facts.wallpaper())) {
				marks.add(Row.Mark.WALLPAPER);
			}
			dressed.add(new Row(row.key(), row.kind(), row.picture(),
					row.name(), row.detail(), row.changed(), row.enters(),
					marks, actions));
		}
		return marked(dressed, facts);
	}

	// Not the first level, where a main.frag is one shader of many.
	private static boolean isOneShader(Facts facts) {
		for (Reading.Entry entry : facts.reading().entries()) {
			if (!entry.folder() && Order.isMain(entry.name())) {
				return facts.mounts().isEmpty();
			}
		}
		return false;
	}

	// Whether a folder among rows has a picture, as one with a shader of
	// its own has.
	private static boolean leadsOn(List<Row> rows) {
		for (Row row : rows) {
			if (row.kind() == Row.Kind.FOLDER && Tiles.is(row)) {
				return true;
			}
		}
		return false;
	}

	// One shader and its parts, without a heading: the shaders, then the
	// folders, which hold only parts, then the files.
	private static Listing.Section together(List<Listing.Section> groups) {
		List<Row> rows = new ArrayList<>();
		int shaders = 0;
		for (Listing.Section group : groups) {
			for (Row row : group.rows()) {
				if (row.group() == Row.Group.SHADER) {
					rows.add(shaders++, row);
				} else {
					rows.add(row);
				}
			}
		}
		return new Listing.Section(null, rows);
	}

	// The rest, in order, by what it is. The order is chosen at the
	// shaders, and at the files only where there is no shader; files
	// under shaders need no heading to be told from them.
	private static List<Listing.Section> groups(Facts facts, Words words,
			List<Row> rest, Map<Row.Group, Integer> counts, boolean ordered,
			String files) {
		Map<Row.Group, List<Row>> groups = new EnumMap<>(Row.Group.class);
		for (Row.Group group : Row.Group.values()) {
			groups.put(group, new ArrayList<>());
		}
		Row more = null;
		for (Row row : rest) {
			if (row.kind() == Row.Kind.MORE) {
				more = row;
			} else {
				groups.get(row.group()).add(row);
			}
		}
		// What was opened from elsewhere, after the user's own.
		List<Row> folders = groups.get(Row.Group.FOLDER);
		folders.addAll(facts.places());
		List<Row> shaders = groups.get(Row.Group.SHADER);
		// Only the first level leads to folders of others.
		boolean first = !facts.mounts().isEmpty();
		List<Listing.Section> sections = new ArrayList<>();
		if (!folders.isEmpty()) {
			sections.add(section(first ? words.myFolders() : words.folders(),
					counts.get(Row.Group.FOLDER) + facts.places().size(),
					false, folders));
		}
		if (!shaders.isEmpty()) {
			sections.add(section(!first
					? words.shaders()
					: folders.isEmpty()
					? words.myShaders()
					: words.inNoFolder(), counts.get(Row.Group.SHADER),
					ordered, shaders));
		}
		List<Row> others = groups.get(Row.Group.FILE);
		if (!others.isEmpty()) {
			sections.add(shaders.isEmpty()
					? section(files, counts.get(Row.Group.FILE), ordered,
							others)
					: new Listing.Section(null, others));
		}
		if (more != null) {
			sections.get(sections.size() - 1).rows().add(more);
		}
		return sections;
	}

	private static Listing.Section section(String heading, int count,
			boolean ordered, List<Row> rows) {
		return new Listing.Section(heading, count, ordered, false, rows);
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
		boolean one = isOneShader(facts);
		List<Row> dressed = new ArrayList<>(rows.size());
		Map<String, OpenProject.Runs> runs = new HashMap<>();
		for (Row row : rows) {
			if (row.kind() == Row.Kind.MORE) {
				dressed.add(row);
				continue;
			}
			byte[] picture = facts.pictures().get(row.key());
			if (row.kind() == Row.Kind.FOLDER) {
				dressed.add(facts.holdings() != null
						? facts.holdings().row(row, picture, one, words)
						: dressed(row, picture, false, false,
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
			row = dressed(row, picture, passes.contains(row.key()),
					row.key().equals(facts.wallpaper()), detail);
			dressed.add(one && Order.isMain(row.name())
					? withDetail(row, words.mainShader())
					: row);
		}
		return marked(FileActions.of(dressed, facts.running(),
				runs, facts.writable(), facts.movableFolders().contains(
						facts.level().path() != null
								? facts.level().path()
								: "")), facts);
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

	// The files that are the README here. Beside one without a language
	// its translations are taken: its row stands for them. One with
	// unsaved text stays, as no other row would say so.
	private static List<String> readmes(Facts facts, Words words,
			Set<String> taken) {
		List<String> files = new ArrayList<>();
		for (Reading.Entry entry : facts.reading().entries()) {
			if (!entry.folder() && Readme.is(entry.name())) {
				files.add(entry.name());
			}
		}
		List<String> readmes = Readme.of(files, words.locale());
		if (!readmes.isEmpty() &&
				Readme.isPlain(readmes.get(readmes.size() - 1))) {
			String folder = facts.level().path();
			for (String file : files) {
				if (!Readme.isPlain(file) && !facts.unsaved().contains(
						folder != null ? folder + "/" + file : file)) {
					taken.add(file);
				}
			}
		}
		return readmes;
	}

	// The rows, a README among them saying that it orders the list.
	private static List<Row> ordering(List<Row> rows, Set<String> orderers,
			Words words) {
		List<Row> said = new ArrayList<>(rows.size());
		for (Row row : rows) {
			said.add(orderers.contains(row.name())
					? withDetail(row, words.readmeOrders())
					: row);
		}
		return said;
	}

	// A tile says it under its name, if it says anything there.
	private static Row withDetail(Row row, String detail) {
		Row.Picture face = row.picture();
		return new Row(row.key(), row.kind(), face.under() != null ||
				Order.isMain(row.name())
				? face.with(detail, face.inside())
				: face, row.name(), detail, row.changed(), row.enters(),
				row.marks(), row.actions());
	}
}
