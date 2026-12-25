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

	// Two numbers of a texel of the table.
	private static int[] texel(DecodedImages.Image image, int i) {
		int x = i % image.width();
		int y = i / image.width();
		return new int[]{
				channel(image, x, y, 0) << 8 | channel(image, x, y, 1),
				channel(image, x, y, 2) << 8 | channel(image, x, y, 3)};
	}

	private static int length(DecodedImages.Image image, int line) {
		return texel(image, 2 + 2 * line)[0];
	}

	// The pixels inked of one row of a line, from its bottom.
	private static int inked(DecodedImages.Image image, int line, int row) {
		int[] from = texel(image, 1 + 2 * line);
		int inked = 0;
		for (int x = 0; x < length(image, line); ++x) {
			inked += channel(image, from[0] + x, from[1] + row, 0) > 127
					? 1 : 0;
		}
		return inked;
	}

	private static boolean inked(DecodedImages.Image image, int line) {
		for (int row = 0; row < TextPicture.HIGH; ++row) {
			if (inked(image, line, row) > 0) {
				return true;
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
	public void everyLineAndTheDigitsHaveAPlace() {
		var image = draw("Sand\n\nГрёße 中 عربي\n");
		assertEquals(3, texel(image, 0)[0]);
		assertTrue(length(image, 0) > 40);
		assertEquals(0, length(image, 1));
		assertTrue(length(image, 2) > length(image, 0));
		assertTrue(inked(image, 0));
		assertTrue(!inked(image, 1));
		assertTrue(inked(image, 2));
		// The digits, which the last entry is.
		int[] digits = texel(image, 7);
		assertTrue(digits[0] + 11 * texel(image, 0)[1] - TextPicture.PAD
				<= image.width());
		assertTrue(problems.isEmpty());
	}

	// The first data row of a line is its bottom: a T has its bar on top.
	@Test
	public void linesStandAsTexturesHaveThem() {
		var image = draw("T");
		int low = 0;
		int high = 0;
		for (int y = 0; y < TextPicture.HIGH; ++y) {
			if (y < TextPicture.HIGH / 2) {
				low = Math.max(low, inked(image, 0, y));
			} else {
				high = Math.max(high, inked(image, 0, y));
			}
		}
		assertTrue(high + " over " + low, high > 2 * low);
	}

	@Test
	public void anEmptyFileIsOneEmptyLine() {
		var image = draw("");
		assertEquals(1, texel(image, 0)[0]);
		assertEquals(0, length(image, 0));
	}

	@Test
	public void aThousandShortLinesFit() {
		var image = draw("Sand\n".repeat(1000));
		assertEquals(1000, texel(image, 0)[0]);
		assertTrue(inked(image, 999));
		assertTrue(image.height() <= TextPicture.MAX_HIGH);
		assertTrue(problems.isEmpty());
	}

	@Test
	public void moreThanFitIsSaid() {
		assertNull(draw("A line of some length here\n".repeat(1000)));
		assertEquals("words.txt has 1000 lines, which do not fit into a " +
				"picture of 2048x4096; split the file", problems.get(PATH));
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
	public void hugeFilesAreSaidNotDrawn() {
		assertNull(draw("\n".repeat(100_000)));
		assertTrue(problems.get(PATH).contains(" has 100000 lines"));
		problems.clear();
		assertNull(draw("WWWWWWWWWWWWWWWWWWWW\n".repeat(50_000)));
		assertTrue(problems.get(PATH).contains(" has 50000 lines"));
	}

	// Signs no font has a letter for, controls and marks alone.
	@Test
	public void oddTextsAreDrawn() {
		var image = draw("\uFEFF\tA\u0000\n\uD83D\uDE00\n\u200F\u0301\n   ");
		assertEquals(4, texel(image, 0)[0]);
		assertTrue(inked(image, 1));
		assertTrue(!inked(image, 3));
		assertTrue(length(image, 3) > 0);
		assertTrue(problems.isEmpty());
	}

	// An image keeps being an image, whatever it is called.
	@Test
	public void aPictureNamedAsTextIsAPicture() {
		var png = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
		var decoded = DecodedImages.decode(Map.of(PATH, png), 1 << 20);
		assertTrue(decoded.problems.containsKey(PATH) ||
				decoded.images.get(PATH).height() == 1);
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
