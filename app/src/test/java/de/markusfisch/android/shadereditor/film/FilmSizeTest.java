package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FilmSizeTest {
	private record Fake(int step, long most) implements FilmSize.Encoder {
		@Override
		public int stepX() {
			return step;
		}

		@Override
		public int stepY() {
			return step;
		}

		@Override
		public boolean takes(int width, int height) {
			return (long) width * height <= most;
		}
	}

	private static final Fake ANY = new Fake(2, Long.MAX_VALUE);

	private static void assertKeepsItsShape(FilmSize size, int width,
			int height, int step) {
		assertNotNull(size);
		assertEquals(0, size.width() % step);
		assertEquals(0, size.height() % step);
		assertTrue(Math.max(size.width(), size.height()) <= 1920);
		int cutX = size.right() - size.left();
		int cutY = size.top() - size.bottom();
		assertTrue(size.left() >= 0 && size.right() <= width);
		assertTrue(size.bottom() >= 0 && size.top() <= height);
		// Both sides are made smaller alike, but for what rounding does.
		double x = (double) cutX / size.width();
		double y = (double) cutY / size.height();
		assertEquals(1, x / y, 1. / Math.min(cutX, cutY));
		// And nearly all of the picture is in it.
		assertTrue(width - cutX <= step * x + 1);
		assertTrue(height - cutY <= step * y + 1);
	}

	@Test
	public void aPictureThatFitsIsNotMadeLargerOrSmaller() {
		assertEquals(new FilmSize(1080, 1920, 0, 0, 1080, 1920),
				FilmSize.of(1080, 1920, ANY));
		assertEquals(new FilmSize(200, 300, 0, 0, 200, 300),
				FilmSize.of(200, 300, ANY));
	}

	@Test
	public void screensKeepTheirShape() {
		for (int[] screen : new int[][]{{1080, 2424}, {2424, 1080},
				{1440, 3120}, {1081, 1919}, {2560, 1600}, {1768, 2208},
				{644, 3840}}) {
			for (int step : new int[]{2, 8, 16}) {
				assertKeepsItsShape(FilmSize.of(screen[0], screen[1],
						new Fake(step, Long.MAX_VALUE)), screen[0],
						screen[1], step);
			}
		}
	}

	@Test
	public void itIsAsLargeAsTheEncoderTakes() {
		long most = 720 * 1280;
		FilmSize size = FilmSize.of(1080, 1920, new Fake(2, most));
		assertKeepsItsShape(size, 1080, 1920, 2);
		assertTrue(size.width() * size.height() > most * .95);
	}

	@Test
	public void noneWhereTheEncoderTakesNone() {
		assertNull(FilmSize.of(1080, 1920, new Fake(2, 100)));
		assertNull(FilmSize.of(0, 0, ANY));
		assertNull(FilmSize.of(1, 1920, ANY));
	}
}
