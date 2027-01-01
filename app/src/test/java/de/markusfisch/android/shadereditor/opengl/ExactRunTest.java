package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.Preparation;

// A run on a phone whose clock goes 300 ms on with every picture.
public class ExactRunTest {
	private static final int RATE = 48000;
	// 7 Jan. 2027, 0:00 UTC.
	private static final ExactRun.Start START = new ExactRun.Start(
			5000000000L, 1799280000000L, .25f);

	private static final class Phone implements EngineHost,
			SoundPlayer.Opener {
		long now;
		SensorRegistry sensors = new FakeSensors();

		@NonNull
		@Override
		public SensorRegistry sensors() {
			return sensors;
		}

		@Override
		public long nanoTime() {
			throw new AssertionError("the phone's clock");
		}

		@NonNull
		@Override
		public SoundPlayer.Opener speaker() {
			return this;
		}

		@Override
		public int rate() {
			return RATE;
		}

		@Nullable
		@Override
		public SoundPlayer.Speaker open(
				@NonNull Consumer<SoundPlayer.Loss> lost) {
			throw new AssertionError("heard");
		}

		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			throw new AssertionError(permission);
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			throw new AssertionError("asked");
		}

		@Nullable
		@Override
		public LifecycleOwner cameraOwner() {
			throw new AssertionError("camera");
		}
	}

	private final Phone phone = new Phone();
	private final FakeGlDevice device = new FakeGlDevice() {
		@Override
		void finish() {
			super.finish();
			phone.now += 300000000L;
		}
	};
	// The pictures taken, by their time in the film.
	private final List<Long> taken = new ArrayList<>();
	private ExactRun run;

	private static Preparation shader(String... head) {
		return prepare("main.frag", lines(lines(head),
				"uniform float time;", "uniform float timeDelta;",
				"uniform float frameRate;", "uniform float runtime;",
				"uniform float startRandom;", "uniform int frame;",
				"uniform vec3 daytime;", "void main() {}"));
	}

	private ExactRun.End run(Preparation preparation, int fps, double day,
			int count, ExactRun.Taker also) throws InterruptedException {
		taken.clear();
		run = new ExactRun(phone, START, fps, day);
		var engine = new ShaderEngine(run, device);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(preparation, 1f, "main.frag", null);
		try {
			return run.run(engine, count, (number, nanos) -> {
				assertEquals(taken.size(), number);
				taken.add(nanos);
				return also.take(number, nanos);
			});
		} finally {
			run.end();
			engine.onDetached();
		}
	}

	private float value(String name) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var value = device.draws.get(i).uniforms().get(name);
			if (value != null) {
				return value[0];
			}
		}
		throw new AssertionError(name);
	}

	private void assertClocks(int fps) throws InterruptedException {
		assertEquals(ExactRun.End.WHOLE, run(shader(), fps, 1, 3 * fps,
				(n, nanos) -> {
					assertEquals(n * 1e9 / fps, nanos, .5);
					assertEquals(n, value("frame"), 0);
					assertEquals(n / (float) fps, value("time"), 1e-6f);
					assertEquals(n / (float) fps, value("runtime"), 1e-6f);
					assertEquals(1f / fps, value("timeDelta"), 1e-7f);
					assertEquals(fps, value("frameRate"), 1e-3f);
					assertEquals(.25f, value("startRandom"), 0);
					return true;
				}));
		assertEquals(3 * fps, taken.size());
		assertTrue(phone.now >= 3 * fps * 300000000L);
	}

	@Test
	public void everyClockIsTheFilms() throws Exception {
		assertClocks(60);
		assertClocks(30);
	}

	@Test
	public void aPassAtItsOwnPaceGoesByTheFilm() throws Exception {
		var project = prepare("main.frag", lines(
						"#pragma se input \"slow.frag\"",
						"uniform sampler2D slow;", "void main() {}"),
				"slow.frag", lines("#pragma se pass fps=15",
						"uniform int frame;", "uniform float time;",
						"void main() {}"));
		assertEquals(ExactRun.End.WHOLE, run(project, 60, 1, 120,
				(n, nanos) -> {
					assertEquals(n / 4, value("frame"), 0);
					assertEquals(n / 4 / 15f, value("time"), 1e-5f);
					return true;
				}));
	}

	@Test
	public void twoOfTheSameStartAreTheSame() throws Exception {
		var all = new ArrayList<List<String>>();
		for (int i = 0; i < 2; ++i) {
			device.draws.clear();
			run(shader(), 30, 1, 60, (n, nanos) -> true);
			var said = new ArrayList<String>();
			for (var draw : device.draws) {
				var uniforms = new TreeMap<String, String>();
				draw.uniforms().forEach((name, value) -> uniforms.put(name,
						Arrays.toString(value)));
				said.add(uniforms.toString());
			}
			all.add(said);
		}
		assertFalse(all.get(0).isEmpty());
		assertEquals(all.get(0), all.get(1));
	}

	// A day in ten seconds: an hour is 12.5 pictures of 30.
	@Test
	public void theDayMayGoFaster() throws Exception {
		var hours = new ArrayList<Float>();
		run(shader(), 30, 8640, 300, (n, nanos) -> {
			hours.add(value("daytime"));
			assertEquals(n / 30f, value("time"), 1e-5f);
			return true;
		});
		for (int n = 0; n < 300; ++n) {
			assertEquals(hours.get(0) + n * 24. / 300, (hours.get(n) +
					(hours.get(n) < hours.get(0) ? 24 : 0)), 1);
		}
	}

	@Test
	public void itEndsAtOnceAndSaysWhy() throws Exception {
		assertEquals(ExactRun.End.ENDED, run(shader(), 30, 1, 60,
				(n, nanos) -> {
					if (n == 4) {
						run.end();
					}
					return true;
				}));
		assertEquals(5, taken.size());
		assertEquals(ExactRun.End.CAMERA, run(prepare("main.frag", lines(
				"uniform vec2 cameraAddent;", "void main() {}")), 30, 1, 60,
				(n, nanos) -> true));
		assertEquals(ExactRun.End.BROKEN, run(prepare("main.frag", lines(
				"#pragma se input \"gone.frag\"", "uniform sampler2D gone;",
				"void main() {}")), 30, 1, 60, (n, nanos) -> true));
		assertEquals(List.of(), taken);
	}

	@Test
	public void stepsAreAsManyInEveryPicture() throws Exception {
		var project = prepare("main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "void main() {}"),
				"sim.frag", lines("#pragma se pass steps=4",
						"uniform int frame;", "uniform float timeDelta;",
						"void main() {}"));
		assertEquals(ExactRun.End.WHOLE, run(project, 30, 1, 60,
				(n, nanos) -> {
					assertEquals(4 * n + 3, value("frame"), 0);
					assertEquals(1 / 120f, value("timeDelta"), 1e-7f);
					return true;
				}));
	}

	// A phone that is turned all the while, and says so from another thread,
	// late.
	@Test
	public void sensorsStayAsTheyWere() throws Exception {
		var all = new ArrayList<SensorEventListener>();
		phone.sensors = new FakeSensors(Sensor.TYPE_GRAVITY,
				Sensor.TYPE_MAGNETIC_FIELD) {
			@Override
			public boolean register(@NonNull SensorEventListener listener,
					int type, int period) {
				if (!super.register(listener, type, period)) {
					return false;
				}
				all.add(listener);
				new Thread(() -> listener.onSensorChanged(
						SensorEvents.of(1, 3, 4, 5))).start();
				return true;
			}
		};
		var shader = prepare("main.frag", lines("uniform vec3 gravity;",
				"uniform vec3 magnetic;", "void main() {}"));
		assertEquals(ExactRun.End.WHOLE, run(shader, 30, 1, 30,
				(n, nanos) -> {
					for (var one : all) {
						one.onSensorChanged(SensorEvents.of(2 + n, n, n, n));
					}
					assertEquals(3, value("gravity"), 1e-3f);
					// Smoothed: from the first picture what it comes to.
					assertEquals(3, value("magnetic"), 1e-2f);
					return true;
				}));
		assertEquals(2, all.size());
		assertEquals(2, ((FakeSensors) phone.sensors).unregistrations.size());
	}

	@Test
	public void aLostContextIsSaid() throws Exception {
		var calls = new ArrayList<String>();
		run = new ExactRun(phone, START, 30, 1);
		var context = new SoundContext.Egl(8, 4, 0) {
			@Override
			public int open() {
				return 3;
			}

			@Override
			boolean isCurrent() {
				return taken.size() < 3;
			}

			@Override
			public void close() {
				calls.add("closed");
			}
		};
		assertEquals(ExactRun.End.LOST, run.run(context,
				new ShaderEngine(run, device), 8, 4, engine ->
						engine.setPlan(shader(), 1f, "main.frag", null), 60,
				(n, nanos) -> taken.add(nanos)));
		assertEquals(3, taken.size());
		assertEquals(List.of("closed"), calls);
	}
}
