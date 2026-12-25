package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.Shot;

/**
 * A folder or a single file opened from elsewhere, as the top level
 * lists it, a level to go into: the key its source
 * knows it by, its name and where it is, when it was opened last in
 * milliseconds since the epoch, whether it has unsaved text, and
 * whether it was found to be lost when it was last gone into.
 */
public record Recent(String key, boolean file, String name,
		String location, long opened, boolean unsaved, boolean lost) {
	private static final String DOT = " \u00b7 ";

	/**
	 * The rows of the folders and files opened before, the one opened
	 * last first. A single file says so after where it is, and one
	 * that was lost says so first. Each can be removed from the list.
	 *
	 * @param pictures   the picture of what runs in each, by key
	 * @param singleFile what a single file is called
	 * @param lost       how to say that it cannot be opened
	 */
	public static List<Row> rows(List<Recent> recent,
			Map<String, Shot> pictures, String singleFile, String lost) {
		List<Recent> sorted = new ArrayList<>(recent);
		Collections.sort(sorted, (a, b) -> a.opened != b.opened
				? Long.compare(b.opened, a.opened)
				: a.key.compareTo(b.key));
		List<Row> rows = new ArrayList<>();
		for (Recent opened : sorted) {
			rows.add(new Row(opened.key,
					Row.Kind.FOLDER,
					Face.of(opened.file
							? Face.Of.SINGLE_FILE
							: Face.Of.FOLDER, opened.name,
							pictures.get(opened.key), true),
					opened.name,
					opened.detail(singleFile, lost),
					opened.opened,
					Level.root(opened.key),
					opened.unsaved
							? EnumSet.of(Row.Mark.UNSAVED)
							: EnumSet.noneOf(Row.Mark.class),
					opened.file || opened.lost
							? EnumSet.of(Row.Action.REMOVE)
							: EnumSet.of(Row.Action.SHARE, Row.Action.REMOVE)));
		}
		return rows;
	}

	private String detail(String singleFile, String cannot) {
		String place = location != null && !location.isEmpty()
				? location
				: null;
		if (file) {
			place = place != null ? place + DOT + singleFile : singleFile;
		}
		if (!lost) {
			return place;
		}
		return place != null ? cannot + DOT + place : cannot;
	}
}
