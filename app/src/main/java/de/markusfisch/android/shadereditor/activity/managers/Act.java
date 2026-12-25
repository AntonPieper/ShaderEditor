package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * One thing that can be done with what is open, as a list draws it: its
 * words, its sign, what it stands at now or null, whether it takes
 * something away, and what a tap does. What cannot be done is not in the
 * list.
 */
public record Act(@NonNull CharSequence title, @DrawableRes int icon,
		@Nullable CharSequence value, boolean danger,
		@NonNull Runnable run) {
	Act(@NonNull CharSequence title, @DrawableRes int icon,
			@NonNull Runnable run) {
		this(title, icon, null, false, run);
	}

	private static final Runnable NOTHING = () -> {
	};

	/** Equal for two that a list draws the same. */
	@NonNull
	Act look() {
		return new Act(title, icon, value, danger, NOTHING);
	}
}
