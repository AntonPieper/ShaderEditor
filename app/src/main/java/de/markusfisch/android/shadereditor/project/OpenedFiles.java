package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;

/**
 * The files opened in a project, with their places: per file the caret
 * and the scroll, whether or not its document is still in memory, and
 * per shader that ran the files opened in it, in the order opened, at
 * most {@link #MOST} with the shader itself, beyond which the one not
 * looked at longest leaves. A file or a folder above renamed takes what
 * is kept along, deleted it goes. Main thread only.
 */
final class OpenedFiles {
	static final int MOST = 8;

	// x and y in pixels of the editor's scroll.
	private record Place(int anchor, int head, int x, int y) {
	}

	private final Map<ProjectPath, Place> places = new HashMap<>();
	// Per shader the other files.
	private final Map<ProjectPath, List<ProjectPath>> rows = new HashMap<>();
	// When each file was looked at last: the higher, the later.
	private final Map<ProjectPath, Long> looked = new HashMap<>();
	private long looks;

	void keep(ProjectPath file, Document.Selection selection, int[] scroll) {
		places.put(file, new Place(selection.anchor(), selection.head(),
				scroll[0], scroll[1]));
	}

	// The scroll left, or null.
	int[] scroll(ProjectPath file) {
		Place place = places.get(file);
		return place != null ? new int[]{place.x(), place.y()} : null;
	}

	// The caret left, in a document just opened; a text that changed
	// elsewhere meanwhile may be shorter.
	void select(ProjectPath file, Document document) {
		Place place = places.get(file);
		if (place != null) {
			int length = document.text().length();
			document.select(Math.min(place.anchor(), length),
					Math.min(place.head(), length));
		}
	}

	// file is in the editor while shader runs; whether anything changed.
	boolean look(ProjectPath shader, ProjectPath file) {
		boolean changed = false;
		Long at = looked.get(file);
		if (at == null || at != looks) {
			looked.put(file, ++looks);
			changed = true;
		}
		if (file.equals(shader)) {
			return changed;
		}
		List<ProjectPath> row = rows.get(shader);
		if (row == null) {
			row = new ArrayList<>();
			rows.put(shader, row);
		}
		if (row.contains(file)) {
			return changed;
		}
		row.add(file);
		if (row.size() >= MOST) {
			ProjectPath oldest = null;
			for (ProjectPath path : row) {
				if (!path.equals(file) && (oldest == null ||
						lookedAt(path) < lookedAt(oldest))) {
					oldest = path;
				}
			}
			row.remove(oldest);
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

	// The file of the row looked at last before file, or null.
	ProjectPath before(ProjectPath shader, ProjectPath file) {
		ProjectPath before = null;
		for (ProjectPath path : row(shader)) {
			if (!path.equals(file) && looked.containsKey(path) &&
					(before == null || lookedAt(path) > lookedAt(before))) {
				before = path;
			}
		}
		return before;
	}

	// It cannot be opened: it leaves every row.
	void forget(ProjectPath file) {
		for (List<ProjectPath> row : rows.values()) {
			row.remove(file);
		}
		looked.remove(file);
	}

	// Renamed, or deleted: what move says of each path.
	void follow(Journal.Move move) {
		follow(places, move);
		follow(looked, move);
		follow(rows, move);
		for (List<ProjectPath> row : rows.values()) {
			for (int i = row.size() - 1; i >= 0; --i) {
				ProjectPath to = move.moved(row.get(i));
				if (to == null) {
					row.remove(i);
				} else {
					row.set(i, to);
				}
			}
		}
	}

	private static <T> void follow(Map<ProjectPath, T> map,
			Journal.Move move) {
		Map<ProjectPath, T> moved = new HashMap<>();
		for (Iterator<Map.Entry<ProjectPath, T>> it =
				map.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<ProjectPath, T> entry = it.next();
			if (move.touches(entry.getKey())) {
				ProjectPath to = move.moved(entry.getKey());
				if (to != null) {
					moved.put(to, entry.getValue());
				}
				it.remove();
			}
		}
		map.putAll(moved);
	}

	private long lookedAt(ProjectPath path) {
		Long at = looked.get(path);
		return at != null ? at : 0;
	}
}
