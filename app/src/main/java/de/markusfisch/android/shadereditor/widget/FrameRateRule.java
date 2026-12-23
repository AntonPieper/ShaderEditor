package de.markusfisch.android.shadereditor.widget;

import android.content.Context;

import androidx.annotation.NonNull;

import java.math.BigDecimal;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.HostDirective;

// A frame-rate limit: a whole number as fps= takes it, more or less than
// file says. file is what source writes, 0 for none; screen the most
// frames the screen shows.
record FrameRateRule(int file, String source, int screen)
		implements NumberDialog.Rule {
	@NonNull
	@Override
	public NumberDialog.Reading read(@NonNull Context context,
			@NonNull String text) {
		int fps = parse(text);
		String range = file > 0
				? context.getString(R.string.number_range_file, 1,
						HostDirective.MAX_FPS, source, file)
				: context.getString(R.string.number_range, 1,
						HostDirective.MAX_FPS);
		if (fps == 0) {
			return new NumberDialog.Reading(null, range);
		}
		return new NumberDialog.Reading(String.valueOf(fps),
				screen > 0 && fps > screen
						? context.getString(R.string.passes_limit_screen, screen)
						: range);
	}

	// The limit text says, 0 when it says none.
	static int parse(@NonNull String text) {
		try {
			var number = new BigDecimal(text.trim());
			return number.compareTo(BigDecimal.ONE) < 0 || number.compareTo(
					BigDecimal.valueOf(HostDirective.MAX_FPS)) > 0
					? 0
					: number.intValueExact();
		} catch (NumberFormatException | ArithmeticException e) {
			return 0;
		}
	}
}
