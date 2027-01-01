package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.hardware.Sensor;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// The frame loop itself, with a host and a GL device that are not there.
public class ShaderEngineTest {
	private static final long SECOND = 1000000000L;
	private static final String TIME = lines(
			"uniform float time;",
			"void main() { gl_FragColor = vec4(time); }");
	private static final String TRAIL = lines(
			"uniform sampler2D backbuffer;",
			"uniform float time;",
			"void main() { gl_FragColor = texture2D(backbuffer, vec2(0.0)) " +
					"+ vec4(time); }");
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
	private final FakeSensors sensors = new FakeSensors(Sensor.TYPE_GRAVITY,
			Sensor.TYPE_LIGHT);
	private final List<Long> due = new ArrayList<>();
	private final FakeGlDevice device = new FakeGlDevice() {
		@Override
		String allocateTexture2D(@NonNull GlTexture2D texture, int width,
				int height, int internalFormat, int layout, int type) {
			failAt = full ? "allocateTexture2D" : failAt;
			return super.allocateTexture2D(texture, width, height,
					internalFormat, layout, type);
		}
	};
	private boolean full;
	private final ShaderEngine engine = new ShaderEngine(new Host(), device);
	private final List<ProjectDiagnostic> told = new ArrayList<>();
	private final List<Boolean> sounds = new ArrayList<>();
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

