package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.opengl.PassFacts;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

public class PassFactLineTest {
	private static final ProjectPath FILE =
			ProjectPath.parse("ink.frag").value();
	private static final PassFactLine.Words WORDS = new PassFactLine.Words() {
		@Override
		public String error(int line) {
			return "error in line " + line;
		}

		@Override
		public String warning(int line) {
			return "warning in line " + line;
		}

		@Override
		public String everyPixel(String values) {
			return "every pixel " + values;
		}

		@Override
		public String values(String low, String high) {
			return "values " + low + " to " + high;
		}

		@Override
		public String nonFinite() {
			return "NaN or infinity";
		}

		@Override
		public String size(int width, int height) {
			return width + " × " + height;
		}

		@Override
		public String unchanged(long seconds) {
			return "unchanged for " + seconds + " s";
		}

		@Override
		public String runs(int steps) {
			return steps + " runs";
		}

		@Override
		public String runsUpTo(int steps) {
			return "up to " + runs(steps);
		}

		@Override
		public String points(int count) {
			return count + " points";
		}

		@Override
		public String lines(int count) {
			return count + " lines";
		}

		@Override
		public String triangles(int count) {
			return count + " triangles";
		}

		@Override
		public String copies(String drawn, int copies) {
			return drawn + " \u00d7 " + copies;
		}

		@Override
		public String pointSize(String drawn, int size) {
			return drawn + ", up to " + size + " px";
		}
	};

	private Locale was;

	// Numbers are written as the phone writes them.
	@Before
	public void english() {
		was = Locale.getDefault();
		Locale.setDefault(Locale.US);
	}

	@After
	public void back() {
		Locale.setDefault(was);
	}

	// A pass that is black on purpose is told like any other.
	@Test
	public void oneValueEverywhereIsAFact() {
		var facts = facts(new float[]{0, 0, 0, 1}, null, null, false,
				1080, 2340);
		assertEquals("every pixel 0, 0, 0, 1",
				PassFactLine.second(facts, WORDS));
	}

	@Test
	public void nothingWorthSayingIsNoLine() {
		assertNull(PassFactLine.second(facts(null, new float[]{0, 0, 0, 0},
				new float[]{1, .5f, 1, 1}, false, 1080, 2340), WORDS));
	}

	@Test
	public void valuesOutsideZeroToOneGiveTheirRange() {
		var facts = facts(null, new float[]{1.8f, 2, 3, 1},
				new float[]{14.2f, 9, 3, 1}, false, 540, 1170);
		assertEquals("values 1.80 to 14.2",
				PassFactLine.second(facts, WORDS));
		var negative = facts(null, new float[]{-.6f, 0, 0, 1},
				new float[]{1, 1, 1, 1}, false, 1080, 2340);
		assertEquals("values −0.60 to 1",
				PassFactLine.second(negative, WORDS));
	}

	@Test
	public void howOftenItRunsStandsBeforeWhatItsValuesSay() {
		var outside = facts(null, new float[]{0, 0, 0, 1},
				new float[]{3.2f, 1, 1, 1}, false, 67, 151);
		assertEquals("8 runs \u00b7 values 0 to 3.20",
				PassFactLine.worth(outside, null, 1, 8, false, WORDS));
		assertEquals("values 0 to 3.20",
				PassFactLine.worth(outside, null, 1, 1, false, WORDS));
		var plain = facts(null, null, null, false, 67, 151);
		assertEquals("8 runs",
				PassFactLine.worth(plain, null, 1, 8, false, WORDS));
		assertEquals("8 runs", PassFactLine.worth(null, null, 1, 8, false, WORDS));
		assertNull(PassFactLine.worth(plain, null, 1, 1, false, WORDS));
	}

