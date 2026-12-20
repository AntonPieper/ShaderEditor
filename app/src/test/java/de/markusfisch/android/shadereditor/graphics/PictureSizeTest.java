package de.markusfisch.android.shadereditor.graphics;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PictureSizeTest {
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
