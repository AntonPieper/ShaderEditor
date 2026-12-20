package de.markusfisch.android.shadereditor.navigation;

import java.util.Objects;

/**
 * The file the level shown was set for. The drawer goes to the level of
 * the file in the editor only when that is another file and another
 * level: going to the level already shown throws its list to the top.
 */
public final class Aligned {
	private Item.Place file;

	/** Takes file as the one the level shown is set for. */
	public void set(Item.Place file) {
		this.file = file;
	}

	/**
	 * Whether the drawer must go to home, the level of open, from shown;
	 * open is the one the level is set for from now on.
	 */
	public boolean goes(Item.Place open, Level shown, Level home) {
		if (Objects.equals(open, file)) {
			return false;
		}
		file = open;
		return !home.equals(shown);
	}
}
