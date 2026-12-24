package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FrameStepsTest {
	@Test
	public void eachBeginsWhereTheOneBeforeEnds() {
		var steps = new FrameSteps(new long[]{2, 0, -1, 6}, 16);
		assertEquals(0, steps.start(0), 0);
		assertEquals(2 / 16f, steps.end(0), 0);
		assertFalse(steps.has(1));
		assertFalse(steps.has(2));
		assertEquals(2 / 16f, steps.start(3), 0);
		assertEquals(8 / 16f, steps.end(3), 0);
		assertEquals(8 / 16f, steps.total(), 0);
		assertEquals(1, steps.budget(), 0);
	}

	@Test
	public void overTheBudgetAllStillFit() {
		var steps = new FrameSteps(new long[]{10, 10}, 16);
		assertEquals(1, steps.total(), 0);
		assertEquals(.5f, steps.start(1), 0);
		assertEquals(.8f, steps.budget(), 0);
	}

	@Test
	public void nothingKnownIsNoStep() {
		var steps = new FrameSteps(new long[]{0, 0}, 16);
		assertEquals(0, steps.total(), 0);
		assertFalse(steps.has(0));
		// More rows than were told of.
		assertFalse(steps.has(2));
		assertEquals(0, new FrameSteps(new long[0], 16).total(), 0);
		assertTrue(new FrameSteps(new long[]{1}, 0).has(0));
	}
}
