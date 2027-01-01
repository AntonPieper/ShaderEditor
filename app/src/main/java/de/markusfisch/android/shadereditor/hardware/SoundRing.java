package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

import java.util.concurrent.atomic.AtomicIntegerArray;

// The newest samples of one source: one thread appends, any thread
// copies, and neither waits for the other.
public final class SoundRing {
	// Atomic, so that a copy's reads stay before the check that follows.
	private final AtomicIntegerArray ring;
	private final int size;
	private final int window;
	// Samples ever appended; the volatile write publishes the ones before.
	private volatile long written;
	// Of the newest window samples; the writer's.
	private long sum;

	// window is how many of the newest samples append() averages.
	public SoundRing(int capacity, int window) {
		size = Math.max(capacity, window + 1);
		ring = new AtomicIntegerArray(size);
		this.window = window;
	}

	public long written() {
		return written;
	}

	// Writer only. Returns the mean absolute value, 0 to 1, of the newest
	// window samples, or of all there are while they are fewer.
	public float append(@NonNull short[] block, int count) {
		long at = written;
		for (int i = 0; i < count; ++i) {
			if (at >= window) {
				sum -= Math.abs(ring.get((int) ((at - window) % size)));
			}
			ring.set((int) (at % size), block[i]);
			sum += Math.abs(block[i]);
			// One at a time: a copy knows which place is being written.
			written = ++at;
		}
		return at == 0 ? 0f : (float) sum / Math.min(at, window) / Short.MAX_VALUE;
	}

	// Writer only, for a source whose samples are pairs of left and right.
	void appendPairs(@NonNull short[] pairs) {
		long at = written;
		for (int i = 0; i < pairs.length; i += 2) {
			ring.set((int) (at++ % size),
					(pairs[i] & 0xffff) | (pairs[i + 1] << 16));
		}
		written = at;
	}

	// Any thread. The pairs before the place end, the newest last; 0 where
	// there are none yet. The ring has to be longer than a copy takes.
	void copy(long begin, long end, @NonNull float[] left,
			@NonNull float[] right) {
		for (int i = 0, n = left.length; i < n; ++i) {
			long at = end - n + i;
			int pair = at < Math.max(begin, 0) ? 0 : ring.get((int) (at % size));
			left[i] = (short) pair / 32768f;
			right[i] = (pair >> 16) / 32768f;
		}
	}

	public long newest(@NonNull float[] target) {
		return newest(target, Long.MAX_VALUE);
	}

	// Any thread. The newest target.length samples, -1 to 1, the newest
	// last; where there are fewer, 0 before them. Returns how many
	// samples had been appended when the copy was made, as if no more than
	// most were: that is no older than the ring holds.
	public long newest(@NonNull float[] target, long most) {
		int n = target.length;
		long end;
		do {
			end = Math.min(written, most);
			for (int i = 0; i < n; ++i) {
				long at = end - n + i;
				target[i] = at < 0 ? 0f
						: ring.get((int) (at % size)) / 32768f;
			}
			// The writer reached the oldest place copied: copy again.
		} while (written - end >= size - n);
		return end;
	}
}
