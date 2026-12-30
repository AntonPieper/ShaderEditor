package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;


// The clock of a pass with fps=, which is not drawn in every frame, or
// with steps= or in a loop, which is drawn several times in one. It counts by the
// frames' timeDelta, so it stands while the picture is paused, and a
// Step moves it as it moves the picture. To the pass, its own draws are
// the frames, a run of steps= or of a turn as much as a draw of fps=: timeDelta is
// the time since its last one, frame counts them, frameRate is how many
// come a second, and a touch that began between two of them began in
// the next, or in the first run of a draw, and a finger that lifted
// between two of them is in all runs of the next. So a simulation may step once
// a run, or by timeDelta, as in a pass drawn every frame. fps 0 is a
// pass that is due in every frame.
final class PassClock implements Cloneable {
	final int fps;
	// The runs of a draw, of all its turns.
	final int runs;
	// Whether something else than fps= may leave out a frame too.
	private boolean counted;
	// The runs of the draw last, 0 where the last frame had none though due.
	private int drew;
	private long now;
	private long due;
	private boolean lost;
	// Since the pass was drawn last.
	private float waited;
	private boolean touched;
	// The fingers, x and y as shares of the picture and size, that lifted
	// in the frames since it was drawn last, and those of the draw last. Never
	// written to, so that a copy may share them.
	private float[] missed = NONE;
	private float[] caught = NONE;
	// How far the window of a world went since it was drawn last, in pixels
	// of the pass, and what the draw last was told of that.
	private int wentX;
	private int wentY;
	private int movedX;
	private int movedY;
	// Of the draw last; none before the first and after a restart.
	private boolean drawn;
	private float time;
	private float runtime;
	private float timeDelta;
	// The runs before this draw, and the runs before the first of it.
	private int before;
	private int frame;
	private boolean touchBegan;

	private static final float[] NONE = {};

	PassClock(int fps, int runs) {
		this.fps = fps;
		this.runs = drew = runs;
	}

	// Of a loop that makes as many turns as a pass says, runs at most.
	@NonNull
	static PassClock counted(int fps, int runs) {
		var clock = new PassClock(fps, runs);
		clock.counted = true;
		return clock;
	}

	int drew() {
		return drew;
	}

	// The clock as it is: a frame may still be drawn after a state was taken.
	@NonNull
	PassClock copy() {
		try {
			return (PassClock) clone();
		} catch (CloneNotSupportedException e) {
			throw new AssertionError(e);
		}
	}

	// The clock of a pass with this fps= and these runs that goes on from a
	// state: from before, the one it had, or from that of the picture, by
	// which a pass without one went. Neither key starts it anew: a shader
	// that sets itself up in frame 0 would erase its past.
	@NonNull
	static PassClock goOn(@NonNull PassClock like, @Nullable PassClock before,
			@NonNull EngineInputs.Clock picture) {
		int fps = like.fps;
		var clock = new PassClock(fps, like.runs);
		clock.counted = like.counted;
		clock.drawn = true;
		if (before == null) {
			clock.time = picture.time();
			clock.runtime = picture.runtime();
			clock.timeDelta = picture.delta();
			clock.before = picture.frame();
			clock.frame = picture.lastFrame();
			return clock;
		}
		clock.drew = Math.min(before.drew, clock.runs);
		clock.waited = before.waited;
		clock.touched = before.touched;
		clock.missed = before.missed;
		clock.caught = before.caught;
		clock.wentX = before.wentX;
		clock.wentY = before.wentY;
		clock.movedX = before.movedX;
		clock.movedY = before.movedY;
		clock.time = before.time;
		clock.runtime = before.runtime;
		clock.timeDelta = before.timeDelta;
		clock.before = before.before;
		clock.frame = before.frame;
		clock.touchBegan = before.touchBegan;
		if (fps == before.fps) {
			clock.now = before.now;
			clock.due = before.due;
		}
		return clock;
	}

	// Drawn in the next frame, whatever its fps=, as its picture is gone, and
	// then when it would have been.
	void dueNow() {
		lost = true;
	}

