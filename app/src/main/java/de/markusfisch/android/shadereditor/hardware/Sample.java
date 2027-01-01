package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

// A reading that one thread publishes and another copies out whole.
public final class Sample {
	private final float[] values;

	public Sample(int size) {
		values = new float[size];
	}

	// Whether the first n numbers are there and are numbers: some sensors
	// send fewer than they should, or NaN before they are ready.
	public static boolean usable(@NonNull float[] source, int n) {
		if (source.length < n) {
			return false;
		}
		for (int i = 0; i < n; ++i) {
			if (!Float.isFinite(source[i])) {
				return false;
			}
		}
		return true;
	}

	// Returns whether the reading is another than the one before. One
	// that is not usable is no reading.
	public synchronized boolean publish(@NonNull float[] source) {
		if (!usable(source, values.length)) {
			return false;
		}
		boolean changed = false;
		for (int i = 0; i < values.length; ++i) {
			changed |= source[i] != values[i];
			values[i] = source[i];
		}
		return changed;
	}

	@NonNull
	synchronized float[] copy() {
		return values.clone();
	}

	public synchronized void read(@NonNull float[] target) {
		System.arraycopy(values, 0, target, 0, values.length);
	}
}
