package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

import java.util.List;

public class RotationVectorListenerTest {
	// Four numbers always, whatever the phone sends: Android 6 and some
	// phones send five, some sensors three.
	@Test
	public void theQuaternionHasFourNumbersWhateverTheSensorSends() {
		float s = (float) Math.sqrt(1 - .01f - .04f - .09f);
		for (var sent : List.of(
				new float[]{.1f, .2f, .3f, s},
				new float[]{.1f, .2f, .3f, s, .5f},
				new float[]{.1f, .2f, .3f})) {
			float[] quaternion = new float[4];
			RotationVectorListener.quaternion(sent, quaternion);
			assertArrayEquals(new float[]{.1f, .2f, .3f, s}, quaternion, 1e-6f);
		}
	}

	@Test
	public void aSlightlyOverlongVectorHasNoNegativeRoot() {
		float[] quaternion = new float[4];
		RotationVectorListener.quaternion(new float[]{.6f, .6f, .6f}, quaternion);
		assertArrayEquals(new float[]{.6f, .6f, .6f, 0f}, quaternion, 0f);
	}
}
