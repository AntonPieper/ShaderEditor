package de.markusfisch.android.shadereditor.opengl;

// GL thread. What the engine tells its listener of the frame rate
// (Listener.onFramesPerSecond), as Playback's table has it:
// - playing: the mean rate of the frames drawn since measuring started,
//   at most the display's, told at most every 200 ms when it changed;
// - paused: Q, the rate the frameRate uniform has, told only when the
//   picture pauses and when a paused draw changes it (a restart back to
//   the first rate), so the number shown can be trusted;
// - a new build (a new quality is one), new targets, Play and a new
//   frame rate limit measure again from the first frame after them, so
//   no sample holds the stopped time, the build's time or the pace
//   before, and tell nothing before 200 ms of frames are in: neither one
//   quick frame nor the first slow ones of a new picture are its rate;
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

	private float refreshRate = 60f;
	private float sum;
	private float samples;
	private long next;
	private long last;
	private boolean marked;
	private int told;

	void setRefreshRate(float refreshRate) {
		this.refreshRate = refreshRate;
	}

	// Measuring starts again: the next frame only marks the time the
	// one after it is measured from, and the first rate is told one
	// interval after that frame.
	void start() {
		sum = 0;
		samples = 0;
		next = 0;
		marked = false;
		told = NOTHING;
	}

	// A frame drawn while playing.
	int frame(long now) {
		if (!marked) {
			marked = true;
			last = now;
			next = now + TELL_EVERY_NS;
			return NOTHING;
		}
		long delta = now - last;
		last = now;
		if (delta > 0) {
			sum += Math.min(NS_PER_SECOND / delta, refreshRate);
			if (++samples > 0xffff) {
				sum = sum / samples;
				samples = 1;
			}
		}
		if (now <= next || samples == 0) {
			return NOTHING;
		}
		next = now + TELL_EVERY_NS;
		return tell(Math.round(sum / samples));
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
