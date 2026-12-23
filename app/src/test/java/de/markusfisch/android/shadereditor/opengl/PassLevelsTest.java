package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.FakeGlDevice.Draw;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A pass with levels= draws the mip levels of its own target: which level
// each run draws and reads, and that none is read while it is drawn.
public class PassLevelsTest {
	private static final String MAIN = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final String SELF = lines(
			"#pragma se input \"a.frag\"",
			"uniform sampler2D before;");
	private static final String PREVIOUS = lines(
			"#pragma se input \"a.frag\" frame=previous",
			"uniform sampler2D old;");
	private static final String CLOCK = lines(
			"uniform int level;",
			"uniform highp int frame;",
			"uniform vec2 resolution;");

	@Test
	public void downDrawsFromTheWholeTargetToTheSmallest() {
		var draws = a(engine("size=9x5 levels=4", SELF, CLOCK), 2);
		assertEquals(List.of("0 9x5", "1 4x2", "2 2x1", "3 1x1"),
				levels(draws.subList(4, 8)));
		for (int i = 0; i < 8; ++i) {
			var uniforms = draws.get(i).uniforms();
			assertEquals(i % 4, uniforms.get("level")[0], 0f);
			// All levels of a frame are one draw of the pass.
			assertEquals(i / 4, uniforms.get("frame")[0], 0f);
		}
		assertEquals(4f, draws.get(1).uniforms().get("resolution")[0], 0f);
		assertEquals(2f, draws.get(1).uniforms().get("resolution")[1], 0f);
	}

	@Test
	public void upDrawsFromTheSmallestToTheWholeTarget() {
		assertEquals(List.of("2 2x1", "1 4x2", "0 9x5"), levels(
				a(engine("size=9x5 levels=3 order=up", SELF, CLOCK), 1)));
	}

	// One texture: the first level reads black, each next one the level
	// before it alone, at lod 0.
	@Test
	public void eachLevelReadsTheOneBefore() {
		for (String order : List.of("down", "up")) {
			var engine = engine("size=8x8 levels=4 order=" + order, SELF);
			int unit = engine.unit("a.frag", "before");
			var draws = a(engine, 2);
			for (int i = 0; i < draws.size(); ++i) {
				var draw = draws.get(i);
				if (i % 4 == 0) {
					assertEquals(FakeGlDevice.EMPTY,
							(int) draw.units().get(unit));
					continue;
				}
				assertEquals(draw.target(), (int) draw.units().get(unit));
				int before = draws.get(i - 1).level();
				assertEquals(before + "-" + before, draw.read().get(unit));
				assertNotEquals(before, draw.level());
			}
		}
	}

	// Two textures; whatever the number of runs, every level ends in the
	// same one, which the others read whole.
	@Test
	public void theRunsOfALevelReadTheRunBeforeAndAllEndInOneTexture() {
		for (int steps = 1; steps <= 4; ++steps) {
			for (String order : List.of("down", "up")) {
				var engine = engine("size=8x8 levels=3 order=" + order +
						" steps=" + steps, SELF, CLOCK);
				assertEquals(steps > 1 ? 2 : 1, targets(engine));
				int unit = engine.unit("a.frag", "before");
				var draws = a(engine, 2);
				assertEquals(2 * 3 * steps, draws.size());
				int last = draws.get(draws.size() - 1).target();
				for (int i = 3 * steps; i < draws.size(); ++i) {
					var draw = draws.get(i);
					int run = i % steps;
					assertEquals((i / (3 * steps)) * steps + run,
							draw.uniforms().get("frame")[0], 0f);
					if (run == steps - 1) {
						assertEquals(last, draw.target());
					}
					if (i == 3 * steps) {
						assertEquals(FakeGlDevice.EMPTY,
								(int) draw.units().get(unit));
						continue;
					}
					var before = draws.get(i - 1);
					assertEquals(before.target(),
							(int) draw.units().get(unit));
					assertEquals(before.level() + "-" + before.level(),
							draw.read().get(unit));
					assertDrawsNoLevelItReads(draw);
				}
				var main = engine.draws("main.frag").get(1);
				int all = engine.unit("main.frag", "a");
				assertEquals(last, (int) main.units().get(all));
				assertEquals("0-2", main.read().get(all));
			}
		}
	}

