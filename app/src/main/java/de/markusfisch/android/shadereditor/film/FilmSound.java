package de.markusfisch.android.shadereditor.film;

import androidx.annotation.NonNull;

import java.util.ArrayDeque;
import java.util.Arrays;

// One thread. Puts what the loudspeaker was given where the film's picture
// is that was drawn when it was heard, as one sound without a gap: silence
// where the loudspeaker had none, as far as the picture is, so that the file
// need not wait for a sound that is turned on later or never.
final class FilmSound {
	/** Pairs of left and right, and where the loudspeaker has the first. */
	record Block(long place, @NonNull short[] pairs) {
	}

	interface Sink {
		void put(@NonNull short[] pairs);
	}

	// Further off, the loudspeaker had a gap or a jump, and so has the film.
	private static final int JUMP_MILLIS = 25;
	// Further off, one pair a block is said twice or left out: the clocks of
	// the picture and the loudspeaker go apart, and nobody hears that.
	private static final int LOOSE_MILLIS = 3;
	// What Android tells is heard is some ms off, now too early, now too
	// late: the middle of so many frames is where it is.
	private static final int FRAMES = 15;

	private final int rate;
	private final int jump;
	private final int loose;
	private final Sink sink;
	private final ArrayDeque<Block> early = new ArrayDeque<>();
	// By each of the last frames, the pair of the film at place 0 of the
	// loudspeaker.
	private final long[] zeros = new long[FRAMES];
	private int frames;
	// Where the loudspeaker has the end of what came last.
	private long given;
	// Whether the next block begins after a silence, exactly where it is.
	private boolean anew = true;
	// Of the frame before.
	private long heard = -1;
	private long written;

	FilmSound(int rate, @NonNull Sink sink) {
		this.rate = rate;
		this.sink = sink;
		jump = rate * JUMP_MILLIS / 1000;
		loose = rate * LOOSE_MILLIS / 1000;
	}

	// A frame nanos into the film was drawn when the pair at place was heard.
	void frame(long nanos, long place) {
		boolean stands = place == heard;
		heard = place;
		if (place >= given) {
			// All of it was heard: what comes is heard later than this.
			if (frames > 0) {
				addEarly();
			}
			frames = 0;
			anew = true;
			silence(pairs(nanos) - written);
			return;
		}
		if (stands) {
			// Not heard yet, by a loudspeaker that begins late: that says
			// nothing of where the pair is.
			return;
		}
		zeros[frames++ % FRAMES] = pairs(nanos) - place;
		if (frames >= FRAMES) {
			addEarly();
		}
	}

	private void addEarly() {
		while (!early.isEmpty()) {
			place(early.poll());
		}
	}

	void add(@NonNull Block block) {
		early.add(block);
		given = block.place + block.pairs.length / 2;
		if (frames >= FRAMES) {
			addEarly();
		}
	}

	private long zero() {
		long[] sorted = Arrays.copyOf(zeros, Math.min(frames, FRAMES));
		Arrays.sort(sorted);
		return sorted[sorted.length / 2];
	}

	private void place(@NonNull Block block) {
		int count = block.pairs.length / 2;
		long at = zero() + block.place;
		long late = at - written;
		if (anew || Math.abs(late) > jump) {
			// Not by one that lies before all of it.
			anew = late + count <= 0;
			silence(late);
			put(block.pairs, (int) Math.min(count, Math.max(0, -late)),
					count);
			return;
		}
		put(block.pairs, 0, late < -loose ? count - 1 : count);
		if (late > loose) {
			put(block.pairs, count - 1, count);
		}
	}

	// It is no shorter than the picture, whatever came; what was made ahead
	// may be in it still.
	void end(long nanos) {
		if (frames > 0) {
			addEarly();
		}
		silence(pairs(nanos) - written);
	}

	private long pairs(long nanos) {
		return Math.round(nanos / 1e9 * rate);
	}

	private void silence(long count) {
		while (count > 0) {
			int part = (int) Math.min(count, rate / 10);
			put(new short[2 * part], 0, part);
			count -= part;
		}
	}

	private void put(@NonNull short[] pairs, int from, int to) {
		if (to > from) {
			sink.put(Arrays.copyOfRange(pairs, 2 * from, 2 * to));
			written += to - from;
		}
	}
}
