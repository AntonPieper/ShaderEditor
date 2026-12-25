package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.Semaphore;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// An engine goes on from a state in a file. What such a file holds:
// ShaderStateFileTest; over a pause: StateGoesOnTest.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class,
		shadows = StateFromFileTest.Decoder.class)
public class StateFromFileTest extends StateFixture {
	// What startFrom() told: null inside for a start.
	private final List<StateRefused> told = new ArrayList<>();
	// A picture was decoded and handed over.
	private final Semaphore done = new Semaphore(0);

	@Test
	public void aStateFromAFileGoesOnInEveryFormat() throws Exception {
		for (String format : new String[]{"rgba8", "r8", "rg8", "rgba16f",
				"r16f", "rg16f", "rgba32f", "r32f", "rg32f"}) {
			engine = engine();
			show(sim("#pragma se output format=" + format), 3);
			var before = last("state");
			float[] pixels = write(format, completed());
			var file = save();
			// As often as one likes.
			for (int i = 0; i < 2; ++i) {
				frames(4);
				start(file);
				assertGoesOn(format, before, pixels);
			}
			// Another process, and a shader edited since.
			engine = engine();
			engine.onContextCreated(glesVersion);
			engine.onSurfaceChanged(8, 4);
			engine.setPlan(sim("#pragma se output format=" + format +
					" // edited"), 1f, "main.frag", null);
			int from = device.draws.size();
			start(file);
			assertGoesOn(format, before, pixels);
			// With its first frame.
			assertEquals(1, drawsOf("self", from));
		}
	}

	@Test
	public void aStateFromAFileGoesOnUnderOpenGlEs2() throws Exception {
		glesVersion = 2;
		for (String format : new String[]{"rgba8", "rgba16f"}) {
			engine = engine();
			show(sim("#pragma se output format=" + format), 3);
			var before = last("state");
			float[] pixels = write(format, completed());
			var file = save();
			frames(2);
			start(file);
			assertGoesOn(format, before, pixels);
		}
	}

	// The world has its own size, so any screen takes it.
	@Test
	public void aFixedSizeGoesOnFromAFileAtAnotherScreen() throws Exception {
		show(sim("#pragma se pass size=4x2"), 3);
		var file = save();
		turn().setPlan(sim("#pragma se pass size=4x2"), 1f, "main.frag",
				null);
		start(file);
		assertEquals(3f, last("state")[2], 0f);
	}

	// By their files: a pass more before them changes nothing.
	@Test
	public void levelsRunsAndALoopGoOnFromAFile() throws Exception {
		for (String head : new String[]{"#pragma se pass levels=2",
				"#pragma se pass steps=3",
				"#pragma se loop 4 \"a.frag\"\n#pragma se input \"a.frag\" " +
						"frame=previous\nuniform sampler2D a;"}) {
			engine = engine();
			String sim = past(head);
			if (head.contains("a;")) {
				sim = sim.replace("texture2D(self, vec2(0.0))",
						"texture2D(self, vec2(0.0)) + " +
								"texture2D(a, vec2(0.0))");
			}
			String a = lines("#pragma se input \"sim.frag\"",
					"uniform sampler2D sim;",
					"void main() { gl_FragColor = texture2D(sim, " +
							"vec2(0.0)); }");
			var plan = prepare("main.frag", lines(
							"#pragma se input \"a.frag\"",
							"uniform sampler2D a;",
							"void main() { gl_FragColor = texture2D(a, " +
									"vec2(0.0)); }"),
					"a.frag", a, "sim.frag", sim);
			assertNotNull(plan.diagnostics().toString(), plan.plan());
			show(plan, 3);
			float frame = last("state")[2];
			var file = save();
			frame();
			float next = last("state")[2];
			frames(3);
			start(file);
			assertEquals(head, List.of("goes on"), said());
			assertEquals(head, next, last("state")[2], 0f);
			assertNotEquals(frame, next, 0f);

			engine.setPlan(prepare("main.frag", lines(
							"#pragma se input \"0.frag\"",
							"uniform sampler2D zero;",
							"#pragma se input \"a.frag\"",
							"uniform sampler2D a;",
							"void main() { gl_FragColor = texture2D(a, " +
									"vec2(0.0)) + texture2D(zero, " +
									"vec2(0.0)); }"),
					"0.frag", "void main() { gl_FragColor = vec4(1.0); }",
					"a.frag", a, "sim.frag", sim), 1f, "main.frag", null);
			start(file);
			assertEquals(head, List.of("goes on"), said());
			assertEquals(head, next, last("state")[2], 0f);
		}
	}

