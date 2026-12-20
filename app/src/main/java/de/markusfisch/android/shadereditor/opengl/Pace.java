package de.markusfisch.android.shadereditor.opengl;

// When something drawn fps times a second is drawn next, on a screen
// whose frames come at their own times. Times are in nanoseconds of any
// one clock. due is when it should be drawn, not when it was, so 25 a
// second on a 60 Hz screen is drawn after three frames, then two, and
// is 25 on average.
public final class Pace {
	private static final long SECOND = 1000000000L;
	// Closer than this it was drawn in time: else 20 a second on a screen
	// of 60.1 Hz would wait a fourth frame every few seconds.
	private static final long IN_TIME = 1000000L;

	private Pace() {
	}

	// Whether the frame at now, which took frame, draws what is due at
	// due: up to a quarter of a frame early, as frames do not come
	// exactly evenly.
	static boolean isDue(long due, long now, long frame) {
		return now >= due - frame / 4;
	}

	// When it is due after it was drawn at now, being due at due. What was
	// missed by a whole period or more is not caught up.
	public static long next(long due, long now, int fps) {
		long period = SECOND / fps;
		long late = now - due;
		return (Math.abs(late) < IN_TIME || late >= period ? now : due) +
				period;
	}
}