	@Test
	public void theBuildsErrorComesFirstThenNaN() {
		var error = new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				"x", FILE, 14);
		var warning = new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING, "y", FILE, 3);
		var facts = new PassFacts(FILE, true, List.of(warning, error), 1, 1,
				null, 96, null, null, null, true, 0);
		assertEquals("error in line 14",
				PassFactLine.second(facts, WORDS));
		var nan = facts(null, new float[]{0, 0, 0, 0},
				new float[]{1, 1, 1, 1}, true, 1, 1);
		assertEquals("NaN or infinity", PassFactLine.second(nan, WORDS));
	}

	@Test
	public void theSizeIsSaidOnceAndNeverBeforeItIsKnown() {
		var facts = facts(null, null, null, false, 1080, 2340);
		assertEquals("1080 × 2340", PassFactLine.size(facts, WORDS));
		assertNull(PassFactLine.second(facts, WORDS));
		assertNull(PassFactLine.size(facts(null, null, null, false, 0, 0),
				WORDS));
	}

	@Test
	public void theShownPassSaysItsFormatAndHowLongItStood() {
		var facts = new PassFacts(FILE, true, List.of(), 1, 1,
				HostDirective.Format.RGBA16F, 32, null, null, null, false,
				12_400_000_000L);
		assertEquals("rgba16f · unchanged for 12 s",
				PassFactLine.shown(facts, false, WORDS));
		// Paused, everything stands.
		assertEquals("rgba16f", PassFactLine.shown(facts, true, WORDS));
	}

	@Test
	public void theUsualFormatIsNotSaid() {
		var facts = new PassFacts(FILE, true, List.of(), 1, 1,
				HostDirective.Format.RGBA8, 96, null, null, null, false, 0);
		assertNull(PassFactLine.shown(facts, false, WORDS));
	}

	@Test
	public void aScaleReadsAsAFractionWhereTheMenuOffersOne() {
		assertEquals("1/1", PassFactLine.scale(
				new RenderPlan.Scale(1)));
		assertEquals("1/4", PassFactLine.scale(
				new RenderPlan.Scale(.25)));
		assertEquals("1/8", PassFactLine.scale(
				new RenderPlan.Scale(.125)));
		assertEquals("0.3", PassFactLine.scale(
				new RenderPlan.Scale(.3)));
		assertEquals("1/16", PassFactLine.scale(
				new RenderPlan.Scale(.0625)));
		assertEquals("1/32", PassFactLine.scale(
				new RenderPlan.Scale(.03125)));
		assertEquals("0.015625", PassFactLine.scale(
				new RenderPlan.Scale(.015625)));
		var matter = new RenderPlan.Target(1, 8, 8, null, 0, null, 0, 1, 1,
				null, ProjectPath.parse("sim/matter.frag").value(), 1);
		assertEquals("0.5x0.25", PassFactLine.scale(
				new RenderPlan.Scale(.5, .25)));
		assertEquals("0.5x0.25 × matter.frag", PassFactLine.scale(
				new RenderPlan.Scale(.5, .25), matter));
		assertEquals("matter.frag", PassFactLine.scale(
				new RenderPlan.Scale(1), matter));
		assertEquals("1/4 × matter.frag", PassFactLine.scale(
				new RenderPlan.Scale(.25), matter));
	}

	@Test
	public void theMenuOffersEveryShareFromWholeToAThirtySecond() {
		assertArrayEquals(new double[]{1, .5, .25, .125, .0625, .03125},
				PassFactLine.SCALES, 0);
	}

	@Test
	public void aRowHasTheSizeChipUnlessItIsAnErrorAFirstFrameOrCannotBeChanged() {
		assertTrue(PassFactLine.hasSizeChip(true, false, false));
		assertFalse(PassFactLine.hasSizeChip(false, false, false));
		assertFalse(PassFactLine.hasSizeChip(true, true, false));
		assertFalse(PassFactLine.hasSizeChip(true, false, true));
	}

	@Test
	public void theSizeGoesBelowANameThatFitsTheRowButNotBesideIt() {
		// Fits beside: stays. Fits the row only: below. Too long for the
		// row: below only where the size leaves the name under half of it.
		assertFalse(PassFactLine.sizeBelow(300, 400, 700));
		assertFalse(PassFactLine.sizeBelow(400, 400, 700));
		assertTrue(PassFactLine.sizeBelow(401, 400, 700));
		assertTrue(PassFactLine.sizeBelow(700, 400, 700));
		assertFalse(PassFactLine.sizeBelow(701, 400, 700));
		assertTrue(PassFactLine.sizeBelow(701, 349, 700));
	}

	@Test
	public void addInputStandsInTheRowGrownOfSeveralPassesOrOnceAtTheEnd() {
		assertTrue(PassFactLine.hasAddInput(3, true, true));
		assertFalse(PassFactLine.hasAddInput(3, false, true));
		assertFalse(PassFactLine.hasAddInput(3, true, false));
		assertFalse(PassFactLine.hasAddInput(1, true, true));
		assertTrue(PassFactLine.hasAddInputAtEnd(1, true));
		assertFalse(PassFactLine.hasAddInputAtEnd(1, false));
		assertFalse(PassFactLine.hasAddInputAtEnd(3, true));
		assertFalse(PassFactLine.hasAddInputAtEnd(0, true));
	}

	@Test
	public void addPassStandsOnlyAtTheShaderThatRuns() {
		assertTrue(PassFactLine.hasAddPass(3, true, true));
		assertFalse(PassFactLine.hasAddPass(3, false, true));
		assertFalse(PassFactLine.hasAddPass(3, true, false));
		// One pass has it at the end, as Add input.
		assertFalse(PassFactLine.hasAddPass(1, true, true));
	}

	@Test
	public void numbersReadAsNumbers() {
		assertEquals("0", PassFactLine.number(0));
		assertEquals("1", PassFactLine.number(1));
		assertEquals("0.50", PassFactLine.number(.502f));
		assertEquals("−2.50", PassFactLine.number(-2.5f));
		assertEquals("140", PassFactLine.number(140.4f));
		assertEquals("0.00", PassFactLine.number(-.001f));
	}

	// The memory behind them has the phone's comma, so they have it too.
	@Test
	public void aDecimalCommaIsWrittenInAllNumbersOfTheLine() {
		Locale.setDefault(Locale.GERMANY);
		assertEquals("1,50", PassFactLine.number(1.5f));
		assertEquals("\u221212,5", PassFactLine.number(-12.5f));
		assertEquals("0,00", PassFactLine.number(-.001f));
		// Whole numbers have the digits the others have.
		Locale.setDefault(Locale.forLanguageTag("ar-EG"));
		assertEquals(String.format(Locale.getDefault(), "%d", 12),
				PassFactLine.number(12));
		Locale.setDefault(Locale.GERMANY);
		// A list of such numbers is not one of commas.
		var same = facts(new float[]{.5f, 0, 0, 1}, null, null, false,
				67, 151);
		assertEquals("every pixel 0,50; 0; 0; 1",
				PassFactLine.second(same, WORDS));
	}

	private static PassFacts facts(float[] same, float[] low, float[] high,
			boolean nonFinite, int width, int height) {
		return new PassFacts(FILE, true, List.of(), width, height,
				HostDirective.Format.RGBA8, 96, same, low, high, nonFinite, 0);
	}

	// A pass with a vertex shader says how many points it draws, and how
	// wide the device draws one at most.
	@Test
	public void aPassOfPointsSaysHowManyAndHowWide() {
		assertEquals("3000 points, up to 64 px",
				PassFactLine.does(draw("points", 3000, 1), 64, 1, false, WORDS));
		assertEquals("3000 points \u00d7 4, up to 64 px \u00b7 4 runs",
				PassFactLine.does(draw("points", 3000, 4), 64, 4, false, WORDS));
		assertEquals("4 runs", PassFactLine.does(null, 64, 4, false, WORDS));
		assertNull(PassFactLine.does(null, 64, 1, false, WORDS));
		assertEquals("up to 4 runs",
				PassFactLine.does(null, 64, 4, true, WORDS));
	}

	// Of each mode the sheet counts what GL makes of the vertices: a
	// strip or fan shares its corners, a loop closes, and what is left
	// over makes nothing.
	@Test
	public void eachModeCountsWhatGlMakes() {
		String[][] said = {
				{"points", "7", "7 points, up to 64 px"},
				{"lines", "7", "3 lines"},
				{"lines", "1", "0 lines"},
				{"line_strip", "7", "6 lines"},
				{"line_strip", "1", "0 lines"},
				{"line_loop", "7", "7 lines"},
				{"line_loop", "2", "2 lines"},
				{"line_loop", "1", "0 lines"},
				{"triangles", "7", "2 triangles"},
				{"triangles", "2", "0 triangles"},
				{"triangle_strip", "7", "5 triangles"},
				{"triangle_strip", "2", "0 triangles"},
				{"triangle_fan", "7", "5 triangles"},
				{"triangle_fan", "3", "1 triangles"},
				{"triangles", "6000", "2000 triangles \u00d7 64"},
		};
		for (String[] row : said) {
			int copies = row[2].contains("\u00d7") ? 64 : 1;
			assertEquals(row[0] + " " + row[1], row[2], PassFactLine.does(
					draw(row[0], Integer.parseInt(row[1]), copies), 64, 1,
					false, WORDS));
		}
		// All seven are there.
		assertEquals(7, HostDirective.Mode.values().length);
	}

	private static HostDirective.Draw draw(String mode, int vertices,
			int copies) {
		return new HostDirective.Draw(FILE, 2, HostDirective.Mode.valueOf(
				mode.toUpperCase(Locale.ROOT)), vertices, copies,
				HostDirective.Blend.ADD);
	}
}
