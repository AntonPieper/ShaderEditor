package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Supplier;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import de.markusfisch.android.shadereditor.hardware.AbstractListener;

// Clock, pointers, wallpaper offset and surface size. Other threads post
// values; the GL thread captures them into FrameInputs once per frame.
final class EngineInputs {
	// What a frame without one before it is said to have taken: the
	// first after a restart or a pause.
	static final float FIRST_TIME_DELTA = 1f / 60f;
	// The most a frame is said to have taken, so that frames that
	// stopped coming for a while are not one long step; two frames'
	// time where the frame-rate limit is so low that it is more.
	static final float LONGEST_TIME_DELTA = .5f;
	// The rate before frames were counted for the first time.
	static final float FIRST_FRAME_RATE = 60f;

	private static final float NS_PER_SECOND = 1000000000f;
	// Frames are counted for longer than this, then the rate is told.
	private static final long RATE_WINDOW_NS = 500000000L;

	// What fingers did, for the shaders that read the touches as a list.
	private final Readings places = new Readings(Touch.AXES.size(), true);
	private final RuntimeClock runtimeClock = new RuntimeClock();
	private final FrameInputs frameInputs = new FrameInputs();
	private final Object lock = new Object();
	// The host's (EngineHost).
	float clockRate;
	// See UniformSources.
	final List<AbstractListener> ears = new CopyOnWriteArrayList<>();
	Supplier<Float> random = () -> (float) Math.random();
	// Guarded by lock. Touches as the surface reports them, from its
	// top left; a frame takes them to the render size it is drawn at.
	private final float[] pointers = new float[FrameInputs.MAX_POINTERS * 3];
	private int pointerCount;
	// The fingers that lifted since a frame was captured, each where it
	// left: the next frame has them once more, so none that went down and
	// up between two frames is lost.
	private final float[] lifted = new float[FrameInputs.MAX_POINTERS * 3];
	private int liftedCount;
	private float touchX;
	private float touchY;
	private float touchStartX;
	private float touchStartY;
	// Until the first touch, and the first touch down, they read 0.
	private boolean touched;
	private boolean started;
	// The first finger down, how the others down now came, and the newest.
	private final List<Touch> strokes = new ArrayList<>();
	@Nullable
	private Played played;
	@Nullable
	private Played playedNext;
	// How many touches began: a frame compares it with the frame before.
	private int touches;
	// When a picture that stays was drawn again last.
	private int touchesSeen;
	private float offsetX;
	private float offsetY;
	private float quality = 1f;
	private int renderWidth;
	private int renderHeight;
	private int surfaceWidth;
	private int surfaceHeight;
	// The clock: time is base at baseNow and goes on at rate. The rate
	// wanted is taken by the frame after it was asked for, from where
	// time is then, so that time never jumps.
	private float base;
	private long baseNow;
	private float rate = 1f;
	private float wanted = 1f;
	private int frame;
	private volatile float startRandom;
	// When the frame before was captured; none after a restart or a
	// pause.
	private long lastCapture;
	private boolean hasLastCapture;
	private float longestDelta = LONGEST_TIME_DELTA;
	private boolean rests;
	// The frames counted since rateSince for the next rate; not
	// counting after a pause, until a frame comes.
	private float frameRate = FIRST_FRAME_RATE;
	private long rateSince;
	private int rateFrames;
	private boolean counting;
	// The clock of the frame drawn last, where a paused clock stands,
	// and whether the clock started again since: see Playback.
	private float lastTime;
	private int lastFrame;
	// What it took on the clock of the wall, never longer than longestDelta,
	// and the speed it went at.
	private float lastDelta = FIRST_TIME_DELTA;
	private float lastSpeed = 1f;
	private float lastRuntime;
	private boolean paused;
	private boolean restarted;

	// At least one pixel, as a target has.
	static int renderSize(int surfaceSize, float quality) {
		return Math.max(1, Math.round(surfaceSize * quality));
	}

	// Where the clock stands after the frame drawn last: what time, frame,
	// runtime and startRandom go on from.
	record Clock(float time, int frame, int lastFrame, float delta,
			float speed, float runtime, float startRandom,
			long runtimeNanos) {
	}

