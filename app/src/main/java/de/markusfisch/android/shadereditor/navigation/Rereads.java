package de.markusfisch.android.shadereditor.navigation;

/**
 * Whether what all the folders of a place hold is to be read again, and
 * whether what that shows follows at once, as a deed of the user's does.
 * Whoever knows that files may have changed says so, whatever level is
 * shown: the walk is not tied to the listing of one folder.
 */
public final class Rereads {
	private boolean stale = true;
	// The deeds, and how many of them what is shown has seen.
	private int deeds;
	private int shown;

	/** The user did something: what is read next shows at once. */
	public void deed() {
		++deeds;
	}

	/** Files may have come, gone or changed. */
	public void stale() {
		stale = true;
	}

	/**
	 * Takes the walk that is due, if any: null where nothing is stale or
	 * nothing can be read yet (it stays due), else its mark for
	 * {@link #follows}.
	 */
	public Integer due(boolean canRead) {
		if (!stale || !canRead) {
			return null;
		}
		stale = false;
		return deeds;
	}

	/**
	 * Whether the walk with mark, which has ended, shows at once. A walk
	 * that a newer one replaced never ends: the newer one follows then.
	 */
	public boolean follows(int mark) {
		boolean follows = mark > shown;
		shown = Math.max(shown, mark);
		return follows;
	}
}
