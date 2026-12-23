package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.plan;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// #pragma se input self: what a pass reads of its own runs, and that a
// uniform backbuffer without a line is one of them.
public class SelfTest {
	private static final String MAIN = "void main() {}";
	private static final String TWO = "#version 300 es\n" +
			"layout(location = 0) out vec4 lit;\n" +
			"layout(location = 1) out vec4 place;";
	private static final String BEFORE = "uniform sampler2D before;";

	@Test
	public void aBackbufferIsWhatSelfPreviousSays() {
		var bare = input("uniform sampler2D backbuffer;");
		for (String line : new String[]{"#pragma se input self frame=previous",
				"#pragma se input filter=nearest"}) {
			var said = input(line, "uniform sampler2D backbuffer;");
			assertEquals(said.source(), bare.source());
			assertEquals(said.frame(), bare.frame());
			assertEquals(said.sampling(), bare.sampling());
		}
		assertEquals(Frame.PREVIOUS, bare.frame());
	}

	@Test
	public void theOutputIsReadByItsName() {
		assertEquals(1, input(TWO, "#pragma se input self frame=previous " +
				"output=place", BEFORE).source().output());
		assertProblem("main.frag:4: main.frag has the outputs lit, place: " +
						"name the one to read with output=",
				lines(TWO, "#pragma se input self frame=previous", BEFORE,
						MAIN));
		// One of another file too; a backbuffer has no line to say it.
		assertProblem("main.frag:1: two.frag has the outputs lit, place: " +
						"name the one to read with output=",
				lines("#pragma se input \"two.frag\"", BEFORE, MAIN),
				"two.frag", lines(TWO, MAIN));
		assertEquals(0, input(TWO, "uniform sampler2D backbuffer;")
				.source().output());
	}

	@Test
	public void theOnlyOutputNeedsNoNameWhereverItIs() {
		assertEquals(3, input("#version 300 es",
				"layout(location = 3) out vec4 lit;",
				"#pragma se input self frame=previous", BEFORE).source()
				.output());
	}

	@Test
	public void theRunJustBeforeNeedsSeveralRuns() {
		String self = "#pragma se input self";
		assertProblem("main.frag:1: self is what the run just before drew " +
						"in this frame, and this pass runs once: write self " +
						"frame=previous",
				lines(self + " frame=current", BEFORE, MAIN));
		for (String runs : new String[]{"steps=2", "levels=2"}) {
			assertEquals(Frame.CURRENT, input("#pragma se target " + runs,
					self, BEFORE).frame());
		}
	}

	@Test
	public void theFileItselfByItsNameIsAnError() {
		assertProblem("main.frag:1: main.frag reads itself by its name: " +
						"write se input self frame=previous",
				lines("#pragma se input \"main.frag\" frame=previous", BEFORE,
						MAIN));
		assertProblem("main.frag:2: main.frag reads itself by its name: " +
						"write se input self",
				lines("#pragma se target steps=2",
						"#pragma se input \"main.frag\"", BEFORE, MAIN));
		String drawn = "#pragma se draw points vertices=1 blend=add";
		assertProblem("main.vert:2: main.frag reads itself by its name: " +
						"write se input self frame=previous", MAIN,
				"main.vert", lines(drawn, "#pragma se input \"main.frag\" " +
						"frame=previous", BEFORE, MAIN));
		assertEquals(List.of(), problems(MAIN, "main.vert", lines(drawn,
				"#pragma se input self frame=previous", BEFORE, MAIN)));
	}

	// A sound's own is the block before.
	@Test
	public void aSoundReadsItsBlockBefore() {
		var sound = plan("main.frag", lines("#pragma se sound \"s.frag\"",
						MAIN),
				"s.frag", lines("#pragma se input self frame=previous",
						BEFORE, MAIN)).sound().plan();
		assertEquals(RenderPlan.Source.pass(0), sound.passes().get(0)
				.inputs().get(0).source());
		assertProblem("s.frag:1: self is what the run just before drew in " +
						"this frame, and this pass runs once: write self " +
						"frame=previous",
				lines("#pragma se sound \"s.frag\"", MAIN),
				"s.frag", lines("#pragma se input self", BEFORE, MAIN));
	}

	private static RenderPlan.Input input(String... text) {
		return plan("main.frag", lines(lines(text), MAIN)).passes().get(0)
				.inputs().get(0);
	}

	private static void assertProblem(String problem, String main,
			String... files) {
		assertEquals(List.of(problem), problems(main, files));
	}

	private static List<String> problems(String main, String... files) {
		var all = new ArrayList<>(List.of("main.frag", main));
		all.addAll(List.of(files));
		var problems = new ArrayList<String>();
		for (var d : prepare(all.toArray(new String[0])).diagnostics()) {
			problems.add(d.file() + ":" + d.line() + ": " + d.message());
		}
		return problems;
	}
}
