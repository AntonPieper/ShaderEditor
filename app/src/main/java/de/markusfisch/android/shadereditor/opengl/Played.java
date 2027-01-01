package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.List;

import de.markusfisch.android.shadereditor.hardware.InputLog;

/**
 * A shader as it was after one picture, and all that came in from then on,
 * each thing at its own time, however few pictures were drawn meanwhile: for
 * an ExactRun that draws it again. In memory alone. See ShaderEngine.play().
 */
public final class Played {
	// Where Touch.AXES has what a pointer's size is.
	private static final int SIZE = Touch.AXES.indexOf("touch_major");

	@NonNull
	final InputLog log;
	private final EngineHost host;
	// The picture it begins behind, by both clocks.
	private volatile long from;
	private volatile long millis;
	@Nullable
	volatile Consumer<ShaderEngine> shader;

	Played(@NonNull EngineHost host, long nanos) {
		this.host = host;
		log = new InputLog(host::nanoTime, host.nanoTime() + nanos);
	}

	// fingers: what they did so far.
	void begin(@NonNull List<Touch> fingers, long now) {
		from = now;
		millis = host.wallClock().millis();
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

	/** Any thread. Ends it: how many pictures of so many a second it has. */
	public int pictures(int fps) {
		return (int) ((log.end() - from) * fps / 1000000000L);
	}

	/** Any thread, also while it is drawn: nothing of it is left. */
	public void forget() {
		shader = null;
		log.forget();
	}

	// The first picture follows the one it begins behind.
	@NonNull
	ExactRun.Start start(int fps) {
		long first = ExactRun.nanos(1, fps);
		return new ExactRun.Start(from + first, millis + first / 1000000, 0);
	}
}
