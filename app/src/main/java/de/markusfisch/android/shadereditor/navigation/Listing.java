package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.List;

/**
 * What a source knows of its level: the header's title and second
 * line, whether the level is read-only and can be sorted, the action
 * of its bar, what its README says first, or null, its rows in
 * sections, and what stands under them, or null.
 */
public record Listing(String title, String subtitle, boolean readOnly,
		boolean sortable, Bar bar, Intro intro, List<Section> sections,
		Notice notice) {
	/** The first words of the README whose row has key. */
	public record Intro(String text, String key) {
	}

	/**
	 * The bar at the bottom of the drawer: its first button, with
	 * Open beside it on every level.
	 */
	public enum Bar {
		NEW,
		/** In a folder that cannot be changed. */
		NEW_SHADER,
		/** A single file's level, whose folder loads the rest. */
		OPEN_FOLDER,
		/** Open alone: nothing can be made in a lost folder. */
		OPEN,
		/** Only the search: nothing can be made, as in Explore. */
		SEARCH;

		/** The bar of a folder's level. */
		public static Bar of(boolean file, boolean lost, boolean readOnly) {
			if (file) {
				return OPEN_FOLDER;
			}
			if (lost) {
				return OPEN;
			}
			return readOnly ? NEW_SHADER : NEW;
		}
	}

	/**
	 * Rows under a heading; a section without heading shows none.
	 *
	 * @param count   how many it has, shown or not, or -1 to say none
	 * @param ordered whether the order chosen is the order of its rows
	 * @param listed  whether its rows stay rows where others are tiles
	 * @param link    what stands at the end of its heading, to go on
	 *                from there, or null
	 */
	public record Section(String heading, int count, boolean ordered,
			boolean listed, List<Row> rows, String link) {
		public Section(String heading, int count, boolean ordered,
				boolean listed, List<Row> rows) {
			this(heading, count, ordered, listed, rows, null);
		}

		public Section(String heading, List<Row> rows) {
			this(heading, -1, false, false, rows);
		}

		/**
		 * Whether this is Recent, the one section that leads on from its
		 * heading to All shaders: the list its rows were taken from.
		 */
		public boolean leadsToAll() {
			return link != null;
		}

		/** Rows that stay rows. */
		public static Section listed(String heading, List<Row> rows) {
			return new Section(heading, -1, false, true, rows);
		}
	}

	/** A listing without an intro. */
	public Listing(String title, String subtitle, boolean readOnly,
			boolean sortable, Bar bar, List<Section> sections,
			Notice notice) {
		this(title, subtitle, readOnly, sortable, bar, null, sections,
				notice);
	}

	/** The same level with other rows, and notice under them. */
	public Listing with(List<Section> sections, Notice notice) {
		return new Listing(title, subtitle, readOnly, sortable, bar, intro,
				sections, notice);
	}

	/** What the folder with key is called, or null for its own name. */
	public interface Names {
		String of(String key);
	}

	/** The same, its folders called as names says. */
	public Listing called(Names names) {
		List<Section> named = new ArrayList<>();
		for (Section section : sections) {
			List<Row> rows = new ArrayList<>();
			for (Row row : section.rows) {
				String name = row.kind() == Row.Kind.FOLDER
						? names.of(row.key())
						: null;
				rows.add(name != null ? row.called(name) : row);
			}
			named.add(new Section(section.heading, section.count,
					section.ordered, section.listed, rows, section.link));
		}
		return with(named, notice);
	}

	/**
	 * The rows of the sections, in the order they stand; without those
	 * of Recent, which list again what the folders below list as well.
	 */
	public List<Row> rows(boolean withRecent) {
		List<Row> rows = new ArrayList<>();
		for (Section section : sections) {
			if (withRecent || !section.leadsToAll()) {
				rows.addAll(section.rows());
			}
		}
		return rows;
	}

	public int size() {
		int size = 0;
		for (Section section : sections) {
			size += section.rows.size();
		}
		return size;
	}
}
