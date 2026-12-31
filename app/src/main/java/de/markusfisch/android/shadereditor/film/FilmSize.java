package de.markusfisch.android.shadereditor.film;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * How large a film of a picture is, and the middle of the picture that it
 * shows: all of it but for the few pixels at the sides that whole steps
 * of the encoder leave over, so that nothing is stretched.
 */
record FilmSize(int width, int height, int left, int bottom, int right,
		int top) {
	/** What an encoder takes. */
	interface Encoder {
		/** What each side is a multiple of, both even. */
		int stepX();

		int stepY();

		boolean takes(int width, int height);
	}

	private static final int LONGEST = 1920;
	// How much smaller the next try is, and what is no picture any more.
	private static final int STEP = 16;
	private static final int SMALLEST = 160;

	/** The largest the encoder takes; null where it takes none. */
	@Nullable
	static FilmSize of(int width, int height, @NonNull Encoder encoder) {
		int most = Math.max(width, height);
		for (int side = Math.min(most, LONGEST); side >= SMALLEST;
				side -= STEP) {
			double scale = (double) side / most;
			int w = down(width * scale, encoder.stepX());
			int h = down(height * scale, encoder.stepY());
			if (w > 0 && h > 0 && encoder.takes(w, h)) {
				return cut(width, height, w, h);
			}
		}
		return null;
	}

	private static int down(double pixels, int step) {
		return (int) (pixels + 1e-6) / step * step;
	}

	private static FilmSize cut(int width, int height, int w, int h) {
		double scale = Math.min((double) width / w, (double) height / h);
		int cutX = Math.min(width, (int) Math.round(w * scale));
		int cutY = Math.min(height, (int) Math.round(h * scale));
		int left = (width - cutX) / 2;
		int bottom = (height - cutY) / 2;
		return new FilmSize(w, h, left, bottom, left + cutX, bottom + cutY);
	}
}
