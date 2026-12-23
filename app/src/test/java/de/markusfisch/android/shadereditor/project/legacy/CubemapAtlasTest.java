package de.markusfisch.android.shadereditor.project.legacy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class CubemapAtlasTest {
	@Test
	public void pinsEveryFaceToItsPlaceInTheStrip() {
		// Squares of the 2x3 atlas, left to right and top to bottom, and
		// the face the old upload made of each.
		int[][] squares = {{0, 0}, {1, 0}, {0, 1}, {1, 1}, {0, 2}, {1, 2}};
		String[] atlasFaces = {"-X", "-Z", "+Y", "-Y", "+Z", "+X"};
		String[] stripFaces = {"+X", "-X", "+Y", "-Y", "+Z", "-Z"};
		int side = 3;
		int width = side * 2;
		int height = side * 3;
		int[] atlas = pixels(width, height);
		int[] strip = CubemapAtlas.toStrip(atlas, width, height);
		assertNotNull(strip);
		assertEquals(side * 6 * side, strip.length);
		for (int square = 0; square < 6; ++square) {
			int face = indexOf(stripFaces, atlasFaces[square]);
			for (int y = 0; y < side; ++y) {
				for (int x = 0; x < side; ++x) {
					assertEquals(atlasFaces[square] + " " + x + "," + y,
							atlas[(squares[square][1] * side + y) * width +
									squares[square][0] * side + x],
							strip[y * side * 6 + face * side + x]);
				}
			}
		}
	}

	@Test
	public void rejectsSizesWhosePixelCountsOverflow() {
		// 65536 * 65536 wraps to 0 in int arithmetic.
		assertNull(CubemapAtlas.toStrip(new int[0], 65536, 65536));
		assertNull(CubemapAtlas.toStrip(new int[16], 4, Integer.MAX_VALUE));
		assertNull(CubemapAtlas.toStrip(new int[16], Integer.MAX_VALUE,
				Integer.MAX_VALUE));
		assertNull(CubemapAtlas.toStrip(new int[16], -4, -4));
	}

	@Test
	public void rejectsWhatIsNotSixSquareFaces() {
		// The old upload cut these unevenly, or read past their edge.
		assertNull(CubemapAtlas.toStrip(new int[7 * 10], 7, 10));
		assertNull(CubemapAtlas.toStrip(new int[9 * 9], 9, 9));
		assertNull(CubemapAtlas.toStrip(new int[3], 2, 3));
	}

	private static int[] pixels(int width, int height) {
		int[] pixels = new int[width * height];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = 0xff000000 | i;
		}
		return pixels;
	}

	private static int indexOf(String[] values, String value) {
		for (int i = 0; i < values.length; ++i) {
			if (values[i].equals(value)) {
				return i;
			}
		}
		return -1;
	}
}
