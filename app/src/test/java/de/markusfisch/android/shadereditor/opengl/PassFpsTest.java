package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

// A pass with fps= on a screen of 60 Hz: when it is drawn, what it and
// the passes that read it see, and what Step, Restart and a build that
// goes on do to it.
public class PassFpsTest {
	private static final float FRAME = 1f / 60f;
	private static final float EPSILON = 1e-4f;
	private static final String MAIN = "void main() {}";
	private static final String CLOCK = lines(
			"uniform float time;",
			"uniform float timeDelta;",
			"uniform float frameRate;",
			"uniform int frame;",
			"uniform vec4 mouse;",
			"void main() {",
			"	gl_FragColor = mouse * time * timeDelta * frameRate *",
			"			float(frame);",
			"}");

	@Test
	public void itIsDrawnEveryThirdFrameAndNothingIsDrawnForItBetween() {
		var engine = engine(20);
		var drawn = new ArrayList<Integer>();
		for (int i = 0; i < 10; ++i) {
			int before = engine.device.draws.size();
			int sim = engine.draws("sim.frag").size();
			frame(engine, i);
			boolean draws = engine.draws("sim.frag").size() > sim;
			if (draws) {
				drawn.add(i);
			}
			// main.frag and the surface, and sim.frag when it is due.
			assertEquals(i == 0 || draws ? 3 : 2,
					engine.device.draws.size() - before);
		}
		assertEquals(List.of(0, 3, 6, 9), drawn);
	}

	@Test
	public void whoReadsItGetsItsLastPictureAndItsPreviousTheOneBefore() {
		var engine = engine(20);
		for (int i = 0; i < 9; ++i) {
			frame(engine, i);
		}
		var sim = engine.draws("sim.frag");
		var main = engine.draws("main.frag");
		int now = engine.unit("main.frag", "now");
		int before = engine.unit("main.frag", "before");
		for (int i = 3; i < 9; ++i) {
			int last = i / 3;
			assertEquals("frame " + i, sim.get(last).target(),
					(int) main.get(i).units().get(now));
			assertEquals("frame " + i, sim.get(last - 1).target(),
					(int) main.get(i).units().get(before));
		}
		// It reads its own last picture.
		int own = engine.unit("sim.frag", "self");
		for (int i = 1; i < sim.size(); ++i) {
			assertEquals(sim.get(i - 1).target(),
					(int) sim.get(i).units().get(own));
			assertNotEquals(sim.get(i - 1).target(), sim.get(i).target());
		}
	}

	// timeDelta is the time since its own last draw, frame counts its own
	// draws, so frame parity still alternates, and frameRate is its own.
	@Test
	public void itsClockIsOfItsOwnDraws() {
		var engine = engine(20);
		for (int i = 0; i < 7; ++i) {
			frame(engine, i);
		}
		var sim = engine.draws("sim.frag");
		assertEquals(3, sim.size());
		for (int i = 0; i < 3; ++i) {
			var uniforms = sim.get(i).uniforms();
			assertEquals(i, uniforms.get("frame")[0], 0f);
			assertEquals(3 * i * FRAME, uniforms.get("time")[0], EPSILON);
			assertEquals(i == 0 ? FRAME : 3 * FRAME,
					uniforms.get("timeDelta")[0], EPSILON);
			assertEquals(20f, uniforms.get("frameRate")[0], 0f);
		}
		// The passes without fps= see the picture's.
		var main = engine.draws("main.frag").get(4).uniforms();
		assertEquals(4f, main.get("frame")[0], 0f);
		assertEquals(FRAME, main.get("timeDelta")[0], EPSILON);
		assertEquals(60f, main.get("frameRate")[0], 0f);
	}

	@Test
	public void aTouchThatBeginsBetweenTwoDrawsBeginsInTheNextOnly() {
		var engine = engine(20);
		engine.frame.touchStartY = 1;
		for (int i = 0; i < 7; ++i) {
			engine.frame.touchBegan = i == 1;
			frame(engine, i);
		}
		var sim = engine.draws("sim.frag");
		float[] began = new float[3];
		for (int i = 0; i < 3; ++i) {
			began[i] = Math.signum(sim.get(i).uniforms().get("mouse")[3]);
		}
		assertEquals(-1f, began[0], 0f);
		assertEquals(1f, began[1], 0f);
		assertEquals(-1f, began[2], 0f);
	}

	// A Step moves the clock by the last frame's time: the pass is drawn
	// when that brings it there. Long steps draw it every time.
	@Test
	public void aStepDrawsItWhenTheSteppedTimeIsDue() {
		var engine = engine(20);
		for (int i = 0; i < 4; ++i) {
			frame(engine, i);
		}
		assertEquals(2, engine.draws("sim.frag").size());
		frame(engine, 4);
		frame(engine, 5);
		assertEquals(2, engine.draws("sim.frag").size());
		frame(engine, 6);
		assertEquals(3, engine.draws("sim.frag").size());
		engine.frame.timeDelta = .05f;
		engine.draw(.15f);
		engine.draw(.2f);
		assertEquals(5, engine.draws("sim.frag").size());
	}

