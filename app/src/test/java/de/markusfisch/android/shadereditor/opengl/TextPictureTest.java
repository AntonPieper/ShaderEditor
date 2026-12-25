package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectPath;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TextPictureTest {
	private static final ProjectPath PATH =
			ProjectPath.parse("words.txt").value();

	private final Map<ProjectPath, String> problems = new HashMap<>();

	private DecodedImages.Image draw(String text) {
		return TextPicture.draw(PATH,
				text.getBytes(StandardCharsets.UTF_8), problems);
	}

	private static int channel(DecodedImages.Image image, int x, int y,
			int channel) {
		return image.rgba().get((y * image.width() + x) * 4 + channel) & 255;
	}

	private static int length(DecodedImages.Image image, int row) {
		int y = row * TextPicture.HIGH;
		return channel(image, 0, y, 1) << 8 | channel(image, 0, y, 2);
	}

	private static boolean inked(DecodedImages.Image image, int row) {
		for (int y = row * TextPicture.HIGH; y < (row + 1) * TextPicture.HIGH;
				++y) {
			for (int x = 0; x < image.width(); ++x) {
				if (channel(image, x, y, 0) > 127) {
					return true;
				}
			}
		}
		return false;
	}

	@Test
	public void linesAreThoseOfAnEditor() {
		assertEquals(List.of(""), TextPicture.lines(""));
		assertEquals(List.of("a"), TextPicture.lines("a\n"));
		assertEquals(List.of("a", "", "b"), TextPicture.lines("a\r\n\r\nb"));
		assertEquals(List.of("a", ""), TextPicture.lines("a\n\n"));
	}

	@Test
	public void aRowForEachLineAndOneForTheDigits() {
		var image = draw("Sand\n\nГрёße 中 عربي\n");
		assertEquals(4 * TextPicture.HIGH, image.height());
		assertTrue(length(image, 0) > 40);
		assertEquals(0, length(image, 1));
		assertTrue(length(image, 2) > length(image, 0));
		assertTrue(inked(image, 0));
		assertTrue(!inked(image, 1));
		assertTrue(inked(image, 2));
		assertTrue(inked(image, 3));
		// The longest line and its padding fit.
		assertTrue(image.width() >= length(image, 2) + 2 * TextPicture.PAD);
		assertTrue(problems.isEmpty());
	}

	// The first data row of a line is its bottom: a T has its bar on top.
	@Test
	public void rowsStandAsTexturesHaveThem() {
		var image = draw("T");
		int low = 0;
		int high = 0;
		for (int y = 0; y < TextPicture.HIGH; ++y) {
			int inked = 0;
			for (int x = 0; x < TextPicture.PAD + length(image, 0); ++x) {
				inked += channel(image, x, y, 0) > 127 ? 1 : 0;
			}
			if (y < TextPicture.HIGH / 2) {
				low = Math.max(low, inked);
			} else {
				high = Math.max(high, inked);
			}
		}
		assertTrue(high + " over " + low, high > 2 * low);
	}

	@Test
	public void anEmptyFileIsOneEmptyLine() {
		var image = draw("");
		assertEquals(2 * TextPicture.HIGH, image.height());
		assertEquals(0, length(image, 0));
	}

	@Test
	public void tooManyLinesAreSaid() {
		assertNull(draw("a\n".repeat(1000)));
		assertEquals("words.txt has 1000 lines, a text can have 63 as an " +
				"input", problems.get(PATH));
		problems.clear();
		assertEquals(4096, draw("a\n".repeat(TextPicture.MAX_LINES)).height());
	}

	@Test
	public void aVeryLongLineIsSaid() {
		assertNull(draw("short\n" + "W".repeat(100_000)));
		assertTrue(problems.get(PATH),
				problems.get(PATH).startsWith("Line 2 of words.txt is "));
	}

	@Test
	public void whatIsNotUtf8IsSaid() {
		assertNull(TextPicture.draw(PATH, new byte[]{(byte) 0xff}, problems));
		assertEquals("words.txt is not UTF-8 text", problems.get(PATH));
	}

	@Test
	public void distancesGrowFromTheEdge() {
		// Columns 2 to 4 of 8 are inked, in every row.
		var coverage = new byte[8 * 3];
		for (int y = 0; y < 3; ++y) {
			for (int x = 2; x < 5; ++x) {
				coverage[y * 8 + x] = -1;
			}
		}
		float[] far = TextPicture.distances(coverage, 8, 8, 3);
		assertEquals(2, far[8], 0);
		assertEquals(1, far[9], 0);
		assertEquals(-1, far[10], 0);
		assertEquals(-2, far[11], 0);
		assertEquals(3, far[15], 0);
	}
}
