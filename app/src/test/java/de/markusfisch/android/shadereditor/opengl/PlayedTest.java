package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.hardware.Sensor;
import android.os.BatteryManager;
import android.os.Looper;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Predicate;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.nio.Buffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.film.Film;
import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.InputLog;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.service.NotificationList;
import de.markusfisch.android.shadereditor.service.NotificationService;

// Played on a phone that takes long for a picture, and drawn again: each
// picture one saw, and others between them.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class PlayedTest extends StateFixture {
	private static final long MS = 1000000L;
	private static final int FPS = 30;

	// A GPU whose pictures are made of all that is given to draw them: each
	// uniform, and each picture read. So two are the same only if all that
	// ever went into them is.
	private static final class Painter extends FakeGlDevice {
		// On the surface.
		long shown;
		// While samples are on their way to a texture.
		Runnable uploading = () -> {
		};
		// Where they go, in the order of their first.
		final List<Integer> heard = new ArrayList<>();

		@Override
		String uploadHalfFloats(@NonNull GlTexture2D texture, int width,
				int height, int type, @NonNull Buffer data) {
			uploading.run();
			var bits = ((ShortBuffer) data).duplicate();
			var samples = new float[bits.remaining()];
			for (int i = 0; i < samples.length; ++i) {
				samples[i] = bits.get(i);
			}
			texels.put(texture.getId(), samples);
			if (!heard.contains(texture.getId())) {
				heard.add(texture.getId());
			}
			return super.uploadHalfFloats(texture, width, height, type, data);
		}

		float newest(int of) {
			var samples = texels.get(heard.get(of));
			return samples[samples.length - 1];
		}

		@Override
		void draw(@NonNull FullScreenQuad quad) {
			super.draw(quad);
			var draw = draws.get(draws.size() - 1);
			var program = programs.get(draw.program());
			if (program == null || compares(draw)) {
				return;
			}
			var said = new TreeMap<String, Object>();
			for (var uniform : program.getUniforms().values()) {
				var texture = uniform.isSampler() ? draw.units().get(
						program.getTextureUnit(uniform.name())) : null;
				var value = uniform.isSampler() ? texels.get(texture)
						: draw.uniforms().get(uniform.name());
				said.put(uniform.name(), Arrays.toString(value));
			}
			if (draw.framebuffer() == 0) {
				shown = said.containsKey("frame") && said.size() < 5
						? hash(texels.get(draw.units().get(
								program.getTextureUnit("frame"))))
						: hash(painted(said.toString()));
				return;
			}
			texels.put(draw.target(), painted(said.toString()));
		}

		private float[] painted(String of) {
			var random = new Random(of.hashCode());
			var pixels = new float[viewport[2] * viewport[3] * 4];
			for (int i = 0; i < pixels.length; ++i) {
				pixels[i] = random.nextInt(256) / 255f;
			}
			return pixels;
		}

		private static long hash(float[] pixels) {
			return Arrays.hashCode(pixels);
		}
	}

	private final Painter screen = new Painter();
	private Painter films = new Painter();
	// Of each picture one saw: when, what, and its draws.
	private final List<Long> times = new ArrayList<>();
	private final List<Long> saw = new ArrayList<>();
	private final List<Map<String, String>> live = new ArrayList<>();
	// Of each of the film, by when.
	private final TreeMap<Long, Long> filmed = new TreeMap<>();
	private final TreeMap<Long, Map<String, String>> said = new TreeMap<>();
	private Played played;
	private long from;
	// The most it writes down.
	private long longest = 60 * SECOND;
	// The shader's controls.
	private List<Tuning> controls = List.of();
	// Before the play, after some pictures.
	private Runnable before = () -> {
	};
	// After each picture of the film.
	private Runnable seen = () -> {
	};

	private interface At {
		void at(long millis);
	}

	// Plays pictures that take so many ms, and does what at says in each
	// of those.
	private void play(@NonNull Preparation shader, At at, int... lasting) {
		screen.extensions = films.extensions = device.extensions;
		engine = new ShaderEngine(host(), screen);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		assertNotNull("" + shader.diagnostics(), shader.plan());
		engine.continuePlan(shader, 1f, "main.frag", controls, null);
		for (int i = 0; i < 3; ++i) {
			engine.drawFrame();
			now += SECOND / 4;
		}
		before.run();
		from = now;
		screen.draws.clear();
		played = engine.play(longest);
		assertNotNull(played);
		times.add(0L);
		saw.add(screen.shown);
		live.add(uniforms(screen));
		for (int lasts : lasting) {
			long begins = now;
			for (long ms = 1; ms <= lasts; ++ms) {
				now = begins + ms * MS;
				at.at((now - from) / MS);
			}
			screen.draws.clear();
			long drawn = now;
			engine.drawFrame();
			times.add(drawn - from);
			saw.add(screen.shown);
			live.add(uniforms(screen));
		}
		engine.stopPlaying();
	}

	// By name, of the pass that reads it: what its last run was given.
	private static Map<String, String> uniforms(Painter gpu) {
		var all = new TreeMap<String, String>();
		for (var draw : gpu.draws) {
			if (!gpu.compares(draw)) {
				draw.uniforms().forEach((name, value) ->
						all.put(name, Arrays.toString(value)));
			}
		}
		return all;
	}

	// The pictures that are there already, and those drawn all the same.
	private Predicate<Long> has = nanos -> false;
	private int spared;

	private void film(int fps) throws InterruptedException {
		spared = 0;
		filmed.clear();
		said.clear();
		films.draws.clear();
		int all = played.pictures(fps);
		var run = new ExactRun(host(), played, fps);
		run.spare(has);
		var engine = new ShaderEngine(run, films);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		var end = run.run(engine, all, (number, nanos) -> {
			if (films.draws.isEmpty()) {
				++spared;
				return true;
			}
			filmed.put(nanos, films.shown);
			said.put(nanos, uniforms(films));
			seen.run();
			films.draws.clear();
			return true;
		});
		run.end();
		engine.onDetached();
		assertEquals(ExactRun.End.WHOLE, end);
		assertEquals(all, filmed.size() + spared);
	}

	private void assertEveryPictureOneSawIsThere() {
		for (int k = 0; k < times.size(); ++k) {
			var then = said.get(times.get(k));
			assertNotNull("no picture at " + times.get(k), then);
			for (var uniform : live.get(k).entrySet()) {
				assertEquals(k + " " + uniform.getKey(), uniform.getValue(),
						then.get(uniform.getKey()));
			}
			assertEquals("" + k, saw.get(k), filmed.get(times.get(k)));
		}
	}

	private static float[] of(Map<String, String> picture, String name) {
		var text = picture.get(name);
		assertNotNull(name, text);
		var parts = text.substring(1, text.length() - 1).split(", ");
		var values = new float[parts.length];
		for (int i = 0; i < parts.length; ++i) {
			values[i] = Float.parseFloat(parts[i]);
		}
		return values;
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

	private static final At NOTHING = ms -> {
	};

	// A past of its own, one that runs three times, one slower than the
	// pictures and one faster, with a past or not; a finger, a sensor.
	private static Preparation everything() {
		String paints = "uniform int frame; uniform float time; " +
				"uniform float timeDelta; uniform float frameRate;";
		return prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;",
						"#pragma se input \"slow.frag\"",
						"uniform sampler2D slow;",
						"#pragma se input \"slowPast.frag\"",
						"uniform sampler2D slowPast;",
						"#pragma se input \"fast.frag\" frame=previous",
						"uniform sampler2D fast;",
						"uniform vec4 gyroscopeReadings[16];",
						"uniform int gyroscopeReadingCount;",
						"uniform vec4 date;", "uniform vec2 resolution;",
						paints, "void main() {}"),
				"sim.frag", lines("#pragma se pass steps=3",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;", "uniform vec2 touch;",
						"uniform int pointerCount;", "uniform vec4 mouse;",
						"uniform vec4 touchEvents[32];",
						"uniform int touchEventCount;",
						"uniform vec3 gravity;", paints, "void main() {}"),
				"slow.frag", lines("#pragma se pass fps=2", paints,
						"uniform vec3 gravity;", "void main() {}"),
				"slowPast.frag", lines("#pragma se pass fps=3",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;", paints, "void main() {}"),
				"fast.frag", lines("#pragma se pass fps=10", paints,
						"uniform int pointerCount;", "void main() {}"));
	}

	private FakeSensors sensors() {
		var sensors = new FakeSensors(Sensor.TYPE_GYROSCOPE,
				Sensor.TYPE_GRAVITY) {
			@Override
			public Found find(@NonNull String word) {
				return word.equals("gyroscopeReadings") ? new Found(
						Sensor.TYPE_GYROSCOPE, MOTION, false) : null;
			}
		};
		phone = sensors;
		return sensors;
	}

	private void tell(FakeSensors sensors, int type, float x) {
		var listener = sensors.listeners.get(type);
		if (listener != null) {
			listener.onSensorChanged(SensorEvents.of(now, x, 0, 0));
		}
	}

	private void playEverything() {
		var sensors = sensors();
		// A reading that comes while the picture is drawn already is in it.
		meanwhile = () -> {
			if (played != null) {
				now += MS / 2;
				tell(sensors, Sensor.TYPE_GRAVITY, -now / MS);
			}
		};
		play(everything(), ms -> {
			if (ms % 5 == 0) {
				tell(sensors, Sensor.TYPE_GYROSCOPE, ms);
				tell(sensors, Sensor.TYPE_GRAVITY, ms);
			}
			if (ms == 100 || ms == 1500) {
				touch(Touch.DOWN, Touch.COMES, 3, now);
			} else if (ms == 900 || ms == 1540) {
				touch(Touch.UP, Touch.GOES, 3, now);
			} else if (ms > 100 && ms < 900 && ms % 16 == 0) {
				touch(2, Touch.THERE, ms, now - 12 * MS, now - 8 * MS,
						now - 4 * MS, now);
			}
		}, 300, 290, 310, 40, 20, 500, 300, 16, 17, 300, 130, 700, 300, 310);
		meanwhile = () -> {
		};
	}

	@Test
	public void everyPictureOneSawIsInTheFilmBitForBit() throws Exception {
		playEverything();
		film(FPS);
		assertTrue("" + filmed.size(), filmed.size() > 90);
		assertEveryPictureOneSawIsThere();
	}

	// None at all, more, or only some between them.
	@Test
	public void thoseBetweenChangeNoneOfThem() throws Exception {
		playEverything();
		for (int fps : new int[]{1, 60, 4}) {
			films = new Painter();
			films.extensions = device.extensions;
			film(fps);
			assertEquals(fps == 1, filmed.size() == times.size());
			assertEveryPictureOneSawIsThere();
		}
	}

	@Test
	public void twoFilmsOfOnePlayAreTheSame() throws Exception {
		playEverything();
		film(FPS);
		var one = Map.copyOf(filmed);
		films = new Painter();
		films.extensions = device.extensions;
		film(FPS);
		assertEquals(one, Map.copyOf(filmed));
	}

	// What is there already is drawn no more where nothing goes on from it,
	// and each of the others is as if all were drawn.
	private void assertSpares(boolean some) throws InterruptedException {
		has = nanos -> false;
		films = new Painter();
		films.extensions = device.extensions;
		film(FPS);
		var all = Map.copyOf(filmed);
		var with = Map.copyOf(said);
		long last = filmed.lastKey();
		for (long part : new long[]{3, 5, 9}) {
			for (long odd = 0; odd < 2; ++odd) {
				long of = odd;
				has = nanos -> nanos > 0 &&
						nanos * part / (last + 1) % 2 == of;
				films = new Painter();
				films.extensions = device.extensions;
				film(FPS);
				for (var picture : all.entrySet()) {
					if (!has.test(picture.getKey())) {
						assertEquals(part + " " + odd + " " + picture.getKey(),
								with.get(picture.getKey()),
								said.get(picture.getKey()));
						assertEquals(part + " " + odd + " " + picture.getKey(),
								picture.getValue(),
								filmed.get(picture.getKey()));
					}
				}
				int there = 0;
				int drawn = 0;
				for (long nanos : all.keySet()) {
					there += has.test(nanos) && times.contains(nanos) ? 1 : 0;
					drawn += has.test(nanos) && filmed.containsKey(nanos)
							&& times.contains(nanos) ? 1 : 0;
				}
				assertTrue(there + " there, drawn " + drawn, some
						? drawn <= part / 2 + 1 : drawn == there);
			}
		}
		has = nanos -> false;
	}

	@Test
	public void whatIsThereIsSteppedThroughWhereThereIsAPast()
			throws Exception {
		playEverything();
		assertSpares(false);
	}

	@Test
	public void whatIsThereIsNotDrawnWithoutAPast() throws Exception {
		var sensors = sensors();
		play(prepare("main.frag", lines("#pragma se input \"mid.frag\"",
						"uniform sampler2D mid;", "uniform vec2 touch;",
						"uniform int pointerCount;", "uniform vec4 mouse;",
						"uniform vec4 touchEvents[32];",
						"uniform int touchEventCount;",
						"uniform vec4 gyroscopeReadings[16];",
						"uniform int gyroscopeReadingCount;",
						"uniform int frame;", "uniform float time;",
						"uniform float timeDelta;", "void main() {}"),
				"mid.frag", lines("uniform vec3 gravity;",
						"uniform vec4 date;", "void main() {}")), ms -> {
			if (ms % 5 == 0 && ms < 1400) {
				tell(sensors, Sensor.TYPE_GYROSCOPE, ms);
				tell(sensors, Sensor.TYPE_GRAVITY, ms);
			}
			if (ms % 400 == 100) {
				touch(Touch.DOWN, Touch.COMES, 3, now);
			} else if (ms % 400 == 300) {
				touch(Touch.UP, Touch.GOES, 3, now);
			} else if (ms % 400 > 100 && ms % 400 < 300 && ms % 16 == 0) {
				touch(2, Touch.THERE, ms, now - 4 * MS, now);
			}
		}, 30, 30, 40, 300, 20, 20, 30, 30, 30, 30, 200, 30, 30, 30, 30, 30,
				30, 30, 30, 300, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 90,
				30, 30, 30, 30, 30);
		assertSpares(true);
	}

	// Where its last move lies in what is not drawn.
	@Test
	public void aControlMovedInWhatIsThereIsSeenAfterIt() throws Exception {
		controls = List.of(new Tuning("se_control0", Tuning.Type.FLOAT, 1));
		play(prepare("main.frag", lines("#pragma se input \"calm.frag\"",
						"uniform sampler2D calm;", "uniform int frame;",
						"void main() {}"),
				"calm.frag", "void main() { gl_FragColor = " +
						"vec4(se_control0); }"), ms -> {
			if (ms % 250 == 0) {
				controls.get(0).set(ms);
			}
			if (ms % 30 == 29) {
				engine.applyTuning();
			}
		}, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30,
				30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30);
		assertSpares(true);
	}

	// The film of the screen: each picture, but for what it left out.
	@Test
	public void aStretchLacksWhatIsMissingInIt() {
		play(touched(), NOTHING, 30, 30, 30, 300, 30, 30, 30);
		var shown = new long[]{0, 30 * MS, 60 * MS, 90 * MS, 390 * MS,
				420 * MS, 450 * MS, 480 * MS};
		assertFalse(played.lacks(FPS, shown, 0, 3));
		// A gap before the next key frame is one of this stretch.
		assertTrue(played.lacks(FPS, shown, 0, 4));
		assertTrue(played.lacks(FPS, shown, 2, 5));
		assertFalse(played.lacks(FPS, shown, 4, 8));
		// The time of a frame is not quite that of its picture.
		for (int i = 1; i < shown.length; ++i) {
			shown[i] += i % 2 == 0 ? 2 * MS : -2 * MS;
		}
		assertFalse(played.lacks(FPS, shown, 4, 8));
		assertTrue(played.lacks(FPS, shown, 0, 4));
		// One that the encoder had no room for.
		assertTrue(played.lacks(FPS, new long[]{0, 30 * MS, 90 * MS,
				390 * MS, 420 * MS, 480 * MS}, 3, 6));
	}

	// A picture stands until it is touched: no gap, in any stretch.
	@Test
	public void aStretchThatRestsLacksNothing() {
		beginsToRest(16 * MS);
		now += 2 * SECOND;
		touchThatIsDrawn(Touch.DOWN, Touch.COMES, 16 * MS);
		now += 3 * SECOND;
		engine.drawFrame();
		engine.stopPlaying();
		var shown = played.again(1).stream().skip(1)
				.filter(picture -> !picture.isBetween())
				.mapToLong(picture -> picture.nanos() - from).toArray();
		assertTrue("" + shown.length, shown.length > 3);
		for (int i = 0; i < shown.length; ++i) {
			assertFalse("" + i, played.lacks(FPS, shown, i, shown.length));
		}
	}

	// Dragged on a screen of 120, of which a film takes each other picture, or
	// none for a while as the encoder has no room: the one that then stands is
	// in it nevertheless, and nothing is asked for once it is.
	@Test
	public void whatRestsIsInTheFilmOfTheScreen() {
		long frame = SECOND / 120;
		for (int moves = 6; moves < 10; ++moves) {
			for (long room : new long[]{0, 3}) {
				controls = List.of(new Tuning("se_control0",
						Tuning.Type.FLOAT, 1));
				beginsToRest(frame, prepare("main.frag",
						"void main() { gl_FragColor = vec4(se_control0); }"));
				var asked = new boolean[1];
				engine.setRenderRequester(() -> asked[0] = true);
				var shown = new ArrayList<Long>();
				var full = new long[]{0};
				shown.add(0L);
				engine.setFrameTaker(new ShaderEngine.FrameTaker() {
					@Override
					public boolean frame(long nanos, long soundPlace) {
						long at = nanos - from;
						boolean takes = --full[0] < 0 && at -
								shown.get(shown.size() - 1) > 10 * MS;
						if (takes) {
							shown.add(at);
						}
						return takes;
					}

					@Override
					public void lost() {
					}
				});
				now += 2 * SECOND;
				long last = 0;
				for (int i = 0; i < moves; ++i) {
					controls.get(0).set(i + 2);
					engine.requestRender();
					engine.applyTuning();
					full[0] = i == moves - 1 ? room : 0;
					last = now - from;
					asked[0] = false;
					engine.drawFrame();
					now += frame;
				}
				int more = 0;
				for (; asked[0] || due <= now; ++more) {
					asked[0] = false;
					due = Long.MAX_VALUE;
					engine.drawFrame();
					now += frame;
				}
				String of = moves + " " + room + ": " + last + " " + shown;
				assertTrue(of, shown.get(shown.size() - 1) >= last);
				assertTrue(of + " " + more, more < 8);
				now += 3 * SECOND;
				controls.get(0).set(1);
				engine.requestRender();
				engine.applyTuning();
				engine.drawFrame();
				engine.stopPlaying();
				var times = shown.stream().mapToLong(at -> at).toArray();
				assertFalse(of, played.lacks(FPS, times, 0, times.length));
			}
		}
	}

	private static Preparation touched() {
		return prepare("main.frag", lines("uniform vec2 touch;",
				"uniform int pointerCount;", "uniform float time;",
				"uniform vec4 mouse;", "uniform float timeDelta;",
				"uniform int frame;", "uniform vec4 touchEvents[32];",
				"uniform int touchEventCount;", "void main() {}"));
	}

	// 300 ms a picture, and a tap of 40 between two.
	@Test
	public void aTapBetweenTwoPicturesIsInOneBetween() throws Exception {
		play(touched(), ms -> {
			if (ms == 700) {
				touch(Touch.DOWN, Touch.COMES, 3, now);
			} else if (ms == 740) {
				touch(Touch.UP, Touch.GOES, 3, now);
			}
		}, 300, 300, 300, 300);
		film(FPS);
		assertEveryPictureOneSawIsThere();
		int down = 0;
		for (var picture : said.entrySet()) {
			double ms = picture.getKey() / 1e6;
			var is = picture.getValue();
			// In those from then to the next one saw, as it is in that.
			boolean in = ms >= 700 && ms < 901;
			assertEquals("" + ms, in ? 1 : 0, of(is, "pointerCount")[0], 0);
			assertEquals("" + ms, ms < 700 ? 0 : 3, of(is, "touch")[0], 0);
			assertEquals("" + ms, !in ? 0 : ms < 740 ? 1 : 2,
					of(is, "touchEventCount")[0], 0);
			// The finger came since the picture one saw before.
			assertEquals("" + ms, in, of(is, "mouse")[3] > 0);
			down += in ? 1 : 0;
		}
		assertTrue("" + down, down > 5);
	}

	// A move each 4 ms, of which Android hands on four at once; x is when it
	// was, in ms.
	@Test
	public void aPathHasTheTimesOfItsEvents() throws Exception {
		play(touched(), ms -> {
			if (ms == 20) {
				touch(Touch.DOWN, Touch.COMES, 0, now);
			} else if (ms >= 48 && ms % 16 == 0) {
				touch(2, Touch.THERE, ms - 12, now - 12 * MS, now - 8 * MS,
						now - 4 * MS, now);
			}
		}, 304, 304, 304, 304);
		film(FPS);
		assertEveryPictureOneSawIsThere();
		for (var picture : said.entrySet()) {
			long ms = picture.getKey() / MS;
			if (ms > 50) {
				assertEquals("" + ms, ms / 4 * 4,
						of(picture.getValue(), "touch")[0], 0);
			}
			// Each event once, in the one saw after it, and until then in
			// those between: what came since the one before.
			if (ms > 304) {
				assertEquals("" + ms, Math.min(32, ms / 4 - (ms - 1) / 304 *
						76), of(picture.getValue(), "touchEventCount")[0], 0);
			}
		}
	}

	@Test
	public void timeGoesOnBetweenAndAPictureIsCountedOnce() throws Exception {
		play(touched(), NOTHING, 300, 290, 400);
		film(FPS);
		float before = -1;
		long last = 0;
		int saw = 0;
		for (var picture : said.entrySet()) {
			var is = picture.getValue();
			float time = of(is, "time")[0];
			if (before >= 0) {
				assertEquals((picture.getKey() - last) / 1e9, time - before,
						1e-4);
			}
			// It took as long as since the one saw before it.
			assertEquals(saw + 3, of(is, "frame")[0], 0);
			long since = saw == 0 ? SECOND / 4
					: picture.getKey() - times.get(saw - 1);
			assertEquals(since / 1e9, of(is, "timeDelta")[0], 1e-4);
			saw += times.contains(picture.getKey()) ? 1 : 0;
			before = time;
			last = picture.getKey();
		}
		assertEquals(1 + 9 + 9 + 12, said.size());
	}

	private void battery(int level) {
		RuntimeEnvironment.getApplication().sendStickyBroadcast(
				new Intent(Intent.ACTION_BATTERY_CHANGED)
						.putExtra(BatteryManager.EXTRA_LEVEL, level)
						.putExtra(BatteryManager.EXTRA_SCALE, 100));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// The phone is put to its charger before the film is drawn. A pass that
	// reads the battery alone rests, or is drawn once a second.
	@Test
	public void theBatteryIsThatOfThePlay() throws Exception {
		context = RuntimeEnvironment.getApplication();
		for (var line : new String[]{"", "#pragma se pass fps=1"}) {
			for (int then : new int[]{50, 60}) {
				times.clear();
				saw.clear();
				live.clear();
				battery(50);
				play(prepare("main.frag", lines(
								"#pragma se input \"level.frag\"",
								"uniform sampler2D level;",
								"uniform float time;", "void main() {}"),
						"level.frag", lines(line, "uniform float battery;",
								"void main() {}")), ms -> {
					if (ms == 700 && then != 50) {
						battery(then);
					}
				}, 300, 300, 300, 300, 300);
				battery(80);
				film(FPS);
				assertEveryPictureOneSawIsThere();
				var levels = new TreeSet<String>();
				for (var is : said.values()) {
					if (is.containsKey("battery")) {
						levels.add(is.get("battery"));
					}
				}
				assertEquals(line, then == 50 ? Set.of("[0.5]")
						: Set.of("[0.5]", "[0.6]"), levels);
			}
		}
	}

	// A pass that fingers alone wake, and a tap that no picture one saw has.
	@Test
	public void whatABetweenWokeRestsAgain() throws Exception {
		play(prepare("main.frag", lines("#pragma se input \"calm.frag\"",
						"uniform sampler2D calm;", "uniform float time;",
						"void main() {}"),
				"calm.frag", lines("uniform vec2 touch;",
						"uniform int pointerCount;", "void main() {}")), ms -> {
			if (ms == 700 || ms == 1000) {
				touch(Touch.DOWN, Touch.COMES, ms, now);
			} else if (ms == 740 || ms == 1100) {
				touch(Touch.UP, Touch.GOES, ms, now);
			}
		}, 300, 300, 300, 300, 300, 300, 300);
		film(FPS);
		assertEveryPictureOneSawIsThere();
	}

	// The tiles that are quiet would all be drawn in the film's first picture.
	@Test
	public void aPassInTilesIsNotPlayed() {
		engine = engine();
		show(prepare("main.frag", lines("#version 300 es",
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "out vec4 color;",
						"void main() { color = texelFetch(sim, ivec2(0), 0); }"),
				"busy.frag", lines("#version 300 es",
						"#pragma se pass size=2x1", "out vec4 color;",
						"uniform float time;",
						"void main() { color = vec4(time); }"),
				"sim.frag", lines("#version 300 es",
						"#pragma se pass where=\"busy.frag\"",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;", "out vec4 color;",
						"void main() { color = " +
								"texelFetch(self, ivec2(0), 0) + 1.; }")), 3);
		assertNull(engine.play(longest));
	}

	// Swapped in by the very frame the play would begin with.
	@Test
	public void aNewShaderThatReadsTheCameraIsNotPlayed() {
		engine = engine();
		show(touched(), 3);
		engine.setPlan(prepare("main.frag", lines(
				"uniform vec2 cameraAddent;", "void main() {}")), 1f,
				"main.frag", null);
		assertNull(engine.play(longest));
	}

	// A thumb that rests while another finger taps, with nobody filming.
	@Test
	public void tapsBesideAFingerAreNotKept() throws Exception {
		engine = engine();
		show(touched(), 1);
		for (int i = 0; i < 1000; ++i) {
			if (i == 0) {
				touch(Touch.DOWN, Touch.COMES, 1, now);
			}
			finger(5, Touch.COMES, 2, i);
			finger(2, Touch.THERE, 2, i);
			finger(6, Touch.GOES, 1, i);
		}
		finger(5, Touch.COMES, 2, 7);
		List<?> kept = ReflectionHelpers.getField(ReflectionHelpers.getField(
				engine, "inputs"), "strokes");
		assertEquals(2, kept.size());
		// Nor where the first finger is the one that taps.
		finger(6, Touch.GOES, 1, 7);
		finger(5, Touch.COMES, 2, 8);
		for (int i = 0; i < 1000; ++i) {
			touch(6, Touch.GOES, 1, now);
			touch(5, Touch.COMES, 1, now);
		}
		assertEquals("" + kept, 3, kept.size());
	}

	// Its lift is before the play, and so in none of its pictures.
	@Test
	public void aFirstFingerThatLeftBesideAnotherDoesNotLeaveAgain()
			throws Exception {
		before = () -> {
			touch(Touch.DOWN, Touch.COMES, 1, now);
			finger(5, Touch.COMES, 2, 2);
			touch(6, Touch.GOES, 1, now);
			finger(2, Touch.THERE, 1, 3);
			engine.drawFrame();
			now += SECOND / 4;
		};
		play(touched(), ms -> {
			if (ms == 100) {
				finger(Touch.UP, Touch.GOES, 1, 3);
			} else if (ms == 150) {
				touch(Touch.DOWN, Touch.COMES, 5, now);
			}
		}, 300, 300);
		film(FPS);
		assertEveryPictureOneSawIsThere();
		for (var picture : said.entrySet()) {
			double ms = picture.getKey() / 1e6;
			if (ms > 0 && ms < 301) {
				assertEquals("" + ms, ms < 100 ? 0 : ms < 150 ? 1 : 2,
						of(picture.getValue(), "touchEventCount")[0], 0);
			}
		}
	}

	private void finger(int action, int what, int count, float x) {
		var values = new float[Touch.AXES.size()];
		values[0] = x;
		engine.pointer(new Touch(action, new float[]{1, 1, 0, x, 1, 0}, count,
				null, List.of(new Touch.Place(1, what, now, values))));
	}

	// What comes late, or hangs on what the GPU said some frames before, is
	// not the same a second time.
	@Test
	public void aWorldIsNotPlayed() {
		engine = engine();
		show(prepare("main.frag", lines("#pragma se input \"map.frag\"",
						"uniform sampler2D map;", "void main() {}"),
				"eye.frag", lines("#version 300 es",
						"#pragma se pass size=1x1", "out uvec2 corner;",
						"void main() { corner = uvec2(0); }"),
				"map.frag", lines("#pragma se pass size=4x2 world=64x64 " +
								"window=\"eye.frag\"",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;", "void main() {}")), 3);
		assertNull(engine.play(longest));
	}

	// The play ends there; the film is of what there is.
	@Test
	public void aPlayThatReachesItsBoundEndsThere() throws Exception {
		longest = SECOND;
		play(touched(), ms -> {
			if (ms % 50 == 0) {
				touch(ms == 50 ? Touch.DOWN : 2, ms == 50 ? Touch.COMES
						: Touch.THERE, ms, now);
			}
		}, 300, 300, 300, 300, 300);
		assertEquals(20, rows());
		film(FPS);
		assertEquals(900 * MS, (long) filmed.lastKey());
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
		play(touched(), ms -> {
			if (ms % 50 == 0) {
				touch(ms == 50 ? Touch.DOWN : 2, ms == 50 ? Touch.COMES
						: Touch.THERE, ms, now);
			}
		}, 300, 300, 300, 300, 300);
		assertEquals(30, rows());
		seen = () -> {
			if (filmed.size() == 10) {
				played.forget();
			}
		};
		film(FPS);
		assertEquals(0, rows());
		assertNull(played.shader);
		assertEquals(0, played.pictures(FPS));
	}

	// Then the film of the screen has all one saw.
	@Test
	public void withoutAGapNothingLacks() {
		play(touched(), NOTHING, 33, 17, 49, 33);
		assertFalse(played.lacks(FPS));
		// More than was filmed.
		assertTrue(played.lacks(60));
		for (int i = 0; i < 2; ++i) {
			times.clear();
			play(touched(), NOTHING, 33, 51, 33);
			assertTrue(played.lacks(FPS));
		}
	}

	private long due = Long.MAX_VALUE;

	// As the view: what is due, each picture taking so long.
	private void settle(long each) {
		while (due <= now) {
			engine.drawFrame();
			now += each;
		}
	}

	private void beginsToRest(long each) {
		beginsToRest(each, prepare("main.frag", lines("uniform vec2 touch;",
				"uniform vec4 touchEvents[32];",
				"uniform int touchEventCount;", "void main() {}")));
	}

	private void beginsToRest(long each, Preparation shader) {
		engine = new ShaderEngine(host(), device);
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
			}

			@Override
			public void onFrameDue(long at) {
				due = at;
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		engine.continuePlan(shader, 1f, "main.frag", controls, null);
		frames(6);
		from = now;
		played = engine.play(2 * Film.LONGEST);
		assertNotNull(played);
		now += each;
		settle(each);
	}

	private void touchThatIsDrawn(int action, int what, long each) {
		touch(action, what, 3, now);
		now += 8 * MS;
		engine.drawFrame();
		now += each;
		settle(each);
	}

	// Nothing in a second film would be smoother, but where each picture
	// takes long.
	@Test
	public void aPictureThatRestsIsNoGap() {
		for (long each : new long[]{16 * MS, 300 * MS}) {
			beginsToRest(each);
			for (int i = 0; i < 3; ++i) {
				now += 2 * SECOND;
				touchThatIsDrawn(Touch.DOWN, Touch.COMES, each);
				now += SECOND / 10;
				touchThatIsDrawn(Touch.UP, Touch.GOES, each);
			}
			// The last, as the view draws it at the end.
			now += 3 * SECOND;
			engine.drawFrame();
			engine.stopPlaying();
			assertEquals("" + each, each > 16 * MS, played.lacks(FPS));
		}
	}

	// The one it wakes comes at once; the next lacks where that one takes
	// long, as it was wanted from when the control was moved on.
	@Test
	public void aControlMovedWakesAPictureThatRests() {
		for (long each : new long[]{16 * MS, 300 * MS}) {
			controls = List.of(new Tuning("se_control0",
					Tuning.Type.FLOAT, 1));
			beginsToRest(each, prepare("main.frag",
					"void main() { gl_FragColor = vec4(se_control0); }"));
			for (int i = 2; i < 4; ++i) {
				now += 2 * SECOND;
				controls.get(0).set(i);
				engine.requestRender();
				now += 8 * MS;
				engine.applyTuning();
				engine.drawFrame();
				now += each;
				settle(each);
			}
			now += SECOND;
			assertFalse("" + each, played.lacks(FPS));
			controls.get(0).set(5);
			engine.requestRender();
			engine.applyTuning();
			engine.drawFrame();
			// Moved on while that is drawn.
			now += 4 * MS;
			controls.get(0).set(6);
			engine.requestRender();
			now += each - 4 * MS;
			engine.applyTuning();
			engine.drawFrame();
			engine.stopPlaying();
			assertEquals("" + each, each > 16 * MS, played.lacks(FPS));
		}
	}

	// The view ends it LONGEST after its first picture, and draws what
	// rests once more then.
	@Test
	public void aFilmOfFullLengthIsThatLong() {
		beginsToRest(16 * MS);
		now = from + 10 * SECOND;
		touchThatIsDrawn(Touch.DOWN, Touch.COMES, 16 * MS);
		now = from + Film.LONGEST + 2 * MS;
		engine.drawFrame();
		engine.stopPlaying();
		var all = played.again(FPS);
		assertEquals(Film.LONGEST, all.get(all.size() - 1).nanos() - from,
				100 * MS);
	}

	// It would not be all of what one saw, or not as one saw it.
	@Test
	public void onePlayedOtherwiseFromSomewhereOnLacksNothing() {
		for (Runnable other : List.<Runnable>of(
				() -> engine.restart(false, false),
				() -> engine.setPlan(touched(), 1f, "main.frag", null))) {
			play(touched(), ms -> {
				if (ms == 700) {
					other.run();
				}
			}, 300, 300, 300, 300);
			assertFalse(played.lacks(FPS));
		}
		play(touched(), NOTHING, 300, 300);
		assertTrue(played.lacks(FPS));
	}

	// A past, one that control alone wakes, one that fps= holds: a slider,
	// a colour, a whole number.
	private Preparation controlled() {
		controls = List.of(new Tuning("se_control0", Tuning.Type.FLOAT, 1),
				new Tuning("se_control1", Tuning.Type.VEC3, .25, .5, 1),
				new Tuning("se_control2", Tuning.Type.INT, 1));
		return prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;",
						"#pragma se input \"calm.frag\"",
						"uniform sampler2D calm;",
						"#pragma se input \"slow.frag\"",
						"uniform sampler2D slow;", "uniform float time;",
						"void main() { gl_FragColor = vec4(se_control0); }"),
				"sim.frag", lines("#pragma se input self frame=previous",
						"uniform sampler2D self;", "uniform int frame;",
						"void main() { gl_FragColor = " +
								"vec4(se_control1, se_control0); }"),
				"calm.frag", "void main() { gl_FragColor = " +
						"vec4(se_control1, float(se_control2)); }",
				"slow.frag", lines("#pragma se pass fps=2",
						"void main() { gl_FragColor = vec4(se_control0); }"));
	}

	// Each at its ms: what the host sets; the thread that draws hears of it
	// before the next picture, or only after that.
	private void turn(Map<Integer, double[]> slider,
			Map<Integer, double[]> colour, Map<Integer, double[]> number) {
		var all = List.of(slider, colour, number);
		var set = new boolean[1];
		play(controlled(), ms -> {
			for (int i = 0; i < all.size(); ++i) {
				var value = all.get(i).get((int) ms);
				if (value != null) {
					controls.get(i).set(value);
					set[0] = true;
				}
			}
			// The one of 1500 is drawn before it hears of the last.
			if (set[0] && (ms % 300 == 299 && ms != 1499 || ms == 1501)) {
				engine.applyTuning();
				set[0] = false;
			}
		}, 300, 300, 300, 300, 300, 300, 300);
	}

	private static float[] then(Map<Integer, double[]> moves, double ms) {
		double[] last = {};
		for (var move : new TreeMap<>(moves).entrySet()) {
			last = move.getKey() <= ms ? move.getValue() : last;
		}
		var value = new float[last.length];
		for (int i = 0; i < value.length; ++i) {
			value[i] = (float) last[i];
		}
		return value;
	}

	// Once between two that one saw, twice so that neither has the first,
	// and by a tap on reset that puts all back.
	@Test
	public void aControlMovedIsInTheFilmAsItWasSet() throws Exception {
		var slider = Map.of(0, new double[]{1}, 400, new double[]{2},
				700, new double[]{3}, 800, new double[]{4},
				1000, new double[]{1}, 1450, new double[]{5});
		var colour = Map.of(0, new double[]{.25, .5, 1},
				710, new double[]{.5, .5, 1}, 820, new double[]{.5, .75, 1},
				1000, new double[]{.25, .5, 1});
		var number = Map.of(0, new double[]{1}, 650, new double[]{7},
				1000, new double[]{1});
		turn(slider, colour, number);
		assertTrue(played.lacks(FPS));
		// Another moves them before the film is drawn.
		for (var control : controls) {
			control.set(9, 9, 9);
		}
		film(FPS);
		assertEquals(1 + 7 * 9, said.size());
		assertEveryPictureOneSawIsThere();
		// That of a pass that stands, which is not drawn.
		var stands = Arrays.toString(then(number, 0));
		for (var picture : said.entrySet()) {
			double ms = picture.getKey() / 1e6;
			stands = picture.getValue().getOrDefault("se_control2", stands);
			if (ms > 1450 && ms <= 1500) {
				// Nor is it in those between, or it would come and go.
				assertEquals(1, of(picture.getValue(), "se_control0")[0], 0);
				continue;
			}
			var is = picture.getValue();
			assertEquals("" + ms, Arrays.toString(then(slider, ms)),
					is.get("se_control0"));
			assertEquals("" + ms, Arrays.toString(then(colour, ms)),
					is.get("se_control1"));
			assertEquals("" + ms, Arrays.toString(then(number, ms)), stands);
		}
		// Those of the screen are not the film's.
		for (var control : controls) {
			assertEquals(9, control.value(), 0);
		}
		var one = Map.copyOf(filmed);
		films = new Painter();
		films.extensions = device.extensions;
		film(FPS);
		assertEquals(one, Map.copyOf(filmed));
	}

	// The first picture is drawn before the engine hears of it.
	@Test
	public void aControlSetAsThePlayBeginsIsInTheNextPicture()
			throws Exception {
		var shader = controlled();
		before = () -> controls.get(0).set(8);
		play(shader, ms -> {
			if (ms == 1) {
				engine.applyTuning();
			}
		}, 300, 300);
		film(FPS);
		assertEveryPictureOneSawIsThere();
		assertEquals(1, of(live.get(0), "se_control0")[0], 0);
		assertEquals(8, of(live.get(1), "se_control0")[0], 0);
	}

	private Preparation two() {
		controls = List.of(new Tuning("se_control0", Tuning.Type.FLOAT, 1),
				new Tuning("se_control1", Tuning.Type.FLOAT, 1));
		return prepare("main.frag", lines("uniform float time;",
				"void main() { gl_FragColor = vec4(se_control0, " +
						"se_control1, time, 1.); }"));
	}

	// The first control only grows.
	private void assertItNeverGoesBack() throws InterruptedException {
		film(FPS);
		assertEveryPictureOneSawIsThere();
		float last = 0;
		for (var picture : said.entrySet()) {
			float is = of(picture.getValue(), "se_control0")[0];
			assertTrue(picture.getKey() + ": " + is + " after " + last,
					is >= last);
			last = is;
		}
	}

	// Set while a slow picture before the play is drawn, heard of after its
	// first; then this one moves on, or the other.
	@Test
	public void aControlSetBeforeThePlayStaysSet() throws Exception {
		for (int moved : new int[]{0, 1}) {
			playsAgain();
			var shader = two();
			before = () -> controls.get(0).set(8);
			play(shader, ms -> {
				if (ms == 1) {
					engine.applyTuning();
				} else if (ms == 500) {
					controls.get(moved).set(9);
					engine.applyTuning();
				}
			}, 300, 300, 300);
			assertItNeverGoesBack();
		}
	}

	// The play writes down already, but its first picture has no time yet.
	@Test
	public void aControlSetBeforeTheFirstPictureIsNotInThat()
			throws Exception {
		var shader = two();
		before = () -> meanwhile = () -> {
			meanwhile = () -> {
			};
			controls.get(0).set(8);
		};
		play(shader, ms -> {
			if (ms == 1) {
				engine.applyTuning();
			}
		}, 300, 300);
		assertEquals(1, of(live.get(0), "se_control0")[0], 0);
		assertItNeverGoesBack();
	}

	// The picture heard of the first alone.
	@Test
	public void aSecondMoveThatComesLateIsAfterThePicture()
			throws Exception {
		play(two(), ms -> {
			if (ms == 400) {
				controls.get(0).set(2);
				engine.applyTuning();
			} else if (ms == 540) {
				controls.get(0).set(3);
			} else if (ms == 601) {
				engine.applyTuning();
			}
		}, 300, 300, 300);
		assertEquals(2, of(live.get(2), "se_control0")[0], 0);
		assertItNeverGoesBack();
	}

	// A new shader, or a Restart: the film is of what was before.
	@Test
	public void itEndsWhereTheShaderBeginsAnew() throws Exception {
		play(touched(), ms -> {
			if (ms == 700) {
				engine.restart(false, false);
			}
		}, 300, 300, 300, 300);
		film(FPS);
		assertEquals(600 * MS, (long) filmed.lastKey());
	}

	// What came has a number, in the rows of list. In the film none is twice,
	// none is left out, and none that was there is gone again.
	private void assertNothingGoesBack(String why, String list, String count,
			float scale) {
		int seen = -1;
		int newest = -1;
		for (var picture : said.entrySet()) {
			var is = picture.getValue();
			int rows = (int) of(is, count)[0];
			int last = seen;
			if (rows > 0) {
				var values = of(is, list + "[0]");
				int first = Math.round(values[0] * scale);
				last = Math.round(values[rows * 4 - 4] * scale);
				if (seen >= 0) {
					assertEquals(why + " at " + picture.getKey(), seen + 1,
							first);
				}
				assertEquals(why + " at " + picture.getKey(), rows - 1,
						last - first);
			}
			assertTrue(why + " at " + picture.getKey() + ": " + last +
					" after " + newest, last >= newest);
			newest = last;
			if (times.contains(picture.getKey())) {
				seen = last;
			}
		}
		assertTrue(why, newest > 20);
	}

	private void playsAgain() {
		films = new Painter();
		times.clear();
		saw.clear();
		live.clear();
	}

	// Each 16 ms something, the finger lifted now and then. It says when it
	// was, but comes later; below 0 while the picture is begun already.
	private void playLate(int late, boolean together) {
		playsAgain();
		var held = new ArrayList<long[]>();
		play(prepare("main.frag", lines("uniform vec2 touch;",
				"uniform int pointerCount;", "uniform float time;",
				"uniform vec4 mouse;", "uniform vec4 touchEvents[256];",
				"uniform int touchEventCount;", "void main() {}")), ms -> {
			if (ms % 16 == 0) {
				held.add(new long[]{held.size(), ms});
			}
			for (var event : held) {
				long number = event[0];
				long at = event[1] + late;
				// Two at once: the first waits for the second.
				if (together && number % 2 == 0) {
					at += 16;
				}
				if (Math.max(at, event[1]) != ms) {
					continue;
				}
				long then = from + (event[1] - Math.min(0, late)) * MS;
				int nth = (int) number % 12;
				touch(nth == 0 ? Touch.DOWN : nth == 11 ? Touch.UP : 2,
						nth == 0 ? Touch.COMES : nth == 11 ? Touch.GOES
								: Touch.THERE, number, then);
			}
		}, 304, 290, 310, 40, 20, 500, 300, 16, 17, 300, 130, 700, 304);
	}

	@Test
	public void whatAFingerDidNeverGoesBack() throws Exception {
		for (int late : new int[]{0, 5, 20, 300, 700, -40}) {
			for (boolean together : new boolean[]{false, true}) {
				playLate(late, together);
				for (int fps : new int[]{FPS, 60, 4}) {
					var why = late + " ms late, " + together + ", " + fps;
					films = new Painter();
					films.extensions = device.extensions;
					film(fps);
					assertEveryPictureOneSawIsThere();
					assertNothingGoesBack(why, "touchEvents",
							"touchEventCount", 1);
					float before = 0;
					for (var is : said.values()) {
						float x = of(is, "touch")[0];
						assertTrue(why + " " + x + " after " + before,
								x >= before);
						before = x;
					}
				}
			}
		}
	}

	// Also one that comes while the picture is begun already.
	@Test
	public void whatASensorSaidNeverGoesBack() throws Exception {
		var sensors = sensors();
		var number = new AtomicInteger();
		meanwhile = () -> {
			if (played != null) {
				now += MS / 2;
				tell(sensors, Sensor.TYPE_GYROSCOPE, number.get());
				tell(sensors, Sensor.TYPE_GRAVITY, number.getAndIncrement());
			}
		};
		play(prepare("main.frag", lines(
				"uniform vec4 gyroscopeReadings[256];",
				"uniform int gyroscopeReadingCount;", "uniform vec4 date;",
				"uniform vec3 gravity;", "void main() {}")), ms -> {
			if (ms % 5 == 0) {
				tell(sensors, Sensor.TYPE_GYROSCOPE, number.get());
				tell(sensors, Sensor.TYPE_GRAVITY, number.getAndIncrement());
			}
		}, 300, 290, 310, 40, 20, 500, 300, 16, 17, 300, 130, 700, 300);
		meanwhile = () -> {
		};
		film(FPS);
		assertEveryPictureOneSawIsThere();
		assertNothingGoesBack("gyroscope", "gyroscopeReadings",
				"gyroscopeReadingCount", 1);
		float before = 0;
		for (var is : said.values()) {
			float x = of(is, "gravity")[0];
			assertTrue(x + " after " + before, x >= before);
			before = x;
		}
	}

	// One that comes while the film is drawn is none of the play's.
	@Test
	public void noNotificationOfNowIsInTheFilm() throws Exception {
		context = RuntimeEnvironment.getApplication();
		Settings.Secure.putString(context.getContentResolver(),
				"enabled_notification_listeners", new ComponentName(context,
						NotificationService.class).flattenToString());
		NotificationList.sync(List.of());
		play(prepare("main.frag", lines("uniform float time;",
				"uniform vec4 notificationEvents[32];",
				"uniform int notificationEventCount;",
				"void main() {}")), ms -> {
			if (ms == 700) {
				NotificationList.sync(List.of(new NotificationList.Standing(
						"then", 1, false, 0)));
			}
		}, 300, 300, 300, 300);
		seen = () -> NotificationList.sync(List.of(
				new NotificationList.Standing("now", 2, false,
						filmed.size())));
		film(FPS);
		NotificationList.sync(List.of());
		assertEveryPictureOneSawIsThere();
		for (var picture : said.entrySet()) {
			assertEquals("" + picture.getKey(),
					picture.getKey() == 900 * MS ? 1 : 0, of(
							picture.getValue(), "notificationEventCount")[0],
					0);
		}
	}

	// Many blocks come at once, each with the time of its samples.
	@Test
	public void whatWasHeardNeverGoesBack() throws Exception {
		context = RuntimeEnvironment.getApplication();
		var room = new Room();
		var others = new Others();
		microphone = room;
		playback = others;
		var number = new AtomicInteger();
		play(prepare("main.frag", lines("uniform float micAmplitude;",
				"#pragma se input playbackSamples filter=nearest",
				"uniform sampler2D playbackSamples;",
				"uniform int playbackSampleCount;",
				"void main() {}")), ms -> {
			if (ms % 64 == 0) {
				for (int i = 0; i < 12; ++i) {
					room.say(number.incrementAndGet(), 1);
					others.say(1, 1);
				}
			}
		}, 300, 300, 300, 50, 300, 300);
		room.blocks.add(-1);
		others.blocks.add(-1);
		film(FPS);
		float loud = 0;
		float all = 0;
		float seen = 0;
		for (var picture : said.entrySet()) {
			var is = picture.getValue();
			float heard = seen + of(is, "playbackSampleCount")[0];
			assertTrue(heard + " after " + all + " at " + picture.getKey(),
					heard >= all);
			all = heard;
			float amplitude = of(is, "micAmplitude")[0];
			assertTrue(amplitude + " after " + loud + " at " +
					picture.getKey(), amplitude >= loud);
			loud = amplitude;
			seen = times.contains(picture.getKey()) ? all : seen;
		}
		assertTrue("" + all, all > 40000);
	}

	// A block that comes once the sources were asked is the next picture's,
	// also in the texture that is made then.
	@Test
	public void aBlockThatComesAsSamplesAreCopiedIsCountedOnce()
			throws Exception {
		context = RuntimeEnvironment.getApplication();
		var room = new Room();
		var others = new Others();
		microphone = room;
		playback = others;
		// The room's are made first, and then those the count is of.
		screen.uploading = () -> {
			if (played != null) {
				screen.uploading = () -> {
				};
				others.say(1, 1);
			}
		};
		play(prepare("main.frag", lines(
				"#pragma se input microphoneSamples filter=nearest",
				"uniform sampler2D microphoneSamples;",
				"#pragma se input playbackSamples filter=nearest",
				"uniform sampler2D playbackSamples;",
				"uniform int playbackSampleCount;",
				"uniform float time;", "void main() {}")), ms -> {
			if (ms % 100 == 0) {
				room.say(1, 1);
			}
			if (ms % 320 == 160) {
				others.say(1, 1);
			}
		}, 320, 320, 320);
		room.blocks.add(-1);
		others.blocks.add(-1);
		film(FPS);
		float seen = 0;
		float all = 0;
		for (var picture : said.entrySet()) {
			float heard = seen + of(picture.getValue(),
					"playbackSampleCount")[0];
			assertTrue(heard + " after " + all + " at " + picture.getKey(),
					heard >= all);
			all = heard;
			seen = times.contains(picture.getKey()) ? all : seen;
		}
		assertEquals(4 * 256, all, 0);
	}

	// It stays 0, as live: no permission, or no such sensor.
	@Test
	public void whatIsNotThereSaysNothingInAPlay() throws Exception {
		context = RuntimeEnvironment.getApplication();
		phone = new FakeSensors();
		microphone = new Room() {
			@Override
			public MicInputListener.Recorder open() {
				return null;
			}
		};
		play(prepare("main.frag", lines("uniform float micAmplitude;",
				"uniform vec3 gyroscope;", "uniform float time;",
				"void main() {}")), NOTHING, 300, 300);
		film(FPS);
		assertEveryPictureOneSawIsThere();
		for (var is : said.values()) {
			assertEquals("[0.0]", is.getOrDefault("micAmplitude", "[0.0]"));
			assertEquals("[0.0, 0.0, 0.0]", is.getOrDefault("gyroscope",
					"[0.0, 0.0, 0.0]"));
		}
	}

	// Another app takes the microphone, and later gives it back.
	@Test
	public void aMicrophoneThatIsTakenSaysNoMoreUntilItIsBack()
			throws Exception {
		context = RuntimeEnvironment.getApplication();
		var room = new Room();
		microphone = room;
		play(prepare("main.frag", lines("#pragma se input \"twice.frag\"",
						"uniform sampler2D twice;",
						"uniform float micAmplitude;", "uniform float time;",
						"void main() {}"),
				"twice.frag", lines("#pragma se pass steps=2",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;",
						"#pragma se input microphoneSamples filter=nearest",
						"uniform sampler2D microphoneSamples;",
						"uniform int microphoneSampleCount;",
						"void main() {}")), ms -> {
			if (ms == 400) {
				room.blocks.add(-1);
				join(room.reader);
			} else if (ms == 1000) {
				List<Object> ears = ReflectionHelpers.getField(ReflectionHelpers
						.getField(engine, "inputs"), "ears");
				((MicInputListener) ears.get(0)).resume();
				room.reading.acquireUninterruptibly();
				room.reading.drainPermits();
				room.reading.release();
			} else if (ms % 20 == 0 && (ms < 400 || ms > 1000)) {
				room.say((int) ms, 1);
			}
		}, 300, 300, 300, 300, 300);
		room.blocks.add(-1);
		film(FPS);
		float before = 0;
		for (var picture : said.entrySet()) {
			var is = picture.getValue();
			int k = times.indexOf(picture.getKey());
			if (k >= 0) {
				for (var name : List.of("micAmplitude",
						"microphoneSampleCount")) {
					assertEquals(name + k, live.get(k).get(name),
							is.get(name));
				}
			}
			double ms = picture.getKey() / 1e6;
			if (ms > 301 && ms < 901) {
				assertEquals("" + ms, -1,
						of(is, "microphoneSampleCount")[0], 0);
			}
			float loud = of(is, "micAmplitude")[0];
			assertTrue(ms + ": " + loud + " after " + before, loud >= before);
			before = loud;
		}
		assertTrue("" + before, before > 1400f / Short.MAX_VALUE);
	}

	private static void join(Thread thread) {
		try {
			thread.join();
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	// The sound listens to the same and began first, as after an edit, and
	// hears no more: it is the picture's own that is written down.
	@Test
	public void aPlayHearsWhatThePictureHears() throws Exception {
		context = RuntimeEnvironment.getApplication();
		var mine = new FakeSensors(Sensor.TYPE_GRAVITY, Sensor.TYPE_LIGHT);
		phone = mine;
		var room = new Room();
		microphone = room;
		var names = List.of("micAmplitude", "gravity", "light");
		before = () -> {
			phone = new FakeSensors(Sensor.TYPE_GRAVITY, Sensor.TYPE_LIGHT);
			microphone = new Room();
			var sound = new UniformSources(host());
			for (var name : names) {
				sound.start(UniformTable.get(name).getSource());
			}
			assertEquals(3, sound.ears.size());
			List<Object> ears = ReflectionHelpers.getField(ReflectionHelpers
					.getField(engine, "inputs"), "ears");
			ears.addAll(0, sound.ears);
		};
		play(prepare("main.frag", lines("uniform float micAmplitude;",
				"uniform vec3 gravity;", "uniform float light;",
				"uniform float time;", "void main() {}")), ms -> {
			if (ms % 16 == 0) {
				room.say((int) ms, 3);
				tell(mine, Sensor.TYPE_GRAVITY, ms);
				tell(mine, Sensor.TYPE_LIGHT, ms);
			}
		}, 300, 300, 300);
		room.blocks.add(-1);
		film(FPS);
		assertEveryPictureOneSawIsThere();
		for (var picture : said.entrySet()) {
			double ms = picture.getKey() / 1e6;
			for (var name : names) {
				float is = of(picture.getValue(), name)[0];
				assertEquals(name + " at " + ms, ms, name.equals(
						"micAmplitude") ? is * Short.MAX_VALUE : is, 21);
			}
		}
	}

	// It is in the state a play begins with, or in the log.
	@Test
	public void aBlockThatComesAsThePlayBeginsIsInIt() {
		var room = new Room();
		var ear = new MicInputListener(room);
		ear.register();
		room.say(5, 1);
		long heard = ear.ring().written();
		var comes = new AtomicInteger();
		// It asks for the time once the state is copied.
		var log = new InputLog(() -> {
			if (comes.getAndIncrement() == 0) {
				room.reading.acquireUninterruptibly();
				room.blocks.add(6);
				while (room.reader.getState() != Thread.State.BLOCKED &&
						ear.ring().written() < heard + 256) {
					Thread.yield();
				}
			}
			return now;
		}, 60 * SECOND);
		ear.writeDown(log);
		room.reading.acquireUninterruptibly();
		var film = new MicInputListener(new Room());
		var replay = log.new Replay();
		assertTrue(replay.give(film, 0, 0));
		replay.goTo(now);
		var newest = new float[2];
		film.ring().newest(newest);
		assertEquals(6 / 32768f, newest[1], 0);
		room.blocks.add(-1);
	}

	// What the phone hears or plays; a read lasts until the test has more.
	private static class Room implements MicInputListener.Opener,
			MicInputListener.Recorder {
		final BlockingQueue<Integer> blocks = new LinkedBlockingQueue<>();
		final Semaphore reading = new Semaphore(0);
		final AtomicInteger opened = new AtomicInteger();
		volatile Thread reader;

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
			reader = Thread.currentThread();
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
				"#pragma se input playbackSamples filter=nearest",
				"uniform sampler2D playbackSamples;",
				"uniform int playbackSampleCount;",
				"void main() {}")), ms -> {
			if (ms % 16 == 0) {
				room.say((int) ms, 3);
				others.say((int) ms, 3);
			}
		}, 320, 320, 320);
		film(FPS);
		for (int k = 0; k < times.size(); ++k) {
			for (var name : List.of("micAmplitude", "playbackSampleCount")) {
				assertEquals(live.get(k).get(name),
						said.get(times.get(k)).get(name));
			}
			assertEquals(k == 0 ? 0 : 320 * 48,
					of(live.get(k), "playbackSampleCount")[0], 768);
		}
		for (var picture : said.entrySet()) {
			double ms = picture.getKey() / 1e6;
			if (ms > 32) {
				assertEquals("" + ms, ms, of(picture.getValue(),
						"micAmplitude")[0] * Short.MAX_VALUE, 17);
				double since = (ms - .001) % 320;
				assertEquals("" + ms, since * 48, of(picture.getValue(),
						"playbackSampleCount")[0], 17 * 48);
			}
		}
		assertEquals(1, room.opened.get());
		assertEquals(1, others.opened.get());
		room.blocks.add(-1);
		others.blocks.add(-1);
	}

	// Else a picture that is begun in between has it, and the next again.
	@Test
	public void aBlockIsHeardAndWrittenDownAtOnce() {
		var log = new InputLog(() -> now, 60 * SECOND);
		var room = new Room();
		var ear = new MicInputListener(room);
		ear.writeDown(log);
		ear.register();
		room.say(1, 1);
		long heard = ear.ring().written();
		// As the GL thread while it begins one.
		synchronized (log) {
			room.blocks.add(2);
			while (room.reader.getState() != Thread.State.BLOCKED) {
				Thread.yield();
			}
			assertEquals(heard, ear.ring().written());
		}
		room.blocks.add(-1);
	}

	// Blocks come while a picture is drawn already, and some that were heard
	// before it come after it. Another that hears the same, as the sound may,
	// does not say what the picture had.
	@Test
	public void eachPictureHasTheSamplesItHadThen() throws Exception {
		context = RuntimeEnvironment.getApplication();
		var room = new Room();
		var others = new Others();
		microphone = room;
		playback = others;
		before = () -> {
			List<Object> ears = ReflectionHelpers.getField(ReflectionHelpers
					.getField(engine, "inputs"), "ears");
			ears.add(0, new MicInputListener(new Room()));
			// More than the state holds, so that counts are apart.
			room.say(1, 11);
			others.say(1, 3);
		};
		meanwhile = () -> {
			if (played != null) {
				now += MS / 2;
				room.say(2047, 4);
				others.say(2047, 4);
			}
		};
		play(prepare("main.frag", lines(
				"#pragma se input \"past.frag\"", "uniform sampler2D past;",
				"uniform float time;", "void main() {}"),
				"past.frag", lines("#pragma se input self frame=previous",
						"uniform sampler2D self;",
						"#pragma se input microphoneSamples filter=nearest",
						"uniform sampler2D microphoneSamples;",
						"uniform int microphoneSampleCount;",
						"#pragma se input playbackSamples filter=nearest",
						"uniform sampler2D playbackSamples;",
						"uniform int playbackSampleCount;",
						"void main() {}")), ms -> {
			if (ms % 16 == 0 && (ms < 880 || ms > 910) && ms < 1210) {
				room.say((int) ms, 3);
				others.say((int) ms, 3);
			} else if (ms == 910) {
				room.say(910, 6);
				others.say(910, 6);
			}
		}, 300, 300, 300, 300, 300);
		meanwhile = () -> {
		};
		var newest = new ArrayList<float[]>();
		seen = () -> newest.add(new float[]{films.newest(0), films.newest(1)});
		film(FPS);
		assertEveryPictureOneSawIsThere();
		int i = 0;
		int between = 0;
		for (long nanos : said.keySet()) {
			var is = newest.get(i++);
			double ms = nanos / 1e6;
			if (times.contains(nanos) || ms < 33 || ms > 1210) {
				continue;
			}
			++between;
			// The newest block heard by then: of three that come at once the
			// first was 32 / 3 ms before.
			for (float sample : is) {
				double at = Math.floor((ms + 10.67) / 16) * 16;
				assertTrue(ms + " " + sample, sample == half(at) ||
						sample == half(at - 16));
			}
		}
		assertTrue("" + between, between > 30);
		var last = newest.get(newest.size() - 2);
		// Nothing came after 1208 but with a picture: it stays the last.
		assertEquals(half(2047), last[0], 0);
		assertEquals(half(2047), last[1], 0);
		room.blocks.add(-1);
		others.blocks.add(-1);
	}

	private static float half(double sample) {
		return SoundTexture.half((float) (sample / 32768));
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