	// GL thread. The clock of the shader of owner.
	@NonNull
	Clock keep() {
		return new Clock(lastTime, frame, lastFrame, lastDelta, lastSpeed,
				lastRuntime, startRandom, runtimeClock.elapsed());
	}

	// GL thread, after restart(). Goes on from clock as Play does from a
	// pause: the next frame is one frame's time after the frame kept, and
	// what was between is in no time.
	void goOn(@NonNull Clock clock, @NonNull Object owner, long now) {
		startRandom = clock.startRandom;
		frame = clock.frame;
		lastTime = clock.time;
		lastFrame = clock.lastFrame;
		lastDelta = clock.delta;
		lastSpeed = clock.speed;
		lastRuntime = clock.runtime;
		rate = wanted;
		base = lastTime + lastDelta * rate;
		baseNow = now;
		lastCapture = now - (long) (lastDelta * NS_PER_SECOND);
		hasLastCapture = true;
		counting = false;
		restarted = false;
		runtimeClock.start(owner, clock.runtimeNanos);
	}

	// Any thread. -1 while owner is not shown.
	long getRuntimeNanos(@NonNull Object owner) {
		return runtimeClock.getElapsedNanos(owner);
	}

	// That of the frame drawn last.
	long ran() {
		return runtimeClock.elapsed();
	}

	// GL thread, when a shader is shown. The runtime counts for this
	// owner and starts at nanos, unless it counts for this owner already.
	void showRuntime(@NonNull Object owner, long nanos) {
		if (runtimeClock.getElapsedNanos(owner) < 0) {
			runtimeClock.start(owner, nanos);
		}
	}

	// When no frames will come for a while: the time until the next
	// one is no frame's duration, and is not counted into the rate.
	void pause() {
		runtimeClock.pause();
		hasLastCapture = false;
		counting = false;
	}

	void post(@NonNull Touch touch) {
		synchronized (lock) {
			if (touch.action() == Touch.DOWN) {
				strokes.clear();
			}
			for (int i = strokes.size() - 1; i >= 0; --i) {
				var was = strokes.get(i);
				if (!places.isDown(was)) {
					strokes.remove(i);
					if (i == 0) {
						// Only where it came: the finger has left.
						strokes.add(0, new Touch(was.action(),
								was.pointers(), was.count()));
					}
				}
			}
			strokes.add(touch);
			if (played != null) {
				played.add(touch);
			}
			list(touch);
			float[] p = touch.pointers();
			if (touch.count() > 0) {
				touchX = p[0];
				touchY = p[1];
				touched = true;
			}
			switch (touch.action()) {
				case Touch.DOWN:
					touchStartX = touchX;
					touchStartY = touchY;
					started = touched;
					touches += touched ? 1 : 0;
					break;
				case Touch.UP:
					for (int i = 0; i < touch.count(); ++i) {
						lift(p, i * 3);
					}
					pointerCount = 0;
					return;
				case Touch.CANCEL:
					// Android says it was no touch.
					pointerCount = 0;
					return;
				default:
					break;
			}
			pointerCount = touch.count();
			System.arraycopy(p, 0, pointers, 0, pointerCount * 3);
			float[] left = touch.lifted();
			if (left != null) {
				lift(left, 0);
			}
		}
	}

	// Any thread. From the next frame on, which has all that was posted
	// until then, the touches go to played too, until this is null.
	void writeDown(@Nullable Played played) {
		synchronized (lock) {
			playedNext = played;
			this.played = null;
		}
	}

	// GL thread, after capture(). What the frame belongs to.
	@Nullable
	Played played() {
		synchronized (lock) {
			return played;
		}
	}

	// Guarded by lock. x and y as shares of the surface, y up, as the list
	// scales them to each pass's own size.
	private void list(@NonNull Touch touch) {
		if (surfaceWidth < 1 || surfaceHeight < 1) {
			return;
		}
		long nanos = 0;
		if (touch.action() == Touch.DOWN && !touch.places().isEmpty()) {
			// A first finger: what seems down still was lost on the way.
			places.cancel(touch.places().get(0).nanos());
		}
		for (var place : touch.places()) {
			var values = place.values().clone();
			values[0] /= surfaceWidth;
			values[1] = 1 - values[1] / surfaceHeight;
			places.add(place.finger(), place.what(), values, place.nanos());
			nanos = place.nanos();
		}
		if (touch.action() == Touch.CANCEL) {
			places.cancel(nanos);
		}
	}

