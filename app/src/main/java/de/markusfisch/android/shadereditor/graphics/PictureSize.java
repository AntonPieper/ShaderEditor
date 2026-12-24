package de.markusfisch.android.shadereditor.graphics;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Decodes a stored shader picture (a PNG of 144 x 144 or a lossy WebP
 * of 288 x 360 from before, of 576 x 720 now) as wide as the place that
 * shows it, and never larger than it is stored: what a list holds of the
 * heap goes by its places, not by the file.
 */
public final class PictureSize {
	private PictureSize() {
	}

	/**
	 * The largest power of two that still leaves width at least wanted,
	 * as BitmapFactory.Options.inSampleSize wants it; 1 when it is
	 * smaller already.
	 */
	public static int sample(int width, int wanted) {
		int sample = 1;
		while (wanted > 0 && width / (sample * 2) >= wanted) {
			sample *= 2;
		}
		return sample;
	}

	/**
	 * The picture in bytes, wanted pixels wide or as it is where it is
	 * smaller, or null.
	 */
	@Nullable
	public static Bitmap decode(@NonNull byte[] bytes, int wanted) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
		options.inJustDecodeBounds = false;
		options.inSampleSize = sample(options.outWidth, wanted);
		int sampled = options.outWidth / options.inSampleSize;
		if (wanted > 0 && sampled > wanted) {
			// The rest of the way, which halving cannot go.
			options.inDensity = sampled;
			options.inTargetDensity = wanted;
		}
		Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
				options);
		if (bitmap != null) {
			// Its pixels are its size, on any screen.
			bitmap.setDensity(Bitmap.DENSITY_NONE);
		}
		return bitmap;
	}
}