	@Test
	public void restartAndNewTargetsDrawItAtOnce() {
		var engine = engine(1);
		frame(engine, 0);
		frame(engine, 1);
		assertEquals(1, engine.draws("sim.frag").size());
		engine.runtime.restart();
		frame(engine, 0);
		assertEquals(2, engine.draws("sim.frag").size());
		assertEquals(0f, engine.draws("sim.frag").get(1).uniforms()
				.get("frame")[0], 0f);
		frame(engine, 1);
		assertEquals(2, engine.draws("sim.frag").size());
		// Another quality.
		engine.resize(4, 2);
		frame(engine, 2);
		assertEquals(3, engine.draws("sim.frag").size());
	}

	// Paused in a frame that held it, a tuned value is seen in it: its
	// last picture is drawn again, in its place and at its own time.
	@Test
	public void drawnAgainItReplacesItsLastPicture() {
		var engine = engine(20);
		for (int i = 0; i < 5; ++i) {
			frame(engine, i);
		}
		var last = engine.draws("sim.frag").get(1);
		engine.runtime.draw(engine.pipeline, engine.builtins(), engine.frame,
				engine.runtime.shown(null), true);
		var sim = engine.draws("sim.frag");
		assertEquals(3, sim.size());
		assertEquals(last.target(), sim.get(2).target());
		int own = engine.unit("sim.frag", "self");
		assertEquals(last.units().get(own), sim.get(2).units().get(own));
		for (String name : new String[]{"time", "timeDelta", "frame"}) {
			assertEquals(name, last.uniforms().get(name)[0],
					sim.get(2).uniforms().get(name)[0], 0f);
		}
		// And it is due when it was.
		frame(engine, 5);
		assertEquals(3, engine.draws("sim.frag").size());
		frame(engine, 6);
		assertEquals(4, engine.draws("sim.frag").size());
	}

	// The pass shown full size, its row's picture and its thumbnail.
	@Test
	public void whereItIsShownItIsItsLastPicture() {
		var engine = engine(20);
		for (int i = 0; i < 5; ++i) {
			engine.frame.timeDelta = FRAME;
			engine.draw(i * FRAME, "sim.frag");
		}
		int last = engine.draws("sim.frag").get(1).target();
		var presented = engine.presented();
		var draw = presented.get(presented.size() - 1);
		assertEquals(last, (int) draw.units().get(engine.stretchUnit(draw)));
		assertEquals(last, engine.runtime.lastOf(path("sim.frag")).getId());
	}

	@Test
	public void aBuildThatGoesOnDoesNotDrawItSooner() {
		var engine = engine(1);
		frame(engine, 0);
		frame(engine, 1);
		var next = new FakeEngine(engine.device, project(1),
				TargetFormats.of(3, ""));
		next.frame.width = next.frame.surfaceWidth = 8;
		next.frame.height = next.frame.surfaceHeight = 4;
		assertSame(ShaderSwap.Allocation.MADE, next.runtime.createTargets(8,
				4, engine.runtime, new ArrayList<>()));
		frame(next, 2);
		assertEquals(0, next.draws("sim.frag").size());
		// One with another fps= starts its own count.
		var other = new FakeEngine(engine.device, project(2),
				TargetFormats.of(3, ""));
		other.frame.width = other.frame.surfaceWidth = 8;
		other.frame.height = other.frame.surfaceHeight = 4;
		other.runtime.createTargets(8, 4, next.runtime, new ArrayList<>());
		frame(other, 3);
		assertEquals(1, other.draws("sim.frag").size());
	}

	// The host asks for frames only as often as the running file says:
	// every one that comes is drawn, or it would be held back twice.
	@Test
	public void theRunningFilesOwnIsToldToTheHost() {
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#pragma se target fps=20", MAIN)), 3);
		engine.resize(8, 4);
		for (int i = 0; i < 3; ++i) {
			frame(engine, i);
		}
		assertEquals(3, engine.draws("main.frag").size());
		assertEquals(20, engine.runtime.running().fps());
		assertEquals(0, engine(20).runtime.running().fps());
		assertEquals(0, RunningPasses.NONE.fps());
	}

	private static void frame(@NonNull FakeEngine engine, int i) {
		engine.frame.timeDelta = FRAME;
		engine.frame.frameRate = 60;
		engine.frame.frame = i;
		engine.draw(i * FRAME);
	}

	@NonNull
	private static FakeEngine engine(int fps) {
		var engine = new FakeEngine(project(fps), 3);
		engine.resize(8, 4);
		return engine;
	}

	@NonNull
	private static de.markusfisch.android.shadereditor.project.Preparation
			project(int fps) {
		return prepare(
				"main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D now;",
						"#pragma se input \"sim.frag\" frame=previous",
						"uniform sampler2D before;",
						CLOCK),
				"sim.frag", lines(
						"#pragma se target fps=" + fps,
						"#pragma se input \"sim.frag\" frame=previous",
						"uniform sampler2D self;",
						CLOCK));
	}
}
