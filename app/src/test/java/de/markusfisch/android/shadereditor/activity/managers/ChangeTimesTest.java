package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.TimeZone;

@RunWith(RobolectricTestRunner.class)
public class ChangeTimesTest {
	private static final long HOUR = 3_600_000L;
	// 2025-11-12 00:30 in Berlin, an hour ahead of UTC.
	private static final long NOW = 1_762_903_800_000L;
	private static final TimeZone BERLIN = TimeZone.getTimeZone("Europe/Berlin");

	@Test
	public void daysAreCountedByTheLocalCalendar() {
		assertEquals(0, ChangeTimes.daysBetween(NOW - HOUR / 4, NOW, BERLIN));
		assertEquals(1, ChangeTimes.daysBetween(NOW - HOUR, NOW, BERLIN));
		assertEquals(1, ChangeTimes.daysBetween(NOW - 24 * HOUR, NOW, BERLIN));
		assertEquals(2, ChangeTimes.daysBetween(NOW - 25 * HOUR, NOW, BERLIN));
	}

	// Short enough for a tile, and a clock that was ahead is today.
	@Test
	@Config(qualifiers = "en-rUS")
	public void theDayAsATileSaysIt() {
		TimeZone before = TimeZone.getDefault();
		TimeZone.setDefault(BERLIN);
		try {
			Context context = RuntimeEnvironment.getApplication();
			long day = 24 * HOUR;
			// Wednesday, the 12th of November 2025.
			assertEquals("Today", ChangeTimes.describe(context, NOW, NOW));
			assertEquals("Today", ChangeTimes.describe(context,
					NOW + 400 * day, NOW));
			assertEquals("Tue", ChangeTimes.describe(context, NOW - day, NOW));
			assertEquals("Thu", ChangeTimes.describe(context, NOW - 6 * day,
					NOW));
			assertEquals("Nov 5", ChangeTimes.describe(context, NOW - 7 * day,
					NOW));
			assertEquals("Nov 12, 2024", ChangeTimes.describe(context,
					NOW - 365 * day, NOW));
			assertNull(ChangeTimes.describe(context, 0, NOW));
		} finally {
			TimeZone.setDefault(before);
		}
	}
}
