package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// The frame loop itself, with a host and a GL device that are not there.
public class ShaderEngineTest {
	private static final long SECOND = 1000000000L;
	private static final String TIME = lines(
			"uniform float time;",
			"void main() { gl_FragColor = vec4(time); }");
	private static final String TOUCH = lines(
			"uniform vec2 touch;",
			"void main() { gl_FragColor = touch.xyxy; }");
	private static final String DAYTIME = lines(
			"uniform vec3 daytime;",
			"void main() { gl_FragColor = daytime.xyzz; }");
	private static final String GRAVITY = lines(
			"uniform vec3 gravity;",
			"void main() { gl_FragColor = gravity.xyzz; }");

	private static final String MAIN = lines(
			"#pragma se input \"sim.frag\"",
			"uniform sampler2D sim;",
			"uniform float time;",
			"uniform int frame;",
			"uniform vec2 touch;",
			"uniform vec2 touchStart;",
			"void main() { gl_FragColor = texture2D(sim, touch - touchStart) *",
			"		time * float(frame); }");

	// What the engine asked of the sensors, and when frames are due.
	private final List<String> sensors = new ArrayList<>();
	private final List<Long> due = new ArrayList<>();
	private final FakeGlDevice device = new FakeGlDevice();
	private final ShaderEngine engine = new ShaderEngine(new Host(), device);
	private final List<ProjectDiagnostic> told = new ArrayList<>();
	private int contextObjects;
	private long now = 5 * SECOND;
	private boolean rests;

	@Before
	public void show() {
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
				ShaderEngineTest.this.rests = rests;
			}

