package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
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
 * folder's README names, then the rest as one list in one order, in
 * pages: the main shader, folders and shaders mixed, and whatever is
 * neither. Each row has its face, line, marks and menu.
 */
public final class FolderListing {
	/** The words a listing says, in the user's language. */
	public interface Words extends Latest.Words {
		/** The heading of what was changed last. */
		String recent();

		/** At its end: "All 39", the level of all shaders. */
		String allLink(int count);

		String showMore();

		/** Like "%1$d of %2$d". */
		String shownOf();

		/** "Cannot be opened here · 2.1 MB". */
		String cannotOpen(long bytes);

		/** "Runs main.frag". */
		String runs(String entry);

		/** When a file was changed, from milliseconds since the epoch. */
		String changed(long time);

		/** The heading of unsaved text whose file is gone. */
		String notInFolder();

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

		/** The line of the shader a folder runs. */
		String mainShader();
	}

	/** Whether a file of the folder can run, as far as it is known. */
	public interface Runs {
		OpenProject.Runs of(String key, String name);
	}

	/**
	 * What is known of a level: its reading, the pictures by path, the
	 * file the wallpaper shows, the manifest's line (what it runs or
	 * why not), the shader the manifest names, by its path, or null
	 * where that is main.frag if it is there, the README's sections, the
	 * files the running shader's last build read, whose passes show as
	 * passes, the file that runs, whether the folder can be changed, the paths of the folders read that can be
	 * changed ("" for the root) and of those whose files can be moved,
	 * the files with unsaved text, those of
	 * them another app changed or deleted, those of them whose file
	 * storage was last found not to hold, and the rows of other folders
	 * at the root: mounts above everything, places among its own folders;
	 * and what its folders hold, or null where nothing is read of a
	 * folder before it is entered.
	 */
	public record Facts(Level level, Order order, Reading reading,
			Map<String, byte[]> pictures, String wallpaper,
			String manifestLine, String entry,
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
		// Only a heading gives a place: what stands under one leaves the
		// list to the rest.
		Set<String> linked = new LinkedHashSet<>();
		for (Readme.Section section : facts.readme()) {
			if (section.heading() != null) {
				for (Readme.Linked entry : section.entries()) {
					linked.add(entry.name());
				}
			}
		}
		Reading reading = timed(facts);
		Map<String, Row> named = new HashMap<>();
		for (Row row : files(facts, words, reading.rowsNamed(facts.level(),
				new ArrayList<>(linked)))) {
			named.put(row.name(), row);
		}
		for (Readme.Section section : facts.readme()) {
			List<Row> rows = new ArrayList<>();
			for (Readme.Linked entry : section.entries()) {
				Row row = section.heading() != null
						? named.get(entry.name())
						: null;
				if (row != null) {
					rows.add(row);
				}
			}
			if (!rows.isEmpty()) {
				sections.add(new Listing.Section(section.heading(),
						rows.size(), false, false, rows));
			}
		}
		List<Row> rest = rest(facts, words, reading, named.keySet());
		Listing.Section recent = recent(facts, words);
		if (recent != null) {
			sections.add(0, recent);
		}
		if (!facts.mounts().isEmpty()) {
			// Above everything: the places of Explore.
			sections.add(0, Listing.Section.listed(words.explore(),
					facts.mounts()));
		}
		if (!rest.isEmpty()) {
			// One alone has no order, nor has the main shader.
			int free = rest.size() - (isMain(rest.get(0), main(facts)) ? 1 : 0);
			sections.add(new Listing.Section(sections.isEmpty()
					? null
					: Listing.Section.LINE, -1, free > 1, false, rest));
		}
		return sections;
	}

	// The one list: the main shader, then the rest without those taken,
	// what was opened from elsewhere among the folders.
	private static List<Row> rest(Facts facts, Words words, Reading reading,
			Set<String> taken) {
		String main = main(facts);
		int slash = main != null ? main.lastIndexOf('/') : -1;
		String level = facts.level().path();
		boolean below = main != null && !main.substring(0, Math.max(0, slash))
				.equals(level != null ? level : "");
		List<Row> rows = files(facts, words, reading.rows(facts.level(),
				words.showMore(), words.shownOf(), facts.order(),
				main == null || below ? null : main.substring(slash + 1),
				taken));
		for (Row place : facts.places()) {
			facts.order().insert(rows, inFrame(place), main);
		}
		if (below) {
			// As a manifest's "passes/main.frag", named by its path.
			rows.add(0, withDetail(fileRow(facts, main, Row.Kind.TEXT),
					words.mainShader()));
		}
		return rows;
	}

