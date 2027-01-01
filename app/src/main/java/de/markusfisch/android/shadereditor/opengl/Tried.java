package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * What a shader reads to try it, in place of what is so: weather, null for
 * the one outside, the milliseconds the clock on the wall is moved by, and
 * whether the phone is locked.
 */
public record Tried(@Nullable Weather.Now weather, long moved,
		boolean locked) {
	public static final Tried NONE = new Tried(null, 0, false);

	/** NONE itself where nothing is tried. */
	@NonNull
	public static Tried of(@Nullable Weather.Now weather, long moved,
			boolean locked) {
		return weather == null && moved == 0 && !locked ? NONE
				: new Tried(weather, moved, locked);
	}
}
