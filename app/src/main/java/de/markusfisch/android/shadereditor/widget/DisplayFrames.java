package de.markusfisch.android.shadereditor.widget;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.view.Choreographer;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.opengl.Pace;

// Asks for the frames of one view when the display starts one of its own,
// so that none is drawn ahead and waits; a limit only leaves some out. On
// a thread of its own: a busy main thread stops no picture. Not told to the
// surface: Surface.setFrameRate() slows the whole display, so all that is
// over the picture too, also while it is touched. Its methods may be called
// from any thread.
final class DisplayFrames {
	private static final Handler DISPLAY = start();

	private final Choreographer.FrameCallback frame = this::onFrame;
	private final Handler display;
	private final Runnable draw;
	// When the display started the frame asked for last, 0 for none.
	private volatile long startedAt;

	// On the thread of the display.
	private int limit;
	private boolean all;
	private boolean asked;
	// When the next frame of the limit is due.
	private long due;

	DisplayFrames(@NonNull Runnable draw) {
		this(DISPLAY, draw);
	}

	DisplayFrames(@NonNull Handler display, @NonNull Runnable draw) {
		this.display = display;
		this.draw = draw;
	}

	// At most limit frames a second, 0 for as many as the display shows:
	// all of them, or only those next() asks for.
	void run(int limit, boolean all) {
		display.post(() -> {
			if (limit != this.limit) {
				// Paced again from now: the one that waits may be far away.
				drop();
				this.limit = limit;
			}
			this.all = all;
			if (all) {
				ask();
			} else {
				startedAt = 0;
			}
		});
	}

	// The next one the limit allows.
	void next() {
		display.post(this::ask);
	}

	void stop() {
		display.post(() -> {
			all = false;
			drop();
		});
	}

	// When the display started the frame that is to be drawn, or 0 for one
	// that is drawn on demand.
	long startedAt() {
		return startedAt;
	}

	private void drop() {
		asked = false;
		startedAt = 0;
		due = 0;
		Choreographer.getInstance().removeFrameCallback(frame);
	}

	// Timed from the display frame, not from when its callback ran, so a
	// late callback does not make the next frame late; 4 ms, a quarter of
	// a 60 Hz frame, early, as display frames do not come exactly evenly.
	private void ask() {
		if (!asked) {
			asked = true;
			Choreographer.getInstance().postFrameCallbackDelayed(frame,
					limit > 0 ? Math.max(0, due / 1000000L - 4 -
							SystemClock.uptimeMillis()) : 0);
		}
	}

	private void onFrame(long now) {
		asked = false;
		startedAt = all ? now : 0;
		if (limit > 0) {
			due = Pace.next(due, now, limit);
		}
		draw.run();
		if (all) {
			ask();
		}
	}

	private static Handler start() {
		var thread = new HandlerThread("DisplayFrames",
				Process.THREAD_PRIORITY_DISPLAY);
		thread.start();
		return new Handler(thread.getLooper());
	}
}
