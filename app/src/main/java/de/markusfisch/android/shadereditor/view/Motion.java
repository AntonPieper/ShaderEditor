package de.markusfisch.android.shadereditor.view;

import android.provider.Settings;
import android.view.View;

import androidx.annotation.NonNull;

public final class Motion {
	private Motion() {
	}

	/** Whether the user lets things move. */
	public static boolean animates(@NonNull View view) {
		return Settings.Global.getFloat(view.getContext()
						.getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
	}
}
