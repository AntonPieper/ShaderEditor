package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * How the shaders and files of a level are ordered. Folders come first,
 * always by name, so that each keeps its place; then the shaders, then
 * whatever is neither.
 */
public enum Order {
	CHANGED,
	BY_NAME,
	/** In a folder that is one shader: its main.frag, the others by name. */
	MAIN_FIRST;

	public List<Row> sort(List<Row> rows) {
		return sort(rows, Row::group, Row::changed, Row::name, Row::key);
	}

	/**
	 * Return entries of one folder in the order their rows have, so
	 * that rows need to be made only for those shown.
	 */
	List<Reading.Entry> sortEntries(List<Reading.Entry> entries) {
		// In one folder a row's key is its name after the same prefix.
		return sort(entries, Reading.Entry::group,
				entry -> Math.max(0, entry.modified()), Reading.Entry::shown,
				Reading.Entry::name);
	}

	// Each is asked for its group once, not at every comparison.
	private <T> List<T> sort(List<T> all, Of<T, Row.Group> group,
			Of<T, Long> changed, Of<T, String> name, Of<T, String> key) {
		Map<Row.Group, List<T>> groups = new EnumMap<>(Row.Group.class);
		for (Row.Group of : Row.Group.values()) {
			groups.put(of, new ArrayList<>());
		}
		for (T one : all) {
			groups.get(group.of(one)).add(one);
		}
		List<T> sorted = new ArrayList<>(all.size());
		for (Map.Entry<Row.Group, List<T>> of : groups.entrySet()) {
			boolean byTime = this == CHANGED &&
					of.getKey() != Row.Group.FOLDER;
			Collections.sort(of.getValue(), (a, b) -> {
				int order = byTime
						? Long.compare(changed.of(b), changed.of(a))
						: this == MAIN_FIRST
						? Boolean.compare(isMain(name.of(b)),
								isMain(name.of(a)))
						: 0;
				if (order == 0) {
					order = String.CASE_INSENSITIVE_ORDER.compare(
							name.of(a), name.of(b));
				}
				return order != 0 ? order : key.of(a).compareTo(key.of(b));
			});
			sorted.addAll(of.getValue());
		}
		return sorted;
	}

	static boolean isMain(String name) {
		return name.equals(ProjectManifest.MAIN.toString());
	}

	// java.util.function is not there before Android 7.
	private interface Of<T, V> {
		V of(T one);
	}
}