	@Test
	public void aHeldPassGoesOnFromAFileAtItsOwnClock() throws Exception {
		show(sim("#pragma se pass fps=1"), 6);
		var file = save();
		frames(4);
		int from = device.draws.size();
		start(file);
		frame();
		assertEquals(0, drawsOf("self", from));
		frame();
		assertEquals(2f, last("state")[2], 0f);
	}

	@Test
	public void aStateThatDoesNotFitIsRefusedAndThePictureRunsOn()
			throws Exception {
		show(sim("#pragma se pass size=4x2"), 3);
		var file = save();
		for (var other : new Object[][]{
				{R.string.state_other_target, sim("#pragma se pass size=2x4")},
				{R.string.state_other_target, sim("")},
				{R.string.state_other_target, sim("#pragma se pass size=4x2\n" +
						"#pragma se output format=rgba16f")},
				{R.string.state_other_target,
						sim("#pragma se pass size=4x2 levels=2")},
				// Another file with a past, one more, and none.
				{R.string.state_other_shader, prepare("main.frag", past(""))},
				{R.string.state_other_shader, prepare("main.frag", lines(
								"#pragma se input \"sim.frag\"",
								"uniform sampler2D sim;",
								past("").replace("vec4(startRandom",
										"texture2D(sim, vec2(0.0)) + " +
												"vec4(startRandom")),
						"sim.frag", past("#pragma se pass size=4x2"))},
				{R.string.state_other_shader, prepare("main.frag",
						"void main() { gl_FragColor = vec4(1.0); }")}}) {
			engine.setPlan((Preparation) other[1], 1f, "main.frag", null);
			frames(2);
			told.clear();
			int from = device.draws.size();
			start(file);
			assertEquals(1, told.size());
			assertEquals(other[0], told.get(0).text);
			for (var draw : device.draws.subList(from,
					device.draws.size())) {
				var frame = draw.uniforms().get("frame");
				assertTrue(frame == null || frame[0] == 2f);
			}
		}
	}

	@Test
	public void anotherShaderSetMeanwhileTakesNoState() throws Exception {
		show(sim(""), 3);
		var file = save();
		engine.startFrom(ShaderStateFile.read(new ByteArrayInputStream(file)),
				told::add);
		engine.setPlan(sim("// b"), 1f, "main.frag", null);
		frames(2);
		assertEquals(1f, last("state")[2], 0f);
		engine.setPlan(sim(""), 1f, "main.frag", null);
		frame();
		assertEquals(0f, last("state")[2], 0f);
		assertEquals(1, told.size());
		assertTrue(told.get(0).isOvertaken());
	}

	@Test
	public void aPausedPictureShowsAStateAsItWas() throws Exception {
		show(sim(""), 3);
		var file = save();
		frames(4);
		engine.setPaused(true);
		frame();
		int from = device.draws.size();
		start(file);
		assertEquals(0, drawsOf("self", from));
		assertEquals(2f, value("frame"), 0f);
		engine.step();
		frame();
		assertEquals(3f, last("state")[2], 0f);
	}

	// What ran is lost then, and the answer says so.
	@Test
	public void aDeviceThatCannotCopySaysSo() throws Exception {
		show(sim(""), 3);
		var file = save();
		device.failAt = "writeTexels";
		start(file);
		assertEquals(R.string.state_started_anew, told.get(0).text);
		assertEquals(0f, last("state")[2], 0f);
		device.readsBack = false;
		assertEquals(R.string.state_device,
				assertThrows(StateRefused.class, engine::state).text);
	}

	@Test
	public void aShaderWithoutAPastHasNoState() throws Exception {
		assertNull(engine.state());
		show(prepare("main.frag",
				"void main() { gl_FragColor = vec4(1.0); }"), 1);
		assertNull(engine.state());
	}

