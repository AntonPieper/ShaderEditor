package de.markusfisch.android.shadereditor.project.legacy;

/**
 * The old cubemap layout: six square faces in two columns and three
 * rows, uploaded as the faces -X, -Z, +Y, -Y, +Z, +X. A project reads a
 * cubemap as one horizontal strip of six square faces in the order +X,
 * -X, +Y, -Y, +Z, -Z, rows from the top.
 */
public final class CubemapAtlas {
	// Strip position of each square, in the order the old upload read them.
	private static final int[] STRIP_FACE = {1, 5, 2, 3, 4, 0};

	private CubemapAtlas() {
	}

	/**
	 * Return the side length of the faces of an image of this size, or 0
	 * when it is not six square faces in two columns and three rows.
	 */
	public static int faceSize(int width, int height) {
		return width > 0 && width % 2 == 0 && width * 3L == height * 2L
				? width / 2
				: 0;
	}

	/**
	 * Repack the pixels of a stored image, row by row from the top, into
	 * the strip, pixel for pixel. Return null when the image has no such
	 * faces, has fewer pixels than its size, or makes a strip too large
	 * for an array.
	 */
	public static int[] toStrip(int[] pixels, int width, int height) {
		int side = faceSize(width, height);
		if (side < 1 || pixels.length < (long) width * height ||
				6L * side * side > Integer.MAX_VALUE) {
			return null;
		}
		int stripWidth = side * 6;
		int[] strip = new int[stripWidth * side];
		for (int i = 0; i < STRIP_FACE.length; ++i) {
			int x = i % 2 * side;
			int y = i / 2 * side;
			for (int row = 0; row < side; ++row) {
				System.arraycopy(pixels, (y + row) * width + x,
						strip, row * stripWidth + STRIP_FACE[i] * side, side);
			}
		}
		return strip;
	}
}
