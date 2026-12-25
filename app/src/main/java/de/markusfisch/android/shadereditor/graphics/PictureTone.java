package de.markusfisch.android.shadereditor.graphics;

import android.graphics.Bitmap;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

/** The dark ground that goes with a picture: its light, far down. */
public final class PictureTone {
	// Dark enough for white text of any size on it.
	private static final float LIGHTNESS = .2f;
	private static final float MOST_COLOUR = .36f;
	private static final int STEPS = 12;
	// Hues are counted by ten degrees, with three such steps to each side.
	private static final int HUES = 36;
	private static final int REACH = 3;
	// What the hue before has to hold of the strongest to stay.
	private static final float HOLDS = .75f;
	// The most one pixel counts towards there being a colour at all.
	private static final float MOST_OF_ONE = 96;

	private PictureTone() {
	}

	/** Return the ground for picture, other where it has no colour. */
	@ColorInt
	public static int of(@Nullable Bitmap picture, @ColorInt int other) {
		return of(picture, other, 0);
	}

	/**
	 * Like {@link #of(Bitmap, int)}, but keep the hue of the ground before,
	 * unless another is clearly stronger now; 0 is none.
	 */
	@ColorInt
	public static int of(@Nullable Bitmap picture, @ColorInt int other,
			@ColorInt int before) {
		return picture == null ? other : of(sample(picture), other, before);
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

	@ColorInt
	static int of(@NonNull int[] pixels, @ColorInt int other) {
		return of(pixels, other, 0);
	}

	// The ground is of the strongest hue alone: opposite ones would cancel
	// out to grey. Each pixel counts by how much colour it has: a lamp on
	// black gives its own light, and grey gives none.
	@ColorInt
	static int of(@NonNull int[] pixels, @ColorInt int other,
			@ColorInt int before) {
		float[] weights = new float[HUES];
		float[] shown = new float[HUES];
		float[][] colors = new float[HUES][3];
		float[] hsl = new float[3];
		for (int pixel : pixels) {
			int r = pixel >> 16 & 255;
			int g = pixel >> 8 & 255;
			int b = pixel & 255;
			float weight = Math.max(r, Math.max(g, b)) -
					Math.min(r, Math.min(g, b));
			int hue = hueOf(pixel, hsl);
			weights[hue] += weight;
			shown[hue] += Math.min(weight, MOST_OF_ONE);
			colors[hue][0] += r * weight;
			colors[hue][1] += g * weight;
			colors[hue][2] += b * weight;
		}
		int hue = 0;
		for (int i = 1; i < HUES; ++i) {
			if (around(weights, i) > around(weights, hue)) {
				hue = i;
			}
		}
		if (before != 0) {
			int held = hueOf(before, hsl);
			if (around(weights, held) >= around(weights, hue) * HOLDS) {
				hue = held;
			}
		}
		// Grain and specks have too little of any one hue.
		if (around(shown, hue) < pixels.length * 4f) {
			return other;
		}
		float all = around(weights, hue);
		float red = 0;
		float green = 0;
		float blue = 0;
		for (int d = -REACH; d <= REACH; ++d) {
			float[] color = colors[(hue + d + HUES) % HUES];
			red += color[0];
			green += color[1];
			blue += color[2];
		}
		ColorUtils.RGBToHSL(Math.round(red / all), Math.round(green / all),
				Math.round(blue / all), hsl);
		hsl[1] = Math.min(hsl[1], MOST_COLOUR);
		hsl[2] = LIGHTNESS;
		return ColorUtils.HSLToColor(hsl);
	}

	private static int hueOf(@ColorInt int color, @NonNull float[] hsl) {
		ColorUtils.colorToHSL(color, hsl);
		return Math.round(hsl[0] * HUES / 360) % HUES;
	}

	private static float around(@NonNull float[] weights, int hue) {
		float sum = 0;
		for (int d = -REACH; d <= REACH; ++d) {
			sum += weights[(hue + d + HUES) % HUES];
		}
		return sum;
	}
}
