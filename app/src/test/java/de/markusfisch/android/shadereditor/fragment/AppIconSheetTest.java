package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AppIconSheetTest {
	// A cell is as wide as its widest name, so no name breaks in a word.
	@Test
	public void aWiderNameTakesFewerColumns() {
		assertEquals(4, AppIconSheet.columns(1000, 250));
		assertEquals(3, AppIconSheet.columns(1000, 300));
		assertEquals(1, AppIconSheet.columns(1000, 1200));
	}
}