	// Neither key changes a target, so the file fits: the pass counts on.
	@Test
	public void aPassWithOtherStepsOrFpsNeverStartsAtFrame0()
			throws Exception {
		var heads = new String[]{"", "#pragma se pass steps=2",
				"#pragma se pass fps=30", "#pragma se pass steps=3 fps=1"};
		for (String saved : heads) {
			engine = engine();
			show(sim(saved), 30);
			float last = last("state")[2];
			var file = save();
			for (String opened : heads) {
				// Before its first frame, and in the middle of a run.
				for (int ran : new int[]{0, 100}) {
					String way = saved + " to " + opened + " after " + ran;
					turn(8, 4).setPlan(sim(opened), 1f, "main.frag", null);
					frames(ran);
					int from = device.draws.size();
					start(file);
					// Where it holds, the draw is still to come.
					frames(4);
					assertEquals(way, List.of("goes on"), said());
					for (var draw : device.draws.subList(from,
							device.draws.size())) {
						if (unit(draw, "self") > -1) {
							float frame = draw.uniforms().get("frame")[0];
							assertTrue(way + ": " + frame, frame >=
									Math.min(last, 29) && frame < last + 60);
						}
					}
				}
			}
		}
	}

	// The state is for the plan set last, not for the one that still draws.
	@Test
	public void aStateWaitsForTheQualityOnItsWay() throws Exception {
		var main = Thread.currentThread();
		turn(8, 4).setRenderRequester(() -> {
			if (Thread.currentThread() != main) {
				done.release();
			}
		});
		engine.setPlan(withPicture(), 1f, "main.frag", null);
		decoded();
		frames(3);
		var whole = save();
		engine.setQuality(.5f);
		decoded();
		frames(3);
		float saved = last("state")[2];
		var half = save();
		engine.setQuality(1f);
		decoded();

		engine.setQuality(.5f);
		start(half);
		frames(3);
		assertEquals(List.of(), said());
		decoded();
		assertEquals(List.of("goes on"), said());
		assertEquals(saved + 1, last("state")[2], 0f);

		engine.setQuality(1f);
		decoded();
		engine.setQuality(.5f);
		start(whole);
		assertEquals(List.of(), said());
		decoded();
		frames(5);
		assertEquals(List.of("refused " + R.string.state_other_target),
				said());
	}

	// Only a screen's size the other way round asks for a turn.
	@Test
	public void aStateSavedTheOtherWayRoundAsksForATurn() throws Exception {
		String screen = "#pragma se pass scale=1";
		for (var other : new Object[][]{
				{sim(screen), 4, 8, R.string.state_saved_sideways},
				// Not swapped exactly, as beside system bars.
				{sim(screen), 3, 5, R.string.state_saved_sideways},
				{sim(screen), 8, 2, 0},
				{sim(screen), 5, 5, 0},
				{sim(screen + "\n#pragma se output format=rgba16f"), 4, 8, 0},
				{sim("#pragma se pass size=2x4"), 8, 4, 0}}) {
			engine = engine();
			show(sim(screen), 3);
			var file = save();
			engine.setPlan((Preparation) other[0], 1f, "main.frag", null);
			engine.onSurfaceChanged((int) other[1], (int) other[2]);
			frames(2);
			told.clear();
			start(file);
			frames(5);
			assertEquals(1, told.size());
			assertEquals(other[3], told.get(0).turn());
		}
		engine = engine();
		show(sim(screen), 3);
		engine.onSurfaceChanged(4, 8);
		frames(3);
		var upright = save();
		engine.onSurfaceChanged(8, 4);
		frames(2);
		told.clear();
		start(upright);
		frames(5);
		assertEquals(R.string.state_saved_upright, told.get(0).turn());
	}

	@Test
	public void everyStartIsAnsweredOnceAndHeldNoLonger() throws Exception {
		show(sim(""), 3);
		var file = save();
		engine.setPlan(prepare("main.frag", "#include \"gone\"\n"), 1f,
				"main.frag", null);
		start(file);
		frames(5);
		assertEquals(List.of("refused " + R.string.state_no_shader), said());

		// Two in a row, and the view goes.
		engine.setPlan(sim(""), 1f, "main.frag", null);
		var state = ShaderStateFile.read(new ByteArrayInputStream(file));
		engine.startFrom(state, told::add);
		start(file);
		assertEquals(List.of("refused " + R.string.state_overtaken,
				"goes on"), said());
		engine.startFrom(state, told::add);
		engine.onDetached();
		assertEquals(List.of("refused " + R.string.state_overtaken), said());

		// Nothing set to run.
		engine = engine();
		engine.startFrom(state, told::add);
		assertEquals(List.of("refused " + R.string.state_no_shader), said());
		engine.setPlan(sim(""), 1f, "main.frag", null);
		resume();
		frames(5);
		assertEquals(List.of(), said());
	}