			@Override
			public void onFrameDue(long at) {
				due.add(at);
			}
		});
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				told.addAll(diagnostics);
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(3);
		contextObjects = device.live.size();
		engine.onSurfaceChanged(8, 4);
	}

	// At speed 0 the picture stands, and an unheard sound with it.
	@Test
	public void anUnheardSoundGoesAtThePicturesSpeed() {
		var frame = new FrameInputs();
		frame.frame = 3;
		frame.timeDelta = .1f;
		frame.speed = 0;
		assertEquals(0f, ShaderEngine.soundSeconds(frame), 0f);
		frame.speed = 2;
		assertEquals(.2f, ShaderEngine.soundSeconds(frame), 1e-6f);
	}

	@Test
	public void timeIsTheHostsClock() {
		run(TIME);
		now += SECOND / 4;
		engine.drawFrame();
		assertEquals(.25f, last("time")[0], 0f);
		engine.restart();
		engine.drawFrame();
		assertEquals(0f, last("time")[0], 0f);
		assertEquals(false, rests);
	}

	@Test
	public void aPictureThatRestsIsDueWhenAFingerMoves() {
		run(TOUCH);
		engine.drawFrame();
		assertEquals(true, rests);
		// Once more to settle, then nothing is due.
		assertEquals(List.of(now, Change.NEVER), due);
		now += SECOND;
		engine.pointer(new Touch(Touch.DOWN, new float[]{2f, 1f, 1f}, 1));
		assertEquals(now, (long) due.get(2));
		engine.drawFrame();
		assertEquals(2f, last("touch")[0], 0f);
		assertEquals(3f, last("touch")[1], 0f);
		// It does not read the offset.
		int before = due.size();
		engine.offset(1f, 0f);
		assertEquals(before, due.size());
	}

	@Test
	public void aClockIsDueWhenTheSecondTurns() {
		run(DAYTIME);
		engine.drawFrame();
		assertEquals(now + SECOND * 3 / 4, (long) due.get(1));
	}

	@Test
	public void theSensorsRunWithWhatReadsThem() {
		run(TIME);
		assertEquals(List.of(), sensors);
		run(GRAVITY);
		assertEquals(List.of("on"), sensors);
		engine.drawFrame();
		assertEquals(List.of("on"), sensors);
		// Away and back.
		engine.onContextLost();
		assertEquals(List.of("on", "off"), sensors);
		engine.onContextCreated(3);
		engine.drawFrame();
		assertEquals(List.of("on", "off", "on"), sensors);
		run(TIME);
		assertEquals(List.of("on", "off", "on", "off"), sensors);
	}

	@Test
	public void theSensorsRestWhileThePictureStands() {
		run(GRAVITY);
		engine.setStands(true);
		engine.drawFrame();
		assertEquals(List.of("on", "off"), sensors);
		engine.drawFrame();
		assertEquals(List.of("on", "off"), sensors);
		engine.setStands(false);
		engine.drawFrame();
		assertEquals(List.of("on", "off", "on"), sensors);
	}

	@Test
	public void aNewSizeStartsAgain() {
		runSim("", 3);
		int before = device.draws.size();
		resize(16, 8);
		assertEquals(0f, last("time")[0], 0f);
		assertEquals(0f, last("frame")[0], 0f);
		// sim.frag, main.frag and the surface, and nothing is stretched.
		assertEquals(3, device.draws.size() - before);
	}

	@Test
	public void itGoesOnOverANewSizeWhereTheHostAsks() {
		engine.setGoesOnOverResize(true);
		runSim("", 3);
		int drewLast = sim(1).target();
		int drewBefore = sim(2).target();
		var copies = copies(() -> resize(16, 8));
		assertEquals(.75f, last("time")[0], 0f);
		assertEquals(3f, last("frame")[0], 0f);
		// Both of sim.frag and the one of main.frag, each from its own.
		assertEquals(3, copies.size());
		assertEquals(drewLast, from(copy(copies, drewLast)));
		assertEquals(drewBefore, from(copy(copies, drewBefore)));
		// The next frame reads the copy of the last and draws over the
		// copy of the one before.
		assertTrue(sim(1).units().containsValue(
				copy(copies, drewLast).target()));
		assertEquals(copy(copies, drewBefore).target(), sim(1).target());
		// The old ones are gone.
		assertFalse(device.live.contains(drewLast));
		assertFalse(device.live.contains(drewBefore));
	}

	@Test
	public void theThirdTextureOfStepsGoesOnToo() {
		engine.setGoesOnOverResize(true);
		runSim("#pragma se target steps=4", 3);
		int drewLast = sim(1).target();
		var copies = copies(() -> resize(16, 8));
		assertEquals(4, copies.size());
		assertTrue(sim(4).units().containsValue(
				copy(copies, drewLast).target()));
		// The four runs take turns in the other two.
		for (int run = 1; run <= 4; ++run) {
			assertNotEquals(copy(copies, drewLast).target(),
					sim(run).target());
			assertEquals(sim(run).target(), sim(run > 2 ? run - 2 : run + 2)
					.target());
		}
	}

	@Test
	public void aPassOfAFixedSizeKeepsItsTarget() {
		engine.setGoesOnOverResize(true);
		runSim("#pragma se target size=4x4", 3);
		int drewLast = sim(1).target();
		int drewBefore = sim(2).target();
		// Only main.frag has another size.
		assertEquals(1, copies(() -> resize(16, 8)).size());
		assertTrue(sim(1).units().containsValue(drewLast));
		assertEquals(drewBefore, sim(1).target());
	}

	@Test
	public void aCopyIsSmoothOnlyWhereTheFormatFilters() {
		engine.setGoesOnOverResize(true);
		runSim("", 2);
		assertFalse(sampledFor(copies(() -> resize(16, 8)).get(0))
				.contains("LINEAR"));
		runSim("#pragma se target present=linear", 2);
		assertTrue(sampledFor(copies(() -> resize(8, 4)).get(0))
				.contains("LINEAR"));

		// Half floats that do not filter.
		device.extensions = "GL_OES_texture_half_float " +
				"GL_EXT_color_buffer_half_float";
		engine.onContextLost();
		engine.onContextCreated(2);
		runSim("#pragma se target present=linear format=rgba16f", 2);
		assertFalse(sampledFor(copies(() -> resize(16, 8)).get(0))
				.contains("LINEAR"));
	}

	@Test
	public void aTargetThatCannotBeMadeEndsThePicture() {
		engine.setGoesOnOverResize(true);
		// The first target, and one after a copy was made.
		for (int failing : new int[]{1, 2, 3}) {
			engine.onSurfaceChanged(8, 4);
			runSim("", 2);
			told.clear();
			device.fail("allocateTexture2D", failing);
			int before = device.draws.size();
			engine.onSurfaceChanged(16, 8);
			assertEquals(1, told.size());
			assertTrue(told.toString(), told.get(0).message()
					.contains("Cannot draw into a target of 16x8"));
			int copied = device.draws.size() - before;
			engine.drawFrame();
			assertEquals(copied, device.draws.size() - before);
			// Nothing of it stays but what every context has.
			assertEquals(contextObjects, device.live.size());
		}
	}

	@Test
	public void aFingerStaysWhereItIsInThePicture() {
		engine.setGoesOnOverResize(true);
		runSim("", 1);
		engine.pointer(new Touch(Touch.DOWN, new float[]{2f, 1f, 1f}, 1));
		engine.drawFrame();
		assertArrayEquals(new float[]{2f, 3f}, last("touch"), 0f);
		// From the bottom, it was at three of four.
		resize(16, 12);
		assertArrayEquals(new float[]{4f, 9f}, last("touch"), 0f);
		assertArrayEquals(new float[]{4f, 9f}, last("touchStart"), 0f);
	}

	@Test
	public void aPausedPictureIsDrawnAgainAtItsTime() {
		engine.setGoesOnOverResize(true);
		runSim("", 3);
		engine.setPaused(true);
		engine.drawFrame();
		int readLast = -1;
		for (int texture : sim(1).units().values()) {
			readLast = texture == sim(2).target() ? texture : readLast;
		}
		int read = readLast;
		now += SECOND;
		var copies = copies(() -> resize(16, 8));
		assertEquals(.5f, last("time")[0], 0f);
		assertEquals(2f, last("frame")[0], 0f);
		assertTrue(sim(1).units().containsValue(copy(copies, read).target()));
	}

	// sim.frag reads its own last frame, main.frag shows it: frames of a
	// quarter of a second, the first at 0.
	private void runSim(@NonNull String target, int frames) {
		engine.setPlan(prepare("main.frag", MAIN, "sim.frag", lines(target,
				"#pragma se input \"sim.frag\" frame=previous",
				"uniform sampler2D self;",
				"void main() { gl_FragColor = texture2D(self, vec2(0.0)); }")),
				1f, "main.frag", null);
		for (int i = 0; i < frames; ++i) {
			engine.drawFrame();
			now += SECOND / 4;
		}
	}

	private void resize(int width, int height) {
		engine.onSurfaceChanged(width, height);
		engine.drawFrame();
	}

	// The draw of sim.frag so many from the end.
	@NonNull
	private FakeGlDevice.Draw sim(int fromEnd) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var draw = device.draws.get(i);
			if (reads(draw, "self") && --fromEnd == 0) {
				return draw;
			}
		}
		throw new AssertionError();
	}

	private boolean reads(@NonNull FakeGlDevice.Draw draw,
			@NonNull String sampler) {
		return device.programs.get(draw.program()).getTextureUnit(sampler) > -1;
	}

	// What was stretched into a target meanwhile.
	@NonNull
	private List<FakeGlDevice.Draw> copies(@NonNull Runnable meanwhile) {
		int from = device.draws.size();
		meanwhile.run();
		return device.draws.subList(from, device.draws.size()).stream()
				.filter(draw -> draw.target() != 0 && reads(draw, "frame"))
				.toList();
	}

	@NonNull
	private FakeGlDevice.Draw copy(@NonNull List<FakeGlDevice.Draw> copies,
			int texture) {
		return copies.stream().filter(draw -> from(draw) == texture)
				.findFirst().orElseThrow();
	}

	private int from(@NonNull FakeGlDevice.Draw copy) {
		return copy.units().get(device.programs.get(copy.program())
				.getTextureUnit("frame"));
	}

	// How the texture a copy is of was sampled for it.
	@NonNull
	private String sampledFor(@NonNull FakeGlDevice.Draw copy) {
		var sample = "sample " + from(copy) + " ";
		var calls = device.calls.subList(0,
				device.calls.lastIndexOf("draw " + copy.target()));
		for (int i = calls.size() - 1; i >= 0; --i) {
			if (calls.get(i).startsWith(sample)) {
				return calls.get(i).substring(sample.length());
			}
		}
		throw new AssertionError(sample);
	}

	private void run(@NonNull String text) {
		engine.setPlan(prepare("main.frag", text), 1f, "main.frag", null);
		engine.drawFrame();
	}

	@NonNull
	private float[] last(@NonNull String uniform) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var value = device.draws.get(i).uniforms().get(uniform);
			if (value != null) {
				return value;
			}
		}
		throw new AssertionError(uniform);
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
			return now;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return () -> 250;
		}

		// With a gravity sensor only.
		@NonNull
		@Override
		public SensorRegistry sensors() {
			return new SensorRegistry() {
				@Override
				public boolean register(@NonNull SensorEventListener listener,
						int sensorType, int period) {
					return sensorType == Sensor.TYPE_GRAVITY && sensors.add("on");
				}

				@Override
				public void unregister(@NonNull SensorEventListener listener) {
					sensors.add("off");
				}
			};
		}
	}
}
