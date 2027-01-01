package de.markusfisch.android.shadereditor.navigation;

import de.markusfisch.android.shadereditor.project.Copies.On;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The files of the library that Android shows on the home screen and on the
 * lock screen, null where it shows another picture. two: whether the lock
 * screen shows a copy of its own, of another shader than the home screen.
 */
public record Shown(ProjectPath home, ProjectPath lock, boolean two) {
	/** The file that runs on the lock screen and not at home, or null. */
	public ProjectPath onlyLocked() {
		return lock != null && !lock.equals(home) ? lock : null;
	}

	/**
	 * What Wallpaper sets file for: where it runs, else both; null where
	 * that has to be asked.
	 */
	public On on(ProjectPath file) {
		if (file != null && file.equals(home)) {
			return file.equals(lock) ? On.BOTH : On.HOME;
		}
		return file != null && file.equals(onlyLocked()) ? On.LOCK
				: two ? null : On.BOTH;
	}

	// row, of the file at path, with the mark of where it runs.
	static Row marked(Row row, String path, Shown shown) {
		if (shown != null && shown.home != null &&
				shown.home.toString().equals(path)) {
			return row.marked(shown.two ? Row.Mark.HOME_SCREEN
					: Row.Mark.WALLPAPER);
		}
		return shown != null && shown.lock != null &&
				shown.lock.toString().equals(path)
				? row.marked(Row.Mark.LOCK_SCREEN) : row;
	}
}
