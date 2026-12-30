package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Size;

/** What world= and window= make of a shader, and what they refuse. */
public class WorldPlanTest {
	private static final String EYE = TestProjects.lines(
			"#version 300 es",
			"#pragma se pass size=1x1",
			"out highp uvec2 corner;",
			"void main() { corner = uvec2(0u); }");
	private static final String MAIN = TestProjects.lines(
			"#version 300 es",
			"#pragma se input \"cells.frag\"",
			"uniform sampler2D cells;",
			"#pragma se input \"small.frag\"",
			"uniform sampler2D small;",
			"out vec4 color;",
			"void main() { color = texelFetch(cells, ivec2(0), 0) +",
			"texelFetch(small, ivec2(0), 0); }");

	private static String cells(String options, String... more) {
		return "#version 300 es\n#pragma se pass " + options + "\n" +
				TestProjects.lines(more) + TestProjects.lines(
				"#pragma se input self frame=previous",
				"uniform sampler2D before;",
				"out vec4 color;",
				"void main() { color = texelFetch(before, ivec2(0), 0); }");
	}

	private static String small(String options) {
		return "#version 300 es\n#pragma se pass " + options + "\n" +
				"out vec4 color;\nvoid main() { color = vec4(1.0); }\n";
	}

	private static Preparation prepare(String cells, String small,
			String... more) {
		var files = new String[more.length + 8];
		System.arraycopy(new String[]{"main.frag", MAIN, "cells.frag", cells,
				"small.frag", small, "eye.frag", EYE}, 0, files, 0, 8);
		System.arraycopy(more, 0, files, 8, more.length);
		return TestProjects.prepare(files);
	}

	private static void assertError(String said, String file, int line,
			Preparation preparation) {
		assertNull(preparation.plan());
		List<ProjectDiagnostic> errors = preparation.diagnostics();
		assertEquals(errors.toString(), 1, errors.size());
		assertTrue(errors.toString(),
				errors.get(0).message().contains(said));
		assertEquals(file, errors.get(0).file().toString());
		assertEquals(line, errors.get(0).line());
	}

	private static void assertError(String said, String pass, String small) {
		assertError(said, "cells.frag", 2, prepare(cells(pass),
				small(small)));
	}

	private static int find(RenderPlan plan, String file) {
		for (int i = 0; i < plan.passes().size(); ++i) {
			if (plan.programs().get(plan.passes().get(i).program()).file()
					.toString().equals(file)) {
				return i;
			}
		}
		throw new AssertionError(file);
	}

	@Test
	public void aPlanKnowsItsWorldAndWhatIsOfItsSize() {
		var plan = prepare(cells(
						"size=64x32 world=1024x512 window=\"eye.frag\""),
				small("scale=0.125 size=\"cells.frag\"")).plan();
		var world = plan.world();
		assertEquals(find(plan, "cells.frag"), world.pass());
		assertEquals(find(plan, "eye.frag"), world.window());
		assertEquals(new Size(1024, 512), world.size());
		assertEquals(0, world.output());
		assertEquals(8, world.step());
		assertEquals(new Size(8, 8), world.units().get(world.pass()));
		assertEquals(new Size(1, 1), world.units().get(
				find(plan, "small.frag")));
		assertFalse(world.has(plan.output()));
		assertFalse(world.has(world.window()));
		assertTrue(plan.passes().get(world.window()).perFrame());
		var schedule = PassSchedule.of(plan);
		assertEquals(1, schedule.locations(world.window()));
		assertNull(schedule.until(world.window()));
	}

	@Test
	public void theStepIsWhatEverySizeMovesByWholePixelsWith() {
		// 3/4 of 1/2 is 3/8.
		var plan = prepare(cells("size=64x32 world=64x64 window=\"eye.frag\"",
						"#pragma se input \"half.frag\"",
						"uniform sampler2D half_;"),
				small("scale=0.75 size=\"half.frag\""),
				"half.frag", small("scale=0.5 size=\"cells.frag\"")).plan();
		assertEquals(8, plan.world().step());
		assertEquals(new Size(4, 4), plan.world().units().get(
				find(plan, "half.frag")));
		assertEquals(new Size(3, 3), plan.world().units().get(
				find(plan, "small.frag")));
	}