	// Guarded by lock. Keeps the newest where all places are taken.
	private void lift(@NonNull float[] from, int at) {
		if (liftedCount == FrameInputs.MAX_POINTERS) {
			System.arraycopy(lifted, 3, lifted, 0, --liftedCount * 3);
		}
		System.arraycopy(from, at, lifted, liftedCount++ * 3, 3);
	}

	// Any thread. No picture will see the fingers that lifted.
	void release() {
		synchronized (lock) {
			forget();
		}
	}

	// Guarded by lock. A frame has seen these.
	private void forget() {
		liftedCount = 0;
	}

	// Any thread. What fingers did is told to nobody: it came while no
	// frame was drawn, or a state is put back and files remember fingers.
	void skipPlaces() {
		places.skip();
	}

	void postOffset(float x, float y) {
		synchronized (lock) {
			offsetX = x;
			offsetY = y;
		}
	}

	// GL thread. Returns true when the render size changed; the clock
	// restarts only with restart().
	boolean resize(int width, int height) {
		synchronized (lock) {
			surfaceWidth = width;
			surfaceHeight = height;
			return setRenderSize();
		}
	}

	// GL thread. Also restarts the frame number; keeps the quality.
	void restart(long now) {
		float quality;
		synchronized (lock) {
			quality = this.quality;
		}
		restart(quality, now);
	}

	// GL thread. Restarts the clock for a new shader of this quality: the
	// next frame is frame 0, drawn as Playback.Draw.FIRST while paused.
	void restart(float quality, long now) {
		runtimeClock.pause();
		base = 0;
		baseNow = now;
		rate = wanted;
		startRandom = random.get();
		frame = 0;
		restarted = true;
		hasLastCapture = false;
		frameRate = clockRate > 0 ? clockRate : FIRST_FRAME_RATE;
		rateSince = now;
		rateFrames = 0;
		// Paused, no frame comes until Play, which starts counting.
		counting = !paused;
		// Together, so a pointer is never scaled with one of the new
		// quality and the old size.
		synchronized (lock) {
			this.quality = quality;
			setRenderSize();
		}
	}

	// GL thread. The frame-rate limit that holds, the user's or the running
	// shader's fps=, 0 for none.
	void setFps(int fps) {
		longestDelta = fps > 0
				? Math.max(LONGEST_TIME_DELTA, 2f / fps)
				: LONGEST_TIME_DELTA;
	}

	// GL thread, at the start of a frame. How fast time, timeDelta and
	// what they make go from the frame this is told in: 1 is the clock
	// of the wall, 0 stands (SPEC 3.3, ENGINE 2.7).
	void setSpeed(float speed) {
		wanted = speed;
	}

	// GL thread. Whether frames come only when something changed. No pass
	// reads how long they took, but one with fps= counts all of it.
	void setRests(boolean rests) {
		this.rests = rests;
	}

	// GL thread, before a resize() over which the picture goes on: the
	// touches stay where they are in it.
	void stretchTouches(int width, int height) {
		if (surfaceWidth < 1 || surfaceHeight < 1) {
			return;
		}
		float x = width / (float) surfaceWidth;
		float y = height / (float) surfaceHeight;
		synchronized (lock) {
			touchX *= x;
			touchY *= y;
			touchStartX *= x;
			touchStartY *= y;
			for (int i = 0, end = pointerCount * 3; i < end; i += 3) {
				pointers[i] *= x;
				pointers[i + 1] *= y;
			}
			for (int i = 0, end = liftedCount * 3; i < end; i += 3) {
				lifted[i] *= x;
				lifted[i + 1] *= y;
			}
		}
	}

	// Guarded by lock.
	private boolean setRenderSize() {
		int w = renderSize(surfaceWidth, quality);
		int h = renderSize(surfaceHeight, quality);
		boolean changed = w != renderWidth || h != renderHeight;
		renderWidth = w;
		renderHeight = h;
		return changed;
	}

	int getSurfaceWidth() {
		return surfaceWidth;
	}

	int getSurfaceHeight() {
		return surfaceHeight;
	}

