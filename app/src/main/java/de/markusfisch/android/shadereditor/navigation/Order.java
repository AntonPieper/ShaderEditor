package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * How a level is ordered: folders and shaders together from A to Z, then
 * whatever is neither; or the folders, which keep their place, then what
 * was changed last. The order of names is that of the entries, which are
 * read in it; see {@link NameOrder}.
 */
public enum Order {
	CHANGED,
	BY_NAME;

	/** Returns entries, from A to Z, in this order, but main first. */
	List<Reading.Entry> sort(List<Reading.Entry> entries, String main) {
		List<Reading.Entry> sorted = new ArrayList<>(entries.size());
		List<Reading.Entry> shaders = new ArrayList<>();
		List<Reading.Entry> files = new ArrayList<>();
		for (Reading.Entry entry : entries) {
			Row.Group group = entry.group();
			if (group == Row.Group.FILE) {
				files.add(entry);
			} else if (!entry.folder() && entry.name().equals(main)) {
				sorted.add(0, entry);
			} else {
				(this == CHANGED && group == Row.Group.SHADER
						? shaders
						: sorted).add(entry);
			}
		}
		if (this == CHANGED) {
			for (List<Reading.Entry> group : List.of(shaders, files)) {
				Collections.sort(group, (a, b) -> Long.compare(
						Math.max(0, b.modified()), Math.max(0, a.modified())));
			}
		}
		sorted.addAll(shaders);
		sorted.addAll(files);
		return sorted;
	}

	/**
	 * Puts row, a folder from elsewhere, where it stands among rows in this
	 * order, unless that is past the page they show.
	 */
	void insert(List<Row> rows, Row row) {
		int from = 0;
		int to = 0;
		while (to < rows.size() && (rows.get(to).group() == Row.Group.FOLDER ||
				this == BY_NAME &&
						rows.get(to).group() == Row.Group.SHADER)) {
			++to;
		}
		boolean cut = to < rows.size() &&
				rows.get(to).kind() == Row.Kind.MORE;
		int end = to;
		while (from < to) {
			int middle = (from + to) / 2;
			if (NameOrder.compare(rows.get(middle).name(), row.name()) > 0) {
				to = middle;
			} else {
				from = middle + 1;
			}
		}
		if (!cut || from < end) {
			rows.add(from, row);
		}
	}

	static boolean isMain(String name) {
		return name.equals(ProjectManifest.MAIN.toString());
	}
}
