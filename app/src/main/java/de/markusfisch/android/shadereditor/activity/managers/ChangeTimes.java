package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.text.format.DateUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Calendar;
import java.util.TimeZone;

import de.markusfisch.android.shadereditor.R;

/** How the app says when something was changed or written. */
public final class ChangeTimes {
	private static final long MINUTE = 60_000L;
	private static final long DAY = 86_400_000L;

	private ChangeTimes() {
	}

	/**
	 * How long ago then was: "just now" within a minute, and for a time
	 * that a clock set back puts ahead.
	 */
	@NonNull
	public static CharSequence ago(@NonNull Context context, long then,
			long now) {
		return now - then < MINUTE
				? context.getString(R.string.just_now)
				: DateUtils.getRelativeTimeSpanString(then, now,
						DateUtils.MINUTE_IN_MILLIS);
	}

	/**
	 * Today how long ago; yesterday; or the date,
	 * with the year only when it is not this one; null when not known.
	 */
	@Nullable
	public static String describe(@NonNull Context context, long changed, long now) {
		if (changed <= 0) {
			return null;
		}
		TimeZone zone = TimeZone.getDefault();
		long days = daysBetween(changed, now, zone);
		if (days == 0) {
			return ago(context, changed, now).toString();
		}
		if (days == 1) {
			return DateUtils.getRelativeTimeSpanString(
					changed, now, DateUtils.DAY_IN_MILLIS).toString();
		}
		Calendar then = Calendar.getInstance(zone);
		then.setTimeInMillis(changed);
		Calendar today = Calendar.getInstance(zone);
		today.setTimeInMillis(now);
		return DateUtils.formatDateTime(context, changed,
				DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH |
						(then.get(Calendar.YEAR) == today.get(Calendar.YEAR)
								? DateUtils.FORMAT_NO_YEAR
								: DateUtils.FORMAT_SHOW_YEAR));
	}

	/** Calendar days from then to now in the given zone. */
	static long daysBetween(long then, long now, @NonNull TimeZone zone) {
		return (now + zone.getOffset(now)) / DAY -
				(then + zone.getOffset(then)) / DAY;
	}
}
