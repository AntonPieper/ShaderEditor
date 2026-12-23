package de.markusfisch.android.shadereditor.editor;

/** Changes what {@link Room} keeps, for tests of other packages. */
public final class RoomKept {
	private RoomKept() {
	}

	public static void set(long bytes) {
		Room.kept = bytes;
	}

	/** Runs task where there is room for no text at all. */
	public static void none(Runnable task) {
		long kept = Room.kept;
		Room.kept = Long.MAX_VALUE / 4;
		try {
			task.run();
		} finally {
			Room.kept = kept;
		}
	}
}
