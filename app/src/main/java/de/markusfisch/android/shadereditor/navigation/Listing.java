package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
		OPEN;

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

	/** Rows under a heading; a section without heading shows none. */
	public record Section(String heading, List<Row> rows) {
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

	public int size() {
		int size = 0;
		for (Section section : sections) {
			size += section.rows.size();
		}
		return size;
	}

	/**
	 * The rows whose name contains the query, ignoring case. A section
	 * left without rows is left out with its heading, and so is the
	 * intro.
	 */
	public Listing filter(String query) {
		String needle = query.trim().toLowerCase(Locale.ROOT);
		if (needle.isEmpty()) {
			return this;
		}
		List<Section> kept = new ArrayList<>();
		for (Section section : sections) {
			List<Row> rows = new ArrayList<>();
			for (Row row : section.rows) {
				if (row.name().toLowerCase(Locale.ROOT).contains(needle)) {
					rows.add(row);
				}
			}
			if (!rows.isEmpty()) {
				kept.add(new Section(section.heading, rows));
			}
		}
		return new Listing(title, subtitle, readOnly, sortable, bar, kept,
				notice);
	}
}
