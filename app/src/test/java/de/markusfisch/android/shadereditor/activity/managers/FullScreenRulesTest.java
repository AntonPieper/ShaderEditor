package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.pm.ActivityInfo;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.HostDirective;

public class FullScreenRulesTest {
	private static final String ENDS = "Back ends full screen";
	private static final String SHOWS = "Back shows it";

	@Test
	public void itIsOfferedOnlyOverAPictureOfSomethingOpen() {
		assertTrue(FullScreenRules.offered(true, false));
		// A text with nothing running behind it, or a screen of its own.
		assertFalse(FullScreenRules.offered(false, false));
		assertFalse(FullScreenRules.offered(true, true));
	}

	@Test
	public void portraitIsUprightAndLandscapeEitherSide() {
		assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
				FullScreenRules.requested(
						HostDirective.Orientation.PORTRAIT));
		assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE,
				FullScreenRules.requested(
						HostDirective.Orientation.LANDSCAPE));
		assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
				FullScreenRules.requested(null));
	}

	@Test
	public void theLineSaysTheRateAndWhatBackDoes() {
		assertEquals("58 fps \u00b7 " + ENDS,
				FullScreenRules.line("58 fps", null, ENDS, SHOWS));
		// No rate is known yet, or the picture does not run.
		assertEquals(ENDS, FullScreenRules.line(null, null, ENDS, SHOWS));
		assertEquals("paused \u00b7 " + ENDS,
				FullScreenRules.line("paused", null, ENDS, SHOWS));
	}

	@Test
	public void whatFailedStandsInThePlaceOfTheRate() {
		assertEquals("1 error \u00b7 " + SHOWS,
				FullScreenRules.line("58 fps", "1 error", ENDS, SHOWS));
		assertEquals("2 errors \u00b7 " + SHOWS,
				FullScreenRules.line(null, "2 errors", ENDS, SHOWS));
	}
}
