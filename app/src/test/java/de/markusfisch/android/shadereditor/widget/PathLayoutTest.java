package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class PathLayoutTest {
	private static final int ROOM = 304;

	private static int[] same(int count, int width) {
		int[] widths = new int[count];
		Arrays.fill(widths, width);
		return widths;
	}

	@Test
	public void twoPartsStayOnOneLine() {
		assertArrayEquals(new int[]{0, 0},
				PathLayout.lines(new int[]{120, 60}, ROOM));
	}

	@Test
	public void aLineBreaksAfterThePartBeforeOneThatDoesNotFit() {
		// ShaderEditor / Shaders / Water / Ripples / noise
		assertArrayEquals(new int[]{0, 0, 0, 1, 1},
				PathLayout.lines(new int[]{120, 80, 60, 70, 50}, ROOM));
	}

	@Test
	public void twelvePartsTakeAsManyLinesAsTheyNeed() {
		int[] lines = PathLayout.lines(same(12, 90), ROOM);
		assertEquals(0, lines[0]);
		assertEquals(3, lines[11]);
		for (int i = 1; i < lines.length; ++i) {
			assertEquals(i / 3, lines[i]);
		}
	}

	@Test
	public void aPartWiderThanALineHasALineOfItsOwn() {
		// Measured with no more than a line, a name of 60 characters
		// without a space is as wide as the line and breaks inside itself.
		assertArrayEquals(new int[]{0, 1, 2},
				PathLayout.lines(new int[]{80, ROOM, 80}, ROOM));
		assertArrayEquals(new int[]{0, 0, 1},
				PathLayout.lines(new int[]{80, 80, ROOM}, ROOM));
	}

	@Test
	public void largerTextBreaksEarlier() {
		int[] normal = PathLayout.lines(same(5, 60), ROOM);
		int[] larger = PathLayout.lines(same(5, 120), ROOM);
		assertEquals(0, normal[4]);
		assertEquals(2, larger[4]);
	}

	@Test
	public void nothingIsNeverLaidOut() {
		assertEquals(0, PathLayout.lines(new int[0], ROOM).length);
	}

	// While a file is searched for one line is in sight, the last: it
	// holds as much of the end as fits, not what wrapping left over.
	@Test
	public void filledFromTheEndTheLastLineIsFull() {
		// ShaderEditor / Explore / Community / Wallpapers
		int[] widths = {130, 90, 110, 100};
		assertArrayEquals(new int[]{0, 1, 1, 1},
				PathLayout.linesFromEnd(widths, ROOM));
		assertArrayEquals(new int[]{0, 0, 1, 1},
				PathLayout.linesFromEnd(widths, 280));
		assertArrayEquals(new int[]{0, 0},
				PathLayout.linesFromEnd(new int[]{120, 60}, ROOM));
		assertArrayEquals(new int[]{0, 1},
				PathLayout.linesFromEnd(new int[]{ROOM, ROOM}, ROOM));
		assertEquals(0, PathLayout.linesFromEnd(new int[0], ROOM).length);
	}

	@Test
	public void aPathMayTakeHalfOfTheHeight() {
		assertEquals(400, PathLayout.maxHeight(800, 216, 36));
	}

	@Test
	public void inLandscapeTheListKeepsItsRows() {
		// Less than half, so that the bar and two rows stay.
		assertEquals(120, PathLayout.maxHeight(336, 216, 36));
	}

	@Test
	public void aPathIsNeverLessThanALine() {
		// With the keyboard up in landscape there is nothing left.
		assertEquals(36, PathLayout.maxHeight(150, 216, 36));
	}

	@Test
	public void aPathOfOneLineReachesIntoThePaddingOnBothSides() {
		// 36 + 6 + 6: a tap target of 48.
		assertArrayEquals(new int[]{6, 6}, PathLayout.edges(0, 0, 6));
	}

	@Test
	public void ofSeveralLinesOnlyTheFirstAndTheLastReachOut() {
		assertArrayEquals(new int[]{6, 0}, PathLayout.edges(0, 2, 6));
		assertArrayEquals(new int[]{0, 0}, PathLayout.edges(1, 2, 6));
		assertArrayEquals(new int[]{0, 6}, PathLayout.edges(2, 2, 6));
	}

	@Test
	public void theFieldIsWholeWhereThePathGivesWay() {
		// Landscape, 411 dp, the keyboard up: what is left of the height
		// is 160 dp less the status bar, a header of 56 dp, a row of 48
		// and the bar of 60 do not fit.
		assertFalse(PathLayout.pathFits(136, 56, 48, 60));
		// Portrait with the keyboard: they do.
		assertTrue(PathLayout.pathFits(476, 92, 48, 60));
		// Just enough.
		assertTrue(PathLayout.pathFits(164, 56, 48, 60));
		assertFalse(PathLayout.pathFits(163, 56, 48, 60));
	}

	@Test
	public void aTallerPathGivesWayEarlier() {
		assertTrue(PathLayout.pathFits(250, 92, 48, 60));
		assertFalse(PathLayout.pathFits(250, 150, 48, 60));
	}
}
