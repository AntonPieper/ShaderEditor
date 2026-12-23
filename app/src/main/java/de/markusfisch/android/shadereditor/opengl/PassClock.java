package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

// The clock of a pass with fps=, which is not drawn in every frame, or
// with steps=, which is drawn several times in one. It counts by the
// frames' timeDelta, so it stands while the picture is paused, and a
// Step moves it as it moves the picture. To the pass, its own draws are
// the frames, a run of steps= as much as a draw of fps=: timeDelta is
// the time since its last one, frame counts them, frameRate is how many
// come a second, and a touch that began between two of them began in
// the next, or in the first run of a draw. So a simulation may step once
// a run, or by timeDelta, as in a pass drawn every frame. fps 0 is a
// pass that is due in every frame.
final class PassClock {
	final int fps;
	final int steps;
	private long now;
	private long due;
	// Since the pass was drawn last.
	private float waited;
	private boolean touched;
	// Of the draw last; none before the first and after a restart.
	private boolean drawn;
	private float time;
	private float runtime;
	private float timeDelta;
	// The runs before this draw, and the runs before the first of it.
	private int runs;
	private int frame;
	private boolean touchBegan;

	PassClock(int fps, int steps) {
		this.fps = fps;
		this.steps = steps;
	}

	// The clock as it is, to go on from in another build.
	@NonNull
	PassClock copy() {
		var copy = new PassClock(fps, steps);
		copy.now = now;
		copy.due = due;
		copy.waited = waited;
		copy.touched = touched;
		copy.drawn = drawn;
		copy.time = time;
		copy.runtime = runtime;
		copy.timeDelta = timeDelta;
		copy.runs = runs;
		copy.frame = frame;
		copy.touchBegan = touchBegan;
		return copy;
	}

	// Drawn in the next frame, whatever its fps=, as its picture is gone.
	void dueNow() {
		due = now;
	}

	// The next frame is the pass's first, which is always due.
	void restart() {
		drawn = false;
	}

	boolean hasDrawn() {
		return drawn;
	}

	// Goes on by in, and tells whether the pass is drawn in it.
	boolean advance(@NonNull FrameInputs in) {
		long delta = (long) (in.timeDelta * 1e9);
		if (!drawn) {
			now = due = 0;
			waited = 0;
			touched = false;
			runs = 0;
		} else {
			now += delta;
		}
		waited += in.timeDelta;
		touched |= in.touchBegan;
		if (fps > 0) {
			if (drawn && !Pace.isDue(due, now, delta)) {
				return false;
			}
			due = Pace.next(due, now, fps);
		}
		drawn = true;
		time = in.time;
		runtime = in.runtime;
		// Each run has its share of the time since the draw before.
		timeDelta = waited / steps;
		touchBegan = touched;
		frame = runs;
		runs += steps;
		waited = 0;
		touched = false;
		return true;
	}

	// Writes the clock of run of the draw last into in, also to draw it
	// again.
	void write(@NonNull FrameInputs in, int run) {
		in.time = time;
		in.runtime = runtime;
		in.timeDelta = timeDelta;
		in.frameRate = (fps > 0 ? Math.min(in.frameRate, fps) : in.frameRate) *
				steps;
		in.frame = frame + run;
		in.touchBegan = run == 0 && touchBegan;
	}
}