	@Test
	public void aSizeThatComesInTwoStepsTakesTheFile() throws Exception {
		show(sim(""), 3);
		var file = save();
		for (boolean paused : new boolean[]{false, true}) {
			turn(4, 8).setPaused(paused);
			engine.setPlan(sim(""), 1f, "main.frag", null);
			start(file);
			frame();
			assertEquals(List.of(), said());
			engine.onSurfaceChanged(8, 4);
			frame();
			assertEquals(List.of("goes on"), said());
			assertEquals(paused ? 2f : 3f, value("frame"), 0f);

			// It never comes: said once, after a second.
			turn(4, 8).setPaused(paused);
			engine.setPlan(sim(""), 1f, "main.frag", null);
			start(file);
			frames(3);
			assertEquals(List.of(), said());
			frames(5);
			assertEquals(List.of("refused " + R.string.state_other_target),
					said());
		}
		// A size of its own waits for nothing.
		turn(4, 8).setPlan(sim("#pragma se pass size=4x2"), 1f, "main.frag",
				null);
		start(file);
		assertEquals(List.of("refused " + R.string.state_other_target),
				said());
	}

	@Test
	public void whatCouldNotBeOpenedHereIsNotSaved() throws Exception {
		show(sim(""), 3);
		int bytes = 8 * 4 * 4;
		assertNotNull(engine.state(bytes));
		assertEquals(R.string.state_too_large, assertThrows(
				StateRefused.class, () -> engine.state(bytes - 1)).text);
	}

	// A pause keeps more in memory: the pictures of all passes, and what
	// they were drawn from.
	@Test
	public void savedUnderAPauseIsAsSavedWhileRunning() throws Exception {
		show(sim(""), 3);
		var pixels = write("rgba8", completed());
		var running = engine.state();
		engine.setPaused(true);
		frame();
		var paused = engine.state();
		assertEquals(1, paused.pasts().size());
		assertEquals(running.bytes(), paused.bytes());
		var was = running.pasts().get(0);
		var is = paused.pasts().get(0);
		assertEquals(was.file(), is.file());
		assertNull(is.older());
		assertArrayEquals(was.completed(), is.completed());
		assertEquals(running.clocks.keySet(), paused.clocks.keySet());

		var before = last("state");
		var file = save();
		engine.setPaused(false);
		frames(4);
		start(file);
		assertGoesOn("rgba8", before, pixels);
	}

	@Test
	public void aRefusalNamesTheLevelsThatDiffer() throws Exception {
		show(sim(""), 3);
		var file = save();
		engine.setPlan(sim("#pragma se pass levels=2"), 1f, "main.frag",
				null);
		start(file);
		assertEquals("This state does not fit: sim.frag was 8 × 4 rgba8 " +
						"when it was saved and is 8 × 4 rgba8 levels=2 now.",
				told.get(0).say(RuntimeEnvironment.getApplication()
						.getResources()));
	}

	// What SPEC 7 says of it: the newest frame, and Play goes on rightly.
	@Test
	public void savedRunningAndOpenedPausedShowsTheNewestFrame()
			throws Exception {
		show(prepare("main.frag", lines(
						"#pragma se input \"sim.frag\" frame=previous",
						"uniform sampler2D before;",
						"void main() { gl_FragColor = texture2D(before, " +
								"vec2(0.0)); }"),
				"sim.frag", past("")), 3);
		var newest = write("rgba8", completed());
		var file = save();
		frames(3);
		engine.setPaused(true);
		frame();
		start(file);
		assertTexels("shown", newest, device.texels.get(readBy("before")));
		engine.setPaused(false);
		frame();
		assertEquals(3f, last("state")[2], 0f);
	}

	// A world drawn where busy.frag says, which reads it, and main.frag,
	// which has no past and is drawn where glow.frag says.
	@NonNull
	private static Preparation tiled(@NonNull String pass,
			@NonNull String busy) {
		String version = "#version 300 es";
		return prepare("main.frag", lines(version,
						"#pragma se pass where=\"glow.frag\"",
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "out vec4 o;",
						"void main() { o = texture(sim, vec2(0.0)); }"),
				"glow.frag", lines(version, "#pragma se pass size=2x2",
						"uniform float time;", "out vec4 o;",
						"void main() { o = vec4(time); }"),
				"sim.frag", lines(version, "#pragma se pass size=8x4 " + pass,
						"#pragma se input self frame=previous",
						"uniform sampler2D self;", "uniform vec3 state;",
						"uniform float startRandom;", "uniform float time;",
						"uniform int frame;", "out vec4 o;",
						"void main() { o = texture(self, vec2(0.0)); }"),
				"busy.frag", lines(version, "#pragma se pass size=2x2 " + busy,
						"#pragma se input \"sim.frag\" frame=previous",
						"uniform sampler2D world;", "out vec4 o;",
						"void main() { o = texture(world, vec2(0.0)); }"));
	}