	@Test
	public void eachAxisHasItsShareAndBothOneStep() {
		var shares = new String[]{"0.5x0.625", "0.5x0.25", "0.25x0.5",
				"0.125x0.0625", "0.0625x0.03125", "0.03125x0.0625"};
		var steps = new int[]{8, 4, 4, 16, 32, 32};
		var units = new Size[]{new Size(4, 5), new Size(2, 1),
				new Size(1, 2), new Size(2, 1), new Size(2, 1),
				new Size(1, 2)};
		for (int i = 0; i < shares.length; ++i) {
			var plan = prepare(cells(
							"size=64x32 world=1024x512 window=\"eye.frag\""),
					small("scale=" + shares[i] + " size=\"cells.frag\""))
					.plan();
			assertEquals(shares[i], steps[i], plan.world().step());
			assertEquals(shares[i], units[i], plan.world().units().get(
					find(plan, "small.frag")));
			assertEquals(new Size(steps[i], steps[i]),
					plan.world().units().get(plan.world().pass()));
		}
		// A share of a share: 1/8 x 5/8 and as the window itself.
		var plan = prepare(cells("size=64x32 world=64x64 window=\"eye.frag\"",
						"#pragma se input \"half.frag\"",
						"uniform sampler2D half_;"),
				small("scale=0.25x1 size=\"half.frag\""), "half.frag",
				small("scale=0.5x0.625 size=\"cells.frag\"")).plan();
		assertEquals(8, plan.world().step());
		assertEquals(new Size(1, 5), plan.world().units().get(
				find(plan, "small.frag")));
	}

	@Test
	public void twoNumbersThatAreOneAreThatOne() {
		var world = "size=64x32 world=128x64 window=\"eye.frag\"";
		assertEquals(prepare(cells(world),
						small("scale=0.25 size=\"cells.frag\"")).plan()
						.world(),
				prepare(cells(world),
						small("scale=0.25x0.25 size=\"cells.frag\""))
						.plan().world());
	}

	@Test
	public void aStepTooLargeNamesItsAxis() {
		var world = "size=64x32 world=128x64 window=\"eye.frag\"";
		assertError("by 100 pixels at once so that this pass moves by whole " +
				"ones in x,", "small.frag", 2, prepare(cells(world),
				small("scale=0.01x0.5 size=\"cells.frag\"")));
		assertError("by 64 pixels at once so that this pass moves by whole " +
				"ones in y,", "small.frag", 2, prepare(cells(world),
				small("scale=0.5x0.015625 size=\"cells.frag\"")));
		assertError("moves by 8 pixels", "size=64x36 world=128x72 " +
				"window=\"eye.frag\"", "scale=0.5x0.125 size=\"cells.frag\"");
		// Of another shape than the pass it starts.
		assertError("starts as a shader of its size", "cells.frag", 3,
				prepare(cells(world, "#pragma se output initial=\"land.frag\""),
						small("size=8x8"), "land.frag",
						small("size=\"cells.frag\" scale=1x0.5")));
	}

	// Its size is only asked, so without a reader the world is not drawn.
	@Test
	public void aWorldThatNothingReadsIsSaidAtTheSizeThatNamesIt() {
		var preparation = TestProjects.prepare(
				"main.frag", "#version 300 es\n" +
						"#pragma se input \"small.frag\"\n" +
						"uniform sampler2D small;\nout vec4 color;\n" +
						"void main() { color = texelFetch(small, ivec2(0), 0); }",
				"mid.frag", small("size=\"cells.frag\""),
				"small.frag", small("size=\"mid.frag\" scale=0.5"),
				"cells.frag", cells("size=64x32 world=1024x512 " +
						"window=\"eye.frag\""),
				"eye.frag", EYE);
		assertNull(preparation.plan().world());
		var said = preparation.diagnostics();
		assertEquals(said.toString(), 1, said.size());
		assertEquals(ProjectDiagnostic.Severity.WARNING,
				said.get(0).severity());
		assertTrue(said.toString(),
				said.get(0).message().contains("cells.frag"));
		assertEquals("small.frag", said.get(0).file().toString());
		assertEquals(2, said.get(0).line());
	}

