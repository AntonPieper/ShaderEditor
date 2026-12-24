package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** What the menus of the rows of a folder offer. */
public final class FileActions {
	private FileActions() {
	}

	/**
	 * The rows with their menus: a shader file that is not the one
	 * that runs can be run; a file can be renamed, moved, duplicated and
	 * deleted, a folder renamed, deleted and created in, but only where
	 * the folder they are in can be changed. Any folder can be shared,
	 * and one that is one shader shows its files here, as a tap runs it.
	 *
	 * @param running  the path of the file that runs, as the rows' keys
	 *                 are, or null
	 * @param runs     what is known of whether each file can run, by its
	 *                 path; a file that is not in it is not known yet
	 * @param writable whether the folder of the rows can be changed
	 * @param movable  whether its files can be moved to another; the
	 *                 manifest is one only where it is
	 */
	public static List<Row> of(List<Row> rows, String running,
			Map<String, OpenProject.Runs> runs, boolean writable,
			boolean movable) {
		List<Row> offered = new ArrayList<>(rows.size());
		for (Row row : rows) {
			Set<Row.Action> actions = EnumSet.noneOf(Row.Action.class);
			switch (row.kind()) {
				case FOLDER -> {
					if (row.main() != null) {
						actions.add(Row.Action.SHOW_FILES);
					}
					actions.add(Row.Action.SHARE);
					if (writable) {
						actions.add(Row.Action.RENAME);
						actions.add(Row.Action.NEW_HERE);
						actions.add(Row.Action.DELETE);
					}
				}
				case SHADER, TEXT, IMAGE -> {
					// Any file that may be text; a picture's name hints
					// that it is not one.
					OpenProject.Runs known = runs.get(row.key());
					if (row.kind() != Row.Kind.IMAGE && offersRun(
							row.key().equals(running), known != null
									? known
									: OpenProject.Runs.UNKNOWN)) {
						actions.add(Row.Action.RUN);
					}
					if (writable) {
						actions.add(Row.Action.RENAME);
						if (movable && !row.name().equals(
								ProjectManifest.FILE.toString())) {
							actions.add(Row.Action.MOVE);
						}
						actions.add(Row.Action.DUPLICATE);
						actions.add(Row.Action.DELETE);
					}
				}
				default -> {
				}
			}
			offered.add(new Row(row.key(), row.kind(), row.picture(),
					row.name(), row.detail(), row.changed(), row.enters(),
					row.marks(), actions));
		}
		return offered;
	}

	/**
	 * The items of a level of the folder of edited, the file in the
	 * editor, with Insert as texture in the menu of each picture and
	 * each shader edited can read and does not read yet.
	 *
	 * @param edited null when it is of another folder: then no item has it
	 */
	public static List<Item> inserting(List<Item> items,
			InsertTexture.Target edited) {
		if (edited == null || !edited.isShader()) {
			return items;
		}
		Set<ProjectPath> taken = InsertTexture.inputs(edited.text(),
				edited.path());
		taken.add(edited.path());
		List<Item> offered = new ArrayList<>(items.size());
		for (Item item : items) {
			Row row = item.row();
			if (row != null && LastOpened.place(row.key()) == null &&
					(row.kind() == Row.Kind.IMAGE ||
					Tap.of(row.kind(), true) == Tap.OPEN &&
							Naming.namesShader(row.key())) &&
					!taken.contains(ProjectPath.parse(row.key()).value())) {
				Set<Row.Action> actions = EnumSet.of(Row.Action.INSERT);
				actions.addAll(row.actions());
				item = item.with(new Row(row.key(), row.kind(),
						row.picture(), row.name(), row.detail(),
						row.changed(), row.enters(), row.marks(), actions));
			}
			offered.add(item);
		}
		return offered;
	}

	/**
	 * Whether Run this file is offered for a file, in its row's menu and
	 * in the toolbar's alike: not while it runs, nor when its text is
	 * known to define no main; while that is not known, it is offered,
	 * and running it tells.
	 */
	public static boolean offersRun(boolean running, OpenProject.Runs runs) {
		return !running && runs != OpenProject.Runs.NO;
	}
}
