package de.markusfisch.android.shadereditor.opengl;

// The picture a shader leaves, 4:5: the middle of the source, cut and
// never squeezed, whatever the source is: upright, landscape, square or
// smaller than the picture (that one is enlarged).
public final class ThumbnailCut {
	// How wide the release keeps it, in its database.
	public static final int WIDTH = 288;
	// How wide a project's is: sharp on a tile half the screen wide at
	// 420 dpi (540 px), and at twice WIDTH a tile of a third of the
	// screen decodes it to what it shows.
	public static final int SHARP_WIDTH = 576;

	private ThumbnailCut() {
	}

	static int height(int width) {
		return width * 5 / 4;
	}

	// The part of a source of width x height that the picture shows, in
	// 0..1 of the source: {left, bottom, width, height}.
	static float[] of(int width, int height) {
		if (width <= 0 || height <= 0) {
			return new float[]{0f, 0f, 1f, 1f};
		}
		// Compared by cross-multiplying, so that no rounding decides.
		boolean wider = (long) width * 5 > (long) height * 4;
		float w = wider ? (float) height * 4 / 5 / width : 1f;
		float h = wider ? 1f : (float) width * 5 / 4 / height;
		return new float[]{(1f - w) / 2f, (1f - h) / 2f, w, h};
	}

	// The middle of that picture where it fills a place of placeWidth x
	// placeHeight, as a view draws the stored one there.
	static float[] of(int width, int height, int placeWidth,
			int placeHeight) {
		float[] cut = of(width, height);
		if (placeWidth <= 0 || placeHeight <= 0) {
			return cut;
		}
		// How much wider the place is than the picture, for its height.
		float wider = (float) placeWidth * 5 / (placeHeight * 4f);
		float w = wider < 1f ? cut[2] * wider : cut[2];
		float h = wider > 1f ? cut[3] / wider : cut[3];
		return new float[]{(1f - w) / 2f, (1f - h) / 2f, w, h};
	}
}