	// The world that is drawn may take its size from one that is not.
	@Test
	public void aPartOfTheDrawnWorldIsNotToldOfAnotherThatNothingReads() {
		var preparation = prepare(cells("size=\"far.frag\" " +
						"world=1024x512 window=\"eye.frag\""),
				small("size=\"cells.frag\" scale=0.125"),
				"far.frag", cells("size=64x32 world=1024x512 " +
						"window=\"eye.frag\""));
		assertTrue(preparation.diagnostics().toString(),
				preparation.diagnostics().isEmpty());
		var plan = preparation.plan();
		assertEquals(find(plan, "cells.frag"), plan.world().pass());
	}

	@Test
	public void aStepOfBothSharesBlamesNeitherAxis() {
		var preparation = prepare(cells(
				"size=64x32 world=128x64 window=\"eye.frag\""),
				small("scale=0.2x0.0625 size=\"cells.frag\""));
		assertError("by 80 pixels at once so that this pass moves by whole " +
				"ones, and 32", "small.frag", 2, preparation);
	}

	@Test
	public void aPassOnlyNamedHasWholePixelsToo() {
		// 25 is 12 at half and 4 at two fifths of that, not 5.
		// The window would move by 5: only size= has to change.
		assertError("half.frag, which another pass takes its size from, " +
				"has to be a whole number of pixels: size= needs multiples " +
				"of 10", "cells.frag", 2, prepare(
				cells("size=25x25 world=300x300 window=\"eye.frag\""),
				small("scale=0.4 size=\"half.frag\""), "half.frag",
				small("scale=0.5 size=\"cells.frag\"")));
	}

	@Test
	public void aSizeThatFitsNeitherIsToldOnce() {
		assertError("size= needs multiples of 10", "cells.frag", 2, prepare(
				cells("size=27x27 world=300x300 window=\"eye.frag\""),
				small("scale=0.4 size=\"half.frag\""), "half.frag",
				small("scale=0.5 size=\"cells.frag\"")));
		// What world= needs is told in the same round.
		var errors = prepare(
				cells("size=27x27 world=303x300 window=\"eye.frag\""),
				small("scale=0.4 size=\"half.frag\""), "half.frag",
				small("scale=0.5 size=\"cells.frag\"")).diagnostics();
		assertEquals(errors.toString(), 2, errors.size());
		assertTrue(errors.toString(), errors.toString().contains(
				"size= and world= need multiples of 5"));
	}

	@Test
	public void theSizeAskedForFitsTheNamedPassToo() {
		// 4 is whole at a quarter; the step alone asks for 10, where 0.25
		// of it is none.
		assertError("size= needs multiples of 20", "cells.frag", 2, prepare(
				cells("size=4x4 world=320x320 window=\"eye.frag\""),
				small("scale=0.4 size=\"half.frag\""), "half.frag",
				small("scale=0.25 size=\"cells.frag\"")));
	}

	@Test
	public void aPassOnlyNamedNeedNotMoveByWholePixels() {
		// 5x40 and 2x16, both whole, named a tenth and drawn 0.4 of it.
		assertEquals(25, prepare(cells(
						"size=50x400 world=200x800 window=\"eye.frag\""),
				small("scale=0.4 size=\"half.frag\""), "half.frag",
				small("scale=0.1 size=\"cells.frag\"")).plan().world().step());
		assertEquals(10, prepare(cells(
						"size=400x160 world=1200x320 window=\"eye.frag\""),
				small("scale=0.4 size=\"half.frag\""), "half.frag",
				small("scale=0.25 size=\"cells.frag\"")).plan().world().step());
	}

	@Test
	public void theWorldMayTakeItsSizeFromAnotherPass() {
		assertEquals(2, prepare(cells(
						"size=\"land.frag\" world=128x64 window=\"eye.frag\""),
				small("scale=0.5 size=\"cells.frag\""), "land.frag",
				small("size=64x32")).plan().world().step());
	}

	@Test
	public void aShaderWithoutAWorldHasNone() {
		assertNull(prepare(cells("size=64x32"),
				small("scale=0.5 size=\"cells.frag\"")).plan().world());
	}

