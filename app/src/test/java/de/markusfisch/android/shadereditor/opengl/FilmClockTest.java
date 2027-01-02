package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.hardware.Sensor;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.film.FilmTaken;
import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.project.Preparation;

// A film on phones of any speed: the test turns their clock.
public class FilmClockTest {
	private static final long SECOND = 1000000000L;
	private static final long MS = 1000000L;
	private static final long STEP = SECOND / 30;
	private static final String TIME = lines(
			"uniform float time;",
			"uniform float timeDelta;",
			"uniform float runtime;",
			"uniform float frameRate;",
			"uniform vec4 date;",
			"void main() { gl_FragColor = date + time + timeDelta + runtime +",
			"		frameRate; }");
	private static final String TOUCH = lines(
			"uniform vec2 touch;",
			"void main() { gl_FragColor = touch.xyxy; }");

	private final FakeSensors sensors = new FakeSensors(
			Sensor.TYPE_GYROSCOPE) {
		@Override
		public Found find(@NonNull String word) {
			return word.equals("gyroscopeReadings")
					? new Found(Sensor.TYPE_GYROSCOPE, MOTION, false) : null;
		}
	};
	private final FakeGlDevice device = new FakeGlDevice();
	private final ShaderEngine engine = new ShaderEngine(new Host(), device);
	private long now = 5 * SECOND;
	private float screen = 60;
	private FilmTaken film;
	// The time each picture of the film was drawn with.
	private final List<Float> drawn = new ArrayList<>();

	// Dragged on a screen of 120, of which a film takes each other picture, or
	// none for a while as the encoder has no room: the one that then stands is
	// in it nevertheless, and nothing is asked for once it is.
	@Test
	public void whatStandsAfterADragIsInTheFilm() {
		long step = SECOND / 120;
		var control = new Tuning("se_control0", Tuning.Type.FLOAT, 1);
		show(prepare("main.frag",
				"void main() { gl_FragColor = vec4(se_control0); }"), 0);
		engine.continuePlan(prepare("main.frag",
				"void main() { gl_FragColor = vec4(se_control0); }"), 1f,
				"main.frag", List.of(control), null);
		var asked = new boolean[1];
		engine.setRenderRequester(() -> asked[0] = true);
		var taken = new ArrayList<Long>();
		var full = new long[1];
		engine.setFrameTaker(new ShaderEngine.FrameTaker() {
			@Override
			public boolean frame(long nanos, long soundPlace) {
				boolean takes = --full[0] < 0 && (taken.isEmpty() ||
						nanos - taken.get(taken.size() - 1) > 10 * MS);
				if (takes) {
					taken.add(nanos);
				}
				return takes;
			}

			@Override
			public void lost() {
			}
		});
		for (int moves = 6; moves < 10; ++moves) {
			for (long room : new long[]{0, 3}) {
				now += 2 * SECOND;
				long last = 0;
				for (int i = 0; i < moves; ++i) {
					control.set(i + 2);
					engine.requestRender();
					engine.applyTuning();
					full[0] = i == moves - 1 ? room : 0;
					asked[0] = false;
					frame(step);
					last = now;
				}
				int more = 0;
				for (; asked[0] && more < 8; ++more) {
					asked[0] = false;
					frame(step);
				}
				String of = moves + " " + room + " " + more;
				assertTrue(of, taken.get(taken.size() - 1) >= last);
				assertTrue(of, more < 8);
			}
		}
	}

	private void show(@NonNull Preparation preparation, int limit) {
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
			}

			@Override
			public void onFrameDue(long at) {
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		engine.paceChanged(limit);
		engine.setPlan(preparation, 1f, "main.frag", null);
		for (int i = 0; i < 4; ++i) {
			frame(SECOND / 60);
		}
	}

	private void show(@NonNull String text) {
		show(prepare("main.frag", text), 0);
	}

	private void frame(long step) {
		now += step;
		engine.drawFrame();
	}

