package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

// A reading that one thread publishes and another copies out whole.
public final class Sample {
	private final float[] values;

	public Sample(int size) {
		values = new float[size];
	}

	// Returns whether the reading is another than the one before.
	public synchronized boolean publish(@NonNull float[] source) {
		boolean changed = false;
		for (int i = 0; i < values.length; ++i) {
			changed |= source[i] != values[i];
			values[i] = source[i];
		}
		return changed;
	}

	public synchronized void read(@NonNull float[] target) {
		System.arraycopy(values, 0, target, 0, values.length);
	}
}
