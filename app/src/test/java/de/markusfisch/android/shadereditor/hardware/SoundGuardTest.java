package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// The guard is for ears: samples in, samples out.
public class SoundGuardTest {
	private static final int RATE = 48000;
	private static final int BLOCK = SoundPlayer.BLOCK;

	private interface Wave {
		double at(int sample);
	}

	private static float[] run(Wave wave, int samples) {
		var guard = new SoundGuard(RATE);
		var out = new float[samples / BLOCK * BLOCK];
		var block = new float[2 * BLOCK];
		for (int at = 0; at < out.length; at += BLOCK) {
			for (int i = 0; i < block.length; ++i) {
				block[i] = (float) wave.at(at + i / 2);
			}
			guard.run(block);
			for (int i = 0; i < BLOCK; ++i) {
				assertEquals(block[2 * i], block[2 * i + 1], 0f);
				out[at + i] = block[2 * i];
			}
		}
		return out;
	}

	private static double decibels(float[] samples, double from, double to) {
		double sum = 0;
		int first = (int) (from * RATE);
		int last = (int) (to * RATE);
		for (int i = first; i < last; ++i) {
			sum += samples[i] * samples[i];
		}
		return 10 * Math.log10(sum / (last - first));
	}

	// lib/sound.glsl's noise.
	private static double noise(int n) {
		int h = n * 747796405 + (int) 2891336453L;
		h = ((h >>> ((h >>> 28) + 4)) ^ h) * 277803737;
		return (((h >>> 22) ^ h) >>> 8) / 8388608.0 - 1;
	}

	// What the proof measured: noise ten times too loud is -3 dB at first,
	// then -7, then -12.
	@Test
	public void noiseTenTimesTooLoudGetsQuieterAtOnceAndThenMoreSo() {
		var out = run(n -> 10 * noise(n), RATE);
		assertEquals(-3, decibels(out, 0, .025), 1);
		assertEquals(-7, decibels(out, .025, .05), 1);
		assertEquals(-12, decibels(out, .1, .99), 1);
	}

	@Test
	public void fromSilenceToFullNothingIsAboveFullAndItEndsAt14() {
		var out = run(n -> n < RATE / 2 ? 0 : n / 100 % 2 * 2 - 1, 3 * RATE);
		for (int i = 0; i < RATE / 2 / BLOCK * BLOCK; ++i) {
			assertEquals(0f, out[i], 0f);
		}
		for (float sample : out) {
			assertTrue(Math.abs(sample) <= 1f);
		}
		assertEquals(-14, decibels(out, 2.5, 2.9), .5);
	}

	@Test
	public void whatIsNoNumberIsSilenceAndWhatFollowsIsHeard() {
		for (double none : new double[]{Double.NaN, Double.POSITIVE_INFINITY,
				Double.NEGATIVE_INFINITY}) {
			var out = run(n -> n < RATE / 2 ? none : .2 * Math.sin(
					2 * Math.PI * 440 * n / RATE), RATE);
			assertEquals(0f, out[1000], 0f);
			assertEquals(20 * Math.log10(.2 / Math.sqrt(2)),
					decibels(out, .6, .9), .1);
		}
	}

	@Test
	public void aConstantIsSilentAfterAMoment() {
		var out = run(n -> .9, RATE);
		assertTrue(decibels(out, .1, .2) < -40);
		assertTrue(decibels(out, .5, .9) < -100);
	}

	@Test
	public void whatIsNotTooLoudStaysAsItIs() {
		var out = run(n -> .25 * Math.sin(2 * Math.PI * 440 * n / RATE), RATE);
		assertEquals(.25, max(out, RATE / 2), .002);
	}

	private static double max(float[] samples, int from) {
		double max = 0;
		for (int i = from; i < samples.length; ++i) {
			max = Math.max(max, Math.abs(samples[i]));
		}
		return max;
	}
}
