package de.markusfisch.android.shadereditor.project;

/**
 * Of which files of the library the wallpaper's copies are, null where that
 * is no file of it. own: whether the lock screen has a copy of its own; it
 * is the home screen's file else. atHome: the home screen's copy itself,
 * also of no file of the library, as of an example.
 */
public record Copies(ProjectPath home, ProjectPath lock, boolean own,
		WallpaperSnapshots.Snapshot atHome) {
	public Copies(ProjectPath home, ProjectPath lock, boolean own) {
		this(home, lock, own, null);
	}

	public static final Copies NONE = new Copies(null, null, false);

	/** What a copy is set for. */
	public enum On {
		HOME,
		LOCK,
		/** One copy for both, which the lock screen follows. */
		BOTH,
		/**
		 * The lock screen, while Android shows ours nowhere: its screen for
		 * setting it may set both, so the home screen's copy is set too.
		 */
		LOCK_FIRST
	}
}
