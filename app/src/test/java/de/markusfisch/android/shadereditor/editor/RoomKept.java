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
		with(Long.MAX_VALUE / 4, task);
	}

	/** Runs task where a piece below 1 MiB fits, and no larger one. */
	public static void small(Runnable task) {
		Runtime runtime = Runtime.getRuntime();
		runtime.gc();
		// Half as much again as there is, with nothing taken yet.
		with((runtime.maxMemory() - runtime.totalMemory() +
				runtime.freeMemory()) * 3 / 2, task);
	}

	private static void with(long bytes, Runnable task) {
		long kept = Room.kept;
		Room.kept = bytes;
		try {
			task.run();
		} finally {
			Room.kept = kept;
		}
	}
}
