package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.plan;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Size;

// size="matter.frag": a pass takes the size of another (SPEC 5).
public class PassSizeTest {
	private static final String MAIN = "void main() {}";

	private static String pass(String line, String... reads) {
		var text = new StringBuilder(line).append('\n');
		for (String read : reads) {
			text.append(lines("#pragma se input \"" + read + "\"",
					"uniform sampler2D " + read.replace(".frag", "") + ";"));
		}
		return text + MAIN;
	}

	// The size of the pass in file on a screen of 101x57.
	private static Size size(RenderPlan plan, String file) {
		for (var pass : plan.passes()) {
			if (plan.programs().get(pass.program()).file().equals(path(file))) {
				return pass.target().size(new Size(101, 57), 4096).value();
			}
		}
		return null;
	}

	private static List<String> errors(String... files) {
		var errors = new ArrayList<String>();
		var preparation = prepare(files);
		assertNull(preparation.plan());
		for (var problem : preparation.diagnostics()) {
			errors.add(problem.file() + ":" + problem.line() + " " +
					problem.message());
		}
		return errors;
	}

	@Test
	public void aPassTakesTheSizeOfAnotherOrAShareOfIt() {
		var plan = plan("main.frag", pass("", "matter.frag", "quarter.frag",
						"eighth.frag"),
				"matter.frag", pass("#pragma se pass size=771x9"),
				"quarter.frag",
				pass("#pragma se pass size=\"matter.frag\" scale=0.25"),
				"eighth.frag",
				pass("#pragma se pass scale=0.5 size=\"./quarter.frag\""));
		assertEquals(new Size(192, 2), size(plan, "quarter.frag"));
		// Each is rounded as it is made: half of 192, not an eighth of 771.
		assertEquals(new Size(96, 1), size(plan, "eighth.frag"));
		assertEquals(new Size(101, 57), size(plan, "main.frag"));
	}

	@Test
	public void theSizeFollowsTheScreenWhereTheOtherDoes() {
		var plan = plan("main.frag", pass("", "half.frag", "same.frag"),
				"half.frag", pass("#pragma se pass scale=0.5"),
				"same.frag", pass("#pragma se pass size=\"half.frag\" levels=16"));
		assertEquals(new Size(50, 28), size(plan, "same.frag"));
	}

	// A pass opened alone keeps its size; what it is named after is
	// neither built nor drawn, nor is what that reads.
	@Test
	public void aFileThatNothingReadsGivesItsSizeAndNoMore() {
		var plan = plan("main.frag", pass("#pragma se pass size=\"a.frag\""),
				"a.frag", pass("#pragma se pass size=\"b.frag\" scale=0.5",
						"gone.frag"),
				"b.frag", pass("#pragma se pass size=64x32"));
		assertEquals(1, plan.passes().size());
		assertEquals(new Size(32, 16), size(plan, "main.frag"));
	}

	@Test
	public void theEngineMakesTheTargetsSo() {
		var engine = new FakeEngine(prepare(
				"main.frag", pass("", "quarter.frag"),
				"quarter.frag",
				pass("#pragma se pass size=\"matter.frag\" scale=0.25"),
				"matter.frag", pass("#pragma se pass size=64x32")), 2);
		assertEquals(ShaderSwap.Allocation.MADE, engine.resize(101, 57));
		assertTrue(engine.diagnostics.isEmpty());
	}

	@Test
	public void aCircleIsAnErrorAtTheLine() {
		assertEquals(List.of("main.frag:1 Size cycle, write " +
						"size=WIDTHxHEIGHT in one of them: main.frag -> " +
						"main.frag (main.frag:1 is sized as main.frag)"),
				errors("main.frag", pass("#pragma se pass size=\"main.frag\"")));
		// Also through files that are only named.
		assertEquals(List.of("a.frag:1 Size cycle, write " +
						"size=WIDTHxHEIGHT in one of them: a.frag -> b.frag " +
						"-> a.frag (a.frag:1 is sized as b.frag, b.frag:1 is " +
						"sized as a.frag)"),
				errors("main.frag", pass("#pragma se pass size=\"a.frag\""),
						"a.frag", pass("#pragma se pass size=\"b.frag\""),
						"b.frag", pass("#pragma se pass size=\"a.frag\"")));
	}

	@Test
	public void whatIsNoPassIsAnErrorAtTheLine() {
		var named = pass("\n#pragma se pass size=\"x\"");
		for (String[] file : new String[][]{
				{"gone.frag", null, "main.frag:2 "},
				{"noise.png", "", "main.frag:2 noise.png is a picture"},
				{"empty.frag", "", "main.frag:2 empty.frag defines no main"},
				{"math.glsl", "float f() { return 1.; }",
						"main.frag:2 math.glsl defines no main"},
				// Its own errors say why it has no size.
				{"bad.frag", pass("#pragma se pass size=0x3"),
						"bad.frag:1 size=0x3 must be positive"}}) {
			String main = named.replace("\"x\"", "\"" + file[0] + "\"");
			var errors = file[1] == null ? errors("main.frag", main)
					: errors("main.frag", main, file[0], file[1]);
			assertEquals(errors.toString(), 1, errors.size());
			assertTrue(errors.get(0), errors.get(0).startsWith(file[2]));
		}
		assertTrue(errors("main.frag", pass("#pragma se pass size=\"\""))
				.get(0).startsWith("main.frag:1 "));
		assertTrue(errors("main.frag", pass("#pragma se pass size=\"../x.frag\""))
				.get(0).startsWith("main.frag:1 "));
	}
}
