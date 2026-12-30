package de.markusfisch.android.shadereditor.film;

import de.markusfisch.android.shadereditor.opengl.Pace;

// GL thread. Which frames are in a film, and when they are shown in it: as
// long after the first as they were drawn, so that a slow shader is as fast
// as it was, and a frame that is left out leaves its time to the one before.
final class FilmTimes {
	static final int FPS = 60;
	static final long FRAME = 1_000_000_000L / FPS;
	static final long LONGEST = 30_000_000_000L;
	static final long SHORTEST = 1_000_000_000L;
	static final long SKIPPED = -1;
	// A picture that rests is drawn no more: its film ends with it once more.
	private static final long RESTED = 100_000_000L;
	// Display frames do not come exactly evenly; less than half of one, or
	// every other of a screen of 120 would be early enough.
	private static final long EARLY = FRAME * 3 / 8;

	private long start = -1;
	private long due;
	private long last;

	// How long after the first a frame drawn at nanos is, or SKIPPED.
	// room: whether the encoder takes one more now.
	long frame(long nanos, boolean room) {
		if (!room || start >= 0 && nanos < due - EARLY ||
				isOver(nanos)) {
			return SKIPPED;
		}
		if (start < 0) {
			start = due = nanos;
		}
		due = Pace.next(due, nanos, FPS);
		return last = nanos - start;
	}

	boolean hasBegun() {
		return start >= 0;
	}

	boolean isOver(long nanos) {
		return start >= 0 && nanos - start > LONGEST;
	}

	// Whether the picture rests, so that end() is to have it once more.
	boolean wantsLast(long nanos) {
		return start >= 0 && nanos - start - last >= RESTED;
	}

	// The time of the frame that ends it at nanos.
	long end(long nanos) {
		return last = Math.min(nanos - start, LONGEST);
	}

	// Of the frame taken last.
	long last() {
		return last;
	}
}
