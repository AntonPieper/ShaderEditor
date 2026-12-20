package de.markusfisch.android.shadereditor.navigation;

import java.util.Objects;

/**
 * The file the level shown was set for. The drawer goes to the level of
 * the file in the editor only when that is another file and another
 * level: going to the level already shown throws its list to the top.
 * And its list is scrolled to a file once: afterwards it opens where it
 * was left.
 */
public final class Aligned {
	private Item.Place file;
	private boolean seen;

	/** The file the level shown is set for, or null. */
	public Item.Place file() {
		return file;
	}

	/**
	 * Takes file as the one the level shown is set for, whose list is at
	 * its top.
	 */
	public void set(Item.Place file) {
		this.file = file;
		seen = false;
	}

	/** Takes file as it was before the screen was made again. */
	public void restore(Item.Place file) {
		this.file = file;
		seen = true;
	}

	/**
	 * Whether the drawer must go to home, the level of open, from shown;
	 * open is the one the level is set for from now on.
	 */
	public boolean goes(Item.Place open, Level shown, Level home) {
		if (Objects.equals(open, file)) {
			return false;
		}
		set(open);
		return !home.equals(shown);
	}

	/** Whether the drawer, which opens, must scroll its list to the file. */
	public boolean scrolls() {
		boolean first = !seen;
		seen = true;
		return first;
	}
}
