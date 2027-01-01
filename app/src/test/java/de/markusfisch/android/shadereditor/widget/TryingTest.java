package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.app.Application;
import android.provider.Settings;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.ZonedDateTime;
import java.util.Set;
import java.util.TimeZone;

import de.markusfisch.android.shadereditor.opengl.Tried;

// Another hour of today, by the calendar of the phone.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class TryingTest {
	private static final String BERLIN = "Europe/Berlin";

	private final TimeZone before = TimeZone.getDefault();

	@After
	public void restoreTheZone() {
		TimeZone.setDefault(before);
	}

	// Where the clock on the wall is once the hour is moved from now to step.
	private static String moved(String now, int hour, int minute) {
		var at = ZonedDateTime.parse(now + "[" + BERLIN + "]");
		TimeZone.setDefault(TimeZone.getTimeZone(BERLIN));
		var tried = new Trying();
		tried.of("a");
		tried.setReads(Set.of("date"));
		long millis = at.toInstant().toEpochMilli();
		tried.setHour(hour * 12 + minute / 5, millis);
		assertEquals("whole minutes", 0, tried.now().moved() % 60000);
		return at.plusNanos(tried.now().moved() * 1000000L).toString();
	}

	@Test
	public void theHourIsOfTodayAndKeepsTheSeconds() {
		assertEquals("2027-01-01T19:30:42+01:00[Europe/Berlin]",
				moved("2027-01-01T05:11:42+01:00", 19, 30));
		assertEquals("2027-01-01T00:00:42+01:00[Europe/Berlin]",
				moved("2027-01-01T05:11:42+01:00", 0, 0));
	}

	@Test
	public void atBothEndsOfADayItStaysInThatDay() {
		assertEquals("2026-12-31T00:00:59+01:00[Europe/Berlin]",
				moved("2026-12-31T23:59:59+01:00", 0, 0));
		assertEquals("2027-01-01T23:55+01:00[Europe/Berlin]",
				moved("2027-01-01T00:00:00+01:00", 23, 55));
	}

	@Test
	public void onTheDaysTheClocksChangeItIsTheHourOfThatSide() {
		assertEquals("2027-03-28T12:00+02:00[Europe/Berlin]",
				moved("2027-03-28T01:00:00+01:00", 12, 0));
		assertEquals("2027-03-28T01:00+01:00[Europe/Berlin]",
				moved("2027-03-28T12:00:00+02:00", 1, 0));
		// There is no 2:30.
		assertEquals("2027-03-28T03:30+02:00[Europe/Berlin]",
				moved("2027-03-28T12:00:00+02:00", 2, 30));
		assertEquals("2027-10-31T12:00+01:00[Europe/Berlin]",
				moved("2027-10-31T01:00:00+02:00", 12, 0));
		assertEquals("2027-10-31T01:00+02:00[Europe/Berlin]",
				moved("2027-10-31T12:00:00+01:00", 1, 0));
	}

	@Test
	public void theHourGoesOnFromWhereItWasPut() {
		TimeZone.setDefault(TimeZone.getTimeZone(BERLIN));
		var tried = new Trying();
		assertEquals(Trying.NOW, tried.stepNow(0));
		long millis = ZonedDateTime.parse("2027-01-01T10:03:00+01:00")
				.toInstant().toEpochMilli();
		tried.setHour(23 * 12 + 6, millis);
		assertEquals(23 * 12 + 6, tried.stepNow(millis));
		assertEquals(23 * 12 + 7, tried.stepNow(millis + 300000));
		assertEquals("over midnight", 6,
				tried.stepNow(millis + 3600000));
		// One left out stays where the slider was put, so that a key can
		// go on below it.
		millis = ZonedDateTime.parse("2027-03-28T12:00:00+02:00")
				.toInstant().toEpochMilli();
		tried.setHour(2 * 12 + 11, millis);
		assertEquals(2 * 12 + 11, tried.stepNow(millis));
	}

	@Test
	public void aTimeIsWrittenAsThePhoneDoes() {
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
		var app = RuntimeEnvironment.getApplication();
		Settings.System.putString(app.getContentResolver(),
				Settings.System.TIME_12_24, "24");
		assertEquals("19:30", Trying.time(app, 19 * 12 + 6, 0));
		Settings.System.putString(app.getContentResolver(),
				Settings.System.TIME_12_24, "12");
		assertEquals("7:30 PM", Trying.time(app, 19 * 12 + 6, 0)
				.replace('\u202f', ' '));
	}

	@Test
	public void nowAndAnotherShaderEndIt() {
		var tried = new Trying();
		tried.of("a");
		tried.setReads(Set.of("date", "screenLocked"));
		tried.setHour(5, 86400000L / 2);
		tried.setHour(Trying.NOW, 0);
		assertSame(Tried.NONE, tried.now());
		tried.setHour(5, 86400000L / 2);
		tried.locked = true;
		tried.of("a");
		assertEquals(true, tried.isTried());
		tried.of("b");
		assertSame(Tried.NONE, tried.now());
	}
}
