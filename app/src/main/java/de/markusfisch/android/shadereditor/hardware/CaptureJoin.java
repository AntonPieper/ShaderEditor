package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

import java.util.Arrays;

// Joins windows of the newest samples, each taken a little later than the
// one before, into one stream. They are copies out of one buffer, so where
// two overlap they are equal byte for byte.
public final class CaptureJoin {
	// Fewer equal samples at the seam may be equal by chance.
	private static final int OVERLAP = 32;

	private final int window;
	// The last samples given out, the newest at the end.
	private final byte[] kept;

	public CaptureJoin(int window) {
		this.window = window;
		kept = new byte[2 * window];
		Arrays.fill(kept, (byte) 128);
	}

	// How many of the last samples of next are new; window if it does not
	// join, as after a longer pause. expected is how many the time since
	// the last window makes, which decides where more than one count
	// fits, as in silence or a steady tone.
	public int add(@NonNull byte[] next, int expected) {
		int most = window - OVERLAP;
		expected = Math.max(0, Math.min(most, expected));
		int added = window;
		for (int d = 0; d <= most; ++d) {
			if (expected + d <= most && joins(next, expected + d)) {
				added = expected + d;
				break;
			}
			if (d > 0 && expected - d >= 0 && joins(next, expected - d)) {
				added = expected - d;
				break;
			}
		}
		// The estimate of what is heard now may step back a little: a
		// window wholly inside what was given has nothing new.
		if (added == window) {
			for (int back = 1; back <= window; ++back) {
				if (equal(next, 0, window - back, window)) {
					return 0;
				}
			}
		}
		System.arraycopy(kept, added, kept, 0, kept.length - added);
		System.arraycopy(next, window - added, kept, kept.length - added,
				added);
		return added;
	}

	private boolean joins(byte[] next, int added) {
		return equal(next, 0, kept.length - (window - added), window - added);
	}

	private boolean equal(byte[] next, int from, int at, int count) {
		for (int i = 0; i < count; ++i) {
			if (next[from + i] != kept[at + i]) {
				return false;
			}
		}
		return true;
	}
}