	// Due whenever other is, which has the same fps=.
	void keepStepWith(@NonNull PassClock other) {
		now = other.now;
		due = other.due;
	}

	// The next frame is the pass's first, which is always due.
	void restart() {
		drawn = false;
		wentX = wentY = 0;
	}

	boolean hasDrawn() {
		return drawn;
	}

	// Whether the pass is to be drawn in the frame in.
	boolean isDue(@NonNull FrameInputs in) {
		long delta = delta(in);
		return !drawn || lost || fps == 0 || Pace.isDue(due, now + delta, delta);
	}

	private static long delta(@NonNull FrameInputs in) {
		return (long) (in.timeDelta * 1e9);
	}

	// Before advance(), where the window of a world went on.
	void went(int x, int y) {
		wentX += x;
		wentY += y;
	}

	// Goes on by in, in which the pass is drawn when it is due.
	void advance(@NonNull FrameInputs in) {
		advance(in, runs);
	}

	// The same, with this many runs, which may be none.
	void advance(@NonNull FrameInputs in, int runs) {
		boolean draws = isDue(in) && runs > 0;
		drew = runs == 0 ? 0 : drew;
		if (!drawn) {
			now = due = 0;
			waited = 0;
			touched = false;
			missed = NONE;
			before = 0;
		} else {
			now += delta(in);
		}
		waited += in.timeDelta;
		touched |= in.touchBegan;
		if (!draws) {
			miss(in);
			return;
		} else if (fps > 0 && Pace.isDue(due, now, delta(in))) {
			due = Pace.next(due, now, fps);
		}
		draw(in, runs);
	}

	// Drawn in the frame in, by which it went on already.
	void draw(@NonNull FrameInputs in, int runs) {
		drew = runs;
		lost = false;
		drawn = true;
		time = in.time;
		runtime = in.runtime;
		// Each run has its share of the time since the draw before.
		timeDelta = waited / runs;
		touchBegan = touched;
		frame = before;
		before += runs;
		waited = 0;
		touched = false;
		caught = missed;
		missed = NONE;
		movedX = wentX;
		movedY = wentY;
		wentX = wentY = 0;
	}

	// Whether the draw last has a finger that its frame did not.
	boolean caughtUp() {
		return caught.length > 0;
	}

	// Whether the draw last was told of a touch or a move of a frame before
	// it, or the next one will be, so that the next one reads something else
	// without another value in the frame.
	boolean isLate() {
		return caughtUp() || missed.length > 0 || (fps > 0 || counted) &&
				(touchBegan || touched ||
						(movedX | movedY | wentX | wentY) != 0);
	}

	// Keeps the fingers that left in a frame the pass is not drawn in, the
	// newest where there are too many.
	private void miss(@NonNull FrameInputs in) {
		if (in.lifted == 0) {
			return;
		}
		int fresh = in.lifted * 3;
		int old = Math.min(missed.length, FrameInputs.MAX_POINTERS * 3 - fresh);
		var all = new float[old + fresh];
		System.arraycopy(missed, missed.length - old, all, 0, old);
		int from = (in.pointerCount - in.lifted) * 3;
		for (int i = 0; i < fresh; i += 3) {
			all[old + i] = in.pointers[from + i] / in.width;
			all[old + i + 1] = in.pointers[from + i + 1] / in.height;
			all[old + i + 2] = in.pointers[from + i + 2];
		}
		missed = all;
	}

	// Writes the clock of run of the draw last into in, also to draw it
	// again, and adds to the fingers those it caught up on.
	void write(@NonNull FrameInputs in, int run) {
		in.add(caught);
		in.time = time;
		in.runtime = runtime;
		in.timeDelta = timeDelta;
		in.frameRate = (fps > 0 ? Math.min(in.frameRate, fps) : in.frameRate) *
				drew;
		in.frame = frame + run;
		in.touchBegan = run == 0 && touchBegan;
		in.movedX = run == 0 ? movedX : 0;
		in.movedY = run == 0 ? movedY : 0;
	}
}
