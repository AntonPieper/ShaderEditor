package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

import java.text.NumberFormat;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Ran;

/**
 * How a shader ran as the wallpaper, in two lines: "As wallpaper" over
 * "58 fps \u00b7 GPU 26% \u00b7 1 h 42 min in sight". What is not known is left
 * out. It is no word about the battery, which Android tells no app.
 */
public final class RanWords {
	private static final long MINUTE = 60_000_000_000L;
	/** Between two numbers of a line. */
	public static final String AND = "\u00a0\u00b7 ";

	private RanWords() {
	}

	/**
	 * Of file, by what each screen counted; own: whether the lock screen has
	 * a copy of its own. Null where it was not in sight for a minute. Two
	 * copies that run now and are alike are told as one.
	 */
	@Nullable
	public static CharSequence of(@NonNull Context context,
			@NonNull ProjectPath file, @NonNull Shown shown, boolean own,
			@NonNull List<Ran> atHome, @NonNull List<Ran> onLock) {
		Ran home = find(file, atHome);
		Ran lock = find(file, onLock);
		boolean locked = file.equals(shown.lock());
		boolean runsAtHome = file.equals(shown.home()) || locked && !own;
		boolean runsOnLock = locked && own;
		var words = new SpannableStringBuilder();
		if (!runsAtHome && !runsOnLock) {
			add(words, context, R.string.ran_before, seen(home == null ||
					lock != null && lock.at() > home.at() ? lock : home));
			return words.length() > 0 ? words : null;
		}
		home = seen(home);
		lock = seen(lock);
		if (!runsAtHome || !runsOnLock || home == null ||
				lock == null || home.isLike(lock)) {
			Ran ran = !runsOnLock ? home : !runsAtHome || home == null ? lock
					: lock == null ? home : home.plus(lock);
			add(words, context, file.equals(shown.onlyLocked())
					? R.string.the_lock_screen : R.string.ran_now, ran);
		} else {
			add(words, context, R.string.home_screen, home);
			add(words, context, R.string.the_lock_screen, lock);
		}
		return words.length() > 0 ? words : null;
	}

	@Nullable
	private static Ran find(@NonNull ProjectPath file,
			@NonNull List<Ran> all) {
		for (Ran ran : all) {
			if (file.equals(ran.origin())) {
				return ran;
			}
		}
		return null;
	}

	@Nullable
	private static Ran seen(@Nullable Ran ran) {
		return ran == null || ran.counts()[Ran.SEEN] < MINUTE ? null : ran;
	}

	private static void add(@NonNull SpannableStringBuilder words,
			@NonNull Context context, int title, @Nullable Ran ran) {
		if (ran == null) {
			return;
		}
		int from = words.append(words.length() > 0 ? "\n" : "").length();
		words.append(context.getString(title));
		words.setSpan(new TypefaceSpan("sans-serif-medium"), from,
				words.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		words.setSpan(new ForegroundColorSpan(MaterialColors.getColor(context,
						com.google.android.material.R.attr.colorOnSurface, 0)),
				from, words.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		words.append('\n');
		long limit = ran.counts()[Ran.LIMIT];
		if (ran.perSecond() >= 0) {
			String rate = atLeastOne(ran.perSecond(),
					NumberFormat.getIntegerInstance(), 1) + "\u00a0fps";
			words.append(limit > 0 ? context.getString(R.string.ran_at_most,
					rate, limit) : rate).append(AND);
		}
		if (ran.gpuShare() >= 0) {
			words.append("GPU\u00a0").append(atLeastOne(ran.gpuShare(),
					NumberFormat.getPercentInstance(), .01f)).append(AND);
		}
		long minutes = ran.counts()[Ran.SEEN] / MINUTE;
		String time = minutes < 60 ? "" : context.getString(
				R.string.ran_hours, minutes / 60);
		if (minutes % 60 > 0) {
			time += (time.isEmpty() ? "" : " ") + context.getString(
					R.string.ran_minutes, minutes % 60);
		}
		words.append(context.getString(R.string.ran_in_sight, time));
	}

	// A little is not nothing: "<1".
	@NonNull
	private static String atLeastOne(float value, @NonNull NumberFormat format,
			float one) {
		return value < one ? "<" + format.format(one) : format.format(value);
	}
}