	int getRenderWidth() {
		return renderWidth;
	}

	int getRenderHeight() {
		return renderHeight;
	}

	private float firstDelta() {
		return clockRate > 0 ? 1 / clockRate : FIRST_TIME_DELTA;
	}

	// The frames per second of the last time they were counted for
	// more than half a second, which this frame may end.
	private float countFrame(long now) {
		if (clockRate > 0) {
			return clockRate;
		} else if (!counting) {
			rateSince = now;
			rateFrames = 0;
			counting = true;
			return frameRate;
		}
		++rateFrames;
		if (now - rateSince > RATE_WINDOW_NS) {
			frameRate = rateFrames * NS_PER_SECOND / (now - rateSince);
			rateSince = now;
			rateFrames = 0;
		}
		return frameRate;
	}

	// GL thread. Stops the clock at the frame drawn last, or lets it run
	// on from there: the first frame after is one frame's time later.
	void setPaused(boolean paused, long now) {
		if (this.paused == paused) {
			return;
		}
		this.paused = paused;
		if (paused) {
			runtimeClock.pause();
			counting = false;
			return;
		}
		// Another shader's clock started meanwhile: the frame drawn last
		// is not of it.
		if (restarted) {
			counting = false;
			return;
		}
		rate = wanted;
		base = lastTime + lastDelta * rate;
		baseNow = now;
		lastCapture = now - (long) (lastDelta * NS_PER_SECOND);
		hasLastCapture = true;
		// The rate is counted from the first frame on, not over the time
		// it stood.
		counting = false;
	}

	// GL thread.
	float lastTime() {
		return lastTime;
	}

	// GL thread.
	int lastFrame() {
		return lastFrame;
	}

	// GL thread. Q in Playback's table: the rate measured last, which
	// the frameRate uniform has while paused.
	float frameRate() {
		return frameRate;
	}

	// GL thread. Since the frame drawn last.
	boolean restarted() {
		return restarted;
	}

	// GL thread, once at the start of a frame: the frame as it runs.
	@NonNull
	FrameInputs capture(long now, float fTimeMax) {
		return capture(Playback.Draw.FRAME, now, fTimeMax);
	}

	// GL thread, once at the start of a frame: the clock of draw, as the
	// table in Playback says; the frame becomes the frame drawn last.
	@NonNull
	FrameInputs capture(@NonNull Playback.Draw draw, long now,
			float fTimeMax) {
		var in = frameInputs;
		if (draw != Playback.Draw.FRAME) {
			rate = wanted;
		}
		float used = rate;
		switch (draw) {
			case FIRST -> {
				in.time = 0;
				in.frame = frame++;
				lastDelta = firstDelta();
				in.frameRate = frameRate;
				in.runtime = seconds(runtimeClock.elapsed());
			}
			case STEP -> {
				in.time = lastTime + lastDelta * used;
				in.frame = frame++;
				in.frameRate = frameRate;
				in.runtime = seconds(runtimeClock.add(
						(long) (lastDelta * NS_PER_SECOND)));
			}
			case AGAIN -> {
				in.time = lastTime;
				in.frame = lastFrame;
				used = lastSpeed;
				in.frameRate = frameRate;
				in.runtime = lastRuntime;
			}
			default -> {
				in.time = base + used * (now - baseNow) / NS_PER_SECOND;
				in.runtime = seconds(runtimeClock.advance(now));
				in.frame = frame++;
				float wall = hasLastCapture
						? (now - lastCapture) / NS_PER_SECOND
						: firstDelta();
				lastDelta = hasLastCapture ? Math.min(wall, longestDelta)
						: firstDelta();
				// A picture that rests is told how long it did.
				in.timeDelta = hasLastCapture && rests ? wall : lastDelta;
				lastCapture = now;
				hasLastCapture = true;
				if (wanted != rate) {
					base = in.time;
					baseNow = now;
					rate = wanted;
				}
				if (rests) {
					counting = false;
					in.frameRate = frameRate;
				} else {
					in.frameRate = countFrame(now);
				}
			}
		}
		if (draw != Playback.Draw.FRAME) {
			in.timeDelta = lastDelta;
		}
		in.speed = used;
		restarted = false;
		lastTime = in.time;
		lastFrame = in.frame;
		lastSpeed = used;
		lastRuntime = in.runtime;
		synchronized (lock) {
			fill(in, fTimeMax);
			// This frame has seen them.
			forget();
			if (playedNext != null) {
				played = playedNext;
				playedNext = null;
				played.begin(strokes, now);
			}
			if (played != null) {
				played.log.seen(played, now);
			}
		}
		return in;
	}