	// Its own previous frame is the level it draws, and with steps= the
	// run before; both reads at once, of one texture or two, agree.
	@Test
	public void withFramePreviousItReadsTheSameLevel() {
		for (int steps = 1; steps <= 3; ++steps) {
			var engine = engine("size=8x8 levels=3 order=up steps=" + steps,
					SELF, PREVIOUS);
			assertEquals(steps > 1 ? 3 : 2, targets(engine));
			int old = engine.unit("a.frag", "old");
			var draws = a(engine, 3);
			int frame = 3 * steps;
			for (int i = frame; i < draws.size(); ++i) {
				var draw = draws.get(i);
				var read = i % steps > 0 ? draws.get(i - 1)
						// The last run of the level in the frame before.
						: draws.get(i - frame + steps - 1);
				assertEquals(read.level(), draw.level());
				assertEquals(read.target(), (int) draw.units().get(old));
				assertEquals(draw.level() + "-" + draw.level(),
						draw.read().get(old));
				assertDrawsNoLevelItReads(draw);
			}
		}
	}

	@Test
	public void aFrameDrawnAgainWhilePausedReadsWhatItRead() {
		var engine = engine("size=8x8 levels=3 steps=2", SELF, PREVIOUS);
		a(engine, 3);
		int from = engine.draws("a.frag").size();
		engine.runtime.draw(engine.pipeline, engine.builtins(), engine.frame,
				engine.runtime.shown(null), true);
		var draws = engine.draws("a.frag");
		int old = engine.unit("a.frag", "old");
		assertEquals(from + 6, draws.size());
		assertEquals(draws.get(from - 6).units().get(old),
				draws.get(from).units().get(old));
		// And the next frame goes on from it.
		engine.draw(3);
		assertEquals(draws.get(from + 5).target(), (int) engine
				.draws("a.frag").get(from + 6).units().get(old));
	}

	// A picture that stands is drawn once, all its runs: each goes on from
	// the one before.
	@Test
	public void aStillPyramidIsDrawnOnce() {
		var engine = engine("size=8x8 levels=3 steps=2", SELF);
		assertEquals(6, a(engine, 3).size());
	}

