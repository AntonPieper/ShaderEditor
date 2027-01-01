package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import android.hardware.Sensor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.InputLog;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.project.Preparation;

// Played on a phone that takes 300 ms for a picture, and drawn again at 30.
public class PlayedTest extends StateFixture {
	private static final long MS = 1000000L;
	private static final long SLOW = 300 * MS;
	private static final int FPS = 30;

	// By picture, what the film's engine was given.
	private final List<TreeMap<String, String>> said = new ArrayList<>();
	private final FakeGlDevice films = new FakeGlDevice();
	private Played played;
	private long from;

	private interface At {
		void at(long millis);
	}

	// Plays for so many pictures of 300 ms, and does what at says in each
	// millisecond of them.
	private void play(@NonNull Preparation shader, int pictures, At at) {
		engine = engine();
		show(shader, 3);
		from = now;
		played = engine.play(60 * SECOND);
		assertNotNull(played);
		for (int i = 0; i < pictures; ++i) {
			long begins = now;
			for (long ms = 1; ms <= SLOW / MS; ++ms) {
				now = begins + ms * MS;
				at.at((now - from) / MS);
			}
			engine.drawFrame();
		}
	}

	private void film() throws InterruptedException {
		said.clear();
		films.draws.clear();
		films.extensions = device.extensions;
		var run = new ExactRun(host(), played, FPS);
		var engine = new ShaderEngine(run, films);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		int all = played.pictures(FPS);
		var end = run.run(engine, all, (number, nanos) -> {
			var uniforms = new TreeMap<String, String>();
			for (var draw : films.draws) {
				draw.uniforms().forEach((name, value) ->
						uniforms.put(name, Arrays.toString(value)));
			}
			films.draws.clear();
			said.add(uniforms);
			return true;
		});
		run.end();
		engine.onDetached();
		assertEquals(ExactRun.End.WHOLE, end);
		assertEquals(all, said.size());
	}

	private float[] of(int picture, String name) {
		var text = said.get(picture).get(name);
		assertNotNull(name + " in " + picture, text);
		var parts = text.substring(1, text.length() - 1).split(", ");
		var values = new float[parts.length];
		for (int i = 0; i < parts.length; ++i) {
			values[i] = Float.parseFloat(parts[i]);
		}
		return values;
	}

	// The first picture that has all that came until then.
	private static int picture(long millis) {
		return Math.max(1, (int) Math.ceil(millis * FPS / 1000.) - 1);
	}

	private void touch(int action, int what, float x, long... nanos) {
		var places = new ArrayList<Touch.Place>();
		for (int i = 0; i < nanos.length; ++i) {
			var values = new float[Touch.AXES.size()];
			values[0] = x + 4 * i;
			values[1] = 1;
			places.add(new Touch.Place(0, what, nanos[i], values));
		}
		engine.pointer(new Touch(action, new float[]{
				x + 4 * (nanos.length - 1), 1, 0}, 1, null, places));
	}

	private static Preparation touched() {
		return prepare("main.frag", lines("uniform vec2 touch;",
				"uniform int pointerCount;", "uniform float time;",
				"uniform vec4 touchEvents[32];",
				"uniform int touchEventsCount;", "void main() {}"));
	}

	@Test
	public void aTapBetweenTwoPicturesIsInTheFilm() throws Exception {
		play(touched(), 5, ms -> {
			if (ms == 700) {
				touch(Touch.DOWN, Touch.COMES, 3, now);
			} else if (ms == 740) {
				touch(Touch.UP, Touch.GOES, 3, now);
			}
		});
		film();
		assertEquals(45, said.size());
		for (int n = 0; n < said.size(); ++n) {
			assertEquals("" + n, n >= picture(700) && n <= picture(740)
					? 1 : 0, of(n, "pointerCount")[0], 0);
			assertEquals("" + n, n < picture(700) ? 0 : 3,
					of(n, "touch")[0], 0);
		}
	}