			@Override
			public void onSound(boolean has) {
				sounds.add(has);
			}
		});
		engine.onContextCreated(3);
		contextObjects = device.live.size();
		engine.onSurfaceChanged(8, 4);
	}

	private Executor encoder = Runnable::run;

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

	// Each build that draws, and one that leaves nothing to draw; not one
	// that leaves the picture as it was, nor a lost context.
	@Test
	public void saysOfEachBuildWhetherItHasASound() {
		run(TIME);
		run(TIME);
		assertEquals(List.of(false, false), sounds);
		device.fail("createProgram", 1);
		run(TOUCH);
		assertEquals(2, sounds.size());
		engine.onHidden();
		assertEquals(2, sounds.size());
	}

	// The host drops what it was told right before it went, and where the
	// context stays, no build tells it.
	@Test
	public void saysAgainInSightWhetherItHasASound() {
		run(TIME);
		engine.onHidden();
		sounds.clear();
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		assertEquals(List.of(false), sounds);
		engine.drawFrame();
		assertEquals(1, sounds.size());
		// Nothing draws.
		engine.setPlan(prepare("other.frag", "#include \"gone\"\n"), 1f,
				"other.frag", null);
		engine.drawFrame();
		engine.onHidden();
		sounds.clear();
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		assertEquals(List.of(false), sounds);
	}

	// Battery saver came on, or it was paused, while it was covered.
	@Test
	public void whatRestsNowDoesNotWakeInSight() {
		run(GRAVITY);
		engine.onHidden();
		engine.setStands(true);
		sensors.events.clear();
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		assertFalse(sensors.events.toString(), sensors.events.contains("on"));
		// And the other way round.
		engine.onHidden();
		engine.setStands(false);
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		assertEquals("on", sensors.events.get(sensors.events.size() - 1));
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

	// What a film made in the context is gone with it.
	@Test
	public void whoTakesTheFramesIsToldThatTheContextWent() {
		var calls = new ArrayList<String>();
		engine.setFrameTaker(new ShaderEngine.FrameTaker() {
			@Override
			public boolean frame(long nanos, long soundPlace) {
				calls.add("frame");
				return true;
			}

			@Override
			public void lost() {
				calls.add("lost");
			}
		});
		run(TIME);
		engine.onContextCreated(3);
		run(TIME);
		engine.onContextCreated(3);
		assertEquals(List.of("frame", "lost"), calls);
	}

	// The host's limit, the user's too, lets a frame take that long.
	@Test
	public void aFrameASecondMovesByASecond() {
		engine.paceChanged(1);
		run(lines("uniform float ftime;", "uniform float time;",
				"uniform float timeDelta;",
				"void main() { gl_FragColor = vec4(time + timeDelta); }"));
		engine.drawFrame();
		now += SECOND;
		engine.drawFrame();
		assertEquals(1f, last("timeDelta")[0], 1e-6f);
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
		assertEquals(List.of(), sensors.events);
		run(GRAVITY);
		assertEquals(List.of("on"), sensors.events);
		engine.drawFrame();
		assertEquals(List.of("on"), sensors.events);
		// Away and back.
		engine.onHidden();
		assertEquals(List.of("on", "off"), sensors.events);
		engine.onContextCreated(3);
		engine.drawFrame();
		assertEquals(List.of("on", "off", "on"), sensors.events);
		run(TIME);
		assertEquals(List.of("on", "off", "on", "off"), sensors.events);
	}

	// Those that wake a picture that rests, too.
	@Test
	public void theSensorsRestOutOfSightWhereTheContextStays() {
		for (var shader : new String[]{GRAVITY, "uniform float light;\n" +
				"void main() { gl_FragColor = vec4(light); }"}) {
			run(shader);
			sensors.events.clear();
			for (int i = 0; i < 2; ++i) {
				engine.onHidden();
				assertEquals(List.of("off"), sensors.events);
				engine.onSurfaceChanged(8, 4);
				engine.drawFrame();
				assertEquals(List.of("off", "on"), sensors.events);
				sensors.events.clear();
			}
		}
	}

	@Test
	public void theSensorsRestWhileThePictureStands() {
		run(GRAVITY);
		engine.setStands(true);
		engine.drawFrame();
		assertEquals(List.of("on", "off"), sensors.events);
		engine.drawFrame();
		assertEquals(List.of("on", "off"), sensors.events);
		engine.setStands(false);
		engine.drawFrame();
		assertEquals(List.of("on", "off", "on"), sensors.events);
	}

	// a and b take turns in textures; shown, b needs its own, and neither
	// those nor the ones before are to be had.
	@Test
	public void aShaderThatLosesItsTexturesEndsWithTheError() {
		for (boolean paused : new boolean[]{false, true}) {
			engine.showPass(null);
			engine.setPaused(false);
			engine.setPlan(prepare("main.frag", lines(
					"#pragma se input \"a.frag\"", "uniform sampler2D s;",
					"void main() {}"), "a.frag", lines(
					"#pragma se input \"b.frag\"", "uniform sampler2D s;",
					"void main() {}"), "b.frag", TIME), 1f, "main.frag", null);
			engine.drawFrame();
			engine.setPaused(paused);
			engine.drawFrame();
			assertEquals(List.of(), told);
			full = true;
			engine.showPass(path("b.frag"));
			engine.drawFrame();
			full = false;
			device.failAt = null;
			assertEquals(1, told.size());
			assertTrue(told.get(0).toString(), told.get(0).severity() ==
					ProjectDiagnostic.Severity.ERROR);
			assertEquals(contextObjects, device.live.size());
			engine.drawFrame();
			assertEquals(1, told.size());
			told.clear();
		}
	}

	@Test
	public void aNewSizeStartsAgain() {
		runSim("", 3);
		int before = device.draws.size();
		resize(16, 8);
		assertEquals(0f, last("time")[0], 0f);
		assertEquals(0f, last("frame")[0], 0f);
		// sim.frag, and main.frag into the surface; nothing is stretched.
		assertEquals(2, device.draws.size() - before);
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

	// A pass of two outputs, both read, goes on in each of them: the new
	// texture of each is the stretch of its own old one, and it is drawn
	// through a framebuffer of that texture alone, not through the one
	// that has both attached, whose draw buffers would take the stretch
	// into both.
	@Test
	public void aPassOfSeveralOutputsGoesOnInEachOfThem() {
		engine.setGoesOnOverResize(true);
		var head = "#version 300 es\nprecision highp float;\n";
		engine.setPlan(prepare("main.frag", lines(head.trim(),
				"#pragma se input \"two.frag\" output=a",
				"uniform sampler2D a;",
				"#pragma se input \"two.frag\" output=b",
				"uniform sampler2D b;",
				"out vec4 fragColor;",
				"void main() { fragColor = texture(a, vec2(0.0)) +",
				"		texture(b, vec2(0.0)); }"),
				"two.frag", lines(head.trim(),
						"layout(location = 0) out vec4 a;",
						"layout(location = 1) out vec4 b;",
						"void main() { a = vec4(1.0); b = vec4(0.5); }")),
				1f, "main.frag", null);
		engine.drawFrame();
		var main = lastReading("a");
		int unitA = device.programs.get(main.program()).getTextureUnit("a");
		int unitB = device.programs.get(main.program()).getTextureUnit("b");
		int oldA = main.units().get(unitA);
		int oldB = main.units().get(unitB);
		assertNotEquals(oldA, oldB);
		var copies = copies(() -> resize(16, 8));
		var copyA = copy(copies, oldA);
		var copyB = copy(copies, oldB);
		assertNotEquals(copyA.target(), copyB.target());
		// The next frame reads each of its own.
		var next = lastReading("a");
		assertEquals(copyA.target(), (int) next.units().get(unitA));
		assertEquals(copyB.target(), (int) next.units().get(unitB));
		// Nothing was stretched through a framebuffer with both attached.
		for (var copy : copies) {
			assertEquals(1, device.attachments.get(copy.framebuffer()).size());
		}
		assertFalse(device.live.contains(oldA));
		assertFalse(device.live.contains(oldB));
	}

	@Test
	public void theRunningShaderDrawsIntoTheSurface() {
		run(TIME);
		now += SECOND;
		int before = device.draws.size();
		engine.drawFrame();
		assertEquals(1, device.draws.size() - before);
		assertEquals(0, device.draws.get(before).framebuffer());
	}

	@Test
	public void pausedTheFrameSeenIsInItsTexture() {
		run(TIME);
		now += SECOND;
		engine.drawFrame();
		var seen = device.draws.get(device.draws.size() - 1);
		int before = device.draws.size();
		engine.setPaused(true);
		now += SECOND;
		engine.drawFrame();
		// Drawn again into the texture, then shown from it.
		assertKept(seen, before);
		// Once: the texture holds it now.
		engine.drawFrame();
		assertEquals(before + 3, device.draws.size());
	}

	@Test
	public void aThumbnailIsOfTheFrameSeen() {
		run(TIME);
		now += SECOND;
		engine.drawFrame();
		var seen = device.draws.get(device.draws.size() - 1);
		int before = device.draws.size();
		engine.requestThumbnail(png -> {
		});
		// As the driver does before the GL thread pauses. The JVM has no
		// Bitmap to encode it with: the draws before that are what count.
		assertThrows(RuntimeException.class, engine::answerThumbnails);
		assertKept(seen, before);
	}

	@Test
	public void aPictureIsOfTheScreenAtItsSize() {
		// At half the quality: the picture is as large as the screen, and
		// what the shader drew is copied, not drawn again.
		engine.setPlan(prepare("main.frag", TIME), .5f, "main.frag", null);
		engine.drawFrame();
		now += SECOND;
		engine.drawFrame();
		int before = device.draws.size();
		var taken = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("main.frag", taken::add);
		assertEquals(before + 1, device.draws.size());
		assertEquals("8x4", device.draws.get(before).viewport());
		assertNotNull(taken.get(0));
	}

	@Test
	public void aPictureOfAFrameOnlyOnTheScreenIsOfTheFrameSeen() {
		run(TIME);
		now += SECOND;
		engine.drawFrame();
		var seen = device.draws.get(device.draws.size() - 1);
		int before = device.draws.size();
		engine.takePicture("main.frag", png -> {
		});
		// Drawn again into its texture with the same inputs, then copied.
		assertEquals(before + 2, device.draws.size());
		var again = device.draws.get(before);
		assertEquals(seen.program(), again.program());
		assertArrayEquals(seen.uniforms().get("time"),
				again.uniforms().get("time"), 0f);
		// Once: the texture holds it now.
		engine.takePicture("main.frag", png -> {
		});
		assertEquals(before + 3, device.draws.size());
	}

	@Test
	public void anotherShaderThatStillBuildsIsNotThePicture() {
		engine.setPlan(prepare("main.frag", TIME), 1f, "main.frag", null);
		engine.drawFrame();
		engine.setPlan(prepare("other.frag", TOUCH), 1f, "other.frag", null);
		var answers = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("other.frag", answers::add);
		assertEquals(Collections.singletonList(null), answers);
	}

	// The same where the host runs it and the engine has no plan of it yet.
	@Test
	public void theScreenIsNoPictureOfAShaderNotGivenYet() {
		run(TIME);
		var answers = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("other.frag", answers::add);
		assertEquals(Collections.singletonList(null), answers);
	}

	@Test
	public void aBrokenBuildOfTheSameShaderLeavesItsPicture() {
		run(TIME);
		engine.setPlan(prepare("main.frag", "no shader"), 1f, "main.frag",
				null);
		engine.drawFrame();
		var answers = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("main.frag", answers::add);
		assertNotNull(answers.get(0));
	}

	@Test
	public void noPictureIsTakenOfAnEmptyScreen() {
		engine.drawFrame();
		var answers = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("main.frag", answers::add);
		assertEquals(1, answers.size());
		assertNull(answers.get(0));
	}

	// A simulation's first frame is often black: its picture is taken once
	// it has run. The JVM has no Bitmap, so taking one throws.
	@Test
	public void aSimulationsThumbnailIsTakenOnceItHasRun() {
		run(TRAIL);
		engine.requestThumbnail(png -> {
		});
		int frames = 0;
		try {
			for (; frames < 100; ++frames) {
				now += SECOND / 60;
				engine.drawFrame();
			}
		} catch (RuntimeException e) {
			// run() drew frame 0: the 60th frame after it is frame 60.
			assertEquals(59, frames);
			return;
		}
		throw new AssertionError("no thumbnail");
	}

	@Test
	public void aSimulationLeftEarlyStillGetsItsThumbnail() {
		run(TRAIL);
		engine.requestThumbnail(png -> {
		});
		now += SECOND / 60;
		engine.drawFrame();
		engine.setPlan(prepare("main.frag", TIME), 1f, "other.frag", null);
		assertThrows(RuntimeException.class, engine::drawFrame);
	}

	@Test
	public void aRunningPictureIsEncodedOffTheGlThread() {
		var encoding = new ArrayList<Runnable>();
		encoder = encoding::add;
		run(TIME);
		engine.requestThumbnail(png -> {
		});
		// The JVM has no Bitmap: encoding in the frame would throw.
		now += SECOND / 60;
		engine.drawFrame();
		assertEquals(1, encoding.size());
		// Left, there is no picture to hold up, and it is encoded at once.
		engine.requestThumbnail(png -> {
		});
		assertThrows(RuntimeException.class, engine::answerThumbnails);
		assertEquals(1, encoding.size());
	}

	@Test
	public void theSheetsPicturesAreOfTheFrameSeen() {
		run(TIME);
		now += SECOND;
		engine.drawFrame();
		var seen = device.draws.get(device.draws.size() - 1);
		int before = device.draws.size();
		engine.watchPasses(pictures -> {
		});
		engine.setPaused(true);
		engine.drawFrame();
		assertEquals(seen.uniforms().get("time")[0],
				device.draws.get(before).uniforms().get("time")[0], 0f);
		assertNotEquals(0, device.draws.get(before).target());
	}

	@Test
	public void aThumbnailIsSampledAsPresentSays() {
		run(lines("#pragma se pass present=linear", TIME));
		int picture = lastOf("time").target();
		assertEquals(0, picture);
		assertThrows(RuntimeException.class, () -> {
			engine.requestThumbnail(png -> {
			});
			engine.answerThumbnails();
		});
		int texture = device.draws.get(device.draws.size() - 1).units()
				.values().iterator().next();
		var sampled = device.calls.stream()
				.filter(call -> call.startsWith("sample " + texture + " "))
				.reduce((a, b) -> b).orElseThrow();
		assertTrue(sampled, sampled.contains("LINEAR"));
	}

	// Paused, the frame drawn last is drawn again for a look that begins,
	// at its time, and a watcher is told of its vertices.
	@Test
	public void aVertexShaderShownWhilePausedIsDrawnAgainAndTold() {
		engine.setPlan(prepare("main.frag", lines(
				"#version 300 es",
				"precision highp float;",
				"out vec4 color;",
				"void main() {",
				"	color = vec4(1.0);",
				"}"), "main.vert", lines(
				"#version 300 es",
				"#pragma se draw points vertices=2 blend=add",
				"uniform float time;",
				"void main() {",
				"	gl_PointSize = 1.0;",
				"	gl_Position = vec4(time, 0.0, 0.0, 1.0);",
				"}")), 1f, "main.frag", null);
		engine.drawFrame();
		now += SECOND;
		engine.drawFrame();
		var seen = lastOf("time");
		engine.setPaused(true);
		engine.drawFrame();
		assertTrue(device.captures.isEmpty());
		var told = new ArrayList<VertexFacts>();
		engine.watchPasses(new ShaderEngine.PassWatcher() {
			@Override
			public void onPictures(@NonNull List<PassPicture> pictures) {
			}

			@Override
			public void onVertices(@NonNull VertexFacts facts,
					boolean paused) {
				told.add(facts);
			}
		});
		now += SECOND;
		engine.showPass(path("main.vert"));
		engine.drawFrame();
		assertEquals(List.of("2x1"), device.captures);
		assertEquals(seen.uniforms().get("time")[0],
				lastOf("time").uniforms().get("time")[0], 0f);
		assertEquals(2, told.get(told.size() - 1).captured());
		// Drawn once more, it is as it was: nothing is captured again.
		engine.drawFrame();
		assertEquals(1, device.captures.size());
	}

	@Test
	public void watchedTheRunningShaderDrawsOnceAFrame() {
		run(TIME);
		engine.watchPasses(pictures -> {
		});
		int before = device.draws.size();
		for (int i = 0; i < 30; ++i) {
			now += SECOND / 60;
			engine.drawFrame();
		}
		assertEquals(30, device.draws.subList(before, device.draws.size())
				.stream().filter(draw -> draw.uniforms().containsKey("time"))
				.count());
	}

	@Test
	public void aValueTunedBeforeThePauseIsInEveryPass() {
		var tuning = new Tuning("tuned", Tuning.Type.FLOAT, 1);
		engine.continuePlan(prepare("main.frag", lines(
				"#pragma se input \"other.frag\"",
				"uniform sampler2D other;",
				"uniform float time;",
				"void main() {",
				"	gl_FragColor = texture2D(other, vec2(time * tuned));",
				"}"),
				"other.frag", TIME), 1f, "main.frag", List.of(tuning), null);
		engine.drawFrame();
		tuning.set(2);
		engine.applyTuning();
		engine.setPaused(true);
		int before = device.draws.size();
		engine.drawFrame();
		// Both passes again, and the copy of what they drew.
		assertEquals(3, device.draws.size() - before);
	}

	// The first of the draws since before repeats seen in a texture, which
	// the second reads.
	private void assertKept(@NonNull FakeGlDevice.Draw seen, int before) {
		var kept = device.draws.get(before);
		assertEquals(seen.program(), kept.program());
		assertArrayEquals(seen.uniforms().get("time"),
				kept.uniforms().get("time"), 0f);
		assertNotEquals(0, kept.target());
		assertTrue(device.draws.get(before + 1).units()
				.containsValue(kept.target()));
	}

	// What makes the screen's picture another than the texture's: the
	// running shader keeps drawing into its texture.
	@Test
	public void aPictureThatIsNotTheSurfacesGoesThroughItsTexture() {
		for (var target : new String[]{
				"#pragma se pass scale=0.5",
				"#pragma se pass size=8x8",
				"#pragma se output format=r8",
				"#pragma se pass levels=2"}) {
			run(lines(target, TIME));
			assertNotEquals(target, 0, lastOf("time").target());
		}
		run(lines("#version 300 es", "precision mediump float;",
				"uniform float time;", "out highp uvec4 bits;",
				"void main() { bits = uvec4(uint(time)); }"));
		assertNotEquals("whole numbers", 0, lastOf("time").target());
		engine.limitPicture(PictureLimit.BALANCED, false);
		run(TIME);
		assertNotEquals(0, lastOf("time").target());
		engine.limitPicture(255, false);
		engine.drawFrame();
		assertEquals(0, lastOf("time").target());
		// It is drawn in turns.
		engine.setPlan(prepare("main.frag", lines(
				"#pragma se loop 2 \"m.frag\"", "#pragma se input \"m.frag\"",
				"uniform sampler2D turned;", "void main() { gl_FragColor = " +
						"texture2D(turned, vec2(0.0)); }"),
				"m.frag", TIME), 1f, "main.frag", null);
		engine.drawFrame();
		assertNotEquals(0, lastReading("turned").target());
		// Its own last frame is read.
		runSim("", 2);
		assertNotEquals(0, sim(1).target());
	}

	// A trail: main.frag reads x.frag of the frame before, x.frag what
	// main.frag just drew, which must then be in a texture. Unread, it
	// draws to the screen, whatever it reads itself.
	@Test
	public void theRunningPassReadInThisFrameDrawsIntoItsTexture() {
		var main = lines("#pragma se input \"x.frag\" frame=previous",
				"uniform sampler2D x;",
				TIME);
		engine.setPlan(prepare("main.frag", main, "x.frag", lines(
				"#pragma se input \"main.frag\"",
				"uniform sampler2D shown;",
				"void main() { gl_FragColor = texture2D(shown, vec2(0.0)); }")),
				1f, "main.frag", null);
		engine.drawFrame();
		int texture = lastOf("time").target();
		assertNotEquals(0, texture);
		assertTrue(lastReading("shown").units().containsValue(texture));
		engine.setPlan(prepare("main.frag", main, "x.frag", TOUCH), 1f,
				"main.frag", null);
		engine.drawFrame();
		assertEquals(0, lastOf("time").target());
	}

	@NonNull
	private FakeGlDevice.Draw lastOf(@NonNull String uniform) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			if (device.draws.get(i).uniforms().containsKey(uniform)) {
				return device.draws.get(i);
			}
		}
		throw new AssertionError(uniform);
	}

	// The last draw of the program that reads the sampler.
	@NonNull
	private FakeGlDevice.Draw lastReading(@NonNull String sampler) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			if (reads(device.draws.get(i), sampler)) {
				return device.draws.get(i);
			}
		}
		throw new AssertionError(sampler);
	}

	@Test
	public void theThirdTextureOfStepsGoesOnToo() {
		engine.setGoesOnOverResize(true);
		runSim("#pragma se pass steps=4", 3);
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
		runSim("#pragma se pass size=4x4", 3);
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
		runSim("#pragma se pass present=linear", 2);
		assertTrue(sampledFor(copies(() -> resize(8, 4)).get(0))
				.contains("LINEAR"));

		// Half floats that do not filter.
		device.extensions = "GL_OES_texture_half_float " +
				"GL_EXT_color_buffer_half_float";
		engine.onHidden();
		engine.onContextCreated(2);
		runSim("#pragma se pass present=linear\n#pragma se output format=rgba16f", 2);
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
				"#pragma se input self frame=previous",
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
		public Executor thumbnailEncoder() {
			return encoder;
		}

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
			return sensors;
		}
	}
}
