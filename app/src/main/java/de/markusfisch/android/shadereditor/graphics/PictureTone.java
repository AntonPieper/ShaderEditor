package de.markusfisch.android.shadereditor.graphics;

import android.graphics.Bitmap;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

/** The dark ground that goes with a picture: its light, far down. */
public final class PictureTone {
	// Dark enough for white text of any size on it.
	private static final float LIGHTNESS = .17f;
	private static final float MOST_COLOUR = .36f;
	private static final int STEPS = 12;

	private PictureTone() {
	}

	/** Return the ground for picture, other where it has no colour. */
	@ColorInt
	public static int of(@Nullable Bitmap picture, @ColorInt int other) {
		return picture == null ? other : of(sample(picture), other);
	}

	@NonNull
	private static int[] sample(@NonNull Bitmap picture) {
		int[] pixels = new int[STEPS * STEPS];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = picture.getPixel(
					(i % STEPS * 2 + 1) * picture.getWidth() / (STEPS * 2),
					(i / STEPS * 2 + 1) * picture.getHeight() / (STEPS * 2));
		}
		return pixels;
	}

	// Each pixel counts by how much colour it has: a lamp on black gives its
	// own light, and grey gives none.
	@ColorInt
	static int of(@NonNull int[] pixels, @ColorInt int other) {
		float red = 0;
		float green = 0;
		float blue = 0;
		float all = 0;
		for (int pixel : pixels) {
			int r = pixel >> 16 & 255;
			int g = pixel >> 8 & 255;
			int b = pixel & 255;
			float weight = Math.max(r, Math.max(g, b)) -
					Math.min(r, Math.min(g, b));
			red += r * weight;
			green += g * weight;
			blue += b * weight;
			all += weight;
		}
		if (all < pixels.length * 4f) {
			return other;
		}
		float[] hsl = new float[3];
		ColorUtils.RGBToHSL(Math.round(red / all), Math.round(green / all),
				Math.round(blue / all), hsl);
		hsl[1] = Math.min(hsl[1], MOST_COLOUR);
		hsl[2] = LIGHTNESS;
		return ColorUtils.HSLToColor(hsl);
	}
}
