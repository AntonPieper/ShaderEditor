package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

// Between a shader's samples and the ears: what is no number is silence,
// what is too slow to hear goes, and what is too loud gets quieter. Pairs
// of left and right, a block at a time.
final class SoundGuard {
	// -14 dB of full scale on average, about as loud as a mastered song.
	private static final float LOUDEST = .2f;
	private static final float MEMORY = .4f;
	// -9 dB over a moment, which a drum stays under and a mistake does not.
	private static final float LOUDEST_MOMENT = .35f;
	private static final float MOMENT = .03f;
	private final float rate;
	private final float pass;
	private final float[] in = new float[2];
	private final float[] out = new float[2];
	private float energy;
	private float moment;
	private float gain = 1f;

	SoundGuard(int rate) {
		this.rate = rate;
		// What is slower than 15 Hz only pushes the loudspeaker.
		pass = (float) (1 - 2 * Math.PI * 15 / rate);
	}

	void run(@NonNull float[] block) {
		float sum = 0f;
		for (int i = 0; i < block.length; ++i) {
			float x = Float.isNaN(block[i]) || Float.isInfinite(block[i])
					? 0f
					: Math.max(-1f, Math.min(1f, block[i]));
			int side = i & 1;
			float y = x - in[side] + pass * out[side];
			in[side] = x;
			out[side] = y;
			block[i] = y;
			sum += y * y;
		}
		float mean = sum / block.length;
		float seconds = block.length / 2 / rate;
		energy += (mean - energy) * (1 - (float) Math.exp(-seconds / MEMORY));
		moment += (mean - moment) * (1 - (float) Math.exp(-seconds / MOMENT));
		float goal = Math.min(1f, Math.min(limit(LOUDEST, energy),
				limit(LOUDEST_MOMENT, moment)));
		for (int i = 0; i < block.length; ++i) {
			float g = gain + (goal - gain) * (i / 2 + 1) / (block.length / 2);
			block[i] = Math.max(-1f, Math.min(1f, block[i] * g));
		}
		gain = goal;
	}

	private static float limit(float loudest, float energy) {
		return loudest / (float) Math.sqrt(Math.max(energy, 1e-9f));
	}
}