	// GL thread, instead of capture(): the frame of a picture drawn again. Of
	// one between two the fingers are as they are now, those that came and
	// left since the one before with them, which stay for the next.
	@NonNull
	FrameInputs again(@NonNull LivePicture.Again what) {
		var in = frameInputs;
		var next = what.next().in;
		restarted = false;
		synchronized (lock) {
			in.touches = touchesSeen;
			fill(in, next.fTimeMax);
			if (!what.isBetween()) {
				touchesSeen = touches;
				forget();
			}
		}
		if (!what.isBetween()) {
			// Its numbers; the lists go by this engine's own.
			next.places = places;
			next.placed.set(in.placed);
			in.scale(next, (int) next.width, (int) next.height);
			return in;
		}
		var before = what.before().in;
		float part = what.part();
		in.time = before.time + (next.time - before.time) * part;
		in.runtime = before.runtime + (next.runtime - before.runtime) * part;
		in.timeDelta = next.timeDelta * part;
		in.soundPosition = before.soundPosition + Math.round(
				(next.soundPosition - before.soundPosition) * part);
		in.offsetX = before.offsetX + (next.offsetX - before.offsetX) * part;
		in.offsetY = before.offsetY + (next.offsetY - before.offsetY) * part;
		in.speed = next.speed;
		in.frame = next.frame;
		in.frameRate = next.frameRate;
		in.startRandom = next.startRandom;
		return in;
	}

	private static float seconds(long nanos) {
		return (float) (nanos / 1000000000.0);
	}

	// Any thread. What the fingers do now, for another than the picture,
	// which keeps in and its own clock: only the fingers still down, as a
	// lift is for the picture alone.
	void copyTo(@NonNull FrameInputs in) {
		synchronized (lock) {
			fill(in, in.fTimeMax);
			in.pointerCount -= in.lifted;
			in.lifted = 0;
		}
	}

	private void fill(@NonNull FrameInputs in, float fTimeMax) {
		in.fTimeMax = fTimeMax;
		in.startRandom = startRandom;
		synchronized (lock) {
			in.surfaceWidth = surfaceWidth;
			in.surfaceHeight = surfaceHeight;
			in.width = renderWidth;
			in.height = renderHeight;
			in.screenWidth = renderWidth;
			in.screenHeight = renderHeight;
			// From the bottom left, in render pixels, as the engine has
			// always given them.
			in.touchX = touched ? touchX * quality : 0;
			in.touchY = touched ? renderHeight - touchY * quality : 0;
			in.touchStartX = started ? touchStartX * quality : 0;
			in.touchStartY = started
					? renderHeight - touchStartY * quality
					: 0;
			in.touchBegan = in.touches != touches;
			in.touches = touches;
			in.mouseX = touched ? in.touchX / renderWidth : 0;
			in.mouseY = touched ? 1 - touchY * quality / renderHeight : 0;
			in.down = pointerCount > 0;
			in.pointerCount = 0;
			in.lifted = 0;
			add(in, pointers, pointerCount);
			// After those still down, so that pointers[0] stays theirs.
			in.lifted = add(in, lifted, liftedCount);
			in.offsetX = offsetX;
			in.offsetY = offsetY;
			in.places = places;
			places.snapshot(in.placed);
		}
	}

	// Guarded by lock. Appends what there is room for.
	private int add(@NonNull FrameInputs in, @NonNull float[] from,
			int count) {
		int added = Math.min(count, FrameInputs.MAX_POINTERS - in.pointerCount);
		for (int i = 0; i < added * 3; i += 3) {
			int to = in.pointerCount * 3 + i;
			in.pointers[to] = from[i] * quality;
			in.pointers[to + 1] = renderHeight - from[i + 1] * quality;
			in.pointers[to + 2] = from[i + 2];
		}
		in.pointerCount += added;
		return added;
	}
}
