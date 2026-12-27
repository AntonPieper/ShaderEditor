package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * One line of the drawer's list: a section heading, what the README
 * says first, told by its tap, or a row as it is seen with what the
 * editor has open and what runs.
 *
 * @param count   how many the section has, or -1 to say none
 * @param ordered whether the order can be chosen at the heading
 * @param tile    whether the row is a tile where pictures are shown
 * @param link    what stands at the end of a heading to go on, or null;
 *                a row has that of the section it stands in, so that it
 *                is known to be one of Recent whatever its picture is
 * @param batch   see {@link Listing.Section}
 */
public record Item(String heading, int count, boolean ordered, Row row,
		boolean tile, boolean selected, Set<Row.Mark> marks, Tap tap,
		String link, int batch) {
	public Item(String heading, int count, boolean ordered, Row row,
			boolean tile, boolean selected, Set<Row.Mark> marks, Tap tap,
			String link) {
		this(heading, count, ordered, row, tile, selected, marks, tap, link,
				0);
	}

	public Item(String heading, int count, boolean ordered, Row row,
			boolean tile, boolean selected, Set<Row.Mark> marks, Tap tap) {
		this(heading, count, ordered, row, tile, selected, marks, tap, null);
	}

	public Item(String heading, Row row, boolean selected,
			Set<Row.Mark> marks, Tap tap) {
		this(heading, -1, false, row, false, selected, marks, tap);
	}

	/** The same line for row, which is the same file. */
	Item with(Row row) {
		return new Item(heading, count, ordered, row, tile, selected, marks,
				tap, link, batch);
	}

	/** The same without its pictures: whether two differ in more. */
	public Item unpictured() {
		return row == null ? this : with(row.unpictured());
	}

	/**
	 * The position of the selected row to show, or -1: the file in the
	 * editor, else a folder that holds it. A folder tile of Explore's
	 * subjects stands before the file's row in the list, and the file
	 * is where the person was.
	 */
	public static int selectedAt(List<Item> items) {
		int folder = -1;
		for (int i = 0; i < items.size(); ++i) {
			Item item = items.get(i);
			if (!item.selected()) {
				continue;
			} else if (item.row() == null ||
					item.row().kind() != Row.Kind.FOLDER) {
				return i;
			} else if (folder < 0) {
				folder = i;
			}
		}
		return folder;
	}

	/** A file as the drawer finds it: the level listing it and its key. */
	public record Place(Level level, String key) {
		/**
		 * The place of the file at path from the root of the folder
		 * opened before with key: the level of the folder it is in.
		 */
		public static Place file(String key, String path) {
			Level level = Level.root(key);
			String[] parts = path.split("/");
			for (int i = 0; i < parts.length - 1; ++i) {
				level = level.enter(parts[i]);
			}
			return new Place(level, path);
		}

		/**
		 * The place of the row with key that level lists, where a row of
		 * mounts leads into another folder opened before: the key of what
		 * is in that folder starts with the row's key and a slash. A
		 * shader of somebody else is in a place of its own.
		 */
		public static Place of(Level level, String key, List<Row> mounts) {
			Place seen = LastOpened.place(key);
			if (seen != null) {
				return seen;
			}
			String other = Others.id(key);
			if (other != null) {
				return Others.place(other);
			}
			for (Row mount : mounts) {
				if (key.startsWith(mount.key() + "/")) {
					return file(mount.enters().key(),
							key.substring(mount.key().length() + 1));
				}
			}
			return level.key() != null
					? file(level.key(), key)
					: new Place(level, key);
		}
	}

	/**
	 * The lines of a listing of the level: the file in the editor, or
	 * the folder it is in, is selected, the running file is marked,
	 * and a tap on it or a file it uses only opens.
	 *
	 * @param open    the file in the editor, or null
	 * @param running the file that runs, or null
	 * @param used    the files the running file uses, like its passes
	 *                and includes; a tap on them only opens too
	 */
	public static List<Item> of(Listing listing, Level level, Place open,
			Place running, Set<Place> used) {
		return of(listing, level, List.of(), open, running, used);
	}

	/** As of above, where mounts lead elsewhere; see {@link Place#of}. */
	public static List<Item> of(Listing listing, Level level,
			List<Row> mounts, Place open, Place running, Set<Place> used) {
		List<Item> items = new ArrayList<>();
		if (listing.intro() != null) {
			items.add(new Item(listing.intro().text(), null, false,
					EnumSet.noneOf(Row.Mark.class),
					listing.intro().waits() ? listing.intro().published()
							? Tap.GO_ON : Tap.MERGE_ON
							: listing.intro().published() ? Tap.UPDATE
							: listing.intro().library() ? Tap.COMPARE
							: Tap.READ_README));
		}
		for (Listing.Section section : listing.sections()) {
			if (section.heading() != null) {
				items.add(new Item(section.heading(), section.count(),
						// One has no order.
						section.ordered() && section.count() != 1, null,
						false, false, EnumSet.noneOf(Row.Mark.class),
						Tap.NOTHING, section.link(), section.batch()));
			}
			for (Row row : section.rows()) {
				// A row of a folder opened before is its file, wherever
				// it is listed: in its folder or not in this folder.
				Place place = row.kind() != Row.Kind.MORE
						? Place.of(level, row.file(), mounts)
						: new Place(level, row.key());
				boolean runs = place.equals(running);
				Set<Row.Mark> marks = row.marks().isEmpty()
						? EnumSet.noneOf(Row.Mark.class)
						: EnumSet.copyOf(row.marks());
				if (runs) {
					marks.add(Row.Mark.RUNNING);
				}
				items.add(new Item(null, -1, false, row,
						!section.listed() && Tiles.is(row),
						place.equals(open) || holds(row, open), marks,
						WordLine.isLine(row) ? Tap.NOTHING
						// A folder that leads nowhere yet says why.
						: row.kind() == Row.Kind.FOLDER && row.enters() == null
								? Tap.SAY_WHY
								// Where a shader will stand, not read yet.
								: row.kind() == Row.Kind.SHADER &&
								row.key().isEmpty()
								? Tap.NOTHING
								: Tap.of(row.main() != null
										// One shader, for all it holds.
										? Row.Kind.SHADER
										: row.kind(),
										runs || used.contains(place)),
						section.link(), section.batch()));
			}
		}
		return items;
	}

	private static boolean holds(Row row, Place place) {
		Level folder = row.enters();
		return folder != null && place != null &&
				(place.level().equals(folder) || place.level().isBelow(folder));
	}
}
