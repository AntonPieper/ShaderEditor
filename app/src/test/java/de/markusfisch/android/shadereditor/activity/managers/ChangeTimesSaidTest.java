package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Calendar;

// No age of no minutes: what was just written says so.
@RunWith(RobolectricTestRunner.class)
public class ChangeTimesSaidTest {
	@Test
	public void withinAMinuteIsJustNow() {
		// At noon, far from the calendar's other day.
		Calendar noon = Calendar.getInstance();
		noon.set(Calendar.HOUR_OF_DAY, 12);
		long now = noon.getTimeInMillis();
		var context = RuntimeEnvironment.getApplication();

		for (long then : new long[]{now, now - 59_000, now + 300_000}) {
			assertEquals("Just now",
					ChangeTimes.describe(context, then, now));
		}
		assertEquals("1 minute ago",
				ChangeTimes.describe(context, now - 60_000, now));
	}
}
