package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.navigation.Level;

public class GoToFileTest {
	@Test
	public void theFirstAnswerIsToCome() {
		assertTrue(GoToFile.settling(false, false, 0, 0, 0));
	}

	@Test
	public void aFolderStillReadOrAPlaceNotKnownIsToCome() {
		assertTrue(GoToFile.settling(false, true, 1, 0, 0));
		assertTrue(GoToFile.settling(false, true, 0, 1, 0));
	}

	// The place of a rotation, row 1,100 of 1,110, is further down than the
	// 1,070 rows of an answer given while the last folders were read.
	@Test
	public void whatWasReadSinceTheAnswerShownIsToCome() {
		assertTrue(GoToFile.settling(false, true, 0, 0, 192));
	}

	@Test
	public void nothingIsToComeOnceEverythingWasAsked() {
		assertFalse(GoToFile.settling(false, true, 0, 0, 0));
	}

	@Test
	public void nothingIsToComeFromASearchStopped() {
		assertFalse(GoToFile.settling(true, false, 1, 1, 1));
	}

	@Test
	public void theWholePlaceIsOfferedOnlyForNothingFoundBelowTheRoot() {
		Level lib = Level.folder("abcd1234", "lib");
		assertTrue(GoToFile.offersWider(0, false, lib));
		assertFalse(GoToFile.offersWider(1, false, lib));
		assertFalse(GoToFile.offersWider(0, true, lib));
		assertFalse(GoToFile.offersWider(0, false, Level.root("abcd1234")));
		assertFalse(GoToFile.offersWider(0, false, Level.TOP));
	}
}
