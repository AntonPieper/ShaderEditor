package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

// When a pass, or the picture, is due, at times given here.
public class PaceTest {
	private static final long MILLI = 1000000L;

	@Test
	public void itIsDueAQuarterOfAFrameEarlyAndNotBefore() {
		assertTrue(Pace.isDue(50 * MILLI, 50 * MILLI, 16 * MILLI));
		assertTrue(Pace.isDue(50 * MILLI, 46 * MILLI, 16 * MILLI));
		assertFalse(Pace.isDue(50 * MILLI, 45 * MILLI, 16 * MILLI));
		assertTrue(Pace.isDue(50 * MILLI, 900 * MILLI, 16 * MILLI));
	}

	@Test
	public void theNextIsCountedFromWhenItWasDue() {
		// A little late or early is in time.
		assertEquals(150 * MILLI + 5, Pace.next(100 * MILLI,
				100 * MILLI + 5, 20));
		// Late by less than a period: the one after comes sooner.
		assertEquals(140 * MILLI, Pace.next(100 * MILLI, 110 * MILLI, 25));
		assertEquals(140 * MILLI, Pace.next(100 * MILLI, 97 * MILLI, 25));
		// After a gap nothing is caught up.
		assertEquals(940 * MILLI, Pace.next(100 * MILLI, 900 * MILLI, 25));
	}

	@Test
	public void itIsDrawnThatOftenOnEveryScreen() {
		// The screen's rate, fps, and how many are drawn in 10 seconds.
		double[][] table = {
				{60, 20, 200}, {60, 25, 250}, {60, 30, 300}, {60, 45, 450},
				{60, 60, 600}, {60, 1, 10}, {60, 120, 600}, {60, 240, 600},
				{90, 60, 600}, {90, 20, 200}, {120, 60, 600}, {120, 25, 250},
				{120, 100, 1000}, {144, 60, 600}, {144, 25, 250},
				{59.94, 60, 599}, {30, 60, 300},
		};
		for (double[] row : table) {
			int drawn = gaps(row[0], (int) row[1], 0).size();
			assertEquals(row[1] + " on " + row[0], row[2], drawn,
					Math.max(1, row[2] * .005));
		}
	}

	// No beat: never two frames and then four.
	@Test
	public void aRateTheScreenDividesByIsEvenAlsoWhenBothAreALittleOff() {
		for (double screen : new double[]{60, 59.94, 60.1, 120, 119.88}) {
			for (int fps : new int[]{20, 30, 60}) {
				for (int gap : gaps(screen, fps, MILLI)) {
					assertEquals(fps + " on " + screen,
							Math.round(screen / fps), gap);
				}
			}
		}
	}

	// How many frames of the screen lie between two draws, for 10 s; every
	// other frame comes late by jitter.
	private static List<Integer> gaps(double screen, int fps, long jitter) {
		var gaps = new ArrayList<Integer>();
		long due = Pace.next(0, 0, fps);
		long before = 0;
		int drawn = 0;
		for (int i = 1; i <= 10 * screen; ++i) {
			long now = Math.round(i * 1e9 / screen) + i % 2 * jitter;
			if (Pace.isDue(due, now, now - before)) {
				due = Pace.next(due, now, fps);
				gaps.add(i - drawn);
				drawn = i;
			}
			before = now;
		}
		return gaps;
	}
}
