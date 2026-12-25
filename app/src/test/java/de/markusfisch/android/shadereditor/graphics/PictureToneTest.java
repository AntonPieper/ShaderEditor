package de.markusfisch.android.shadereditor.graphics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Color;

import androidx.core.graphics.ColorUtils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Random;

@RunWith(RobolectricTestRunner.class)
public class PictureToneTest {
	private static final int OTHER = 0xff123456;

	@Test
	public void withoutAPictureOrAColourItIsTheOther() {
		assertEquals(OTHER, PictureTone.of((android.graphics.Bitmap) null,
				OTHER));
		assertEquals(OTHER, PictureTone.of(new int[]{0xff000000, 0xffffffff,
				0xff808080}, OTHER));
	}

	@Test
	public void aLampOnBlackGivesItsLight() {
		int[] night = new int[100];
		java.util.Arrays.fill(night, 0xff000000);
		for (int i = 0; i < 10; ++i) {
			night[i] = 0xffffa000;
		}
		float[] hsl = new float[3];
		ColorUtils.colorToHSL(PictureTone.of(night, OTHER), hsl);
		assertEquals(38, hsl[0], 3);
	}

	// What a new shader draws: red to the right, green upwards, blue half.
	@Test
	public void aGradientOfAllColoursGivesOneOfThem() {
		int[] pixels = new int[144];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = Color.rgb(i % 12 * 23, 255 - i / 12 * 23, 128);
		}
		assertTrue(hsl(PictureTone.of(pixels, OTHER))[1] > .25f);
	}

	@Test
	public void redIsOneHueOnBothSidesOfTheCircle() {
		int[] pixels = new int[100];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = of(i < 30 ? 352 : i < 60 ? 8 : 220);
		}
		float hue = hsl(PictureTone.of(pixels, OTHER))[0];
		assertTrue("hue " + hue, hue < 3 || hue > 357);
	}

	@Test
	public void grainInAGreyPictureColoursNothing() {
		Random random = new Random(1);
		int[] pixels = new int[144];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = Color.rgb(120 + random.nextInt(17),
					120 + random.nextInt(17), 120 + random.nextInt(17));
		}
		assertEquals(OTHER, PictureTone.of(pixels, OTHER));
		pixels[7] = of(0);
		pixels[90] = of(0);
		assertEquals(OTHER, PictureTone.of(pixels, OTHER));
	}

	@Test
	public void ofTwoEqualHuesOneIsTaken() {
		float[] tone = hsl(PictureTone.of(halves(50), OTHER));
		assertEquals(0, tone[0], 2);
		assertTrue(tone[1] > .3f);
	}

	@Test
	public void theHueBeforeStaysUntilAnotherIsClearlyStronger() {
		int blue = PictureTone.of(new int[]{of(240)}, OTHER);
		assertEquals(240, hsl(PictureTone.of(halves(55), OTHER, blue))[0], 2);
		assertEquals(0, hsl(PictureTone.of(halves(80), OTHER, blue))[0], 2);
	}

	@Test
	public void whiteWordsAreReadOnEveryTone() {
		for (int hue = 0; hue < 360; ++hue) {
			int color = ColorUtils.HSLToColor(new float[]{hue, 1f, .7f});
			int tone = PictureTone.of(new int[]{color}, OTHER);
			assertTrue("hue " + hue, ColorUtils.calculateContrast(0xffffffff,
					tone) >= 7);
		}
	}

	// Red and blue, reds of the hundred first.
	private static int[] halves(int reds) {
		int[] pixels = new int[100];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = of(i < reds ? 0 : 240);
		}
		return pixels;
	}

	private static int of(int hue) {
		return ColorUtils.HSLToColor(new float[]{hue, 1f, .5f});
	}

	private static float[] hsl(int color) {
		float[] hsl = new float[3];
		ColorUtils.colorToHSL(color, hsl);
		return hsl;
	}
}
