package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.hardware.Sensor;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

// What a host that draws when asked is told of a picture with a past: when
// it rests and when it is to draw it.
public class EngineRestTest {
	// Every query finds nothing drawn, so every picture equals the one
	// before; with samples 1 each is another.
	private final FakeGlDevice device = new FakeGlDevice();
	private final FakeSensors sensors = new FakeSensors(Sensor.TYPE_LIGHT);
	private final ShaderEngine engine = new ShaderEngine(new Host(), device);
	private final List<Long> due = new ArrayList<>();
	private final List<Boolean> paces = new ArrayList<>();
	private long now = 5000000000L;
	// Once, as a frame that began asks for the time, before it takes a touch.
	private Runnable inFrame;

	@Before
	public void show() {
		device.samples = 0;
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
				paces.add(rests);
			}

			@Override
			public void onFrameDue(long at) {
				due.add(at);
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	private static final String PAST = lines("#version 300 es",
			"#pragma se input self frame=previous",
			"uniform highp sampler2D own;",
			"uniform highp vec2 touch;",
			"uniform highp float light;",
			"out highp vec4 color;", "void main() {}");

	private void run() {
		engine.setPlan(prepare("main.frag", PAST), 1f, "main.frag", null);
		frame();
	}

	private void frame() {
		now += 16000000L;
		due.clear();
		engine.drawFrame();
	}

	private boolean rests() {
		return !paces.isEmpty() && paces.get(paces.size() - 1);
	}

	// Frames until it rests; then one more was asked for.
	private int untilItRests() {
		for (int i = 1; i < 100; ++i) {
			frame();
			if (rests()) {
				assertFalse("one more frame", due.isEmpty());
				frame();
				assertTrue(rests());
				assertEquals(List.of(Change.NEVER), due);
				return i;
			}
		}
		throw new AssertionError("never rests");
	}

	private void touch() {
		engine.pointer(new Touch(Touch.DOWN, new float[]{2f, 1f, 1f}, 1));
	}

	@Test
	public void aPastRestsAndATouchWakesIt() {
		run();
		assertFalse(rests());
		untilItRests();
		due.clear();
		touch();
		assertEquals("asked for at once", 1, due.size());
		frame();
		assertFalse("it runs again", rests());
		untilItRests();
	}

	@Test
	public void aSensorThatReadsLaterWakesIt() {
		run();
		untilItRests();
		var listener = sensors.listeners.get(Sensor.TYPE_LIGHT);
		due.clear();
		listener.onSensorChanged(SensorEvents.of(1, 7f));
		assertFalse(due.isEmpty());
		frame();
		assertFalse(rests());
		untilItRests();
	}

	// A value is taken once a second: that of the picture that stands too.
	@Test
	public void itRestsOnceTheValueAskedIsOfItsLastPicture() {
		var values = new ArrayList<ValueFacts>();
		device.captured = new float[]{2f, 0f, 0f, 0f,
				Float.intBitsToFloat(256 + 1)};
		engine.setPlan(prepare("main.frag", PAST, "main.vert", lines(
				"#version 300 es",
				"#pragma se draw points vertices=1 copies=1 blend=mix",
				"void main() {", "	float a = 1.0;",
				"	gl_Position = vec4(a);", "}")), 1f, "main.frag", null);
		frame();
		engine.askValue(new ValueAsk(path("main.vert"), 3, "	float ", "a"),
				values::add);
		frame();
		assertEquals(1, values.size());
		int frames = untilItRests();
		assertEquals(2, values.size());
		assertTrue(frames + " frames", frames >= 60);
		// Without one it waits for nothing.
		engine.askValue(null, null);
		touch();
		frame();
		assertTrue(untilItRests() < 60);
	}

	private void finger(int action, int what, float x) {
		finger(action, what, x, 1f);
	}

	private void finger(int action, int what, float x, float pressure) {
		var values = new float[Touch.AXES.size()];
		values[0] = x;
		values[Touch.AXES.indexOf("pressure")] = pressure;
		engine.pointer(new Touch(action, new float[]{x, 1f, 1f}, 1, null,
				List.of(new Touch.Place(0, what, now, values))));
	}

	// Its rows are in one frame, and the next says that there are none.
	@Test
	public void aFingerThatOnlyMovesIsListedInOneFrame() {
		engine.setPlan(prepare("main.frag", lines("#version 300 es",
				"#pragma se input touchEvents axes=x,y", "uniform highp vec4 rows[4];",
				"uniform highp int rowsCount;", "out highp vec4 color;",
				"void main() {}")), 1f, "main.frag", null);
		frame();
		finger(Touch.DOWN, Touch.COMES, 2f);
		frame();
		frame();
		assertEquals(List.of(Change.NEVER), due);
		finger(2, Touch.THERE, 3f);
		frame();
		assertEquals("one more", List.of(now), due);
		frame();
		assertEquals(0, device.draws.get(device.draws.size() - 1).uniforms()
				.get("rowsCount")[0], 0f);
		assertEquals(List.of(Change.NEVER), due);
	}

	// Moves in which only what the file does not ask for is another, as far
	// apart as the frames: their rows are the same, and still new.
	@Test
	public void rowsLikeThoseOfTheFrameBeforeAreNewOnes() {
		engine.setPlan(prepare("main.frag", lines("#version 300 es",
				"#pragma se input \"list.frag\"", "uniform highp sampler2D list;",
				"out highp vec4 color;", "void main() {}"),
				"list.frag", lines("#version 300 es",
				"#pragma se input self frame=previous",
				"uniform highp sampler2D own;",
				"#pragma se input touchEvents axes=x,y",
				"uniform highp vec4 rows[4];", "uniform highp int rowsCount;",
				"out highp vec4 color;", "void main() {}")), 1f,
				"main.frag", null);
		frame();
		finger(Touch.DOWN, Touch.COMES, 2f);
		frame();
		for (int i = 1; i < 20; ++i) {
			finger(2, Touch.THERE, 2f, i / 20f);
			int from = device.draws.size();
			frame();
			assertTrue("move " + i, device.draws.subList(from,
					device.draws.size()).stream().anyMatch(d -> d.uniforms()
					.containsKey("rowsCount")));
			assertEquals(1f, rowsDrawnLast(), 0f);
		}
		untilItRests();
		assertEquals(0f, rowsDrawnLast(), 0f);
	}

	private float rowsDrawnLast() {
		return device.draws.stream().filter(d -> d.uniforms()
						.containsKey("rowsCount"))
				.reduce((a, b) -> b).orElseThrow().uniforms()
				.get("rowsCount")[0];
	}

	// It is told late that a touch began, and then that none did.
	@Test
	public void aSeldomDrawnFileIsDrawnOnceMoreAfterALateTouch() {
		engine.setPlan(prepare("main.frag", lines("#version 300 es",
				"#pragma se input \"slow.frag\"",
				"uniform highp sampler2D slow;",
				"out highp vec4 color;", "void main() {}"),
				"slow.frag", lines("#version 300 es", "#pragma se pass fps=5",
				"uniform highp vec4 mouse;",
				"out highp vec4 color;", "void main() { color = mouse; }")),
				1f, "main.frag", null);
		frame();
		frame();
		frame();
		touch();
		int drawn = 0;
		do {
			int from = device.draws.size();
			frame();
			drawn += device.draws.subList(from, device.draws.size()).stream()
					.anyMatch(d -> d.uniforms().containsKey("mouse")) ? 1 : 0;
		} while (due.get(0) != Change.NEVER);
		assertEquals("with it and without it", 2, drawn);
	}

	@Test
	public void whatMovesNeverRests() {
		device.samples = 1;
		run();
		for (int i = 0; i < 200; ++i) {
			frame();
			assertFalse(rests());
		}
	}

	@Test
	public void aLostContextAndANewBuildStartAwake() {
		run();
		untilItRests();
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		frame();
		assertFalse(rests());
		untilItRests();
		engine.setPlan(prepare("main.frag", PAST + "\n// another"), 1f,
				"main.frag", null);
		frame();
		assertFalse(rests());
		untilItRests();
		engine.restart();
		frame();
		assertFalse(rests());
		untilItRests();
	}

	@Test
	public void openGlEs2NeverRestsAPast() {
		engine.onContextCreated(2);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(prepare("main.frag", lines(
				"uniform sampler2D backbuffer;", "void main() {}")), 1f,
				"main.frag", null);
		for (int i = 0; i < 100; ++i) {
			frame();
			assertFalse(rests());
		}
	}

	// A wallpaper that stands to save power, told by the host's mode.
	@Test
	public void onALowBatteryAPastIsDrawnUntilItRests() {
		engine.setStands(true);
		run();
		assertTrue("drawn when asked", rests());
		int frames = 0;
		while (!due.isEmpty() && due.get(0) != Change.NEVER) {
			frame();
			assertTrue("rests in the end", ++frames < 100);
		}
		assertTrue(frames > 0);
		due.clear();
		touch();
		assertFalse(due.isEmpty());
	}

	// However often the screen is drawn.
	@Test
	public void onALowBatteryALongFadeEndsAndAnswersATouch() {
		for (int fps : new int[]{30, 60, 120}) {
			device.samples = 1;
			engine.setStands(true);
			engine.setPlan(prepare("main.frag", PAST + "\n// " + fps), 1f,
					"main.frag", null);
			for (int i = 0; i < 20 * fps; ++i) {
				now += 1000000000L / fps;
				due.clear();
				engine.drawFrame();
				assertEquals(fps + " a second, frame " + i, List.of(now), due);
			}
			device.samples = 0;
			for (int i = 0; i < 100 && due.get(0) != Change.NEVER; ++i) {
				frame();
			}
			assertEquals(List.of(Change.NEVER), due);
			due.clear();
			touch();
			assertEquals(1, due.size());
		}
	}

	// A home screen is seen for seconds at a time, and touched: that begins
	// nothing anew in a file that reads no touch.
	@Test
	public void onALowBatteryWhatMovesStandsAfterManyShortVisits() {
		device.samples = 1;
		engine.setStands(true);
		engine.setPlan(prepare("main.frag", lines("#version 300 es",
				"#pragma se input self frame=previous",
				"uniform highp sampler2D own;",
				"out highp vec4 color;", "void main() {}")), 1f,
				"main.frag", null);
		int frames = 0;
		do {
			if (frames % 300 == 299) {
				engine.onHidden();
				now += 3600000000000L;
			} else if (frames % 300 == 100) {
				touch();
				engine.offset(frames, 0f);
			}
			frame();
			assertTrue("stops", ++frames < 4000);
		} while (!due.isEmpty() && due.get(0) != Change.NEVER);
		assertEquals("the time away is none of it",
				ShaderEngine.SETTLE_NS / 16000000L, frames, 20);
	}

	@Test
	public void onALowBatteryWhatMovesByItselfStands() {
		device.samples = 1;
		engine.setStands(true);
		run();
		int frames = 0;
		while (!due.isEmpty() && due.get(0) != Change.NEVER) {
			frame();
			assertTrue("stops", ++frames < 2000);
		}
		assertEquals(ShaderEngine.SETTLE_NS / 16000000L, frames, 3);
		assertFalse(rests());
		due.clear();
		touch();
		assertEquals(List.of(), due);
		// The battery is fine again.
		engine.setStands(false);
		frame();
		engine.setStands(true);
		frame();
		assertTrue(rests());
	}

	private final class Host implements EngineHost {
		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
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

		@Override
		public long nanoTime() {
			var once = inFrame;
			inFrame = null;
			if (once != null) {
				once.run();
			}
			return now;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return () -> 250;
		}

		@NonNull
		@Override
		public SensorRegistry sensors() {
			return sensors;
		}

		@NonNull
		@Override
		public SoundPlayer.Opener speaker() {
			return new SoundPlayer.Opener() {
				@Override
				public int rate() {
					return 48000;
				}

				@Override
				public SoundPlayer.Speaker open(
						@NonNull Consumer<SoundPlayer.Loss> lost) {
					return null;
				}
			};
		}
	}

	// Drawn again it is the same picture: its sound has it already.
	private void restsWithASoundThatReads(String heat, String... more)
			throws ReflectiveOperationException {
		var field = ShaderEngine.class.getDeclaredField("sound");
		field.setAccessible(true);
		// Whose thread stops at its context: this test is the sound.
		field.set(engine, new EngineSound(new Host(), new EngineInputs(),
				() -> new SoundContext() {
					@NonNull
					@Override
					public GlDevice device() {
						return new FakeGlDevice();
					}

					@Override
					public int open() {
						new Semaphore(0).acquireUninterruptibly();
						return 0;
					}

					@Override
					public void close() {
					}
				}, () -> { }, why -> { }));
		device.extensions = "GL_EXT_color_buffer_half_float";
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		var files = new ArrayList<>(List.of("main.frag", lines(
				"#version 300 es", "#pragma se sound \"Song.frag\"",
				"#pragma se input \"heat.frag\"",
				"uniform highp sampler2D heat;", "out highp vec4 color;",
				"void main() {}"), "Song.frag", lines(
				"#pragma se input \"heat.frag\"", "uniform sampler2D heat;",
				"void main() {}"), "heat.frag", heat));
		files.addAll(List.of(more));
		engine.setPlan(prepare(files.toArray(new String[0])), 1f,
				"main.frag", null);
		frame();
		var shaders = ShaderEngine.class.getDeclaredField("shaders");
		shaders.setAccessible(true);
		var current = ShaderSwap.class.getDeclaredMethod("current");
		current.setAccessible(true);
		var copies = ((PlanRuntime) current.invoke(shaders.get(engine)))
				.handedOn();
		copies.want(true);
		untilNoneIsDue();
		assertTrue(copies.hasArrived(new FakeGlDevice()));
		// And the newest: what a touch changed.
		int before = device.reads;
		touch();
		frame();
		untilNoneIsDue();
		assertTrue("the frame of the touch", device.reads > before);
		assertTrue(device.readBuffers.isEmpty());
	}

	// The frame that is drawn again for the sound draws the new touch.
	@Test
	public void aTouchWithinAFrameDrawnForTheSoundReachesIt()
			throws Exception {
		restsWithASoundThatReads(lines("#version 300 es",
				"uniform highp vec2 touch;", "out highp vec4 color;",
				"void main() {}"));
		for (boolean paused : new boolean[]{false, true}) {
			device.fencesPass = false;
			engine.pointer(new Touch(2, new float[]{3f, 1f, 1f}, 1));
			frame();
			frame();
			int before = device.reads;
			inFrame = () -> engine.pointer(
					new Touch(2, new float[]{paused ? 5f : 4f, 1f, 1f}, 1));
			frame();
			assertNull(inFrame);
			engine.setPaused(paused);
			device.fencesPass = true;
			for (int i = 0; i < 5; ++i) {
				frame();
			}
			assertTrue("paused " + paused, device.reads > before);
			assertTrue(device.readBuffers.isEmpty());
		}
	}

	private void untilNoneIsDue() {
		for (int i = 0; i < 100; ++i) {
			frame();
			if (!due.isEmpty() && due.get(due.size() - 1) > now) {
				return;
			}
		}
		throw new AssertionError("never rests");
	}

	@Test
	public void aClockThatStandsRestsWithItsSound() throws Exception {
		engine.setSpeed(0f);
		restsWithASoundThatReads(lines("#version 300 es",
				"uniform highp float time;", "uniform highp vec2 touch;",
				"out highp vec4 color;", "void main() {}"));
	}

	@Test
	public void aReaderOfAHeldPastRestsWithItsSound() throws Exception {
		restsWithASoundThatReads(lines("#version 300 es",
				"#pragma se input \"slow.frag\" frame=previous",
				"uniform highp sampler2D slow;", "uniform highp vec2 touch;",
				"out highp vec4 color;", "void main() {}"), "slow.frag",
				lines("#version 300 es", "#pragma se pass fps=5",
						"uniform highp vec2 touch;", "out highp vec4 color;",
						"void main() {}"));
	}
}
