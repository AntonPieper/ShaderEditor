package de.markusfisch.android.shadereditor.opengl;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.util.Predicate;
import androidx.lifecycle.LifecycleOwner;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.hardware.AbstractListener;
import de.markusfisch.android.shadereditor.hardware.InputLog;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.Said;

/**
 * Draws a shader picture by picture, off the screen: an engine of its own
 * whose every clock stands while a picture and the sound until then are made,
 * however long that takes. Of what was Played it draws the pictures one saw,
 * as they were, and others between them, for which fingers, sensors and the
 * microphone say what they did until then. Else no finger touches it, sensors
 * stay as they are at the start, and it hears nothing. Once.
 */
public final class ExactRun implements EngineHost, SoundPlayer.Opener,
		SoundPlayer.Speaker {
	/**
	 * What two runs have in common that are to be the same: System.nanoTime()
	 * and the clock on the wall at the first picture, and startRandom.
	 */
	public record Start(long nanos, long millis, float random) {
	}

	public enum End {
		WHOLE,
		/** By end(), or by who takes the pictures. */
		ENDED,
		/** It reads the camera. */
		CAMERA,
		/** The context was lost. */
		LOST,
		/** The shader does not draw, or its sound broke off. */
		BROKEN
	}

	public interface Taker {
		/**
		 * The picture number, from 0, is on the surface, nanos after the
		 * first. False to end.
		 */
		boolean take(int number, long nanos) throws InterruptedException;
	}

	// One that says nothing is no reason to wait for ever.
	private static final int SENSOR_MILLIS = 1000;
	// So often a smoothed sensor is told its first reading, to say that.
	private static final int SMOOTH = 64;

	private final EngineHost host;
	private final Start start;
	private final int fps;
	private final double day;
	// Kept: the phone's may change meanwhile, as when headphones come.
	private final int rate;
	// A permit when the engine asks for a frame.
	private final Semaphore asked = new Semaphore(0);
	@Nullable
	private Played played;
	@Nullable
	private InputLog.Replay replay;
	// As Played.again().
	@NonNull
	private List<LivePicture.Again> again = List.of();
	// Whether who takes the pictures has the one at so many nanoseconds.
	@NonNull
	private Predicate<Long> has = nanos -> false;
	// Since the first picture.
	private volatile long nanos;
	private volatile boolean camera;
	private volatile boolean over;
	// Guarded by this: the pairs the picture needs, and those made.
	private long due;
	private long written;

	/**
	 * @param host what is outside of the picture
	 * @param fps  pictures a second
	 * @param day  how many times as fast as time the clock on the wall goes
	 */
	public ExactRun(@NonNull EngineHost host, @NonNull Start start, int fps,
			double day) {
		this.host = host;
		this.start = start;
		this.fps = fps;
		this.day = day;
		rate = host.speaker().rate();
	}

	/** Of what was played, in its own time: played.pictures(fps), not none. */
	public ExactRun(@NonNull EngineHost host, @NonNull Played played,
			int fps) {
		this(host, played, played.again(fps), fps);
	}

	private ExactRun(@NonNull EngineHost host, @NonNull Played played,
			@NonNull List<LivePicture.Again> again, int fps) {
		this(host, played.start(again.get(1)), fps, 1);
		this.played = played;
		this.again = again;
		replay = played.log.new Replay();
	}

	/**
	 * Before run(), of what was played. A picture that has is true of, so many
	 * nanoseconds after the first, is drawn only where a later one needs it.
	 */
	public void spare(@NonNull Predicate<Long> has) {
		this.has = has;
	}

	/** As Played.lacks(), of what it draws. */
	public boolean lacks(@NonNull long[] shown, int from, int to) {
		return played == null || played.lacks(fps, shown, from, to);
	}

	// Whether picture is not to be drawn: it is there, and none that is drawn
	// goes on from it. Where each stands alone, that is one until the next
	// that one saw.
	private boolean isSpare(@NonNull ShaderEngine engine, int picture) {
		if (picture < 0 || again.isEmpty() || !isThere(picture)) {
			return false;
		} else if (again.get(picture + 1).isBetween()) {
			return true;
		} else if (!engine.standsAlone()) {
			return false;
		}
		for (int next = picture + 1; next + 1 < again.size(); ++next) {
			if (!isThere(next) || !again.get(next + 1).isBetween()) {
				return isThere(next);
			}
		}
		return true;
	}

	private boolean isThere(int picture) {
		return has.test(again.get(picture + 1).nanos() - start.nanos);
	}

	/**
	 * Draws count pictures of what set hands the engine, on a thread without
	 * a context. In take() the picture's is current.
	 */
	@NonNull
	public End run(int width, int height, @NonNull Consumer<ShaderEngine> set,
			int count, @NonNull Taker taker) throws InterruptedException {
		return run(new SoundContext.Egl(width, height,
						Process.THREAD_PRIORITY_DEFAULT),
				new ShaderEngine(this), width, height, set, count, taker);
	}

	@NonNull
	End run(@NonNull SoundContext.Egl context, @NonNull ShaderEngine engine,
			int width, int height, @NonNull Consumer<ShaderEngine> set,
			int count, @NonNull Taker taker) throws InterruptedException {
		try {
			if (context.open() < 3) {
				return End.BROKEN;
			}
			engine.onContextCreated(3);
			engine.onSurfaceChanged(width, height);
			set.accept(engine);
			var end = run(engine, count, (number, nanos) ->
					context.isCurrent() && taker.take(number, nanos));
			return over || end == End.WHOLE || context.isCurrent() ? end
					: End.LOST;
		} finally {
			end();
			context.close();
			engine.onDetached();
		}
	}

	@NonNull
	End run(@NonNull ShaderEngine engine, int count, @NonNull Taker taker)
			throws InterruptedException {
		engine.setRenderRequester(asked::release);
		engine.setAudible(true);
		if (played != null) {
			replay.give(Touch.class, said -> engine.pointer((Touch) said));
			var shader = played.shader;
			if (shader == null) {
				return End.ENDED;
			}
			shader.accept(engine);
			for (var tuning : engine.tunings()) {
				replay.give(tuning.name, said -> tuning.set((double[]) said));
			}
		}
		for (int i = again.isEmpty() ? 0 : -1; i < count; ++i) {
			goTo(i);
			boolean spare = isSpare(engine, i);
			if (spare && !again.get(i + 1).isBetween()) {
				engine.skip(again.get(i + 1));
			} else if (!spare && !again.isEmpty()) {
				engine.setAgain(again.get(i + 1));
			}
			boolean cold = !spare;
			while (cold) {
				asked.drainPermits();
				boolean draws = engine.drawExactly();
				if (over || camera || !draws) {
					return over ? End.ENDED : camera ? End.CAMERA : End.BROKEN;
				}
				cold = engine.isCold();
				if (cold) {
					asked.acquire();
				}
			}
			if (over || i >= 0 && !taker.take(i, nanos)) {
				return End.ENDED;
			}
		}
		// The sound of the last picture.
		goTo(count);
		boolean sounds = engine.awaitSound();
		return over ? End.ENDED : sounds ? End.WHOLE : End.BROKEN;
	}

	public int fps() {
		return fps;
	}

	/** How long a film of its first count pictures is, in nanoseconds. */
	public long lasts(int count) {
		return again.isEmpty() ? nanos(count, fps)
				: again.get(count).nanos() - start.nanos + nanos(1, fps);
	}

	/** Any thread. It stops before its next picture. */
	public synchronized void end() {
		over = true;
		notifyAll();
		asked.release();
	}

	synchronized void goTo(long picture) {
		if (replay == null) {
			nanos = nanos(picture, fps);
			due = picture * rate / fps;
		} else if (picture + 1 < again.size()) {
			var what = again.get((int) picture + 1);
			nanos = what.nanos() - start.nanos;
			replay.goTo(what.nanos());
			// What was heard then, from the block on that it begins with.
			int from = again.get(0).next().in.soundPosition;
			int to = what.next().in.soundPosition;
			int before = what.before().in.soundPosition;
			due = Math.max(0, before + Math.round((to - before) * what.part()) -
					(from + SoundPlayer.BLOCK - 1) / SoundPlayer.BLOCK *
							SoundPlayer.BLOCK);
		}
		notifyAll();
	}

	/** When a picture is shown. */
	public static long nanos(long picture, int fps) {
		return (picture * 1000000000L + fps / 2) / fps;
	}

	@Override
	public long nanoTime() {
		return start.nanos + nanos;
	}

	@NonNull
	@Override
	public WallClock wallClock() {
		return () -> start.millis + (long) (nanos / 1e6 * day);
	}

	@Override
	public float startRandom() {
		return start.random;
	}

	@Override
	public float clockRate() {
		return fps;
	}

	@Override
	public float refreshRate() {
		return fps;
	}

	@NonNull
	@Override
	public SoundPlayer.Opener speaker() {
		return this;
	}

	@Override
	public int rate() {
		return rate;
	}

	@Nullable
	@Override
	public SoundPlayer.Speaker open(
			@NonNull Consumer<SoundPlayer.Loss> lost) {
		return over ? null : this;
	}

	@Override
	public boolean waits() {
		return true;
	}

	@Override
	public int buffer() {
		return 0;
	}

	@Override
	public synchronized boolean write(@NonNull short[] pairs) {
		written += pairs.length / 2;
		try {
			while (!over && written > due) {
				wait();
			}
		} catch (InterruptedException e) {
			return false;
		}
		return !over;
	}

	@Override
	public synchronized long played() {
		return due;
	}

	@Override
	public void close() {
	}

	// Each sensor says its first reading alone, before register() returns.
	@NonNull
	@Override
	public SensorRegistry sensors() {
		var phone = host.sensors();
		var firsts = new HashMap<SensorEventListener, SensorEventListener>();
		return new SensorRegistry() {
			@Override
			public boolean register(@NonNull SensorEventListener listener,
					int sensorType, int period) {
				if (replay != null && replay.give((AbstractListener) listener,
						sensorType, period)) {
					return true;
				}
				var came = new CountDownLatch(1);
				var first = new SensorEventListener() {
					@Override
					public void onSensorChanged(SensorEvent event) {
						int times = came.getCount() == 0 ? 0
								: period == STEADY ? SMOOTH : 1;
						for (int i = 0; i < times; ++i) {
							listener.onSensorChanged(event);
						}
						came.countDown();
					}

					@Override
					public void onAccuracyChanged(Sensor sensor, int accuracy) {
					}
				};
				if (!phone.register(first, sensorType, period)) {
					return false;
				}
				firsts.put(listener, first);
				try {
					came.await(SENSOR_MILLIS, TimeUnit.MILLISECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				return true;
			}

			@Override
			public void unregister(@NonNull SensorEventListener listener) {
				var first = firsts.remove(listener);
				if (first != null) {
					phone.unregister(first);
				}
			}

			@NonNull
			@Override
			public Runnable watchScreenTurn(@NonNull ScreenTurn onTurn) {
				return phone.watchScreenTurn(onTurn);
			}

			@Nullable
			@Override
			public Found find(@NonNull String word) {
				return phone.find(word);
			}
		};
	}

	// Only who reads the camera asks.
	@Nullable
	@Override
	public LifecycleOwner cameraOwner() {
		camera = true;
		return null;
	}

	@Override
	public boolean hasMicrophone() {
		return replay != null;
	}

	@NonNull
	@Override
	public MicInputListener.Opener microphone() {
		return host.microphone();
	}

	@NonNull
	@Override
	public MicInputListener.Opener playback() {
		return host.playback();
	}

	@Override
	public boolean feeds(@NonNull MicInputListener listener) {
		if (!replay.give(listener, 0, 0)) {
			// It heard nothing then either.
			listener.end();
		}
		return true;
	}

	@Override
	public boolean hasPlayback() {
		return replay != null;
	}

	@Override
	public boolean onPermissionNeeded(@NonNull String permission,
			@NonNull Runnable granted, @NonNull Runnable denied) {
		return false;
	}

	@Override
	public boolean onNotificationAccessNeeded() {
		return false;
	}

	@NonNull
	@Override
	public Context context() {
		return host.context();
	}

	@NonNull
	@Override
	public Song.Opener songs() {
		return host.songs();
	}

	@Override
	public int soundRate() {
		return rate;
	}

	// What is known. The app asks for more by the time of its own clock: by a
	// day in seconds it would ask all the time.
	@NonNull
	@Override
	public Weather weather() {
		var known = host.weather();
		return new Weather() {
			@Nullable
			@Override
			public Place place() {
				return known.place();
			}

			@Nullable
			@Override
			public Now at(long millis) {
				return known.at(millis);
			}

			@Nullable
			@Override
			public Said lack(long millis) {
				return known.lack(millis);
			}

			@NonNull
			@Override
			public Runnable watch(@NonNull Runnable changed) {
				return known.watch(changed);
			}
		};
	}

	@Override
	public int screenTurn() {
		return host.screenTurn();
	}

	@NonNull
	@Override
	public int[] covered() {
		return host.covered();
	}
}
