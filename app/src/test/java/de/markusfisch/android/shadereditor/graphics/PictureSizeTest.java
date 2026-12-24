package de.markusfisch.android.shadereditor.graphics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.app.Application;
import android.graphics.Bitmap;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class PictureSizeTest {
	private static byte[] picture(int width, int height) {
		Bitmap bitmap = Bitmap.createBitmap(width, height,
				Bitmap.Config.ARGB_8888);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		return out.toByteArray();
	}

	private static void assertDecoded(int width, int height, byte[] bytes,
			int wanted) {
		Bitmap bitmap = PictureSize.decode(bytes, wanted);
		assertEquals(width, bitmap.getWidth());
		assertEquals(height, bitmap.getHeight());
	}

	@Test
	public void aSharpPictureIsDecodedAsWideAsItsPlace() {
		byte[] sharp = picture(576, 720);
		assertDecoded(266, 333, sharp, 266);
		assertDecoded(288, 360, sharp, 288);
		assertDecoded(540, 675, sharp, 540);
		assertDecoded(105, 131, sharp, 105);
	}

	@Test
	public void anOldSmallPictureIsNeverEnlarged() {
		assertDecoded(144, 144, picture(144, 144), 266);
		assertDecoded(288, 360, picture(288, 360), 383);
		assertDecoded(288, 360, picture(288, 360), Integer.MAX_VALUE);
	}

	@Test
	public void aBrokenFileIsNoPicture() {
		assertNull(PictureSize.decode(new byte[]{1, 2, 3}, 266));
		assertNull(PictureSize.decode(new byte[0], 266));
	}
	@Test
	public void aRowTakesAQuarterOfThePixelsOfANewPicture() {
		// 40 dp at 3x is 120 px: 144 is the smallest that is enough.
		assertEquals(2, PictureSize.sample(288, 120));
		assertEquals(4, PictureSize.sample(288, 72));
	}

	@Test
	public void aTileDecodesWholeWhereAHalfWouldBeTooSmall() {
		assertEquals(1, PictureSize.sample(288, 220));
		assertEquals(1, PictureSize.sample(288, 288));
	}

	@Test
	public void anOldSquarePictureIsNotReducedBelowWhatIsShown() {
		assertEquals(1, PictureSize.sample(144, 120));
		assertEquals(2, PictureSize.sample(144, 72));
	}

	@Test
	public void aPictureSmallerThanWantedOrOfNoSizeIsDecodedWhole() {
		assertEquals(1, PictureSize.sample(100, 288));
		assertEquals(1, PictureSize.sample(0, 120));
		assertEquals(1, PictureSize.sample(288, 0));
	}
}
