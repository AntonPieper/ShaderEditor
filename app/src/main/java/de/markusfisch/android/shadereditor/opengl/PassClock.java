package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

// The clock of a pass with fps=, which is not drawn in every frame. It
// counts by the frames' timeDelta, so it stands while the picture is
// paused, and a Step moves it as it moves the picture. To the pass, its
// own draws are the frames: timeDelta is the time since its last one,
// frame counts them, frameRate is how many come a second, and a touch
// that began between two of them began in the next. So a simulation may
// step once a draw, or by timeDelta, as in a pass drawn every frame.
final class PassClock {
	final int fps;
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
	private int frame;
	private boolean touchBegan;

	PassClock(int fps) {
		this.fps = fps;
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
			frame = -1;
		} else {
			now += delta;
		}
		waited += in.timeDelta;
		touched |= in.touchBegan;
		if (drawn && !Pace.isDue(due, now, delta)) {
			return false;
		}
		due = Pace.next(due, now, fps);
		drawn = true;
		time = in.time;
		runtime = in.runtime;
		timeDelta = waited;
		touchBegan = touched;
		++frame;
		waited = 0;
		touched = false;
		return true;
	}

	// Writes the clock of the draw last into in, also to draw it again.
	void write(@NonNull FrameInputs in) {
		in.time = time;
		in.runtime = runtime;
		in.timeDelta = timeDelta;
		in.frameRate = Math.min(in.frameRate, fps);
		in.frame = frame;
		in.touchBegan = touchBegan;
	}
}
