package de.markusfisch.android.shadereditor.navigation;

/**
 * Whether what all the folders of a place hold is to be read again, and
 * whether what that shows follows at once, as a deed of the user's does.
 * Whoever knows that files may have changed says so, whatever level is
 * shown: the walk is not tied to the listing of one folder.
 */
public final class Rereads {
	private boolean stale = true;
	private boolean follow;

	/** The user did something: the next reading shows at once. */
	public void deed() {
		follow = true;
	}

	/** Files may have come, gone or changed. */
	public void stale() {
		stale = true;
	}

	/**
	 * Takes the walk that is due, if any: null where nothing is stale or
	 * nothing can be read yet (it stays due), else whether it follows.
	 */
	public Boolean due(boolean canRead) {
		if (!stale || !canRead) {
			return null;
		}
		stale = false;
		boolean follows = follow;
		follow = false;
		return follows;
	}
}
