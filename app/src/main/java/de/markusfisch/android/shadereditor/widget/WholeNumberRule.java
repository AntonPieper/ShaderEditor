package de.markusfisch.android.shadereditor.widget;

import android.content.Context;

import androidx.annotation.NonNull;

import java.math.BigDecimal;

import de.markusfisch.android.shadereditor.R;

// A whole number from least to most. Of a frame-rate limit, file is what
// source writes and screen the most frames the screen shows, which the
// line says; 0 for none of either.
public record WholeNumberRule(int least, int most, int file, String source,
		int screen) implements NumberDialog.Rule {
	@NonNull
	@Override
	public NumberDialog.Reading read(@NonNull Context context,
			@NonNull String text) {
		String range = file > 0
				? context.getString(R.string.number_range_file, least, most,
						source, file)
				: context.getString(R.string.number_range, least, most);
		int number;
		try {
			var typed = new BigDecimal(text);
			if (typed.compareTo(BigDecimal.valueOf(least)) < 0 ||
					typed.compareTo(BigDecimal.valueOf(most)) > 0) {
				return new NumberDialog.Reading(null, range);
			}
			number = typed.intValueExact();
		} catch (NumberFormatException | ArithmeticException e) {
			return new NumberDialog.Reading(null, range);
		}
		return new NumberDialog.Reading(String.valueOf(number),
				screen > 0 && number > screen
						? context.getString(R.string.passes_limit_screen, screen)
						: range);
	}
}
