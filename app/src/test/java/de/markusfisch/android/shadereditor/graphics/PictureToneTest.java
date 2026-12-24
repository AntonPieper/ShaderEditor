package de.markusfisch.android.shadereditor.graphics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.core.graphics.ColorUtils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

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

	@Test
	public void whiteWordsAreReadOnEveryTone() {
		for (int hue = 0; hue < 360; hue += 10) {
			int color = ColorUtils.HSLToColor(new float[]{hue, 1f, .7f});
			int tone = PictureTone.of(new int[]{color}, OTHER);
			assertTrue("hue " + hue, ColorUtils.calculateContrast(0xffffffff,
					tone) >= 7);
		}
	}
}
