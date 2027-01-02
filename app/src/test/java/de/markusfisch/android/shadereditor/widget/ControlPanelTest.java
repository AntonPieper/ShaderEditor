package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Where on its slider a control's value is, and back.
public class ControlPanelTest {
	private static final Control DROPS = control(Control.Kind.FLOAT, 0, 1,
			0.3);
	private static final Control COUNT = control(Control.Kind.INT, -3, 400,
			50);

	// Material's Slider throws unless its floats differ, and its value is
	// one of the range.
	@Test
	public void everyRangeIsOneASliderTakes() {
		double max = Float.MAX_VALUE;
		for (Control control : List.of(DROPS, COUNT,
				control(Control.Kind.FLOAT, 1, 1.00000001, 1),
				control(Control.Kind.FLOAT, -max, max, 0),
				control(Control.Kind.FLOAT, 0, 1e-300, 0),
				control(Control.Kind.INT, 0, 1, 1),
				control(Control.Kind.INT, Integer.MIN_VALUE,
						Integer.MAX_VALUE, 7))) {
			float to = ControlPanel.position(control, control.max());
			float author = ControlPanel.position(control,
					control.author().number());
			assertEquals(0, ControlPanel.position(control, control.min()), 0);
			assertTrue(control.toString(), to > 0 && to <= Float.MAX_VALUE);
			assertTrue(control.toString(), author >= 0 && author <= to);
			for (float at : new float[]{0, to / 2, to}) {
				double value = ControlPanel.valueAt(control, at, false);
				assertEquals(control.toString(), at, ControlPanel.position(
						control, value), to * 1e-5);
			}
		}
	}

	@Test
	public void aDraggedNumberIsShort() {
		assertEquals(0.953901, value(DROPS, 95.39006805f, true), 0);
		assertEquals(0.33, value(DROPS, 33, true), 0);
	}

	@Test
	public void aColourIsShortAndTheSameColour() {
		assertEquals(0.196, ColourControl.part(50), 0);
		for (int part = 0; part < 256; ++part) {
			assertEquals(part, Math.round(ColourControl.part(part) * 255));
		}
	}

	@Test
	public void aFingerStopsAtTheAuthorsValueAndAKeyDoesNot() {
		assertEquals(0.3, value(DROPS, 31.5f, true), 0);
		assertEquals(0.33, value(DROPS, 33, true), 1e-6);
		assertEquals(0.31, value(DROPS, 31, false), 1e-6);
		// Every whole number can be had, by a finger and by a key.
		for (boolean dragging : new boolean[]{true, false}) {
			assertEquals(51, value(COUNT, 54, dragging), 0);
			assertEquals(49, value(COUNT, 52, dragging), 0);
		}
	}

	// More numbers than a float can count: a key would move nothing.
	@Test
	public void aWideRangeOfWholeNumbersMovesWithAKey() {
		Control wide = control(Control.Kind.INT, -100000000, 100, 0);
		float at = ControlPanel.position(wide, -50000000);
		double next = value(wide, at + 1, false);
		assertEquals(-49000000, next, 1000);
		assertEquals(0, value(wide, ControlPanel.position(wide, 0), false), 0);
	}

	// 0.3 is no float: the slider's own number would be kept as changed.
	@Test
	public void backAtTheAuthorsValueIsThatVeryNumber() {
		float author = ControlPanel.position(DROPS, 0.3);
		assertEquals(0.3, value(DROPS, author, false), 0);
		assertEquals(0.3, value(DROPS, author + 1 - 1, false), 0);
		float steps = author;
		for (int i = 0; i < 60; ++i) {
			steps += 1;
		}
		for (int i = 0; i < 60; ++i) {
			steps -= 1;
		}
		assertEquals(0.3, value(DROPS, steps, false), 0);
	}

	@Test
	public void talkBackSaysTheNameTheValueAndThenTheAuthorsOtherOne() {
		assertEquals("X, 85, author's value 50", ControlPanel.spoken(COUNT,
				85, true, "author's value 50"));
		assertEquals("X, 50", ControlPanel.spoken(COUNT, 50, false,
				"author's value 50"));
	}

	@Test
	public void wordsStandBesideEachOtherOnlyWhereTheWidestFitsItsShare() {
		assertTrue(Choices.beside(300, 3, 100));
		// All three together would fit, one in its share would not.
		assertFalse(Choices.beside(300, 3, 101));
	}

	@Test
	public void rowsAreCutOnlyWhereThatGivesAwayLessThanARow() {
		assertEquals(164, cut(200, 52, 52, 52, 52));
		// Above a tall row, and a first row that does not fit.
		assertEquals(300, cut(300, 52, 52, 200));
		assertEquals(40, cut(40, 52));
	}

	private static int cut(int room, int... rows) {
		return ControlPanel.Rows.cut(room, 8, rows, 52);
	}

	private static double value(Control control, float position,
			boolean dragging) {
		return ControlPanel.valueAt(control, position, dragging);
	}

	private static Control control(Control.Kind kind, double min, double max,
			double author) {
		return new Control(ProjectPath.of("main.frag"), 1, 2, "X", "X", kind,
				min, max, List.of(), Control.Value.of(author), null, null);
	}
}
