package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ResamplerTest {
	private static float[] tone(int rate, int count, double hertz) {
		var pairs = new float[2 * count];
		for (int i = 0; i < count; ++i) {
			pairs[2 * i] = (float) (.5 * Math.sin(
					2 * Math.PI * hertz * i / rate));
			pairs[2 * i + 1] = -pairs[2 * i];
		}
		return pairs;
	}

	// Added and taken in pieces of any length.
	private static float[] run(int from, int to, float[] pairs) {
		var resampler = new Resampler(from, to);
		var made = new float[(int) (pairs.length * (long) to / from) + 100];
		int count = 0;
		for (int at = 0, size = 1; at < pairs.length / 2; at += size) {
			size = Math.min(size * 3 % 1153 + 1, pairs.length / 2 - at);
			resampler.add(java.util.Arrays.copyOfRange(pairs, 2 * at,
					2 * (at + size)), 0);
			int took;
			while ((took = resampler.take(made, count, 77)) > 0) {
				count += took;
			}
		}
		return java.util.Arrays.copyOf(made, 2 * count);
	}

	@Test
	public void aToneStaysTheTone() {
		int[][] rates = {{44100, 48000}, {48000, 44100}, {22050, 48000},
				{8000, 44100}, {96000, 48000}, {44100, 44100}};
		for (int[] rate : rates) {
			for (double hertz : new double[]{100, 1000, 3000}) {
				int count = rate[0] / 2;
				var made = run(rate[0], rate[1], tone(rate[0], count, hertz));
				var name = rate[0] + " to " + rate[1] + ", " + hertz;
				// All but what waits for the pairs after it.
				assertEquals(name, count * (double) rate[1] / rate[0],
						made.length / 2.0, 80);
				var right = tone(rate[1], made.length / 2, hertz);
				for (int i = 200; i < made.length; ++i) {
					assertEquals(name + " at " + i / 2, right[i], made[i],
							3e-3);
				}
			}
		}
	}

	@Test
	public void theSameRateChangesNothing() {
		var pairs = tone(48000, 5000, 440);
		var made = run(48000, 48000, pairs);
		assertTrue(made.length > 9900);
		for (int i = 0; i < made.length; ++i) {
			assertEquals(pairs[i], made[i], 1e-6);
		}
	}

	// What the lower rate cannot have does not come back as another tone.
	@Test
	public void whatIsTooHighIsLeftOut() {
		var made = run(96000, 48000, tone(96000, 48000, 40000));
		for (int i = 200; i < made.length; ++i) {
			assertEquals(0, made[i], 3e-3);
		}
	}
}
