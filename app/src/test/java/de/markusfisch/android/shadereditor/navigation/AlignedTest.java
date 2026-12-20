package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AlignedTest {
	private static final Level ROOT = Level.root("lib");
	private static final Level WATER = ROOT.enter("Water");
	private static final Item.Place A = Item.Place.file("lib", "a.frag");
	private static final Item.Place B = Item.Place.file("lib", "Water/b.frag");

	// A tap on a file of the level shown: the file changes, the level
	// does not, and the list stays where it is.
	@Test
	public void aFileOpenedFromTheLevelShownLeavesTheListAlone() {
		Aligned aligned = new Aligned();
		aligned.set(A);
		assertFalse(aligned.goes(B, ROOT, ROOT));
	}

	@Test
	public void aFileOpenedElsewhereGoesToItsLevelOnce() {
		Aligned aligned = new Aligned();
		aligned.set(A);
		assertTrue(aligned.goes(B, ROOT, WATER));
		assertFalse(aligned.goes(B, ROOT, WATER));
	}

	@Test
	public void theSameFileLeavesTheLevelWhereTheUserWent() {
		Aligned aligned = new Aligned();
		aligned.set(A);
		assertFalse(aligned.goes(A, ROOT, WATER));
	}
}
