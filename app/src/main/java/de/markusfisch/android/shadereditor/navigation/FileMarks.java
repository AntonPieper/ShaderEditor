package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Marks the rows of a folder with what is known of their files. */
public final class FileMarks {
	private FileMarks() {
	}

	/**
	 * The rows, a file marked unsaved when it has unsaved text and a
	 * folder when a file under it has.
	 *
	 * @param unsaved the paths of the files with unsaved text, from the
	 *                root of the folder opened, as the rows' keys are
	 */
	public static List<Row> unsaved(List<Row> rows, Set<String> unsaved) {
		return marked(rows, unsaved, Row.Mark.UNSAVED);
	}

	/**
	 * The rows, a file marked changed outside when another app changed
	 * or deleted it while it has unsaved text, and a folder when a file
	 * under it is.
	 *
	 * @param outside the paths of those files, as for {@link #unsaved}
	 */
	public static List<Row> outside(List<Row> rows, Set<String> outside) {
		return marked(rows, outside, Row.Mark.CHANGED_OUTSIDE);
	}

	/**
	 * The rows, a shader that ran and failed with the text it has now
	 * showing the warning sign where its picture will be, and saying so,
	 * in place of the empty frame of one that never ran. A file with a
	 * picture keeps it.
	 *
	 * @param failed the paths of those files, as for {@link #unsaved}
	 */
	public static List<Row> failed(List<Row> rows, Set<String> failed) {
		List<Row> marked = new ArrayList<>(rows.size());
		for (Row row : rows) {
			boolean says = row.picture().frame() && failed.contains(row.file());
			marked.add(says
					? row.with(new Row.Picture(Row.Picture.Icon.WARNING, null,
							0, false, false, false,
							Row.Picture.Spoken.SHADER_FAILED,
							row.picture().under(),
							row.picture().inside()), row.detail())
					: row);
		}
		return marked;
	}

	private static List<Row> marked(List<Row> rows, Set<String> paths,
			Row.Mark mark) {
		List<Row> marked = new ArrayList<>(rows.size());
		for (Row row : rows) {
			marked.add(holds(row, paths) ? row.marked(mark) : row);
		}
		return marked;
	}

	private static boolean holds(Row row, Set<String> paths) {
		if (row.kind() != Row.Kind.FOLDER) {
			return row.kind() != Row.Kind.MORE && paths.contains(row.key());
		}
		String prefix = row.key() + "/";
		for (String path : paths) {
			if (path.startsWith(prefix)) {
				return true;
			}
		}
		return false;
	}
}
