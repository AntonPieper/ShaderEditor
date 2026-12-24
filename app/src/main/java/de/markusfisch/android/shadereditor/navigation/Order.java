package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * The one order of a level: folders and shaders mixed, then whatever is
 * neither, each by last change, what has no time last, or by name.
 */
public enum Order {
	CHANGED,
	BY_NAME;

	/**
	 * Return entries of one folder in this order, but the shader named
	 * main, if it is there, first.
	 */
	List<Reading.Entry> sort(List<Reading.Entry> entries, String main) {
		List<Reading.Entry> first = new ArrayList<>();
		List<Reading.Entry> pictures = new ArrayList<>();
		List<Reading.Entry> files = new ArrayList<>();
		// Each is asked for its group once, not at every comparison.
		for (Reading.Entry entry : entries) {
			Row.Group group = entry.group();
			(group == Row.Group.FILE
					? files
					: group == Row.Group.SHADER && entry.name().equals(main)
					? first
					: pictures).add(entry);
		}
		for (List<Reading.Entry> group : List.of(pictures, files)) {
			Collections.sort(group, (a, b) -> compare(
					a.modified(), a.name(), b.modified(), b.name()));
			first.addAll(group);
		}
		return first;
	}

	/**
	 * Put row, which is no entry of the folder, where it stands among
	 * rows in this order; false where that is past the page shown.
	 */
	boolean insert(List<Row> rows, Row row, String main) {
		int at = 0;
		for (Row other : rows) {
			if (other.kind() == Row.Kind.MORE) {
				return false;
			} else if (other.group() == Row.Group.FILE ||
					!other.name().equals(main) &&
							compare(row.changed(), row.name(),
									other.changed(), other.name()) < 0) {
				break;
			}
			++at;
		}
		rows.add(at, row);
		return true;
	}

	private int compare(long changed, String name, long otherChanged,
			String otherName) {
		int order = this == CHANGED
				? Long.compare(Math.max(0, otherChanged), Math.max(0, changed))
				: 0;
		if (order == 0) {
			order = String.CASE_INSENSITIVE_ORDER.compare(name, otherName);
		}
		return order != 0 ? order : name.compareTo(otherName);
	}

	static boolean isMain(String name) {
		return name.equals(ProjectManifest.MAIN.toString());
	}
}