	private void begin() {
		drawn.clear();
		film = new FilmTaken(() -> drawn.add(has("time")
				? last("time")[0] : 0));
		engine.setFrameTaker(film);
		engine.filmSmoothly();
	}

	private void end() {
		engine.setFrameTaker(null);
	}

	private boolean has(String uniform) {
		return device.draws.stream()
				.anyMatch(draw -> draw.uniforms().containsKey(uniform));
	}

	private float[] last(String uniform) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var value = device.draws.get(i).uniforms().get(uniform);
			if (value != null) {
				return value;
			}
		}
		throw new AssertionError(uniform);
	}

	private long length() {
		return film.times.get(film.times.size() - 1);
	}

	// Its pictures are those that were shown, at the time they show, and
	// none is further than most after the one before.
	private void assertSmooth(long most) {
		for (int i = 1; i < drawn.size(); ++i) {
			long step = film.times.get(i) - film.times.get(i - 1);
			assertTrue(i + ": " + step, step > 0 && step <= most);
			assertEquals("" + i, step / 1e9, drawn.get(i) - drawn.get(i - 1),
					2e-5);
		}
	}

	private void film(long step, int frames) {
		begin();
		for (int i = 0; i <= frames; ++i) {
			frame(step);
		}
	}

	@Test
	public void aPhoneThatReaches30NoticesNothing() {
		show(TIME);
		for (int rate : new int[]{60, 31, 30}) {
			film(SECOND / rate, 3 * rate);
			assertSmooth(STEP);
			assertEquals(3 * rate + 1, drawn.size());
			assertEquals("" + rate, 3 * SECOND, length(), 200);
			assertFalse(engine.isFilmSlow());
			end();
		}
	}

	@Test
	public void aSlowerOneMakesASmoothFilmAllTheSame() {
		show(TIME);
		for (int rate : new int[]{29, 10, 3}) {
			film(SECOND / rate, 90);
			assertSmooth(STEP);
			// None is left out, and none is between two that were shown.
			assertEquals(91, drawn.size());
			assertEquals("" + rate, 90 * STEP, length(), 200);
			assertEquals(rate < 24, engine.isFilmSlow());
			assertTrue(last("frameRate")[0] > 29.9f);
			assertEquals(1 / 30f, last("timeDelta")[0], 1e-6f);
			end();
		}
	}

	@Test
	public void oneStallCostsItsTimeAndNoMore() {
		show(TIME);
		film(SECOND / 60, 59);
		frame(SECOND / 5);
		for (int i = 0; i < 60; ++i) {
			frame(SECOND / 60);
		}
		assertSmooth(STEP);
		assertEquals(119 * SECOND / 60 + STEP, length(), 200);
		assertFalse(engine.isFilmSlow());
	}

	// Every other picture is too early for the film: what it has is no
	// further apart for that.
	@Test
	public void alsoOnAScreenOf120WithStalls() {
		screen = 120;
		show(TIME);
		begin();
		for (int i = 0; i < 400; ++i) {
			frame(i % 7 == 3 ? 40 * MS : SECOND / 120);
		}
		assertSmooth(STEP);
	}

	@Test
	public void aPictureThatRestsIsInItAsLongAsItDid() {
		show(TOUCH);
		begin();
		frame(SECOND / 60);
		long begun = engine.pictureTime();
		now += 5 * SECOND;
		// What the dot counts by, with no picture drawn.
		assertEquals(5 * SECOND, engine.pictureTime() - begun);
		engine.pointer(new Touch(Touch.DOWN, new float[]{2, 1, 1}, 1));
		// The phone takes long for it.
		frame(SECOND / 2);
		assertEquals(5 * SECOND + STEP, length(), 200);
		// A touch that began is in one more; then it rests again.
		frame(SECOND / 60);
		frame(SECOND / 60);
		long before = length();
		frame(3 * SECOND);
		assertEquals(3 * SECOND, length() - before, 200);
		assertFalse(engine.isFilmSlow());
	}

	@Test
	public void aPausedPictureIsInItAsLongAsItStood() {
		show(TIME);
		film(SECOND / 10, 10);
		engine.setPaused(true);
		frame(SECOND / 60);
		long before = length();
		frame(4 * SECOND);
		assertEquals(4 * SECOND, length() - before, 200);
		float stood = last("time")[0];
		engine.setPaused(false);
		frame(SECOND / 10);
		assertTrue(last("time")[0] > stood);
		assertTrue(last("time")[0] <= stood + 1.01 / 30);
	}

	// A limit waits for a picture of the screen: 25 a second are 2 and 3
	// of them apart, which is no slowness.
	@Test
	public void aLimitUnder30IsNoSlowPhone() {
		for (int limit : new int[]{5, 15, 20, 25}) {
			show(prepare("main.frag", TIME), limit);
			begin();
			long due = now;
			for (int i = 0; i < 60; ++i) {
				do {
					now += SECOND / 60;
				} while (now < due - 4 * MS);
				due = Pace.next(due, now, limit);
				engine.drawFrame();
			}
			long all = SECOND * Math.round(Math.ceil(60f / limit)) / 60;
			assertSmooth(all + 1000);
			assertEquals("" + limit, 59 * SECOND / limit, length(),
					SECOND / 30);
			// It is slow all the same where the phone does not reach it.
			frame(SECOND);
			assertSmooth(all + 1000);
			end();
		}
	}

	// A pass of its own pace adds up timeDelta, as does one that catches up
	// from its last picture: both go by the film's time.
	@Test
	public void passesWithAPastGoByTheFilm() {
		show(prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "uniform float time;",
						"void main() { gl_FragColor = texture2D(sim,",
						"		vec2(time)); }"),
				"sim.frag", lines("#pragma se pass fps=15",
						"#pragma se input self frame=previous",
						"uniform sampler2D sim;", "uniform float timeDelta;",
						"void main() { gl_FragColor = texture2D(sim,",
						"		vec2(0.0)) + timeDelta; }")), 0);
		begin();
		frame(SECOND / 10);
		int from = device.draws.size();
		float time = last("time")[0];
		for (int i = 0; i < 60; ++i) {
			frame(SECOND / 10);
		}
		var steps = device.draws.subList(from, device.draws.size()).stream()
				.filter(draw -> draw.uniforms().containsKey("timeDelta"))
				.mapToDouble(draw -> draw.uniforms().get("timeDelta")[0])
				.toArray();
		assertEquals(30, steps.length, 1);
		double all = 0;
		for (double step : steps) {
			all += step;
			assertEquals(1 / 15., step, 1.01 / 30);
		}
		assertEquals(last("time")[0] - time, all, 1.01 / 15);
		assertSmooth(STEP);
	}

	// In the film the finger goes three times as far in a second, and its
	// rows say that it took a third of the time.
	@Test
	public void aStrokeKeepsItsSpeedInTheList() {
		show(lines("uniform vec4 touchEvents[32];", "uniform float time;",
				"uniform int touchEventCount;",
				"void main() { gl_FragColor = touchEvents[0] + time +",
				"		float(touchEventCount); }"));
		begin();
		frame(SECOND / 10);
		stroke(Touch.DOWN, Touch.COMES, 0);
		float time = last("time")[0];
		double ages = 0;
		for (int i = 1; i <= 100; ++i) {
			now += SECOND / 100;
			stroke(2, Touch.THERE, i * .05f);
			if (i % 10 == 0) {
				engine.drawFrame();
				var rows = last("touchEvents[0]");
				for (int r = i == 10 ? 1 : 0; r < last("touchEventCount")[0]; ++r) {
					ages += rows[4 * r + 3];
					assertEquals(.01 / 3, rows[4 * r + 3], 1e-5);
				}
				assertEquals(last("time")[0] - time, ages, 1e-3);
			}
		}
		end();
		now += SECOND / 100;
		stroke(2, Touch.THERE, 6);
		engine.drawFrame();
		assertEquals(.01f, last("touchEvents[0]")[3], 1e-6f);
	}

	private void stroke(int action, int what, float x) {
		var values = new float[Touch.AXES.size()];
		values[0] = x;
		engine.pointer(new Touch(action, new float[]{x, 0, 1}, 1, null,
				List.of(new Touch.Place(0, what, now, values))));
	}

	// What it turned in a picture is its speed times the row's time.
	@Test
	public void theTurnOfTheGyroscopeIsTheSame() {
		show(lines("uniform vec4 gyroscopeReadings[8];", "uniform float time;",
				"void main() { gl_FragColor = gyroscopeReadings[0] + time; }"));
		begin();
		frame(SECOND / 10);
		turn(now);
		frame(SECOND / 10);
		turn(now - SECOND / 20);
		turn(now);
		frame(0);
		turn(now + SECOND / 10);
		frame(SECOND / 10);
		var row = last("gyroscopeReadings[0]");
		assertEquals(.1 / 3, row[3], 1e-5);
		assertEquals(2 * .1, row[0] * row[3], 1e-5);
	}

	private void turn(long at) {
		sensors.listeners.get(Sensor.TYPE_GYROSCOPE).onSensorChanged(
				SensorEvents.of(at, 2, 0, 0));
	}

	@Test
	public void theDateGoesSlowlyTooAndIsRightAfterwards() {
		show(TIME);
		begin();
		frame(SECOND / 10);
		float date = last("date")[3];
		for (int i = 0; i < 30; ++i) {
			frame(SECOND / 10);
		}
		assertEquals(date + 1, last("date")[3], .01);
		end();
		frame(SECOND / 10);
		assertEquals(date + 3.1, last("date")[3], .01);
	}

	@Test
	public void timeNeverGoesBackNorJumpsOverThreeFilms() {
		show(TIME);
		float before = last("time")[0];
		float ran = last("runtime")[0];
		for (int i = 0; i < 3; ++i) {
			film(SECOND / 5, 20);
			assertEquals(before + .2f + 20 / 30f, last("time")[0], 1e-3f);
			long at = engine.pictureTime();
			end();
			assertTrue(engine.pictureTime() >= at);
			before = last("time")[0];
			for (int j = 1; j <= 5; ++j) {
				frame(SECOND / 5);
				assertEquals(before + j * .2f, last("time")[0], 1e-3f);
			}
			before = last("time")[0];
		}
		assertEquals(before - last("runtime")[0], 0, .1f + ran);
	}

	@Test
	public void theAppIsLeftInTheMiddle() {
		show(TIME);
		film(SECOND / 5, 20);
		float time = last("time")[0];
		now += SECOND / 5;
		end();
		engine.onHidden();
		now += 100 * SECOND;
		engine.onSurfaceChanged(8, 4);
		frame(SECOND / 5);
		float after = last("time")[0];
		assertTrue(after + " after " + time, after > time && after < time + 1);
		frame(SECOND / 5);
		assertEquals(after + .2f, last("time")[0], 1e-3f);
	}

	// A new build in the film starts at 0 and is as smooth.
	@Test
	public void aNewShaderAfterALongBuildStartsAtZero() {
		show(TIME);
		film(SECOND / 5, 10);
		engine.setPlan(prepare("main.frag", TIME + "// new"), 1f,
				"other", null);
		frame(2 * SECOND);
		assertEquals(0, last("time")[0], 0);
		frame(SECOND);
		assertEquals(1 / 30f, last("time")[0], 1e-5f);
		for (int i = 1; i < film.times.size(); ++i) {
			assertTrue(film.times.get(i) - film.times.get(i - 1) <= STEP);
		}
	}

	private final class Host implements EngineHost {
		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
		}

		@NonNull
		@Override
		public SensorRegistry sensors() {
			return sensors;
		}

		@Override
		public long nanoTime() {
			return now;
		}

		@Override
		public float refreshRate() {
			return screen;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return () -> 1000000000000L + now / MS;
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

		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}
	}
}
