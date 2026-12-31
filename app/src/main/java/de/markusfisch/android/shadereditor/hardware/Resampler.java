package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

// Pairs of left and right at one rate, out of those at another: each is
// the pairs around its place, weighed by a sinc in a window.
public final class Resampler {
	// Pairs on each side, more where the rate goes down.
	private static final int SIDE = 12;
	// The places between two pairs there are weights for; what lies between
	// them is blended.
	private static final int STEPS = 256;

	private final int from;
	private final int to;
	private final int side;
	private final float[] weights;
	private float[] held;
	private int count;
	// In held, the pair at or before the next one made, which is part / to
	// further.
	private int at;
	private long part;

	// The first pair made is the first added.
	public Resampler(int from, int to) {
		this.from = from;
		this.to = to;
		double cut = Math.min(1, to / (double) from);
		side = (int) Math.ceil(SIDE / cut);
		weights = new float[(STEPS + 1) * 2 * side];
		for (int step = 0; step <= STEPS; ++step) {
			var row = new double[2 * side];
			double sum = 0;
			for (int i = 0; i < row.length; ++i) {
				double x = i - side + 1 - step / (double) STEPS;
				double wave = Math.PI * cut * x;
				double window = Math.cos(Math.PI / 2 * x / side);
				row[i] = (x == 0 ? 1 : Math.sin(wave) / wave) *
						window * window;
				sum += row[i];
			}
			for (int i = 0; i < row.length; ++i) {
				weights[step * row.length + i] = (float) (row[i] / sum);
			}
		}
		count = at = side - 1;
		held = new float[2 * count];
	}

	public int from() {
		return from;
	}

	public void add(@NonNull float[] pairs, int first) {
		int more = pairs.length / 2 - first;
		int keep = Math.min(count, at - side + 1);
		count -= keep;
		at -= keep;
		var old = held;
		if (held.length < 2 * (count + more)) {
			held = new float[2 * (count + more)];
		}
		System.arraycopy(old, 2 * keep, held, 0, 2 * count);
		System.arraycopy(pairs, 2 * first, held, 2 * count, 2 * more);
		count += more;
	}

	// Writes up to most pairs into pairs, from the pair at first on, and
	// returns how many: as far as what was added goes.
	public int take(@NonNull float[] pairs, int first, int most) {
		int made = 0;
		for (; made < most && at + side < count; ++made) {
			double place = part * (double) STEPS / to;
			int row = (int) place * 2 * side;
			float blend = (float) (place - (int) place);
			float left = 0f;
			float right = 0f;
			for (int i = 0; i < 2 * side; ++i) {
				float weight = weights[row + i];
				weight += (weights[row + 2 * side + i] - weight) * blend;
				int pair = 2 * (at - side + 1 + i);
				left += weight * held[pair];
				right += weight * held[pair + 1];
			}
			pairs[2 * (first + made)] = Math.max(-1f, Math.min(1f, left));
			pairs[2 * (first + made) + 1] = Math.max(-1f,
					Math.min(1f, right));
			part += from;
			at += (int) (part / to);
			part %= to;
		}
		return made;
	}
}
