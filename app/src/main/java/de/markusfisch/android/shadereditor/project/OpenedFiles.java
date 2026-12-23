package de.markusfisch.android.shadereditor.project;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where the files of a project were scrolled to, whether or not their
 * documents are still in memory. The caret is kept with the undo history,
 * see {@link Histories}. A file keeps its scroll when it or a folder above
 * is renamed, and loses it when it is deleted. Main thread only.
 */
final class OpenedFiles {
	// Files whose scroll is kept.
	private static final int MOST_KEPT = 200;

	// x and y in pixels.
	private final Map<ProjectPath, int[]> files = new LinkedHashMap<>();

	void keep(ProjectPath file, int[] scroll) {
		files.put(file, scroll.clone());
		if (files.size() > MOST_KEPT) {
			files.remove(files.keySet().iterator().next());
		}
	}

	// The scroll left, or null.
	int[] scroll(ProjectPath file) {
		return files.get(file);
	}

	// Renamed or deleted; in the same order.
	void follow(Journal.Move move) {
		Map<ProjectPath, int[]> before = new LinkedHashMap<>(files);
		files.clear();
		for (Map.Entry<ProjectPath, int[]> file : before.entrySet()) {
			ProjectPath path = file.getKey();
			ProjectPath to = move.touches(path) ? move.moved(path) : path;
			if (to != null) {
				files.put(to, file.getValue());
			}
		}
	}
}
