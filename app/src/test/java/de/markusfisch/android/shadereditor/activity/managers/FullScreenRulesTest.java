package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FullScreenRulesTest {
	private static final String ENDS = "Back ends full screen";
	private static final String SHOWS = "Back shows it";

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