	// A move each 4 ms, of which Android hands on four at once; x is when it
	// was, in ms.
	@Test
	public void aPathHasTheTimesOfItsEvents() throws Exception {
		play(touched(), 5, ms -> {
			if (ms == 20) {
				touch(Touch.DOWN, Touch.COMES, 0, now);
			} else if (ms >= 40 && ms % 16 == 0) {
				touch(2, Touch.THERE, ms - 12, now - 12 * MS, now - 8 * MS,
						now - 4 * MS, now);
			}
		});
		film();
		// What came after 1488 ms was not handed on before the end.
		for (int n = 2; n < picture(1488); ++n) {
			double due = (n + 1) * 1000. / FPS;
			assertEquals("" + n, Math.floor(due / 4 + 1e-6) * 4,
					of(n, "touch")[0], 0);
		}
	}

	@Test
	public void aSensorHasEveryReadingAtItsTime() throws Exception {
		var sensors = new FakeSensors(Sensor.TYPE_GRAVITY);
		phone = sensors;
		play(prepare("main.frag", lines("uniform vec3 gravity;",
				"void main() {}")), 5, ms -> {
			if (ms % 5 == 0) {
				sensors.listeners.get(Sensor.TYPE_GRAVITY).onSensorChanged(
						SensorEvents.of(now, ms, 0, 0));
			}
		});
		film();
		for (int n = 1; n < said.size(); ++n) {
			double due = (n + 1) * 1000. / FPS;
			float heard = of(n, "gravity")[0];
			assertEquals(Math.floor(due / 5 + 1e-6) * 5, heard, 0);
		}
	}

	// What was painted and the clock go on; nothing is begun anew.
	@Test
	public void itBeginsWhereThePlayBegan() throws Exception {
		play(sim(""), 5, ms -> {
		});
		film();
		float first = of(0, "time")[0];
		assertEquals(.75 + 1. / FPS, first, 1e-4);
		for (int n = 1; n < said.size(); ++n) {
			assertEquals(first + n / (float) FPS, of(n, "time")[0], 1e-4);
			assertEquals(of(0, "frame")[0] + n, of(n, "frame")[0], 0);
		}
		assertEquals(4, of(0, "frame")[0], 0);
	}

	@Test
	public void twoFilmsOfOnePlayAreTheSame() throws Exception {
		play(touched(), 5, ms -> {
			if (ms % 50 == 0) {
				touch(ms == 50 ? Touch.DOWN : 2, ms == 50 ? Touch.COMES
						: Touch.THERE, ms / 300f, now);
			}
		});
		film();
		var one = List.copyOf(said);
		film();
		assertFalse(one.isEmpty());
		assertEquals(one, List.copyOf(said));
	}

	// Blocks that come four at once have the times of their samples.
	@Test
	public void theMicrophoneSaysItsSamplesAtTheirTime() {
		final class Room implements MicInputListener.Opener {
			@Override
			public boolean allowed() {
				return true;
			}

			@Nullable
			@Override
			public MicInputListener.Recorder open() {
				return new MicInputListener.Recorder() {
					private int blocks;

					@Override
					public int read(@NonNull short[] block, int count) {
						if (blocks == 200) {
							return -1;
						}
						int nth = ++blocks;
						now = (nth + 3) / 4 * 4L * 256 * SECOND / 48000;
						Arrays.fill(block, (short) nth);
						return count;
					}

					@Override
					public void stop() {
					}
				};
			}

			@Override
			public int rate() {
				return 48000;
			}

			@Override
			public int window() {
				return 256;
			}
		}
		now = 0;
		var log = new InputLog(() -> now, 60 * SECOND);
		var room = new MicInputListener(new Room());
		room.writeDown(log);
		room.register();
		while (!room.failedToOpen()) {
			Thread.yield();
		}
		assertEquals(200 * 256, room.ring().written());
		var replay = log.new Replay();
		var film = new MicInputListener(new Room());
		assertEquals(true, replay.give(film, 0, 0));
		assertEquals(true, film.isRecording());
		var amplitude = new float[1];
		for (int n = 2; n < 30; ++n) {
			long at = ExactRun.nanos(n, FPS);
			replay.goTo(at);
			film.sample.read(amplitude);
			// A block may be as late as those it came with.
			assertEquals(at * 48000. / SECOND / 256,
					amplitude[0] * Short.MAX_VALUE, 4.01);
		}
	}
}
