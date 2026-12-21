package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

public class RotationVectorListenerTest {
	@Test
	public void quaternionKeepsAllFourNumbers() {
		float w = (float) Math.sqrt(1 - .01f - .04f - .09f);
		float[] quaternion = new float[4];
		RotationVectorListener.quaternion(
				new float[]{.1f, .2f, .3f, w}, quaternion);
		assertArrayEquals(new float[]{.1f, .2f, .3f, w}, quaternion, 0f);
	}

	@Test
	public void quaternionIgnoresTheErrorEstimateOfFive() {
		float[] quaternion = new float[4];
		RotationVectorListener.quaternion(
				new float[]{.1f, .2f, .3f, .9f, .5f}, quaternion);
		assertArrayEquals(new float[]{.1f, .2f, .3f, .9f}, quaternion, 0f);
	}

	@Test
	public void quaternionCompletesThreeNumbers() {
		float w = (float) Math.sqrt(1 - .01f - .04f - .09f);
		float[] quaternion = new float[4];
		RotationVectorListener.quaternion(
				new float[]{.1f, .2f, .3f}, quaternion);
		assertArrayEquals(new float[]{.1f, .2f, .3f, w}, quaternion, 1e-6f);
	}

	@Test
	public void quaternionOfAnOverlongVectorHasNoNegativeRoot() {
		float[] quaternion = new float[4];
		RotationVectorListener.quaternion(
				new float[]{.6f, .6f, .6f}, quaternion);
		assertArrayEquals(new float[]{.6f, .6f, .6f, 0f}, quaternion, 0f);
	}
}