	@Test
	public void theInitialPictureIsInEveryLevelOfTheHistory() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines("#pragma se input \"a.frag\"",
						"uniform sampler2D a;", MAIN),
				"seed.frag", MAIN,
				"a.frag", lines("#pragma se target size=8x8 levels=3 " +
						"initial=\"seed.frag\"", PREVIOUS, MAIN)), 3);
		engine.resize(8, 4);
		engine.draw(0);
		assertEquals(List.of("0 8x8", "1 4x4", "2 2x2"),
				levels(engine.stretched()));
	}

	// A shader that others start as draws them all too.
	@Test
	public void aPyramidCanBeWhatAPassStartsAs() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines("#pragma se target initial=\"a.frag\"",
						"uniform sampler2D backbuffer;", MAIN),
				"a.frag", lines("#pragma se target size=4x4 levels=3 " +
						"order=up", SELF, MAIN)), 3);
		engine.resize(8, 4);
		engine.draw(0);
		assertEquals(List.of("2 1x1", "1 2x2", "0 4x4"),
				levels(engine.draws("a.frag")));
		var stretched = engine.stretched().get(0);
		assertEquals("0-2", stretched.read().get(
				engine.stretchUnit(stretched)));
	}

	// The device makes no levels over those the pass drew.
	@Test
	public void theDriverMakesNoMipmapsOfThem() {
		var engine = engine("size=8x8 levels=3", SELF);
		engine.draw(0);
		for (var call : engine.device.calls) {
			assertFalse(call, call.startsWith("mipmap"));
		}
	}

	@Test
	public void theSheetHasNoReadOfItselfForItsLevels() {
		var engine = engine("size=8x8 levels=3", SELF);
		for (var row : engine.runtime.running().rows()) {
			assertEquals(row.output() ? 1 : 0, row.reads().size());
		}
	}

	// Without levels= nothing is as in a texture with levels.
	@Test
	public void aPassWithoutLevelsMakesTheCallsItMade() {
		var engine = engine("size=8x8", CLOCK);
		a(engine, 2);
		assertFalse(engine.device.calls.toString().contains(
				"allocateLevels"));
		assertEquals(1, targets(engine));
	}

	@Test
	public void whatADeviceCannotIsSaidAtTheLine() {
		assertEquals(List.of("a.frag:1 levels= needs OpenGL ES 3.0, and " +
				"this device only has OpenGL ES 2.0, which draws into no " +
				"level of a texture but the first"),
				errors(engine(2, "size=8x8 levels=3", SELF)));
		assertEquals(List.of("a.frag:1 levels=5 does not fit a target of " +
				"8x8, which halves down to 1x1 in 4; write levels=4 or " +
				"less"), errors(engine("size=8x8 levels=5", SELF)));
		var blended = new FakeEngine(prepare(
				"main.frag", lines("#pragma se input \"a.frag\" " +
						"mipmap=linear", "uniform sampler2D a;", MAIN),
				"a.frag", lines("#pragma se target levels=2 format=r32f",
						MAIN)), 3);
		assertEquals(1, errors(blended).size());
		assertTrue(errors(blended).get(0).startsWith("main.frag:1 a reads " +
				"a.frag, a target in format=r32f, with a linear filter"));
	}

	private static void assertDrawsNoLevelItReads(@NonNull Draw draw) {
		for (var unit : draw.units().entrySet()) {
			if (unit.getValue() == draw.target()) {
				assertNotEquals(draw.level() + "-" + draw.level(),
						draw.read().get(unit.getKey()));
			}
		}
	}

	// main.frag reads a.frag, a pass with this target line and text.
	@NonNull
	private static FakeEngine engine(@NonNull String target,
			@NonNull String... text) {
		return engine(3, target, text);
	}

	@NonNull
	private static FakeEngine engine(int glesVersion, @NonNull String target,
			@NonNull String... text) {
		var engine = new FakeEngine(prepare(
				"main.frag", lines("#pragma se input \"a.frag\"",
						"uniform sampler2D a;", MAIN),
				"a.frag", lines("#pragma se target " + target,
						lines(text), MAIN)), glesVersion);
		if (engine.runtime != null) {
			engine.resize(8, 4);
		}
		return engine;
	}

	// The draws of a.frag in this many frames.
	@NonNull
	private static List<Draw> a(@NonNull FakeEngine engine, int frames) {
		for (int i = 0; i < frames; ++i) {
			engine.draw(i);
		}
		return engine.draws("a.frag");
	}

	// The textures of a.frag.
	private static int targets(@NonNull FakeEngine engine) {
		int size = 0;
		var calls = engine.device.calls;
		for (var call : calls) {
			size += call.startsWith("allocateLevels") ? 1 : 0;
		}
		// Without levels the ones of main.frag and the thumbnail are apart.
		return size > 0 ? size : (int) calls.stream().filter(
				"allocateTexture2D"::equals).count() - 2;
	}

	@NonNull
	private static List<String> levels(@NonNull List<Draw> draws) {
		var levels = new ArrayList<String>();
		for (var draw : draws) {
			levels.add(draw.level() + " " + draw.viewport());
		}
		return levels;
	}

	@NonNull
	private static List<String> errors(@NonNull FakeEngine engine) {
		var errors = new ArrayList<String>();
		for (var d : engine.diagnostics) {
			if (d.severity() == ProjectDiagnostic.Severity.ERROR) {
				errors.add(d.file() + ":" + d.line() + " " + d.message());
			}
		}
		return errors;
	}
}
