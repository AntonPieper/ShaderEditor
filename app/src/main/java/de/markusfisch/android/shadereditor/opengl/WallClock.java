package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.util.Calendar;

// The clock on the wall, and the calendar beside it. Any thread.
public interface WallClock {
	// What the calendar says; month is from 0.
	record Date(int year, int month, int day,
			int hour, int minute, int second) {
	}

	// UTC, since 1970.
	long millis();

	@NonNull
	default Date date(long millis) {
		var calendar = Calendar.getInstance();
		calendar.setTimeInMillis(millis);
		return new Date(calendar.get(Calendar.YEAR),
				calendar.get(Calendar.MONTH),
				calendar.get(Calendar.DAY_OF_MONTH),
				calendar.get(Calendar.HOUR_OF_DAY),
				calendar.get(Calendar.MINUTE),
				calendar.get(Calendar.SECOND));
	}
}