	// Of the draws from here on, whether each of the pass with sampler drew
	// all of it.
	@NonNull
	private List<Boolean> whole(@NonNull String sampler, int from) {
		var whole = new ArrayList<Boolean>();
		for (var draw : device.draws.subList(from, device.draws.size())) {
			var area = draw.uniforms().get(Tiles.AREA);
			if (unit(draw, sampler) > -1 && area != null) {
				whole.add(area[2] == 0);
			}
		}
		return whole;
	}

	// What it holds is the world alone, so where= may come and go.
	@Test
	public void aWorldDrawnInTilesGoesOnFromAFile() throws Exception {
		var tiled = tiled("where=\"busy.frag\"", "");
		var plain = tiled("", "");
		for (var saved : List.of(tiled, plain)) {
			for (var opened : List.of(tiled, plain)) {
				engine = engine();
				told.clear();
				show(saved, 3);
				var pixels = write("rgba8", completed());
				var before = last("state");
				var state = engine.state();
				assertEquals(1, state.pasts().size());
				var file = save();
				engine.setPlan(opened, 1f, "main.frag", null);
				frames(3);
				int from = device.draws.size();
				start(file);
				assertGoesOn("rgba8", before, pixels);
				frame();
				assertEquals(opened == tiled ? List.of(true, false)
						: List.of(), whole("self", from));
				assertEquals(List.of(true, false), whole("sim", from));
			}
		}
	}

	@Test
	public void aStateWakesAWorldThatSleeps() throws Exception {
		device.samples = 0;
		show(tiled("where=\"busy.frag\"", ""), 20);
		var file = save();
		int from = device.draws.size();
		frames(3);
		assertEquals("sleeps", 0, drawsOf("self", from));
		start(file);
		frame();
		assertEquals(List.of(true, false), whole("self", from));
		from = device.draws.size();
		frames(20);
		assertTrue(whole("self", from).size() < 10);
	}

	// The host paces the running pass, which so has no clock.
	@Test
	public void theRunningFileIsTheMask() throws Exception {
		show(prepare("main.frag", lines("#version 300 es",
						"#pragma se pass size=2x2 fps=30",
						"#pragma se input \"world.frag\" frame=previous",
						"uniform highp sampler2D world;",
						"out highp vec4 o;",
						"void main() { o = texture(world, vec2(0.0)); }"),
				"world.frag", lines("#version 300 es",
						"#pragma se pass size=8x8 fps=30 " +
								"where=\"main.frag\"",
						"#pragma se input self frame=previous",
						"uniform highp sampler2D self;",
						"out highp vec4 o;",
						"void main() { o = texture(self, vec2(0.0)); }")), 5);
		var file = save();
		int from = device.draws.size();
		start(file);
		frame();
		assertEquals(List.of(true, false), whole("self", from));
		pause();
		from = device.draws.size();
		resume();
		frame();
		assertEquals(List.of(true, false), whole("self", from));
	}

	// Else what rests would be of the shader that ran before.
	@Test
	public void openedPausedWhatHasNoPastIsDrawnInAll() throws Exception {
		show(tiled("where=\"busy.frag\"", ""), 3);
		var file = save();
		frames(3);
		engine.setPaused(true);
		frame();
		int from = device.draws.size();
		start(file);
		assertEquals(List.of(true), whole("sim", from));
		assertEquals(List.of(), whole("self", from));
		engine.setPaused(false);
		frames(2);
		assertEquals(List.of(true, true, false), whole("sim", from));
		assertEquals(List.of(true, false), whole("self", from));
	}

	// Its small pass is drawn in the frames in which it is.
	@Test
	public void aHeldWorldKeepsStepWithItsTiles() throws Exception {
		var tiled = tiled("fps=1 where=\"busy.frag\"", "fps=1");
		for (var saved : List.of(tiled, tiled("fps=1", ""))) {
			engine = engine();
			show(saved, 6);
			var file = save();
			engine.setPlan(tiled, 1f, "main.frag", null);
			frames(3);
			start(file);
			for (int i = 0; i < 8; ++i) {
				int from = device.draws.size();
				frame();
				assertEquals("frame " + i, drawsOf("self", from),
						drawsOf("world", from));
				assertEquals("frame " + i, i % 4 == 1 ? 1 : 0,
						drawsOf("self", from));
			}
		}
	}

