package de.markusfisch.android.shadereditor.project;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;

/**
 * Where the files of a project were left: per file the caret and the
 * scroll, whether or not its document is still in memory. A file keeps
 * its place when it or a folder above is renamed, and loses it when it
 * is deleted. Main thread only.
 */
final class OpenedFiles {
	// x and y in pixels of the editor's scroll.
	private record Place(int anchor, int head, int x, int y) {
	}

	private final Map<ProjectPath, Place> places = new HashMap<>();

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

	// Renamed, or deleted: what moved says of each path.
	void follow(Journal.Move move) {
		Map<ProjectPath, Place> moved = new HashMap<>();
		for (Iterator<Map.Entry<ProjectPath, Place>> it =
				places.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<ProjectPath, Place> entry = it.next();
			if (move.touches(entry.getKey())) {
				ProjectPath to = move.moved(entry.getKey());
				if (to != null) {
					moved.put(to, entry.getValue());
				}
				it.remove();
			}
		}
		places.putAll(moved);
	}
}
