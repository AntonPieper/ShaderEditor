package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A pass with steps= on a screen of 60 Hz: how often it is drawn, what
// each run reads, the clock it sees, and what the textures cost.
public class PassStepsTest {
	private static final float FRAME = 1f / 60f;
	private static final float EPSILON = 1e-4f;
	private static final String CLOCK = lines(
			"uniform float time;",
			"uniform float timeDelta;",
			"uniform float frameRate;",
			"uniform highp int frame;",
			"uniform vec4 mouse;",
			"void main() {",
			"	gl_FragColor = mouse * time * timeDelta * frameRate *",
			"			float(frame);",
			"}");

	@Test
	public void everyRunReadsWhatTheRunBeforeDrew() {
		var engine = engine(4);
		for (int i = 0; i < 4; ++i) {
			frame(engine, i);
		}
		var sim = engine.draws("sim.frag");
		assertEquals(16, sim.size());
		int own = engine.unit("sim.frag", "self");
		for (int k = 1; k < sim.size(); ++k) {
			// Also the first run of a frame: the last run of the one before.
			assertEquals(sim.get(k - 1).target(),
					(int) sim.get(k).units().get(own));
			assertNotEquals(sim.get(k - 1).target(), sim.get(k).target());
		}
		// Nothing a frame draws goes over the frame before: it is still
		// there for whoever reads it.
		for (int f = 1; f < 4; ++f) {
			int before = sim.get(4 * f - 1).target();
			for (int run = 0; run < 4; ++run) {
				assertNotEquals(before, sim.get(4 * f + run).target());
			}
		}
	}

	@Test
	public void othersReadTheLastRunAndTheLastRunOfTheFrameBefore() {
		var engine = engine(4);
		for (int i = 0; i < 4; ++i) {
			frame(engine, i);
		}
		var sim = engine.draws("sim.frag");
		var main = engine.draws("main.frag");
		int now = engine.unit("main.frag", "now");
		int before = engine.unit("main.frag", "before");
		for (int f = 1; f < 4; ++f) {
			assertEquals(sim.get(4 * f + 3).target(),
					(int) main.get(f).units().get(now));
			assertEquals(sim.get(4 * f - 1).target(),
					(int) main.get(f).units().get(before));
		}
	}

	// One pass draws once in every frame, and nothing else changes
	// with it: main.frag and the surface, and each run of sim.frag.
	@Test
	public void aFrameDrawsAllItsRunsAndAStepOfAPausedPictureToo() {
		var engine = engine(4);
		for (int i = 0; i < 3; ++i) {
			int before = engine.device.draws.size();
			frame(engine, i);
			assertEquals(2 + 4, engine.device.draws.size() - before);
		}
		// A Step draws the frame as any other.
		engine.frame.timeDelta = .05f;
		engine.draw(.2f);
		assertEquals(16, engine.draws("sim.frag").size());
	}

	@Test
	public void itsFramesAreItsRuns() {
		var engine = engine(4);
		engine.frame.touchStartY = 1;
		for (int i = 0; i < 3; ++i) {
			engine.frame.touchBegan = i == 1;
			frame(engine, i);
		}
		var sim = engine.draws("sim.frag");
		for (int k = 0; k < 12; ++k) {
			var uniforms = sim.get(k).uniforms();
			assertEquals(k, uniforms.get("frame")[0], 0f);
			assertEquals(k / 4 * FRAME, uniforms.get("time")[0], EPSILON);
			assertEquals(FRAME / 4, uniforms.get("timeDelta")[0], EPSILON);
			assertEquals(240f, uniforms.get("frameRate")[0], 0f);
			// A touch begins in the first run of the draw only.
			assertEquals(k == 4 ? 1f : -1f,
					Math.signum(uniforms.get("mouse")[3]), 0f);
		}
		// The passes without steps= see the picture's.
		var main = engine.draws("main.frag").get(2).uniforms();
		assertEquals(2f, main.get("frame")[0], 0f);
		assertEquals(FRAME, main.get("timeDelta")[0], EPSILON);
		assertEquals(60f, main.get("frameRate")[0], 0f);
	}

