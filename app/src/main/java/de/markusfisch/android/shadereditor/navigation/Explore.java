package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * Explore, two places that are built alike: the examples that come with
 * the app and what other people made. A place is data, a segment of the
 * level's path; the files of the examples keep their own paths, which
 * {@link #shown} puts into their place. The six subjects are the
 * examples' own folders, in the order of the README of their root (a test
 * keeps the two the same). An example is a folder with a main.frag two
 * levels down; there it is one shader that runs at a tap.
 */
public final class Explore {
	/** The key of the rows of the places; no file name holds its first character. */
	public static final String KEY = "\u0000explore";
	/** The segment of a level's path that is the examples. */
	public static final String EXAMPLES = "Examples";
	/** And the one that is what other people made. */
	public static final String COMMUNITY = "Community";
	/** The level below it of what is on the phone. */
	public static final String KEPT = "Kept";
	/** How many pictures a place shows: those of the first subjects. */
	public static final int PICTURES = 3;
	/** The subjects, in their order. */
	public static final List<String> SUBJECTS = List.of("Wallpapers",
			"Touch & tilt", "First steps", "Patterns", "3D", "Simulations");

	private Explore() {
	}

	/**
	 * The level the drawer starts at: Explore for somebody without a
	 * shader of their own, once the examples are known, else other.
	 */
	public static Level start(boolean first, String examples, Level other) {
		return first && examples != null ? Level.root(examples) : other;
	}

	/**
	 * Whether row is the row of a place, as {@link #block} and {@link
	 * #heading} make it, and so has its pictures. What a search finds in a
	 * place is keyed below that row and is none.
	 */
	public static boolean isLine(Row row) {
		return row.key().startsWith(KEY + "/") &&
				row.key().indexOf('/', KEY.length() + 1) < 0;
	}

	/** The place the path of a level lies in, or null. */
	public static String place(String path) {
		if (path == null) {
			return null;
		}
		int slash = path.indexOf('/');
		String first = slash < 0 ? path : path.substring(0, slash);
		return first.equals(EXAMPLES) || first.equals(COMMUNITY) ? first : null;
	}

	/** What of path lies below its place, "" for the place itself. */
	public static String below(String path) {
		String place = place(path);
		return place == null
				? path == null ? "" : path
				: path.length() == place.length()
				? ""
				: path.substring(place.length() + 1);
	}

	/**
	 * Level as it is shown: a level of the examples' files, as they are
	 * named in places and in levels kept by an older version, lies in
	 * their place.
	 */
	public static Level shown(Level level, String examples) {
		String path = level.path();
		return examples != null && examples.equals(level.key()) &&
				path != null && place(path) == null
				? Level.folder(examples, EXAMPLES + "/" + path)
				: level;
	}

	/**
	 * Where a shader of somebody else comes back to, kept as back. An
	 * older version kept the subject among the examples, which do not list
	 * it: it lies in that subject of Community. Else back where it lists
	 * it, or null.
	 */
	public static Level listsOthers(Level back, String examples) {
		if (back == null || examples == null ||
				!examples.equals(back.key())) {
			return back;
		}
		String path = shown(back, examples).path();
		if (COMMUNITY.equals(place(path))) {
			return back;
		}
		String subject = below(path);
		return SUBJECTS.contains(subject)
				? Level.folder(examples, COMMUNITY + "/" + subject)
				: null;
	}

	/**
	 * The heading of a place's results: its sign, name and line, which
	 * lead nowhere.
	 */
	public static Row heading(String place, String name, String line) {
		Row row = block(place, name, line, null, null, List.of());
		return new Row(row.key(), Row.Kind.OTHER, row.picture(), name, line,
				0, null, row.marks(), row.actions());
	}

