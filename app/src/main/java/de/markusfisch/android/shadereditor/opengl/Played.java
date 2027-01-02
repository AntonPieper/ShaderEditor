package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.InputLog;

/**
 * A shader as it was before one picture, what that and each after it was drawn
 * with, and all that came in meanwhile, each thing at its own time: for an
 * ExactRun that draws the same pictures again, and others between two that
 * are far apart. In memory alone. See ShaderEngine.play().
 */
public final class Played {
	// Where Touch.AXES has what a pointer's size is.
	private static final int SIZE = Touch.AXES.indexOf("touch_major");

	// By less than this a frame of a film and its picture are apart.
	private static final long NEAR = 4000000L;

	@NonNull
	final InputLog log;
	private final EngineHost host;
	// Guarded by this.
	private final List<LivePicture> pictures = new ArrayList<>();
	private boolean cut;
	// By the clock on the wall, less that of the pictures.
	private volatile long wall;
	@Nullable
	volatile Consumer<ShaderEngine> shader;

	Played(@NonNull EngineHost host, long nanos) {
		this.host = host;
		log = new InputLog(host::nanoTime, host.nanoTime() + nanos);
	}

	// fingers: what they did so far.
	void begin(@NonNull List<Touch> fingers, long now) {
		wall = host.wallClock().millis() - now / 1000000;
		log.begin(Touch.class, this, null);
		for (var touch : fingers) {
			log.add(Touch.class, this, Long.MIN_VALUE, touch);
		}
	}

	// A move by the times it holds, as Android hands on many at once.
	void add(@NonNull Touch touch) {
		var places = touch.places();
		int all = places.size();
		int each = touch.count();
		if (touch.lifted() != null || each == 0 || all <= each ||
				all % each != 0) {
			log.add(Touch.class, this, all == 0 ? host.nanoTime()
					: places.get(all - 1).nanos(), touch);
			return;
		}
		for (int i = 0; i < all; i += each) {
			var some = places.subList(i, i + each);
			var pointers = new float[each * 3];
			for (int p = 0; p < each; ++p) {
				var values = some.get(p).values();
				pointers[p * 3] = values[0];
				pointers[p * 3 + 1] = values[1];
				pointers[p * 3 + 2] = values[SIZE];
			}
			log.add(Touch.class, this, some.get(0).nanos(), new Touch(
					touch.action(), pointers, each, null, some));
		}
	}

	// GL thread, before one is drawn that goes on from the last, or does not:
	// then it ends before that. Null where it is over.
	@Nullable
	synchronized LivePicture picture(@NonNull FrameInputs frame, long nanos,
			boolean goesOn) {
		if (!goesOn) {
			cut();
		}
		return goesOn && log.holds(nanos) ? new LivePicture(frame, nanos) : null;
	}

	// Once it was drawn.
	synchronized void add(@NonNull LivePicture picture) {
		if (log.holds(picture.nanos)) {
			pictures.add(picture);
		}
	}

	// Any thread. Here it ends, though the shader goes on otherwise.
	synchronized void cut() {
		cut = true;
		log.end();
	}

	/**
	 * Any thread, once it ended. Whether there is a gap: again() has one
	 * between two that one saw, from 1.5 / fps s on (50 ms at 30), and not for
	 * a rest. Else the film of the screen is the film; also where this is not
	 * all one saw (a new shader, a Restart), and where ShaderEngine.play()
	 * gives none: with world=, count=, where=, the camera.
	 */
	public synchronized boolean lacks(int fps) {
		for (int i = 1; !cut && i < pictures.size(); ++i) {
			var next = pictures.get(i);
			if (parts(next.nanos - Math.max(next.since,
					pictures.get(i - 1).nanos), fps) > 1) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The same of a stretch of the film of the screen, whose frames are shown
	 * at so many nanoseconds after the first: from one until another, or the
	 * end. What that film left out lacks there too.
	 */
	public synchronized boolean lacks(int fps, @NonNull long[] shown, int from,
			int to) {
		int frame = from;
		for (var next : pictures) {
			long first = pictures.get(0).nanos;
			long until = next.nanos - NEAR - first;
			if (until <= shown[from]) {
				continue;
			} else if (to < shown.length && until > shown[to]) {
				break;
			}
			while (frame + 1 < to && shown[frame + 1] < until) {
				++frame;
			}
			if (parts(next.nanos - Math.max(next.since,
					first + shown[frame]), fps) > 1) {
				return true;
			}
		}
		return false;
	}

	private static int parts(long nanos, int fps) {
		return (int) Math.max(1, Math.round(nanos * (double) fps / 1e9));
	}

	/** Any thread. Ends it: how many pictures its film has, see again(). */
	public int pictures(int fps) {
		log.end();
		return Math.max(0, again(fps).size() - 1);
	}

	// One to begin with, of which nothing stays, then each that one saw, at its time, and
	// before it as many others, evenly, as fps a second lack there.
	@NonNull
	synchronized List<LivePicture.Again> again(int fps) {
		var all = new ArrayList<LivePicture.Again>();
		for (int i = 0; i < pictures.size(); ++i) {
			var next = pictures.get(i);
			var before = pictures.get(Math.max(0, i - 1));
			if (i == 0) {
				all.add(new LivePicture.Again(next, next, 0));
			}
			int parts = parts(next.nanos - before.nanos, fps);
			for (int p = 1; p <= parts; ++p) {
				all.add(new LivePicture.Again(before, next,
						p / (float) parts));
			}
		}
		return all;
	}

	/** Any thread, also while it is drawn: nothing of it is left. */
	public void forget() {
		shader = null;
		log.forget();
		synchronized (this) {
			pictures.clear();
		}
	}

	@NonNull
	ExactRun.Start start(@NonNull LivePicture.Again first) {
		return new ExactRun.Start(first.nanos(),
				wall + first.nanos() / 1000000, 0);
	}
}