	@Test
	public void theWindowMayReadTheWorldAndTheWorldTheWindow() {
		var plan = TestProjects.plan("main.frag", TestProjects.lines(
						"#version 300 es",
						"#pragma se input \"cells.frag\"",
						"uniform sampler2D cells;",
						"out vec4 color;",
						"void main() { color = texelFetch(cells, ivec2(0), 0);}"),
				"cells.frag", cells(
						"size=64x32 world=128x64 window=\"eye.frag\""),
				"eye.frag", TestProjects.lines(
						"#version 300 es",
						"#pragma se pass size=1x1",
						"#pragma se input \"cells.frag\"",
						"uniform sampler2D cells;",
						"out highp uvec2 corner;",
						"void main() { corner = uvec2(texelFetch(cells,",
						"ivec2(0), 0).xy); }"));
		assertTrue(plan.world().window() > plan.world().pass());
		assertEquals(Frame.CURRENT, plan.passes().get(plan.world().window())
				.inputs().get(0).frame());
	}

	@Test
	public void eachMistakeIsSaidAtItsLine() {
		var none = "size=8x8";
		assertError("go together", "size=64x32 world=128x64", none);
		assertError("go together", "size=64x32 window=\"eye.frag\"", none);
		assertError("levels= cannot", "size=64x32 world=128x64 " +
				"window=\"eye.frag\" levels=2", none);
		assertError("Invalid world=big", "size=64x32 world=big " +
				"window=\"eye.frag\"", none);
		assertError("world=0x64 must be positive", "size=64x32 world=0x64 " +
				"window=\"eye.frag\"", none);
		assertError("world=99999999999x1 is too large", "size=64x32 " +
				"world=99999999999x1 window=\"eye.frag\"", none);
		assertError("at most 1073741824 pixels", "size=64x32 " +
				"world=128x1073741825 window=\"eye.frag\"", none);
		assertError("same on every screen", "world=128x64 " +
				"window=\"eye.frag\"", none);
		assertError("same on every screen", "scale=0.5 world=128x64 " +
				"window=\"eye.frag\"", none);
		assertError("world=32x64 is smaller", "size=64x32 world=32x64 " +
				"window=\"eye.frag\"", none);
		assertError("moves by 8 pixels", "size=64x32 world=130x64 " +
				"window=\"eye.frag\"", "scale=0.125 size=\"cells.frag\"");
		assertError("moves by 8 pixels", "size=60x32 world=128x64 " +
				"window=\"eye.frag\"", "scale=0.125 size=\"cells.frag\"");
		assertError("of one pixel", "size=64x32 world=128x64 " +
				"window=\"small.frag\"", none);
		assertError("of one pixel", "size=64x32 world=128x64 " +
				"window=\"small.frag\"", "size=1x1");
		assertError("of one pixel", "size=64x32 world=128x64 " +
				"window=\"cells.frag\"", none);
	}

	@Test
	public void aMistakeOfAnotherPassIsSaidThere() {
		var world = "size=64x32 world=128x64 window=\"eye.frag\"";
		assertError("by 100 pixels at once", "small.frag", 2, prepare(
				cells(world), small("scale=0.01 size=\"cells.frag\"")));
		assertError("on line 2 already", "small.frag", 2, prepare(
				cells(world), small(world)));
		assertError("starts as a shader of its size", "cells.frag", 3,
				prepare(cells(world, "#pragma se output initial=\"land.frag\""),
						small("size=8x8"),
						"land.frag", small("size=64x32")));
		assertError("starts as a shader of its size", "cells.frag", 3,
				prepare(cells(world, "#pragma se output initial=\"land.frag\""),
						small("size=8x8"), "land.frag",
						small("size=\"cells.frag\" levels=2")));
		assertError("starts as a shader of its size", "cells.frag", 3,
				prepare(cells(world, "#pragma se output initial=\"land.png\""),
						small("size=8x8"), "land.png", ""));
	}

	@Test
	public void aWindowThatIsNoFileIsSaidLikeAnyInput() {
		assertNull(prepare(cells("size=64x32 world=128x64 " +
				"window=\"gone.frag\""), small("size=8x8")).plan());
	}

	@Test
	public void aWindowThatIsAPictureIsSaidAtItsLine() {
		assertError("eye.png is none", "cells.frag", 2, prepare(
				cells("size=64x32 world=128x64 window=\"eye.png\""),
				small("size=8x8"), "eye.png", ""));
	}
}