	/**
	 * The row of a place: its name, what it is, at its end trailing or
	 * pictures, and where it leads.
	 *
	 * @param place   {@link #EXAMPLES}, {@link #COMMUNITY} or {@link #KEPT}
	 * @param root    the level it is a line of, or null while that is not
	 *                known (a tap waits for it)
	 * @param detail  what the place is
	 * @param trailing what stands at its end, or null
	 */
	public static Row block(String place, String name, String detail,
			String trailing, Level root, List<Row> pictures) {
		return new Row(KEY + "/" + place, Row.Kind.FOLDER, new Row.Picture(
				EXAMPLES.equals(place) ? Row.Picture.Icon.EXAMPLES
						: KEPT.equals(place) ? Row.Picture.Icon.KEPT
						: Row.Picture.Icon.COMMUNITY,
				null, 0, false, false, false, Row.Picture.Spoken.FOLDER,
				trailing, new Row.Inside(false, true, false, pictures)),
				name, detail, 0, root != null ? root.enter(place) : null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/**
	 * What a screen reader says of the line of a place, kind first where
	 * it leads somewhere: only what it has.
	 */
	public static List<String> spoken(String kind, Row row) {
		List<String> said = new ArrayList<>();
		for (String part : new String[]{kind, row.name(), row.detail(),
				row.picture().under()}) {
			if (part != null) {
				said.add(part);
			}
		}
		return said;
	}

	/** A row that stands for a picture that comes with the app. */
	public static Row picture(int resource) {
		return new Row("", Row.Kind.SHADER, Row.Picture.resource(resource), "",
				null, 0, null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/**
	 * The sections of the root of Explore or of one subject as the
	 * folders list them, with each example one shader called by its
	 * folder. They stand first; what else the level has follows. The root
	 * gets its subjects, in their order, under folders and, after them,
	 * all: every example once, by name.
	 *
	 * @param linked   the names the README of the level links: its examples
	 *                 stand in this order, before those it does not link
	 * @param all      the shaders read below the root, or null while
	 *                 they are not
	 * @param pictures kept pictures, by path of file
	 */
	public static List<Listing.Section> level(List<Listing.Section> sections,
			Collection<String> linked, boolean root, List<Contents.Entry> all,
			Map<String, byte[]> pictures, String folders, String every) {
		Map<String, Row> subjects = new HashMap<>();
		List<Row> examples = new ArrayList<>();
		List<Listing.Section> made = new ArrayList<>();
		for (Listing.Section section : sections) {
			List<Row> rest = new ArrayList<>();
			for (Row row : section.rows()) {
				if (isExample(row)) {
					examples.add(example(row, pictures));
				} else if (root && SUBJECTS.contains(row.key())) {
					subjects.put(row.key(), row);
				} else {
					rest.add(row);
				}
			}
			if (!rest.isEmpty()) {
				made.add(new Listing.Section(section.heading() == null
						? Listing.Section.LINE
						: section.heading(), rest));
			}
		}
		if (!examples.isEmpty()) {
			List<String> order = new ArrayList<>(linked);
			Collections.sort(examples, (a, b) -> Integer.compare(
					at(order, a.name()), at(order, b.name())));
			made.add(0, new Listing.Section(null, examples));
		}
		if (!root) {
			return made;
		}
		List<Row> folder = new ArrayList<>();
		for (String subject : SUBJECTS) {
			if (subjects.containsKey(subject)) {
				folder.add(subjects.get(subject));
			}
		}
		if (!folder.isEmpty()) {
			made.add(0, new Listing.Section(folders, folder));
		}
		List<Row> rows = new ArrayList<>();
		if (all == null) {
			rows = Latest.waiting();
		} else {
			for (Contents.Entry entry : all) {
				if (SUBJECTS.contains(entry.path().substring(0,
						Math.max(0, entry.path().indexOf('/'))))) {
					rows.add(Latest.row(entry, pictures.get(entry.path()),
							null));
				}
			}
		}
		made.add(Math.min(1, made.size()), new Listing.Section(every, -1, false,
				false, rows));
		return made;
	}

	private static int at(List<String> order, String name) {
		int at = order.indexOf(name);
		return at < 0 ? order.size() : at;
	}

	// A folder two levels down, in a subject: all of them are examples.
	private static boolean isExample(Row row) {
		int slash = row.key().indexOf('/');
		return row.kind() == Row.Kind.FOLDER && slash > 0 &&
				slash == row.key().lastIndexOf('/') &&
				SUBJECTS.contains(row.key().substring(0, slash));
	}

	private static Row example(Row folder, Map<String, byte[]> pictures) {
		String main = folder.key() + "/" + ProjectManifest.MAIN;
		byte[] png = pictures.get(main);
		Row.Inside inside = folder.picture().inside();
		if (png == null && inside != null && !inside.shown().isEmpty()) {
			png = inside.shown().get(0).picture().png();
		}
		return Latest.row(new Contents.Entry(main, false, 0), png, null);
	}
}
