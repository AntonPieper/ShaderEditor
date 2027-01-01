package de.markusfisch.android.shadereditor.opengl;

import java.util.ArrayList;

// GL thread. What the engine tells its listener of the frame rate
// (Listener.onFramesPerSecond), as Playback's table has it:
// - playing: the frames of the last second divided by the time they took,
//   at most the display's rate, told at most every 200 ms when it changed.
//   Never a mean of each frame's 1/dt, which reads uneven frames too high.
//   A second is long enough that a frame a vsync early or late moves the
//   number by half a frame at 60, and short enough that a picture which got
//   slower says so about a second later;
// - paused: Q, the rate the frameRate uniform has, told only when the
//   picture pauses and when a paused draw changes it (a restart back to
//   the first rate), so the number shown can be trusted;
// - a new build (a new quality is one), new targets, Play and a new
//   frame rate limit measure again from the first frame after them, so
//   no rate holds the stopped time, the build's time or the pace
//   before. The first frame after them is slow in a new picture and in no
//   rate, and nothing is told before 200 ms of frames are in: neither one
//   quick frame nor a slow start is its rate;
// - a picture that rests: ON_CHANGE, once, also while paused: how often
//   something changed is no rate;
// - nothing drawing: 0, when a rate was told since the last start.
// After a new start, the first rate is told even when it is the one told
// before: a host clears what it shows when the shader changes (the
// toolbar's title does), and waits for the rate of the new one.
// Each call returns the rate to tell, or NOTHING.
final class FrameRateReport {
	static final int NOTHING = -1;
	static final int ON_CHANGE = -2;

	private static final float NS_PER_SECOND = 1000000000f;
	private static final long TELL_EVERY_NS = 200000000L;

	private static final long OVER_NS = 1000000000L;

	// The time and the number of the frame measuring started with and of
	// those a rate was told at, back to the newest a second old.
	private final ArrayList<long[]> marks = new ArrayList<>();

	private float refreshRate = 60f;
	private boolean warm;
	private long frames;
	private long next;
	private int told;
	// Where the two seconds began that steady() is of.
	private long[] since;
	private float steady;

	void setRefreshRate(float refreshRate) {
		this.refreshRate = refreshRate;
	}

	// Measuring starts again: the second frame from here only marks the
	// time the ones after it are measured from, and the first rate is
	// told one interval after that frame.
	void start() {
		marks.clear();
		warm = false;
		told = NOTHING;
	}

	// Once after every two seconds: the rate of all their frames; else 0.
	float steady() {
		float rate = steady;
		steady = 0;
		return rate;
	}

	// A frame drawn while playing.
	int frame(long now) {
		if (!warm) {
			warm = true;
			return NOTHING;
		}
		++frames;
		if (marks.isEmpty()) {
			since = new long[]{now, frames};
			marks.add(since);
			next = now + TELL_EVERY_NS;
			return NOTHING;
		}
		if (now - since[0] >= 2 * OVER_NS) {
			steady = (frames - since[1]) * NS_PER_SECOND / (now - since[0]);
			since = new long[]{now, frames};
		}
		if (now <= next) {
			return NOTHING;
		}
		next = now + TELL_EVERY_NS;
		while (marks.size() > 1 && now - marks.get(1)[0] >= OVER_NS) {
			marks.remove(0);
		}
		long[] from = marks.get(0);
		float fps = (frames - from[1]) * NS_PER_SECOND / (now - from[0]);
		marks.add(new long[]{now, frames});
		// Frames queued ahead of the screen would read above its rate.
		return tell(Math.round(Math.min(fps, refreshRate)));
	}

	// Any frame while paused: rate is Q.
	int paused(float rate) {
		return tell(Math.round(rate));
	}

	// Any frame of a picture that rests.
	int rests() {
		return tell(ON_CHANGE);
	}

	// Nothing draws.
	int none() {
		return told == NOTHING ? NOTHING : tell(0);
	}

	private int tell(int fps) {
		if (fps == told) {
			return NOTHING;
		}
		told = fps;
		return fps;
	}
}
