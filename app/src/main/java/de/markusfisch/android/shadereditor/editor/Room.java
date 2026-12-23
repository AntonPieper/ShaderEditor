package de.markusfisch.android.shadereditor.editor;

/**
 * Keeps the end of the heap for the main thread. A thread that runs out of
 * memory can give its work up, but by then the main thread may have asked
 * for its next few bytes, and that ends the app. So whatever reads or makes
 * a whole text elsewhere says what it takes as it goes, and gets the
 * OutOfMemoryError while {@link #kept} bytes are still free.
 */
public final class Room {
	// Not final for the test that shows how much of it is never taken.
	static long kept = 16 << 20;

	private static final int STEP = 1 << 20;

	// Not java.util.function.Supplier, which Android 6 does not have.
	public interface Making<T> {
		T make();
	}

	private static volatile Thread keeper;

	private int taken;

	/** What is kept is for thread, which nothing here holds up. */
	public static void keepFor(Thread thread) {
		keeper = thread;
	}

	/** About to take bytes, one of many small pieces. */
	public void take(int bytes) {
		taken += bytes;
		if (taken < 0 || taken >= STEP) {
			ask(taken < 0 ? Integer.MAX_VALUE : taken);
			taken = 0;
		}
	}

	/** What making makes of bytes, in one piece: no two at a time. */
	public static <T> T whole(long bytes, Making<T> making) {
		if (Thread.currentThread() == keeper) {
			return making.make();
		}
		synchronized (Room.class) {
			ask(bytes);
			return making.make();
		}
	}

	/**
	 * What making makes, or without where there is no room for it: for a
	 * thread that nothing else tells of the OutOfMemoryError.
	 */
	public static <T> T orElse(Making<T> making, T without) {
		try {
			return making.make();
		} catch (OutOfMemoryError e) {
			return without;
		}
	}

	private static void ask(long bytes) {
		if (Thread.currentThread() == keeper) {
			return;
		}
		// A small piece leaves a quarter: what others hold for a moment does
		// not stop a small file.
		long kept = bytes < STEP ? Room.kept / 4 : Room.kept;
		synchronized (Room.class) {
			if (free() - bytes >= kept) {
				return;
			}
			// What was let go counts as taken until it is collected. A half
			// more has to be free then, or the next piece would collect again.
			Runtime.getRuntime().gc();
			if (free() - bytes < kept + kept / 2) {
				throw new OutOfMemoryError("the rest is the main thread's");
			}
		}
	}

	private static long free() {
		Runtime runtime = Runtime.getRuntime();
		return runtime.maxMemory() - runtime.totalMemory() +
				runtime.freeMemory();
	}
}
