package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;

import java.nio.Buffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;

// A run on a phone whose clock goes 300 ms on with every picture, and whose
// decoder is late for every piece.
public class ExactRunTest {
	private static final int RATE = 48000;
	// 7 Jan. 2027, 0:00 UTC.
	private static final ExactRun.Start START = new ExactRun.Start(
			5000000000L, 1799280000000L, .25f);

	private static final class Phone implements EngineHost,
			SoundPlayer.Opener {
		long now;
		int rate = RATE;
		SensorRegistry sensors = new FakeSensors();
		Weather weather = Weather.NONE;

		@NonNull
		@Override
		public Weather weather() {
			return weather;
		}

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
			return rate;
		}

		@Nullable
		@Override
		public SoundPlayer.Speaker open(
				@NonNull Consumer<SoundPlayer.Loss> lost) {
			throw new AssertionError("heard");
		}

		@NonNull
		@Override
		public Song.Opener songs() {
			return file -> new Ramp();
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

	// Says where it is, and gives nothing 50 times before each piece.
	private static final class Ramp implements Song {
		private int at;
		private int late;

		static float value(int pair) {
			return (pair % 20000) / 40000f + .25f;
		}

		@Override
		public long micros() {
			return 60000000;
		}

		@Override
		public void seek(long micros) {
			assertEquals(0, micros);
			at = 0;
		}

		@Nullable
		@Override
		public Piece read() {
			if (++late % 50 != 0) {
				Thread.yield();
				return null;
			}
			var pairs = new float[2 * 1000];
			for (int i = 0; i < pairs.length; ++i) {
				pairs[i] = value(at + i / 2);
			}
			var piece = new Piece(pairs, RATE, at * 1000000L / RATE);
			at += 1000;
			return piece;
		}

		@Override
		public void close() {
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
	private final List<short[]> heard = Collections.synchronizedList(
			new ArrayList<>());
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
		heard.clear();
		run = new ExactRun(phone, START, fps, day);
		var engine = new ShaderEngine(run, device);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		engine.setSoundTap((place, pairs) -> {
			assertEquals(heard.size() * SoundPlayer.BLOCK, place);
			heard.add(pairs.clone());
		});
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

	private static Preparation song() {
		var song = new byte[1000];
		song[0] = song[1] = (byte) 0xff;
		var main = lines("", "#pragma se sound \"Song.mp3\"",
				"uniform int soundPosition;", "void main() {}")
				.getBytes(StandardCharsets.UTF_8);
		var prepared = Preparation.prepare(file -> file.equals(
				path("main.frag")) ? new ProjectFiles.Content(main, "main")
				: file.equals(path("Song.mp3"))
				? new ProjectFiles.Content(song, "song") : null,
				path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), prepared.diagnostics());
		return prepared;
	}

	@Test
	public void noSampleIsMissing() throws Exception {
		assertEquals(ExactRun.End.WHOLE, run(song(), 30, 1, 60,
				(n, nanos) -> {
					assertEquals(n * RATE / 30, value("soundPosition"), 0);
					return true;
				}));
		assertTrue(heard.size() * SoundPlayer.BLOCK >= 2 * RATE);
		// Behind the fade at the start; ahead of the end, which fades out.
		for (int i = 2 * SoundPlayer.BLOCK; i < 2 * RATE; ++i) {
			assertEquals("" + i, Ramp.value(i) * Short.MAX_VALUE,
					heard.get(i / SoundPlayer.BLOCK)[
							2 * (i % SoundPlayer.BLOCK)], 1.5);
		}
	}

	// Headphones come in the midst of it. The film's sound has the rate it
	// began with.
	@Test
	public void theSoundKeepsItsRate() throws Exception {
		assertEquals(ExactRun.End.WHOLE, run(song(), 30, 1, 60,
				(n, nanos) -> {
					phone.rate = n < 30 ? RATE : 44100;
					assertEquals(n * RATE / 30, value("soundPosition"), 0);
					return true;
				}));
		assertTrue(heard.size() * SoundPlayer.BLOCK >= 2 * RATE);
	}

	// As the blocks of a shader's own sound follow, drawn in a context of
	// its own; by what is due alone.
	@Test
	public void aSoundThatIsDrawnFollowsToo() throws Exception {
		var blocks = new AtomicInteger();
		var sounds = new FakeGlDevice() {
			@Override
			String readFloats(int width, int height,
					@NonNull Buffer buffer) {
				var draw = draws.get(draws.size() - 1);
				assertEquals(blocks.getAndIncrement() * SoundPlayer.BLOCK,
						draw.uniforms().get("soundPosition")[0], 0);
				return super.readFloats(width, height, buffer);
			}
		};
		sounds.extensions = "GL_EXT_color_buffer_half_float";
		sounds.floats = draw -> new float[]{.5f, .5f, 0, 0};
		run = new ExactRun(phone, START, 30, 1);
		var sound = new EngineSound(run, new EngineInputs(),
				() -> new SoundContext() {
					@NonNull
					@Override
					public GlDevice device() {
						return sounds;
					}

					@Override
					public int open() {
						return 3;
					}

					@Override
					public void close() {
					}
				}, () -> {
		}, why -> {
		});
		var given = new AtomicInteger();
		sound.setTap((place, pairs) -> assertEquals(
				given.getAndIncrement() * SoundPlayer.BLOCK, place));
		sound.setAudible(true);
		sound.show(new PlanShader(prepare("main.frag", lines(
				"#pragma se sound \"Song.frag\"", "void main() {}"),
				"Song.frag", lines("uniform vec2 touch;",
						"uniform int soundPosition;", "void main() {}")), 1f,
				"fix"), true, null);
		for (int n = 0; n <= 60; ++n) {
			run.goTo(n);
			assertTrue(sound.awaitMade());
			// One more than is due, and two made ahead: no other number.
			int due = n * RATE / 30 / SoundPlayer.BLOCK + 1;
			assertEquals(due, given.get());
			assertEquals(due + 2, blocks.get());
		}
		run.end();
		sound.end();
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

	// The compass is turned with the screen.
	@Test
	public void theSensorsKnowHowTheScreenIsTurned() {
		var ended = new AtomicInteger();
		phone.sensors = new FakeSensors() {
			@NonNull
			@Override
			public Runnable watchScreenTurn(@NonNull ScreenTurn onTurn) {
				onTurn.onTurn(Surface.ROTATION_90);
				return ended::incrementAndGet;
			}
		};
		var turns = new ArrayList<Integer>();
		new ExactRun(phone, START, 30, 1).sensors()
				.watchScreenTurn(turns::add).run();
		assertEquals(List.of(Surface.ROTATION_90), turns);
		assertEquals(1, ended.get());
	}

	// A day in ten seconds reads the weather of its hours, and has the app
	// ask nobody for more.
	@Test
	public void theWeatherIsWhatIsKnown() throws Exception {
		phone.weather = new Weather() {
			@Override
			public Now at(long millis) {
				return new Now(0, (millis - START.millis()) / 3600000f, 0, 0,
						0, 0, 0, 0, false);
			}

			@Override
			public void wanted(long millis, boolean weather) {
				throw new AssertionError("asked");
			}
		};
		assertEquals(ExactRun.End.WHOLE, run(prepare("main.frag", lines(
						"uniform float weatherTemperature;",
						"void main() {}")), 30, 8640, 300,
				(n, nanos) -> {
					// It moves on once a minute.
					assertEquals(n * 24 / 300f, value("weatherTemperature"),
							1 / 60f + 1e-3f);
					return true;
				}));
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