	private ShaderEngine turn(int width, int height) {
		engine = engine();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(width, height);
		return engine;
	}

	@NonNull
	private Preparation withPicture() {
		var plan = prepare("main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;",
						"#pragma se input \"i.png\"",
						"uniform sampler2D i;",
						"void main() { gl_FragColor = texture2D(sim, " +
								"vec2(0.0)) + texture2D(i, vec2(0.0)); }"),
				"sim.frag", past(""), "i.png", "");
		assertNotNull(plan.diagnostics().toString(), plan.plan());
		return plan;
	}

	// Lets the picture of the newest build be decoded, and draws with it.
	private void decoded() throws Exception {
		frame();
		Decoder.MAY.release();
		done.acquire();
		frame();
	}

	// Decodes a picture only when a test says so.
	@Implements(BitmapFactory.class)
	public static class Decoder {
		static final Semaphore MAY = new Semaphore(0);

		@Implementation
		protected static Bitmap decodeByteArray(byte[] data, int offset,
				int length, BitmapFactory.Options options) {
			if (options.inJustDecodeBounds) {
				MAY.acquireUninterruptibly();
				options.outWidth = options.outHeight = 2;
				return null;
			}
			return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		}
	}

	private void assertGoesOn(@NonNull String format, @NonNull float[] before,
			@NonNull float[] pixels) {
		assertEquals(format, List.of("goes on"), said());
		var after = last("state");
		assertEquals(format, before[2] + 1, after[2], 0f);
		assertEquals(format, before[1] + .25f, after[1], 1e-6f);
		assertEquals(format, before[0], after[0], 0f);
		assertTexels(format, pixels, device.texels.get(readBySim()));
	}

	@NonNull
	private List<String> said() {
		var said = new ArrayList<String>();
		for (var refused : told) {
			said.add(refused == null ? "goes on" : "refused " + refused.text);
		}
		told.clear();
		return said;
	}

	// A folder renamed, moved or copied, and the running file renamed.
	@Test
	public void aStateGoesWithItsFolderWhateverThatIsCalled()
			throws Exception {
		for (String sim : new String[]{"sim.frag", "deep/sim.frag",
				"../common/sim.frag"}) {
			engine = engine();
			show(sim, "All/Pond/main.frag");
			frames(3);
			var before = last("state");
			var out = new ByteArrayOutputStream();
			ShaderStateFile.write(engine.state().seenFrom(
					TestProjects.path("All/Pond/main.frag")), "Pond", out);
			for (String entry : new String[]{"All/Pond/main.frag",
					"Other/Lake/lake.frag"}) {
				show(sim, entry);
				var state = ShaderStateFile.read(new ByteArrayInputStream(
						out.toByteArray()));
				engine.startFrom(state.runBy(TestProjects.path(entry)),
						told::add);
				frame();
				assertEquals(sim + " by " + entry, List.of("goes on"),
						said());
				assertEquals(before[2] + 1, last("state")[2], 0f);
			}
		}
	}

	// entry shows sim, beside it, and has a past itself.
	private void show(@NonNull String sim, @NonNull String entry) {
		var files = new HashMap<ProjectPath, ProjectFiles.Content>();
		var path = TestProjects.path(entry);
		files.put(path, content(past("#pragma se input \"" + sim +
				"\"\nuniform sampler2D sim;")));
		files.put(ProjectPath.resolve(path, sim).value(), content(past("")));
		var preparation = Preparation.prepare(files::get, path,
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		engine.setPlan(preparation, 1f, entry, null);
	}

	@NonNull
	private static ProjectFiles.Content content(@NonNull String text) {
		return new ProjectFiles.Content(
				text.getBytes(StandardCharsets.UTF_8), "r");
	}

	@NonNull
	private byte[] save() throws Exception {
		var out = new ByteArrayOutputStream();
		ShaderStateFile.write(engine.state(), "Pond/main.frag", out);
		return out.toByteArray();
	}

	private void start(@NonNull byte[] file) throws Exception {
		engine.startFrom(ShaderStateFile.read(new ByteArrayInputStream(file)),
				told::add);
		frame();
	}
}
