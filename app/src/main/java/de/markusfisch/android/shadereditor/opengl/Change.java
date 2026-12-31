package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.util.Set;

// When the value of a builtin becomes another one, so that a picture
// that reads only values that stand is not drawn again (SPEC 7).
enum Change {
	// By itself, in every frame. What nobody thought about is this.
	ALWAYS,
	// In every frame while the clock runs, never while its speed is 0.
	CLOCK,
	// When time reaches its next whole second.
	PICTURE_SECOND,
	// When the clock on the wall does, or it is looked up then.
	CLOCK_SECOND,
	// When a minute of that clock does, or as TOLD.
	CLOCK_MINUTE,
	TOUCH,
	OFFSET,
	// When a sensor that a hand moves in front of says so, as TOLD.
	SENSED,
	// When its source calls UniformSources.changed().
	TOLD,
	// With new targets, a new build or Restart only, which draw anyway.
	BUILD;

	// Whether it comes in from a hand: where one stopped is where nothing of
	// this came for long.
	boolean fromHand() {
		return this == TOUCH || this == OFFSET || this == SENSED;
	}

	static final long NEVER = Long.MAX_VALUE;

	// Whether a picture that reads these is drawn only when something it
	// reads changes, with the clock at speed: it runs at any speed but 0.
	static boolean rests(@NonNull Set<Change> read, float speed) {
		return !read.contains(ALWAYS) &&
				!(read.contains(CLOCK) && speed > 0);
	}

	// When the frame after the one of now is due, for a picture that reads
	// these: now is as soon as it can be, NEVER is when something calls for
	// it. time is that frame's, in seconds, and wall its
	// WallClock.millis(), asked before its sources updated: asked later
	// it could be of a second the frame does not show. speed is the
	// clock's: time reaches its second that much sooner, and never at 0.
	static long next(@NonNull Set<Change> read, long now, float time,
			long wall, float speed) {
		if (read.contains(ALWAYS)) {
			return now;
		}
		long next = NEVER;
		if (read.contains(PICTURE_SECOND) && speed > 0) {
			// Within 30 years, so that now + it is a long.
			next = now + (long) Math.min(
					(1 - (time - Math.floor(time))) / speed * 1e9, 1e18);
		}
		if (read.contains(CLOCK_SECOND)) {
			next = Math.min(next, now + (1000 - wall % 1000) * 1000000L);
		}
		if (read.contains(CLOCK_MINUTE)) {
			next = Math.min(next, now + (60000 - wall % 60000) * 1000000L);
		}
		return next;
	}
}
