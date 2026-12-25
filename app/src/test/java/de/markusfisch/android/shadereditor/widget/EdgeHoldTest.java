package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.Touch;

// Which touches from a side strip wait for Android to say whether they
// are Back.
public class EdgeHoldTest {
	private static final float SLOP = 12;
	private static final long TIMEOUT = 250;

	private final EdgeHold hold = new EdgeHold();

	@Test
	public void theStripsAreAtTheSidesAboveTheBottom() {
		assertTrue(strip(0, 0, 80, 80));
		assertTrue(strip(79, 0, 80, 80));
		assertFalse(strip(80, 0, 80, 80));
		assertFalse(strip(919, 0, 80, 80));
		assertTrue(strip(920, 0, 80, 80));
		assertTrue(strip(0, 1949, 80, 80));
		assertFalse(strip(0, 1950, 80, 80));
		// No strips.
		assertFalse(strip(0, 0, 0, 0));
		assertFalse(strip(999, 0, 0, 0));
		// A picture that was not laid out yet.
		assertFalse(EdgeHold.inStrip(0, 0, 0, 0, 0, 0, 0));
	}

	private static boolean strip(float x, float y, int left, int right) {
		return EdgeHold.inStrip(x, y, 1000, 2000, left, right, 50);
	}

	@Test
	public void aTapIsHandedOnWholeAsTheFingerLifts() {
		Touch down = one(Touch.DOWN, 5, 100);
		Touch up = one(Touch.UP, 6, 101);
		hold.down(down, SLOP);
		assertTrue(hold.isHolding());
		assertEquals(Arrays.asList(down, up), hold.next(up, 80, TIMEOUT));
		assertFalse(hold.isHolding());
		assertFalse(hold.isSideways());
	}

	@Test
	public void backLeavesNothing() {
		hold.down(one(Touch.DOWN, 5, 100), SLOP);
		assertNothing(hold.next(move(40, 101), 20, TIMEOUT));
		assertNothing(hold.next(move(300, 110), 60, TIMEOUT));
		assertNothing(hold.next(one(Touch.CANCEL, 300, 110), 70, TIMEOUT));
		assertFalse(hold.isHolding());
		assertNothing(hold.timeUp());
	}

	@Test
	public void aVerticalMoveIsHandedOnPastTheSlopWithItsPath() {
		Touch down = one(Touch.DOWN, 5, 100);
		Touch near = move(6, 110);
		Touch past = move(7, 113);
		hold.down(down, SLOP);
		// Past the slop only with the third: 13 of 12.
		assertNothing(hold.next(near, 8, TIMEOUT));
		assertEquals(Arrays.asList(down, near, past),
				hold.next(past, 16, TIMEOUT));
		assertFalse(hold.isSideways());
		assertFalse(hold.isHolding());
	}

	@Test
	public void aSidewaysStrokeIsHeldUntilItLifts() {
		Touch down = one(Touch.DOWN, 995, 100);
		Touch move = move(900, 110);
		Touch up = one(Touch.UP, 700, 400);
		hold.down(down, SLOP);
		assertNothing(hold.next(move, 16, TIMEOUT));
		// Vertical later does not matter any more: Android has taken it.
		Touch later = move(890, 400);
		assertNothing(hold.next(later, 100, TIMEOUT));
		assertEquals(Arrays.asList(down, move, later, up),
				hold.next(up, 120, TIMEOUT));
		assertTrue(hold.isSideways());
	}

	@Test
	public void aQuickStrokeSaysSoByWhereItLifted() {
		hold.down(one(Touch.DOWN, 5, 100), SLOP);
		assertEquals(2, hold.next(one(Touch.UP, 60, 100), 30, TIMEOUT).size());
		assertTrue(hold.isSideways());
	}

	@Test
	public void aSecondFingerHandsItOn() {
		Touch down = one(Touch.DOWN, 5, 100);
		Touch second = new Touch(5, new float[]{5, 100, 1, 500, 500, 1}, 2);
		hold.down(down, SLOP);
		assertEquals(Arrays.asList(down, second),
				hold.next(second, 40, TIMEOUT));
		assertFalse(hold.isHolding());
	}

	@Test
	public void afterAndroidsTimeItIsNoBackAnyMore() {
		Touch down = one(Touch.DOWN, 5, 100);
		hold.down(down, SLOP);
		assertEquals(Collections.singletonList(down), hold.timeUp());
		assertFalse(hold.isHolding());
		assertNothing(hold.timeUp());
		// Or as the first move after that time says it.
		Touch move = move(6, 100);
		hold.down(down, SLOP);
		assertEquals(Arrays.asList(down, move),
				hold.next(move, TIMEOUT + 1, TIMEOUT));
		assertFalse(hold.isSideways());
	}

	// Android did not take it, as where the app excludes Back.
	@Test
	public void aSidewaysStrokeThatStaysDownGoesOnAfterThatTime() {
		hold.down(one(Touch.DOWN, 5, 100), SLOP);
		hold.next(move(60, 100), 16, TIMEOUT);
		assertEquals(2, hold.timeUp().size());
		assertTrue(hold.isSideways());
	}

	// Back is Android's once it went sideways in time; its cancel comes a
	// little later.
	@Test
	public void aStrokeSidewaysJustInTimeWaitsForTheCancel() {
		hold.down(one(Touch.DOWN, 5, 100), SLOP);
		assertNothing(hold.next(move(60, 100), 240, TIMEOUT));
		assertEquals(340, hold.until(TIMEOUT));
		assertNothing(hold.next(move(70, 100), 340, TIMEOUT));
		assertEquals(4, hold.next(move(80, 100), 341, TIMEOUT).size());
		// An early one waits no longer than any.
		hold.down(one(Touch.DOWN, 5, 100), SLOP);
		hold.next(move(60, 100), 16, TIMEOUT);
		assertEquals(TIMEOUT, hold.until(TIMEOUT));
	}

	@Test
	public void sidewaysAfterThatTimeIsNoBack() {
		hold.down(one(Touch.DOWN, 5, 100), SLOP);
		assertEquals(2,
				hold.next(move(60, 100), TIMEOUT + 1, TIMEOUT).size());
		assertFalse(hold.isSideways());
	}

	private static void assertNothing(List<Touch> touches) {
		assertEquals(Collections.emptyList(), touches);
	}

	private static Touch move(float x, float y) {
		return one(2, x, y);
	}

	private static Touch one(int action, float x, float y) {
		return new Touch(action, new float[]{x, y, 1}, 1);
	}
}
