package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.BitSet;

public class DimmedLinesTest {
	@Test
	public void movesWithTheLinesAndALineTypedAmongThemIsOne() {
		// Lines 2 to 4 are off.
		assertEquals("__XXX___", moved(1, 1, 0));
		// A line break above them, and two lines joined above them.
		assertEquals("___XXX__", moved(1, 1, 1));
		assertEquals("_XXX____", moved(0, 1, -1));
		// A line break in them, and one of them joined with the next.
		assertEquals("__XXXX__", moved(3, 3, 1));
		assertEquals("__XX____", moved(3, 4, -1));
		// What is joined with the line above them takes that line's.
		assertEquals("__XX____", moved(1, 2, -1));
		assertEquals("___X____", moved(1, 3, -1));
		// Lines replaced from inside them to below them.
		assertEquals("__XXX___", moved(3, 5, -1));
	}

	@Test
	public void editsOfCodeChangeNoDimmedLine() {
		Text text = Text.of("a\nb \\\nc\n#if X\nd /* e\nf */\ng");
		assertFalse(DimmedLines.mayChange(text, 0, 0));
		assertTrue(DimmedLines.mayChange(text, 1, 1));
		assertTrue(DimmedLines.mayChange(text, 2, 2));
		assertTrue(DimmedLines.mayChange(text, 3, 3));
		assertTrue(DimmedLines.mayChange(text, 4, 4));
		assertTrue(DimmedLines.mayChange(text, 5, 5));
		assertFalse(DimmedLines.mayChange(text, 6, 6));
		assertTrue(DimmedLines.mayChange(Text.of("x".repeat(5000)), 0, 0));
	}

	// Lines 2 to 4 of 8 off, after an edit of the lines first to last
	// that left delta lines more; X for a line that is off.
	private static String moved(int first, int last, int delta) {
		DimmedLines lines = new DimmedLines();
		BitSet off = new BitSet();
		off.set(2, 5);
		lines.set(off);
		lines.move(first, last, delta);
		StringBuilder sb = new StringBuilder();
		for (int n = 0; n < 8; ++n) {
			sb.append(lines.isOff(n) ? 'X' : '_');
		}
		return sb.toString();
	}
}
