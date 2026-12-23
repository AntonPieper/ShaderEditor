package de.markusfisch.android.shadereditor.widget;

import android.content.Context;

import androidx.annotation.NonNull;

import java.math.BigDecimal;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.tuning.TuningStep;

// A step of the tuning bar for a number of type.
record StepRule(Tuning.Type type) implements NumberDialog.Rule {
	@NonNull
	@Override
	public NumberDialog.Reading read(@NonNull Context context,
			@NonNull String text) {
		BigDecimal step = TuningStep.parse(text, type);
		return new NumberDialog.Reading(
				step != null ? step.toPlainString() : null,
				step != null || text.isEmpty()
						? ""
						: context.getString(type == Tuning.Type.FLOAT
								? R.string.number_above_zero
								: R.string.number_whole_above_zero));
	}
}
