package de.markusfisch.android.shadereditor.graphics;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Decodes a stored shader picture (a PNG of 144 x 144 from before, a
 * lossy WebP of 288 x 360 now) no larger than the place that shows it
 * needs: a 40 dp row takes a quarter of the pixels of a full picture.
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

	/** The picture in bytes, at least wanted pixels wide, or null. */
	@Nullable
	public static Bitmap decode(@NonNull byte[] bytes, int wanted) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
		options.inJustDecodeBounds = false;
		options.inSampleSize = sample(options.outWidth, wanted);
		return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
	}
}
