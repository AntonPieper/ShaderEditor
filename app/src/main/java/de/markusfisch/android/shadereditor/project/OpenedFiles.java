package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The files opened in a project: where each was scrolled to, and per
 * shader that ran the others opened in it, in the order opened, at most
 * {@link #MOST} with the shader itself, beyond which the one not looked
 * at longest leaves. The caret is kept with the undo history, see
 * {@link Histories}. A rename takes both along, a deletion drops them.
 * Main thread only.
 */
final class OpenedFiles {
	static final int MOST = 8;
	// Files whose scroll is kept.
	private static final int MOST_KEPT = 200;

	// What a deleted file had: at its index in the rows of others, own the
	// row it had as a shader.
	record Kept(int[] scroll, Map<ProjectPath, Integer> at,
			List<ProjectPath> own) {
	}

	// x and y in pixels or null, the file looked at last at the end.
	private final Map<ProjectPath, int[]> files = new LinkedHashMap<>();
	private final Map<ProjectPath, List<ProjectPath>> rows = new HashMap<>();
	private ProjectPath last;

	void keep(ProjectPath file, int[] scroll) {
		files.put(file, scroll.clone());
		trim();
	}

	// The scroll left, or null.
	int[] scroll(ProjectPath file) {
		return files.get(file);
	}

	// file is in the editor while shader runs, or while nothing does for
	// null; whether anything changed.
	boolean look(ProjectPath shader, ProjectPath file) {
		List<ProjectPath> row = null;
		if (shader != null) {
			row = rows.get(shader);
			if (row == null) {
				row = new ArrayList<>();
				rows.put(shader, row);
			}
		}
		boolean listed = row == null || file.equals(shader) ||
				row.contains(file);
		if (listed && file.equals(last)) {
			return false;
		}
		int[] scroll = files.remove(file);
		files.put(last = file, scroll);
		trim();
		if (!listed) {
			row.add(file);
			if (row.size() >= MOST) {
				row.remove(oldest(row));
			}
		}
		return true;
	}

	// The shader first, then the others in the order opened.
	List<ProjectPath> row(ProjectPath shader) {
		List<ProjectPath> row = new ArrayList<>();
		row.add(shader);
		List<ProjectPath> others = rows.get(shader);
		if (others != null) {
			for (ProjectPath path : others) {
				if (!path.equals(shader)) {
					row.add(path);
				}
			}
		}
		return row;
	}

	// The file looked at last before file, of the row of shader, or of all
	// while nothing runs; null when there is none.
	ProjectPath before(ProjectPath shader, ProjectPath file) {
		List<ProjectPath> row = shader != null ? row(shader) : null;
		ProjectPath before = null;
		for (ProjectPath path : files.keySet()) {
			if (!path.equals(file) && (row == null || row.contains(path))) {
				before = path;
			}
		}
		return before;
	}

	private ProjectPath oldest(List<ProjectPath> row) {
		for (ProjectPath path : files.keySet()) {
			if (row.contains(path)) {
				return path;
			}
		}
		return row.get(0);
	}

	private void trim() {
		if (files.size() > MOST_KEPT) {
			files.remove(files.keySet().iterator().next());
		}
	}

	Kept kept(ProjectPath file) {
		Map<ProjectPath, Integer> at = new HashMap<>();
		for (Map.Entry<ProjectPath, List<ProjectPath>> row : rows.entrySet()) {
			int index = row.getValue().indexOf(file);
			if (index >= 0) {
				at.put(row.getKey(), index);
			}
		}
		List<ProjectPath> own = rows.get(file);
		return new Kept(files.get(file), at,
				own != null ? new ArrayList<>(own) : null);
	}

	// The deleted file is there again.
	void putBack(ProjectPath file, Kept kept) {
		// First in the order looked at: the file before stays the one it was.
		Map<ProjectPath, int[]> later = new LinkedHashMap<>(files);
		files.clear();
		files.put(file, kept.scroll());
		files.putAll(later);
		if (kept.own() != null) {
			rows.put(file, new ArrayList<>(kept.own()));
		}
		for (Map.Entry<ProjectPath, Integer> at : kept.at().entrySet()) {
			List<ProjectPath> row = rows.get(at.getKey());
			if (row != null && !row.contains(file) && row.size() < MOST - 1) {
				row.add(Math.min(at.getValue(), row.size()), file);
			}
		}
		last = null;
	}

	// It cannot be opened: it leaves every row.
	void forget(ProjectPath file) {
		// A shader keeps its own row: it may be read another time.
		for (List<ProjectPath> row : rows.values()) {
			row.remove(file);
		}
		files.remove(file);
		last = null;
	}

	// Renamed or deleted; whether anything was touched.
	boolean follow(Journal.Move move) {
		boolean changed = follow(files, move) | follow(rows, move);
		for (List<ProjectPath> row : rows.values()) {
			for (int i = row.size() - 1; i >= 0; --i) {
				if (move.touches(row.get(i))) {
					ProjectPath to = move.moved(row.get(i));
					if (to == null) {
						row.remove(i);
					} else {
						row.set(i, to);
					}
					changed = true;
				}
			}
		}
		if (changed) {
			last = null;
		}
		return changed;
	}

	// In the same order.
	private static <T> boolean follow(Map<ProjectPath, T> map,
			Journal.Move move) {
		Map<ProjectPath, T> before = new LinkedHashMap<>(map);
		map.clear();
		for (Map.Entry<ProjectPath, T> entry : before.entrySet()) {
			ProjectPath path = entry.getKey();
			ProjectPath to = move.touches(path) ? move.moved(path) : path;
			if (to != null) {
				map.put(to, entry.getValue());
			}
		}
		return !map.keySet().equals(before.keySet());
	}
}
