package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ThumbnailCutTest {
	private static final float D = 1e-6f;

	// What the cut shows, in pixels of the source, has the picture's 4:5
	// whatever the source is: never squeezed, never outside it.
	private static void assertCut(int width, int height, float x, float y,
			float w, float h) {
		float[] cut = ThumbnailCut.of(width, height);
		assertEquals(x, cut[0], D);
		assertEquals(y, cut[1], D);
		assertEquals(w, cut[2], D);
		assertEquals(h, cut[3], D);
		assertEquals(0.8f, cut[2] * width / (cut[3] * height), 1e-4f);
	}

	@Test
	public void anUprightPhoneShowsTheMiddleOfItsHeight() {
		// 1080 x 2400: all the width, 1350 of the height.
		assertCut(1080, 2400, 0f, 525f / 2400f, 1f, 1350f / 2400f);
	}

	@Test
	public void aLandscapePhoneShowsTheMiddleOfItsWidth() {
		// 2400 x 1080: all the height, 864 of the width.
		assertCut(2400, 1080, (1f - 864f / 2400f) / 2f, 0f, 864f / 2400f, 1f);
	}

	@Test
	public void aSquareLosesAFifthOfItsWidth() {
		assertCut(500, 500, 0.1f, 0f, 0.8f, 1f);
	}

	@Test
	public void aPictureOfTheShapeIsShownWhole() {
		assertCut(288, 360, 0f, 0f, 1f, 1f);
	}

	@Test
	public void aSourceSmallerThanThePictureIsCutTheSameAndEnlarged() {
		assertCut(40, 100, 0f, 0.25f, 1f, 0.5f);
		assertCut(10, 10, 0.1f, 0f, 0.8f, 1f);
	}

	// As a view that fills its place with the stored picture: the middle
	// of the same cut, in the shape of the place.
	@Test
	public void aPlaceOfAnotherShapeShowsTheMiddleOfTheCut() {
		float[] all = ThumbnailCut.of(1080, 2400);
		assertArrayEquals(all, ThumbnailCut.of(1080, 2400, 400, 500), D);
		assertArrayEquals(all, ThumbnailCut.of(1080, 2400, 0, 0), D);
		float[] wide = ThumbnailCut.of(1080, 2400, 1000, 500);
		assertArrayEquals(new float[]{0f, (1f - 540f / 2400f) / 2f, 1f,
				540f / 2400f}, wide, 1e-4f);
		float[] high = ThumbnailCut.of(1080, 2400, 200, 500);
		assertArrayEquals(new float[]{.25f, all[1], .5f, all[3]}, high,
				1e-4f);
	}

	@Test
	public void aSourceWithoutSizeIsShownWhole() {
		assertArrayEquals(new float[]{0f, 0f, 1f, 1f},
				ThumbnailCut.of(0, 0), 0f);
	}

	@Test
	public void bothPicturesAreFourByFive() {
		assertEquals(360, ThumbnailCut.height(ThumbnailCut.WIDTH));
		assertEquals(720, ThumbnailCut.height(ThumbnailCut.SHARP_WIDTH));
	}
}
