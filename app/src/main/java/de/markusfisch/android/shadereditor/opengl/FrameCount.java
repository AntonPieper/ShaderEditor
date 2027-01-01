package de.markusfisch.android.shadereditor.opengl;

import de.markusfisch.android.shadereditor.project.Ran;

// Counts for Ran what a wallpaper draws, from its first picture in sight on.
final class FrameCount {
	private long[] counts = new long[Ran.COUNTS];
	// Whether the time from last on counts, and if as that of one that moves.
	private boolean runs;
	private boolean moves;
	private long last;
	// Of the counts, when the GPU's time was added last.
	private long timedSeen;
	private long timedPictures;

	// What was counted until now; the next picture is the first again.
	synchronized long[] take(long now) {
		counts[Ran.SEEN] += runs ? now - last : 0;
		runs = false;
		long[] taken = counts;
		counts = new long[Ran.COUNTS];
		timedSeen = timedPictures = 0;
		return taken;
	}

	// GL thread, after a picture was drawn. stands: the host draws only what
	// rests, to save power. That begins with a picture, so that no time of
	// it is counted.
	synchronized void drew(long now, boolean rests, boolean stands,
			int limit) {
		if (runs) {
			counts[Ran.SEEN] += now - last;
			if (moves) {
				counts[Ran.MOVING] += now - last;
				++counts[Ran.MOVED];
			}
		}
		runs = rests || !stands;
		moves = !rests;
		last = now;
		counts[Ran.PICTURES] += runs ? 1 : 0;
		counts[Ran.LIMIT] = limit;
	}

	// GL thread. About once a second, as what it costs may change.
	synchronized boolean wantsTimes() {
		return counts[Ran.SEEN] - timedSeen >= 1_000_000_000L;
	}

	// GL thread. What a picture costs the GPU, or PassTimes.UNKNOWN.
	synchronized void time(long nanos) {
		if (nanos >= 0) {
			counts[Ran.GPU] += nanos * (counts[Ran.PICTURES] - timedPictures);
			counts[Ran.TIMED] += counts[Ran.SEEN] - timedSeen;
		}
		timedSeen = counts[Ran.SEEN];
		timedPictures = counts[Ran.PICTURES];
	}
}
