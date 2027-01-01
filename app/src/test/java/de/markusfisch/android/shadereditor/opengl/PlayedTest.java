package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import android.app.Application;
import android.hardware.Sensor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.InputLog;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;

// Played on a phone that takes 300 ms for a picture, and drawn again at 30.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class PlayedTest extends StateFixture {
	private static final long MS = 1000000L;
	private static final long SLOW = 300 * MS;
	private static final int FPS = 30;

	// By picture, what the film's engine was given.
	private final List<TreeMap<String, String>> said = new ArrayList<>();
	private final FakeGlDevice films = new FakeGlDevice();
	private Played played;
	private long from;
	// The most it writes down.
	private long longest = 60 * SECOND;
	// After each picture of the film.
	private Runnable seen = () -> {
	};
	private SoundPlayer.Tap tap;

	private interface At {
		void at(long millis);
	}

	// Plays for so many pictures of 300 ms, and does what at says in each
	// millisecond of them.
	private void play(@NonNull Preparation shader, int pictures, At at) {
		engine = engine();
		show(shader, 3);
		from = now;
		played = engine.play(longest);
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
		engine.setSoundTap(tap);
		int all = played.pictures(FPS);
		var end = run.run(engine, all, (number, nanos) -> {
			var uniforms = new TreeMap<String, String>();
			for (var draw : films.draws) {
				draw.uniforms().forEach((name, value) ->
						uniforms.put(name, Arrays.toString(value)));
			}
			said.add(uniforms);
			seen.run();
			films.draws.clear();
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
		// Each event is one row, in one picture.
		var rows = new ArrayList<Float>();
		for (int n = 0; n < said.size(); ++n) {
			int count = (int) of(n, "touchEventsCount")[0];
			for (int i = 0; i < count; ++i) {
				rows.add(of(n, "touchEvents[0]")[4 * i]);
			}
		}
		assertEquals(0, rows.get(0), 0);
		for (int i = 1; i < rows.size(); ++i) {
			assertEquals(32 + 4 * i, rows.get(i), 0);
		}
		assertEquals(1 + 4 * ((1488 - 48) / 16 + 1), rows.size());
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

	@Test
	public void theReadingsOfASensorAreRowsEachOnce() throws Exception {
		var sensors = new FakeSensors(Sensor.TYPE_GYROSCOPE) {
			@Override
			public Found find(@NonNull String word) {
				return word.equals("gyroscopeReadings") ? new Found(
						Sensor.TYPE_GYROSCOPE, MOTION, false) : null;
			}
		};
		phone = sensors;
		play(prepare("main.frag", lines("uniform vec4 gyroscopeReadings[32];",
				"uniform int gyroscopeReadingsCount;",
				"void main() { gl_FragColor = gyroscopeReadings[0]; }")), 5,
				ms -> {
			if (ms % 5 == 0) {
				sensors.listeners.get(Sensor.TYPE_GYROSCOPE).onSensorChanged(
						SensorEvents.of(now, ms, 0, 0));
			}
		});
		film();
		var rows = new ArrayList<Float>();
		for (int n = 0; n < said.size(); ++n) {
			int count = (int) of(n, "gyroscopeReadingsCount")[0];
			for (int i = 0; i < count; ++i) {
				rows.add(of(n, "gyroscopeReadings[0]")[4 * i]);
			}
		}
		assertEquals(300, rows.size());
		for (int i = 0; i < rows.size(); ++i) {
			assertEquals(5 * (i + 1), rows.get(i), 0);
		}
	}

	// As the pass was when the play began, whatever was painted since.
	@Test
	public void theFilmBeginsWithThePixelsOfThen() throws Exception {
		for (var format : new String[]{"rgba8", "rgba16f", "rgba32f"}) {
			engine = engine();
			show(sim("#pragma se output format=" + format), 3);
			write(format, readBySim());
			float[] pixels = write(format, completed());
			from = now;
			played = engine.play(longest);
			assertNotNull(played);
			for (int i = 0; i < 4; ++i) {
				now += SLOW;
				device.texels.get(completed())[0] = .5f;
				engine.drawFrame();
			}
			var first = new ArrayList<float[]>();
			films.texels.clear();
			seen = () -> {
				if (first.isEmpty()) {
					var draw = films.draws.stream().filter(one ->
							films.programs.get(one.program())
									.getTextureUnit("self") > -1)
							.findFirst().orElseThrow();
					first.add(films.texels.get(draw.units().get(
							films.programs.get(draw.program())
									.getTextureUnit("self"))).clone());
				}
			};
			film();
			assertTexels(format, pixels, first.get(0));
		}
	}

	// The play ends there; the film is of what there is.
	@Test
	public void aPlayThatReachesItsBoundEndsThere() throws Exception {
		longest = SECOND;
		play(touched(), 5, ms -> {
			if (ms % 50 == 0) {
				touch(ms == 50 ? Touch.DOWN : 2, ms == 50 ? Touch.COMES
						: Touch.THERE, ms, now);
			}
		});
		int rows = rows();
		film();
		assertEquals(FPS, said.size());
		assertEquals(1000, of(FPS - 1, "touch")[0], 0);
		assertEquals(20, rows);
	}

	private int rows() {
		int rows = 0;
		Map<Object, Object> channels = ReflectionHelpers.getField(played.log,
				"channels");
		for (var channel : channels.values()) {
			rows += ReflectionHelpers.<List<?>>getField(channel, "rows")
					.size();
		}
		return rows;
	}

	// As where the encoder fails while it is drawn: the run is not over yet.
	@Test
	public void nothingIsLeftOnceItIsForgotten() throws Exception {
		play(touched(), 5, ms -> {
			if (ms % 50 == 0) {
				touch(ms == 50 ? Touch.DOWN : 2, ms == 50 ? Touch.COMES
						: Touch.THERE, ms, now);
			}
		});
		assertEquals(30, rows());
		seen = () -> {
			if (said.size() == 10) {
				played.forget();
			}
		};
		film();
		assertEquals(0, rows());
		assertNull(played.shader);
		// What the last picture before had.
		assertEquals(of(9, "touch")[0], of(44, "touch")[0], 0);
		// Nor does what it is still told stay.
		now += SLOW;
		touch(2, Touch.THERE, 1, now);
		assertEquals(0, rows());
	}

	// What the phone hears or plays; a read lasts until the test has more.
	private static class Room implements MicInputListener.Opener,
			MicInputListener.Recorder {
		final BlockingQueue<Integer> blocks = new LinkedBlockingQueue<>();
		final Semaphore reading = new Semaphore(0);
		final AtomicInteger opened = new AtomicInteger();

		// Until all of it was heard.
		void say(int loud, int count) {
			for (int i = 0; i < count; ++i) {
				reading.acquireUninterruptibly();
				blocks.add(loud);
			}
			reading.acquireUninterruptibly();
			reading.release();
		}

		@Override
		public boolean allowed() {
			return true;
		}

		@Override
		public MicInputListener.Recorder open() {
			opened.incrementAndGet();
			return this;
		}

		@Override
		public int rate() {
			return 48000;
		}

		@Override
		public int window() {
			return 256;
		}

		@Override
		public int read(@NonNull short[] block, int count) {
			reading.release();
			try {
				int loud = blocks.take();
				Arrays.fill(block, (short) loud);
				return loud < 0 ? -1 : count;
			} catch (InterruptedException e) {
				return -1;
			}
		}

		@Override
		public void stop() {
		}
	}

	private static final class Others extends Room {
	}

	@Test
	public void theRoomAndWhatOtherAppsPlayAreInItsInput() throws Exception {
		context = RuntimeEnvironment.getApplication();
		var room = new Room();
		var others = new Others();
		microphone = room;
		playback = others;
		play(prepare("main.frag", lines("uniform float micAmplitude;",
				"uniform sampler2D playbackSamples;",
				"uniform int playbackSamplesCount;",
				"void main() { gl_FragColor = texture2D(playbackSamples, " +
						"vec2(0.0)) * micAmplitude * " +
						"float(playbackSamplesCount); }")), 5, ms -> {
			if (ms % 16 == 0) {
				room.say((int) ms, 3);
				others.say((int) ms, 3);
			}
		});
		film();
		int samples = 0;
		for (int n = 1; n < said.size(); ++n) {
			samples += (int) of(n, "playbackSamplesCount")[0];
			double due = (n + 1) * 1000. / FPS;
			assertEquals("" + n, due,
					of(n, "micAmplitude")[0] * Short.MAX_VALUE, 17);
			assertEquals("" + n, due * 48, samples, 17 * 48);
		}
		assertEquals(1, room.opened.get());
		assertEquals(1, others.opened.get());
		room.blocks.add(-1);
		others.blocks.add(-1);
	}

	// A loudspeaker that stands after so many pairs, and a song whose right
	// side says where it is.
	@Test
	public void aSongGoesOnWhereItWas() throws Exception {
		int stands = 20000;
		int most = 48000;
		var full = new Semaphore(0);
		var on = new Semaphore(0);
		speaker = new SoundPlayer.Opener() {
			@Override
			public int rate() {
				return 48000;
			}

			@Override
			public SoundPlayer.Speaker open(
					@NonNull Consumer<SoundPlayer.Loss> lost) {
				return new SoundPlayer.Speaker() {
					private int written;

					@Override
					public int buffer() {
						return 0;
					}

					@Override
					public boolean write(@NonNull short[] pairs) {
						written += pairs.length / 2;
						if (written >= stands) {
							full.release();
							on.acquireUninterruptibly();
						}
						return true;
					}

					@Override
					public long played() {
						return Math.min(written, stands);
					}

					@Override
					public void close() {
					}
				};
			}
		};
		songs = file -> new Song() {
			private int at;

			@Override
			public long micros() {
				return 10000000;
			}

			@Override
			public void seek(long micros) {
				at = (int) (micros * 48 / 1000);
			}

			@Override
			public Piece read() {
				var pairs = new float[2000];
				for (int i = 0; i < 1000; ++i) {
					pairs[2 * i + 1] = (at + i) / (float) most;
				}
				var piece = new Piece(pairs, 48000,
						Math.round(at * 1000 / 48.));
				at += 1000;
				return piece;
			}

			@Override
			public void close() {
			}
		};
		var song = new byte[1000];
		song[0] = song[1] = (byte) 0xff;
		ProjectFiles files = path -> new ProjectFiles.Content(
				path.toString().endsWith("mp3") ? song
						: lines("#pragma se sound \"a.mp3\"", "void main() {}")
						.getBytes(StandardCharsets.UTF_8), "1");
		engine.setAudible(true);
		show(Preparation.prepare(files, TestProjects.path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL), 1);
		full.acquireUninterruptibly();
		from = now;
		played = engine.play(longest);
		assertNotNull(played);
		now += SLOW;
		var heard = new ArrayList<Integer>();
		tap = (place, pairs) -> {
			for (int i = 1; i < pairs.length; i += 2) {
				heard.add(Math.round(pairs[i] / 32767f * most));
			}
		};
		film();
		on.release(1000000);
		engine.onDetached();
		// It fades in, and from the beginning of a block.
		assertTrue("" + heard.size(), heard.size() >= 14400);
		for (int i = 2 * SoundPlayer.BLOCK; i < 14400; ++i) {
			assertEquals("" + i, stands + i, heard.get(i),
					SoundPlayer.BLOCK + 1);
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
