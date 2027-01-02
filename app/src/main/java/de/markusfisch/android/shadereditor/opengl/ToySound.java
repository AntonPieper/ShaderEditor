package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

// What a sound channel of ShaderToy reads, made of the newest samples: how
// loud the 512 lowest of 1024 tones are, and the wave. Its player gives the
// texture what the AnalyserNode of the browser says and sets none of that
// node's numbers, so they are the defaults of the Web Audio API 1.1, 1.8:
// fftSize 2048, smoothingTimeConstant 0.8, minDecibels -100, maxDecibels
// -30, a Blackman window, both rows in steps of a byte.
final class ToySound {
	static final int WIDTH = 512;
	private static final int SIZE = SoundTexture.SIZE;
	private static final double SMOOTHING = .8;
	// The site smooths once a frame. By time it falls alike on a screen of
	// 120 frames a second and in a wallpaper of 20.
	private static final double FRAMES = 60;
	private static final int MIN_DECIBELS = -100;
	private static final int MAX_DECIBELS = -30;

	private final float[] window = new float[SIZE];
	private final float[] cos = new float[SIZE / 2];
	private final float[] sin = new float[SIZE / 2];
	private final float[] re = new float[SIZE];
	private final float[] im = new float[SIZE];
	private final double[] smooth = new double[WIDTH];

	ToySound() {
		for (int i = 0; i < SIZE; ++i) {
			double a = 2 * Math.PI * i / SIZE;
			window[i] = (float) (.42 - .5 * Math.cos(a) +
					.08 * Math.cos(2 * a));
			if (i < SIZE / 2) {
				cos[i] = (float) Math.cos(a);
				sin[i] = (float) -Math.sin(a);
			}
		}
	}

	// How much of the spectrum before stays when samples came since.
	static double kept(long samples, int rate) {
		return Math.pow(SMOOTHING, samples * FRAMES / rate);
	}

	// Takes the newest samples in; kept is 0 for the first.
	void hear(@NonNull float[] left, @NonNull float[] right, double kept) {
		for (int i = 0; i < SIZE; ++i) {
			int to = Integer.reverse(i) >>> Integer.numberOfLeadingZeros(
					SIZE - 1);
			re[to] = (left[i] + right[i]) / 2 * window[i];
			im[to] = 0;
		}
		transform();
		for (int i = 0; i < WIDTH; ++i) {
			smooth[i] = kept * smooth[i] +
					(1 - kept) * Math.hypot(re[i], im[i]) / SIZE;
		}
	}

	// How loud tone i is, 0 to 1.
	float tone(int i) {
		double decibels = 20 * Math.log10(smooth[i]);
		return step(255 * (decibels - MIN_DECIBELS) /
				(MAX_DECIBELS - MIN_DECIBELS));
	}

	// A sample from -1 to 1, as the wave has it, 0 to 1.
	static float wave(float sample) {
		return step(128 * (1 + sample));
	}

	private static float step(double value) {
		return (float) (Math.max(0, Math.min(255, Math.floor(value))) / 255);
	}

	// The fast Fourier transform of re and im, whose places are reversed.
	private void transform() {
		for (int half = 1; half < SIZE; half *= 2) {
			int turn = SIZE / 2 / half;
			for (int from = 0; from < SIZE; from += 2 * half) {
				for (int i = 0; i < half; ++i) {
					int a = from + i;
					int b = a + half;
					float c = cos[i * turn];
					float s = sin[i * turn];
					float x = re[b] * c - im[b] * s;
					float y = re[b] * s + im[b] * c;
					re[b] = re[a] - x;
					im[b] = im[a] - y;
					re[a] += x;
					im[a] += y;
				}
			}
		}
	}
}