	@Test
	public void withFpsItRunsAllItsStepsEachTimeItIsDue() {
		var engine = new FakeEngine(project("fps=20 steps=4", true, true), 3);
		engine.resize(8, 4);
		for (int i = 0; i < 7; ++i) {
			frame(engine, i);
		}
		var sim = engine.draws("sim.frag");
		assertEquals(12, sim.size());
		for (int k = 0; k < 12; ++k) {
			var uniforms = sim.get(k).uniforms();
			assertEquals(k, uniforms.get("frame")[0], 0f);
			assertEquals(k / 4 * 3 * FRAME, uniforms.get("time")[0], EPSILON);
			assertEquals((k < 4 ? FRAME : 3 * FRAME) / 4,
					uniforms.get("timeDelta")[0], EPSILON);
			assertEquals(80f, uniforms.get("frameRate")[0], 0f);
		}
	}

	@Test
	public void theRunningPassCountsItsRunsToo() {
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#pragma se pass steps=3",
				"#pragma se input self frame=previous",
				"uniform sampler2D self;", CLOCK)), 3);
		engine.resize(8, 4);
		for (int i = 0; i < 2; ++i) {
			frame(engine, i);
		}
		var main = engine.draws("main.frag");
		assertEquals(6, main.size());
		for (int k = 0; k < 6; ++k) {
			assertEquals(k, main.get(k).uniforms().get("frame")[0], 0f);
		}
		assertEquals(0, engine.runtime.running().fps());
		assertEquals(3, engine.runtime.running().rows().get(0).steps());
		// The picture shown is the last run.
		var shown = engine.presented().get(1);
		assertEquals(main.get(5).target(),
				(int) shown.units().get(engine.stretchUnit(shown)));
	}

	@Test
	public void restartAndNewTargetsStartItsCountAgain() {
		var engine = engine(4);
		frame(engine, 0);
		frame(engine, 1);
		engine.runtime.restart();
		frame(engine, 0);
		var sim = engine.draws("sim.frag");
		assertEquals(12, sim.size());
		for (int run = 0; run < 4; ++run) {
			assertEquals(run, sim.get(8 + run).uniforms().get("frame")[0], 0f);
		}
		// Another quality.
		engine.resize(4, 2);
		frame(engine, 1);
		assertEquals(16, engine.draws("sim.frag").size());
		assertEquals(0f, engine.draws("sim.frag").get(12).uniforms()
				.get("frame")[0], 0f);
	}

	// Paused in a frame, a tuned value is seen in it: all its runs are
	// drawn again from what the frame before left, in the frame's place.
	@Test
	public void drawnAgainItReplacesItsRuns() {
		var engine = engine(4);
		for (int i = 0; i < 3; ++i) {
			frame(engine, i);
		}
		var sim = engine.draws("sim.frag");
		int own = engine.unit("sim.frag", "self");
		engine.runtime.draw(engine.pipeline, engine.builtins(), engine.frame,
				engine.runtime.shown(null), Playback.Draw.AGAIN,
				false);
		sim = engine.draws("sim.frag");
		assertEquals(16, sim.size());
		for (int run = 0; run < 4; ++run) {
			assertEquals(sim.get(8 + run).uniforms().get("frame")[0],
					sim.get(12 + run).uniforms().get("frame")[0], 0f);
			assertEquals(sim.get(8 + run).uniforms().get("time")[0],
					sim.get(12 + run).uniforms().get("time")[0], 0f);
		}
		// It starts from what the frame started from.
		assertEquals(sim.get(8).units().get(own), sim.get(12).units().get(own));
		// And the next frame goes on from it.
		frame(engine, 3);
		assertEquals(sim.get(15).target(), (int) engine.draws("sim.frag")
				.get(16).units().get(own));
	}

	// What it starts as is the frame before its first run, once, as it
	// is for a pass with one run.
	@Test
	public void itsFirstRunReadsWhatItStartsAs() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D now;", CLOCK),
				"sim.frag", lines(
						"#pragma se pass steps=3\n#pragma se output initial=\"seed.frag\"",
						"uniform sampler2D backbuffer;", CLOCK),
				"seed.frag", CLOCK), 3);
		engine.resize(8, 4);
		frame(engine, 0);
		frame(engine, 1);
		var seed = engine.draws("seed.frag");
		assertEquals(1, seed.size());
		assertEquals(0f, seed.get(0).uniforms().get("frame")[0], 0f);
		int stretched = -1;
		for (var draw : engine.stretched()) {
			if (draw.units().get(engine.stretchUnit(draw)) ==
					seed.get(0).target()) {
				stretched = draw.target();
			}
		}
		var sim = engine.draws("sim.frag");
		assertEquals(6, sim.size());
		assertEquals(stretched, (int) sim.get(0).units()
				.get(engine.unit("sim.frag", "backbuffer")));
		assertEquals(0f, sim.get(0).uniforms().get("frame")[0], 0f);
	}

	@Test
	public void aBuildThatGoesOnKeepsItsCountOnlyWithTheSameSteps() {
		var engine = engine(4);
		frame(engine, 0);
		frame(engine, 1);
		var same = new FakeEngine(engine.device, project("steps=4", true, true),
				TargetFormats.of(3, ""));
		same.frame.width = same.frame.surfaceWidth = 8;
		same.frame.height = same.frame.surfaceHeight = 4;
		assertSame(ShaderSwap.Allocation.MADE, same.runtime.createTargets(8, 4,
				engine.runtime, new ArrayList<>()));
		frame(same, 2);
		assertEquals(8f, same.draws("sim.frag").get(0).uniforms()
				.get("frame")[0], 0f);
		// Another number of runs starts its own, from the beginning.
		var other = new FakeEngine(engine.device, project("steps=2", true, true),
				TargetFormats.of(3, ""));
		other.frame.width = other.frame.surfaceWidth = 8;
		other.frame.height = other.frame.surfaceHeight = 4;
		other.runtime.createTargets(8, 4, same.runtime, new ArrayList<>());
		frame(other, 3);
		assertEquals(0f, other.draws("sim.frag").get(0).uniforms()
				.get("frame")[0], 0f);
	}

	// A new context draws it from its first run.
	@Test
	public void aLostContextDrawsItFromItsFirstRun() {
		var engine = engine(4);
		frame(engine, 0);
		frame(engine, 1);
		var again = engine(4);
		frame(again, 0);
		assertEquals(4, again.draws("sim.frag").size());
		assertEquals(0f, again.draws("sim.frag").get(0).uniforms()
				.get("frame")[0], 0f);
	}

	@Test
	public void aPictureThatRestsIsDrawnOnceWhateverItsSteps() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D now;",
						"void main() { gl_FragColor = texture2D(now, " +
								"vec2(0.0)); }"),
				"sim.frag", lines(
						"#pragma se pass steps=4",
						"void main() { gl_FragColor = vec4(1.0); }")), 3);
		engine.resize(8, 4);
		frame(engine, 0);
		frame(engine, 1);
		assertEquals(1, engine.draws("sim.frag").size());
	}

	// What the textures of sim.frag cost: the runs of a pass that reads
	// itself take turns in two and keep the frame before in a third, so
	// that others may read it and the frame may be drawn again. Where no
	// run reads another, steps= costs nothing.
	@Test
	public void aThirdTextureIsForTheRunsOfAPassThatReadsItself() {
		for (boolean others : new boolean[]{false, true}) {
			assertEquals(1, textures(project("steps=4", true, others)) -
					textures(project("", true, others)));
			assertEquals(0, textures(project("steps=4", false, others)) -
					textures(project("", false, others)));
		}
		// What the frame before costs a pass that is not read by itself.
		assertEquals(1, textures(project("", false, true)) -
				textures(project("", false, false)));
		assertEquals(1, textures(project("", true, false)) -
				textures(project("", false, false)));
	}

	// Without steps= a pass is drawn as it was: once in a frame, into
	// the two textures it had, and no clock counts for it.
	@Test
	public void withoutStepsNothingChanges() {
		var engine = new FakeEngine(project("", true, true), 3);
		engine.resize(8, 4);
		for (int i = 0; i < 3; ++i) {
			int before = engine.device.draws.size();
			frame(engine, i);
			// main.frag, sim.frag and the surface.
			assertEquals(3, engine.device.draws.size() - before);
		}
		assertEquals(3, engine.draws("sim.frag").size());
		assertEquals(3, engine.draws("main.frag").size());
		for (var row : engine.runtime.running().rows()) {
			assertEquals(1, row.steps());
		}
		assertEquals(0, warnings(project("", true, true), "steps=").size());
	}

	@Test
	public void passesThatDoNotReadThemselvesWarnAndOnlyThose() {
		assertEquals(0, warnings(project("steps=4", true, true), "steps=").size());
		var lonely = warnings(project("steps=4", false, true), "steps=");
		assertEquals(1, lonely.size());
		assertEquals("sim.frag", lonely.get(0).file().toString());
		assertEquals(1, lonely.get(0).line());
		assertEquals(0, warnings(project("", false, true), "steps=").size());
	}

	// Where frame can wrap in 16 bits, and only there.
	@Test
	public void frameWithoutHighpIsWarnedAboutWhereItCanWrap() {
		String declared = "uniform int frame;";
		String highp = "uniform highp int frame;";
		assertEquals(1, warnings(withFrame(4, declared), "frame").size());
		assertEquals(0, warnings(withFrame(4, highp), "frame").size());
		assertEquals(0, warnings(withFrame(4, "precision highp int;\n" +
				declared), "frame").size());
		assertEquals(1, warnings(withFrame(4, "precision highp float;\n" +
				declared), "frame").size());
		// Without a number of runs, of one a frame.
		assertEquals("frame passes 32767, and without highp it may be 16 " +
						"bits on a phone and wrap; declare it uniform highp " +
						"int frame;",
				warnings(withFrame(1, declared), "frame").get(0).message());
		var warning = warnings(withFrame(4, declared), "frame").get(0);
		assertEquals(4, warning.line());
		assertTrue(warning.message(), warning.message().contains("highp"));
	}

	private static int textures(@NonNull Preparation preparation) {
		var engine = new FakeEngine(preparation, 3);
		engine.resize(8, 4);
		return (int) engine.device.calls.stream()
				.filter("createTexture2D"::equals).count();
	}

	@NonNull
	private static List<ProjectDiagnostic> warnings(
			@NonNull Preparation preparation, @NonNull String about) {
		var engine = new FakeEngine(preparation, 3);
		var found = new ArrayList<ProjectDiagnostic>();
		for (var diagnostic : engine.diagnostics) {
			if (diagnostic.message().contains(about)) {
				found.add(diagnostic);
			}
		}
		return found;
	}

	@NonNull
	private static Preparation withFrame(int steps, @NonNull String declared) {
		return prepare("main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D now;",
						"void main() { gl_FragColor = texture2D(now, " +
								"vec2(0.0)); }"),
				"sim.frag", lines(
						"#pragma se pass steps=" + steps,
						"#pragma se input self frame=previous",
						"uniform sampler2D self;",
						declared,
						"void main() {",
						"	gl_FragColor = texture2D(self, vec2(0.0)) *" +
								" float(frame);",
						"}"));
	}

	private static void frame(@NonNull FakeEngine engine, int i) {
		engine.frame.timeDelta = FRAME;
		engine.frame.frameRate = 60;
		engine.frame.frame = i;
		engine.draw(i * FRAME);
	}

	@NonNull
	private static FakeEngine engine(int steps) {
		var engine = new FakeEngine(project("steps=" + steps, true, true), 3);
		engine.resize(8, 4);
		return engine;
	}

	// main.frag reads the last run of sim.frag, and the frame before when
	// others is true; sim.frag reads its own last frame when itself is.
	@NonNull
	private static Preparation project(@NonNull String target,
			boolean itself, boolean others) {
		return prepare(
				"main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D now;",
						others ? "#pragma se input \"sim.frag\" frame=previous"
								: "",
						others ? "uniform sampler2D before;" : "",
						CLOCK),
				"sim.frag", lines(
						target.isEmpty() ? "" : "#pragma se pass " + target,
						itself ? "#pragma se input self frame=previous"
								: "",
						itself ? "uniform sampler2D self;" : "",
						CLOCK));
	}
}
