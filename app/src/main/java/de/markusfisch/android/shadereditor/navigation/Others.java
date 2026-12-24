package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * The shaders of other people among the examples of Explore, in one list.
 * The site has both; an example stands in it once, and is the app's own.
 */
public final class Others {
	/**
	 * The key of the place they all lie in, each by what the site calls
	 * it. No folder opened before has it, and no file name holds its
	 * first character.
	 */
	public static final String PLACE = "\u0000other";
	private static final String KEY = PLACE + " ";
	private static final String EXAMPLE = "shadereditor/";
	private static final String MAIN = "/" + ProjectManifest.MAIN;

	private Others() {
	}

	/**
	 * The file in the editor, as About asks whether its row is that file:
	 * where it is, and for one of somebody else what Community knows it
	 * by and the checksum of its ZIP, else null.
	 */
	public record Shown(Item.Place place, String id, String version) {
		/** Whether it is some version of the shader with ids. */
		public boolean isOf(Collection<String> ids) {
			return id != null && ids.contains(id);
		}

		/**
		 * Whether the row of About is the shader open, whichever of its
		 * files this is, so its copy is of what the editor shows: the
		 * example that runs at example where this is in its folder; one
		 * of somebody else under one of ids, of the ZIP with sha256. A
		 * newer version on the site is another shader: nothing is
		 * guessed.
		 */
		public boolean is(Item.Place example, Collection<String> ids,
				String sha256) {
			if (example != null) {
				String runs = example.key();
				return place != null && place.level().key() != null &&
						place.level().key().equals(example.level().key()) &&
						place.key().startsWith(runs.substring(0,
								runs.lastIndexOf('/') + 1));
			}
			return id != null && ids.contains(id) && version != null &&
					version.equals(sha256);
		}
	}

	/**
	 * What the site calls the subject whose folder is at path, or null:
	 * the folder's name in small letters, its words joined by dashes.
	 */
	public static String subject(String path) {
		return path != null && Explore.SUBJECTS.contains(path)
				? path.toLowerCase(Locale.ROOT).replace("&", "and")
						.replace(' ', '-')
				: null;
	}

	/** The key of the row of the shader the site knows by id. */
	public static String key(String id) {
		return KEY + id;
	}

	/** Where the shader the site knows by id is, wherever it is listed. */
	public static Item.Place place(String id) {
		return Item.Place.file(PLACE, id);
	}

	/** What the site calls the shader of the row with key, or null. */
	public static String id(String key) {
		return key != null && key.startsWith(KEY)
				? key.substring(KEY.length())
				: null;
	}

	/**
	 * A shader of somebody else: a tile as an example is, saying by under
	 * its name.
	 *
	 * @param pictured whether it has a picture to load
	 * @param dim      whether it cannot be had now
	 */
	public static Row row(String id, String name, String by,
			boolean pictured, boolean dim) {
		return new Row(key(id), Row.Kind.SHADER, new Row.Picture(
				Row.Picture.Icon.FILE, null, 0, pictured, true, dim,
				Row.Picture.Spoken.SHADER, by, null), name, by, 0, null,
				EnumSet.noneOf(Row.Mark.class), id.indexOf('/') > 0
						? EnumSet.of(Row.Action.ABOUT)
						: EnumSet.noneOf(Row.Action.class));
	}

	/**
	 * Row, marked as one that is on the phone, and where update as one
	 * the site has another version of.
	 */
	public static Row kept(Row row, boolean update) {
		Set<Row.Mark> marks = EnumSet.of(Row.Mark.KEPT);
		if (update) {
			marks.add(Row.Mark.UPDATE);
		}
		marks.addAll(row.marks());
		return new Row(row.key(), row.kind(), row.picture(), row.name(),
				row.detail(), row.changed(), row.enters(), marks,
				row.actions());
	}

	/** Row with About in its menu, as every shader of Explore has. */
	public static Row about(Row row) {
		Set<Row.Action> actions = EnumSet.of(Row.Action.ABOUT);
		actions.addAll(row.actions());
		return new Row(row.key(), row.kind(), row.picture(), row.name(),
				row.detail(), row.changed(), row.enters(), row.marks(),
				actions);
	}

