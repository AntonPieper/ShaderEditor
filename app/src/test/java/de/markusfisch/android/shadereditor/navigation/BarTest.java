package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BarTest {
	@Test
	public void aFolderThatCanBeChangedHasNew() {
		assertEquals(Listing.Bar.NEW, Listing.Bar.of(false, false, false));
	}

	@Test
	public void aReadOnlyFolderHasNewShader() {
		assertEquals(Listing.Bar.NEW_SHADER,
				Listing.Bar.of(false, false, true));
	}

	@Test
	public void aSingleFileKeepsOpenFolderFirst() {
		assertEquals(Listing.Bar.OPEN_FOLDER,
				Listing.Bar.of(true, false, false));
		// A single file that can no longer be opened still offers its
		// folder.
		assertEquals(Listing.Bar.OPEN_FOLDER,
				Listing.Bar.of(true, true, false));
	}

	@Test
	public void aLostFolderHasOpenOnly() {
		assertEquals(Listing.Bar.OPEN, Listing.Bar.of(false, true, false));
		// What says read-only is never asked of a lost folder, but it
		// would not make one.
		assertEquals(Listing.Bar.OPEN, Listing.Bar.of(false, true, true));
	}
}
