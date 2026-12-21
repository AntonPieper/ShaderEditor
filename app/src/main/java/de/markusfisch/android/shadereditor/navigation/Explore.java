package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * Explore, what comes with the app: the block on the first level that
 * leads into it, and how its levels list the examples. The six subjects
 * are the examples' own folders, in the order of the README of their
 * root (a test keeps the two the same). An example is a folder with a
 * main.frag two levels down; there it is one shader that runs at a tap.
 */
public final class Explore {
	/** The key of the line of the block; no file name holds its first character. */
	public static final String KEY = "\u0000explore";
	/** How many pictures the line shows: those of the first subjects. */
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

	/** Whether row is the line of the block. */
	public static boolean isLine(Row row) {
		return KEY.equals(row.key());
	}

	/**
	 * The one row of the block: where it leads, root, or null while that
	 * is not known (a tap waits for it); it shows pictures, which come
	 * with the app, so nothing is read for them. The subjects under it
	 * are {@link #SUBJECTS}, each below root.
	 */
	public static Row block(String name, Level root,
			List<Integer> pictures) {
		List<Row> shown = new ArrayList<>();
		for (int resource : pictures) {
			shown.add(new Row("", Row.Kind.SHADER,
					Row.Picture.resource(resource), "", null, 0, null,
					EnumSet.noneOf(Row.Mark.class),
					EnumSet.noneOf(Row.Action.class)));
		}
		return new Row(KEY, Row.Kind.FOLDER, new Row.Picture(
				Row.Picture.Icon.FOLDER, null, 0, false, false, false,
				Row.Picture.Spoken.FOLDER, null,
				new Row.Inside(false, true, false, shown)), name, null, 0,
				root, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/**
	 * What stands under the path of the level at path of the examples: the
	 * hint at the root where the person has no shader yet, "example" in
	 * the folder of one, where another place says who made it, else null.
	 */
	public static String under(String path, String hint, String example) {
		int slash = path.indexOf('/');
		return path.isEmpty()
				? hint
				: slash > 0 && SUBJECTS.contains(path.substring(0, slash))
				? example
				: null;
	}

	/**
	 * The sections of the root of Explore or of one subject as the
	 * folders list them, with each example one shader called by its
	 * folder, saying example under its name. The root gets its subjects
	 * under folders and, after them, all: every example once, by name,
	 * the files they share (lib, textures) at the end.
	 *
	 * @param all      the shaders read below the root, or null while
	 *                 they are not
	 * @param pictures kept pictures, by path of file
	 */
	public static List<Listing.Section> level(List<Listing.Section> sections,
			boolean root, List<Contents.Entry> all,
			Map<String, byte[]> pictures, String folders, String every,
			String example) {
		List<Listing.Section> made = new ArrayList<>();
		for (Listing.Section section : sections) {
			List<Row> rows = new ArrayList<>();
			for (Row row : section.rows()) {
				rows.add(isExample(row) ? example(row, pictures, example)
						: row);
			}
			made.add(new Listing.Section(section.heading(), section.count(),
					section.ordered(), section.listed(), rows,
					section.link()));
		}
		if (!root) {
			return made;
		}
		if (!made.isEmpty() && made.get(0).heading() == null) {
			Listing.Section subjects = made.get(0);
			made.set(0, new Listing.Section(folders, -1, false, false,
					subjects.rows()));
		}
		List<Row> rows = new ArrayList<>();
		if (all == null) {
			rows = Latest.waiting();
		} else {
			for (Contents.Entry entry : all) {
				if (SUBJECTS.contains(entry.path().substring(0,
						Math.max(0, entry.path().indexOf('/'))))) {
					rows.add(Latest.row(entry, pictures.get(entry.path()),
							example));
				}
			}
		}
		made.add(Math.min(1, made.size()), new Listing.Section(every, -1, false,
				false, rows));
		return made;
	}

	// A folder two levels down, in a subject: all of them are examples.
	private static boolean isExample(Row row) {
		int slash = row.key().indexOf('/');
		return row.kind() == Row.Kind.FOLDER && slash > 0 &&
				slash == row.key().lastIndexOf('/') &&
				SUBJECTS.contains(row.key().substring(0, slash));
	}

	private static Row example(Row folder, Map<String, byte[]> pictures,
			String line) {
		String main = folder.key() + "/" + ProjectManifest.MAIN;
		byte[] png = pictures.get(main);
		Row.Inside inside = folder.picture().inside();
		if (png == null && inside != null && !inside.shown().isEmpty()) {
			png = inside.shown().get(0).picture().png();
		}
		return Latest.row(new Contents.Entry(main, false, 0), png, line);
	}
}
