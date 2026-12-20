package de.markusfisch.android.shadereditor.opengl;

// The picture a shader leaves: WIDTH x HEIGHT (4:5), the middle of the
// source, cut and never squeezed, whatever the source is: upright,
// landscape, square or smaller than the picture (that one is enlarged).
final class ThumbnailCut {
	static final int WIDTH = 288;
	static final int HEIGHT = 360;

	private ThumbnailCut() {
	}

	// The part of a source of width x height that the picture shows, in
	// 0..1 of the source: {left, bottom, width, height}.
	static float[] of(int width, int height) {
		if (width <= 0 || height <= 0) {
			return new float[]{0f, 0f, 1f, 1f};
		}
		// Compared by cross-multiplying, so that no rounding decides.
		boolean wider = (long) width * HEIGHT > (long) height * WIDTH;
		float w = wider ? (float) height * WIDTH / HEIGHT / width : 1f;
		float h = wider ? 1f : (float) width * HEIGHT / WIDTH / height;
		return new float[]{(1f - w) / 2f, (1f - h) / 2f, w, h};
	}
}