	// The shader the folder runs, by its path from the root, or null. Not
	// on the first level, where a main.frag is one shader of many.
	private static String main(Facts facts) {
		if (!facts.mounts().isEmpty()) {
			return null;
		} else if (facts.entry() != null) {
			return facts.entry();
		}
		for (Reading.Entry entry : facts.reading().entries()) {
			if (!entry.folder() && Order.isMain(entry.name())) {
				String level = facts.level().path();
				return level == null ? entry.name()
						: level + "/" + entry.name();
			}
		}
		return null;
	}

	private static boolean isMain(Row row, String main) {
		return row.key().equals(main);
	}

	// The reading with each folder as new as the newest file in it.
	private static Reading timed(Facts facts) {
		if (facts.holdings() == null) {
			return facts.reading();
		}
		String level = facts.level().path();
		Map<String, Long> times = new HashMap<>();
		for (Reading.Entry entry : facts.reading().entries()) {
			if (entry.folder()) {
				times.put(entry.name(), facts.holdings().changed(
						level == null ? entry.name()
								: level + "/" + entry.name(),
						entry.modified()));
			}
		}
		return facts.reading().with(times);
	}

	// A folder of which nothing is read before it is entered, in the frame
	// every folder has.
	private static Row inFrame(Row row) {
		return new Row(row.key(), row.kind(), row.picture().with(
				row.detail(), new Row.Inside(true, true, false, List.of())),
				row.name(), row.detail(), row.changed(), row.enters(),
				row.marks(), row.actions());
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
		return latest.inFolder()
				? new Listing.Section(words.recent(), -1, false, false,
				dress(facts, latest.firstRows(holdings.pictures(), words)),
				words.allLink(latest.all().size()))
				: null;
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

	// The rows of files of the folder with their faces, lines, marks and
	// menus.
	private static List<Row> files(Facts facts, Words words,
			List<Row> rows) {
		Map<String, Long> sizes = new HashMap<>();
		for (Reading.Entry entry : facts.reading().entries()) {
			sizes.put(entry.name(), entry.size());
		}
		Set<String> passes = passes(facts.used());
		String main = main(facts);
		Map<String, String> lines = new HashMap<>();
		for (Readme.Section section : facts.readme()) {
			for (Readme.Linked entry : section.entries()) {
				if (entry.line() != null) {
					lines.put(entry.name(), entry.line());
				}
			}
		}
		List<Row> dressed = new ArrayList<>(rows.size());
		Map<String, OpenProject.Runs> runs = new HashMap<>();
		for (Row row : rows) {
			if (row.kind() == Row.Kind.MORE) {
				dressed.add(row);
				continue;
			}
			byte[] picture = facts.pictures().get(row.key());
			if (row.kind() == Row.Kind.FOLDER) {
				dressed.add(said(folder(facts, words, row, picture), lines));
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
			dressed.add(said(withDetail(row, isMain(row, main)
					? words.mainShader()
					: detail), lines));
		}
		return marked(FileActions.of(dressed, facts.running(),
				runs, facts.writable(), facts.movableFolders().contains(
						facts.level().path() != null
								? facts.level().path()
								: "")), facts);
	}

	// A folder says the day it was changed where that orders the list, else
	// what it holds; a library that it is one.
	private static Row folder(Facts facts, Words words, Row row,
			byte[] picture) {
		Row folder = facts.holdings() != null
				? facts.holdings().row(row, picture, words)
				: inFrame(dressed(row, picture, false, false, null));
		String day = facts.order() == Order.CHANGED ||
				facts.holdings() == null
				? words.changed(row.changed())
				: null;
		return day != null &&
				folder.picture().icon() != Row.Picture.Icon.LIBRARY
				? withDetail(folder, day)
				: folder;
	}

	// The row, with the line the README gives it.
	private static Row said(Row row, Map<String, String> lines) {
		String line = lines.get(row.name());
		return line != null ? withDetail(row, line) : row;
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

	// A tile says it under its name, too.
	private static Row withDetail(Row row, String detail) {
		Row.Picture face = row.picture();
		return new Row(row.key(), row.kind(), row.group() != Row.Group.FILE
				? face.with(detail, face.inside())
				: face, row.name(), detail, row.changed(), row.enters(),
				row.marks(), row.actions());
	}
}