	/**
	 * One list of examples and of the rows of the site, each shader once:
	 * those standing in their order, the examples at their place there;
	 * then the examples not among them; then what came in later, so that
	 * nothing that stood moves.
	 *
	 * @param comes the names of all examples of the app: one the site has
	 *              in another place than the app stands where the app has
	 *              it
	 */
	public static List<Row> among(List<Row> examples, List<Row> standing,
			List<Row> later, Set<String> comes) {
		Map<String, Row> own = new LinkedHashMap<>();
		for (Row row : examples) {
			own.put(example(row.key()), row);
		}
		List<Row> among = new ArrayList<>();
		for (Row row : standing) {
			String name = exampleOf(id(row.key()));
			Row mine = own.remove(name);
			if (mine != null) {
				among.add(mine);
			} else if (!comes.contains(name)) {
				among.add(row);
			}
		}
		among.addAll(own.values());
		for (Row row : later) {
			if (!comes.contains(exampleOf(id(row.key())))) {
				among.add(row);
			}
		}
		return among;
	}

	/**
	 * The row of a subject's folder that holds rows, showing the first of
	 * them under what it says of itself: that tells somebody new where to
	 * look, a count would not. Until a picture of somebody else is loaded, the one that stood
	 * in its place stays.
	 */
	public static Row folder(Row folder, List<Row> rows) {
		return folder(folder, folder.detail(), rows);
	}

	/** The same, saying detail under the folder's name. */
	public static Row folder(Row folder, String detail, List<Row> rows) {
		Row.Inside inside = folder.picture().inside();
		List<Row> shown = new ArrayList<>();
		for (Row row : rows) {
			Row.Picture picture = row.picture();
			int at = shown.size();
			if (at == Holdings.MOST) {
				break;
			} else if (picture.own()) {
				shown.add(row(row, new Row.Picture(picture.icon(),
						at < inside.shown().size()
								? inside.shown().get(at).picture().png()
								: null, 0, true, true, false,
						picture.spoken()), null));
			} else if (picture.png() != null) {
				shown.add(row);
			}
		}
		Row.Picture face = folder.picture().with(folder.picture().under(),
				new Row.Inside(inside.tile(), inside.known(), inside.one(),
						shown));
		return row(folder, folder.picture().said()
				? face.says(face.under())
				: face, detail);
	}

	/**
	 * The row of the folder of subject in place, which has no folder on
	 * the phone; its shaders are put into it with {@link #folder}.
	 */
	public static Row subjectFolder(Level place, String subject,
			String detail) {
		return new Row(Explore.COMMUNITY + "/" + subject, Row.Kind.FOLDER,
				new Row.Picture(Row.Picture.Icon.FOLDER, null, 0, false,
						false, false, Row.Picture.Spoken.FOLDER, null,
						new Row.Inside(true, true, false, List.of())),
				subject, detail, 0, place.enter(subject),
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/**
	 * The list row stands in, as listing lists it: what is new is listed
	 * under heading and once more with the rest, and is then one of all
	 * news, also of those not shown, or one of the rest, each once.
	 */
	public static List<Row> listOf(Row row, Listing listing, String heading,
			List<Row> news) {
		List<Row> rest = new ArrayList<>();
		for (Listing.Section section : listing.sections()) {
			if (!heading.equals(section.heading())) {
				rest.addAll(section.rows());
				continue;
			}
			for (Row listed : section.rows()) {
				// Not equals: both rows of it say the same.
				if (listed == row) {
					return news;
				}
			}
		}
		return rest;
	}

	private static Row row(Row row, Row.Picture picture, String detail) {
		return new Row(row.key(), row.kind(), picture, row.name(), detail,
				row.changed(), row.enters(), row.marks(), row.actions());
	}

	/** Whether the shader the site knows by id is one of the examples named. */
	public static boolean comes(String id, Set<String> names) {
		return names.contains(exampleOf(id));
	}

	// The name of the example the site knows by id, or "" for none.
	private static String exampleOf(String id) {
		return id.startsWith(EXAMPLE) ? id.substring(EXAMPLE.length()) : "";
	}

	/** The name of the example whose file that runs is at path, or null. */
	public static String example(String path) {
		if (!path.endsWith(MAIN)) {
			return null;
		}
		String folder = path.substring(0, path.length() - MAIN.length());
		int slash = folder.indexOf('/');
		return slash > 0 && slash == folder.lastIndexOf('/') &&
				Explore.SUBJECTS.contains(folder.substring(0, slash))
				? folder.substring(slash + 1)
				: null;
	}
}
