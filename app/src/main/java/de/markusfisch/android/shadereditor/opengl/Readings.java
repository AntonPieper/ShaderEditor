package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;

// The newest readings of one source, the touches or a sensor, which each
// file that asks reads at its own pace (SPEC 3.2.1). Any thread adds; the
// thread that draws takes a snapshot and reads up to it.
final class Readings {
	// Readings of a sensor, or moves of fingers, that are kept.
	static final int MOST = 256;
	// Presses and lifts, kept apart: those that every file read long ago
	// must take no room from the moves.
	static final int OTHERS = 64;
	static final int FINGERS = FrameInputs.MAX_POINTERS;
	// What a finger does, as a row says it: 4 * finger + what.
	static final int GONE = 0;
	static final int COMES = 1;
	static final int THERE = 2;
	static final int GOES = 3;
	private static final long NONE = Long.MIN_VALUE;

	// Up to where a frame reads, and the fingers that were down then.
	static final class Snapshot {
		private long end;
		private boolean[] down;
		private float[] at;
		private long newestNanos;
		private long beforeNanos;
		private float[] newest;
		private boolean told;
		private int tag;

		void set(@NonNull Snapshot from) {
			end = from.end;
			down = from.down;
			at = from.at;
			newest = from.newest;
			newestNanos = from.newestNanos;
			beforeNanos = from.beforeNanos;
			told = from.told;
			tag = from.tag;
		}
	}

	// Where one uniform of one file is, and the rows it was given last.
	static final class Reader {
		private Readings of;
		private int epoch;
		private long seen;
		private long last = NONE;
		private final float[] known = new float[FINGERS * 2];
		private int knows;
		float[] rows = new float[0];
		int count;
	}

	private final int stride;
	private final boolean touches;
	private final float[] values;
	private final long[] times;
	private final long[] order;
	// 4 * finger + what, of a touch.
	private final int[] tags;
	private int size;
	// How many of them are presses and lifts.
	private int others;
	private long end;
	private int epoch;
	private volatile boolean missing;
	private final boolean[] down;
	private final float[] at;
	private final float[] newest;
	private long newestNanos;
	private long beforeNanos;
	private boolean told;
	private int newestTag;

	Readings(int stride, boolean touches) {
		this.stride = stride;
		this.touches = touches;
		int room = touches ? MOST + OTHERS : MOST;
		values = new float[room * stride];
		times = new long[room];
		order = new long[room];
		tags = new int[room];
		down = new boolean[touches ? FINGERS : 0];
		at = new float[down.length * stride];
		newest = new float[stride];
	}

	void setMissing() {
		missing = true;
	}

	boolean isMissing() {
		return missing;
	}

	// A reading of a sensor; values it lacks are 0.
	synchronized void add(@NonNull float[] from, long nanos) {
		put(from, 0, nanos);
	}

	// What a finger does; its values in the order of Touch.AXES. A move
	// that changed nothing is left out when read, per the two values asked.
	synchronized void add(int finger, int what, @NonNull float[] from,
			long nanos) {
		if (finger < 0 || finger >= FINGERS ||
				what != COMES && !down[finger]) {
			return;
		}
		put(from, 4 * finger + what, nanos);
		down[finger] = what == COMES || what == THERE;
		System.arraycopy(from, 0, at, finger * stride, stride);
	}

	// Android says the fingers that are down were no touch; nanos is 0
	// where the host said no time.
	synchronized void cancel(long nanos) {
		nanos = nanos != 0 ? nanos : newestNanos;
		for (int i = 0; i < down.length; ++i) {
			if (down[i]) {
				var from = new float[stride];
				System.arraycopy(at, i * stride, from, 0, stride);
				add(i, GONE, from, nanos);
			}
		}
	}

	// What came until now is told to nobody: each file that asks begins
	// again with its next frame.
	synchronized void skip() {
		size = 0;
		others = 0;
		++epoch;
	}

	private void put(@NonNull float[] from, int tag, long nanos) {
		boolean other = touches && (tag & 3) != THERE;
		if (other ? others == OTHERS : size - others == MOST) {
			// The oldest of its kind goes.
			int drop = 0;
			while (touches && ((tags[drop] & 3) != THERE) != other) {
				++drop;
			}
			int after = size - drop - 1;
			System.arraycopy(values, (drop + 1) * stride, values,
					drop * stride, after * stride);
			System.arraycopy(times, drop + 1, times, drop, after);
			System.arraycopy(order, drop + 1, order, drop, after);
			System.arraycopy(tags, drop + 1, tags, drop, after);
			--size;
			others -= other ? 1 : 0;
		}
		others += other ? 1 : 0;
		int copied = Math.min(stride, from.length);
		for (int i = 0; i < stride; ++i) {
			values[size * stride + i] = i < copied ? from[i] : 0;
		}
		times[size] = nanos;
		order[size] = end++;
		tags[size] = tag;
		++size;
		beforeNanos = told ? newestNanos : nanos;
		System.arraycopy(values, (size - 1) * stride, newest, 0, stride);
		newestNanos = nanos;
		newestTag = tag;
		told = true;
	}

	synchronized void snapshot(@NonNull Snapshot into) {
		into.end = end;
		if (into.newest == null || into.newest.length != stride) {
			into.newest = new float[stride];
			into.down = new boolean[down.length];
			into.at = new float[at.length];
		}
		System.arraycopy(down, 0, into.down, 0, down.length);
		System.arraycopy(at, 0, into.at, 0, at.length);
		System.arraycopy(newest, 0, into.newest, 0, stride);
		into.newestNanos = newestNanos;
		into.beforeNanos = beforeNanos;
		into.told = told;
		into.tag = newestTag;
	}

	// The newest reading of a plain vec4: it stays, and is all 0 before the
	// first. a and b are the two values of a touch, scaled by sx and sy.
	synchronized void newest(@NonNull Reader reader,
			@NonNull Snapshot snapshot, int a, int b, float sx, float sy) {
		reader.rows = rows(reader.rows, 1);
		reader.count = missing ? -1 : snapshot.told ? 1 : 0;
		float[] row = reader.rows;
		if (!snapshot.told) {
			Arrays.fill(row, 0);
			return;
		}
		row[0] = snapshot.newest[touches ? a : 0] * sx;
		row[1] = snapshot.newest[touches ? b : 1] * sy;
		row[2] = touches ? snapshot.tag : snapshot.newest[2];
		row[3] = (snapshot.newestNanos - snapshot.beforeNanos) / 1e9f;
	}

	// The readings since reader was given some, up to snapshot and at most
	// rows of them, the newest. start: the file begins, and nothing of it
	// remembers a finger. take: the frame draws them.
	synchronized void read(@NonNull Reader reader, @NonNull Snapshot snapshot,
			int most, int a, int b, float sx, float sy, boolean start,
			boolean take) {
		boolean fresh = start || reader.of != this || reader.epoch != epoch;
		int room = Math.min(most, MOST + OTHERS);
		reader.rows = rows(reader.rows, room);
		var known = reader.known.clone();
		int knows = fresh ? 0 : reader.knows;
		long previous = fresh ? NONE : reader.last;
		int count = 0;
		if (fresh && touches) {
			// The fingers that are gone first, so that they are left out
			// first where there is not room.
			var rows = new float[2 * FINGERS * 4];
			int made = 0;
			for (int f = 0; !start && f < FINGERS; ++f) {
				if (!snapshot.down[f]) {
					rows[made * 4 + 2] = 4 * f + GONE;
					++made;
				}
			}
			for (int f = 0; f < FINGERS; ++f) {
				if (snapshot.down[f]) {
					float x = snapshot.at[f * stride + a];
					float y = snapshot.at[f * stride + b];
					rows[made * 4] = x * sx;
					rows[made * 4 + 1] = y * sy;
					rows[made * 4 + 2] = 4 * f + THERE;
					known[f * 2] = x;
					known[f * 2 + 1] = y;
					knows |= 1 << f;
					++made;
				}
			}
			count = Math.min(made, room);
			System.arraycopy(rows, (made - count) * 4, reader.rows, 0,
					count * 4);
		} else {
			int until = size;
			while (until > 0 && order[until - 1] >= snapshot.end) {
				--until;
			}
			int from = 0;
			if (fresh) {
				// A sensor: the newest reading alone.
				from = Math.max(0, until - 1);
			} else {
				while (from < until && order[from] < reader.seen) {
					++from;
				}
			}
			var chosen = new int[until - from];
			int n = 0;
			for (int i = from; i < until; ++i) {
				if (touches) {
					int f = tags[i] / 4;
					float x = values[i * stride + a];
					float y = values[i * stride + b];
					if ((tags[i] & 3) == THERE && (knows & 1 << f) != 0 &&
							known[f * 2] == x && known[f * 2 + 1] == y) {
						continue;
					}
					known[f * 2] = x;
					known[f * 2 + 1] = y;
					knows |= 1 << f;
				}
				chosen[n++] = i;
			}
			int over = Math.max(0, n - room);
			for (int i = 0; i < n; ++i) {
				int at = chosen[i];
				if (over > 0 && touches && (tags[at] & 3) == THERE) {
					chosen[i] = -1;
					--over;
				}
			}
			for (int i = 0; i < n; ++i) {
				int at = chosen[i];
				if (at < 0) {
					continue;
				} else if (over > 0) {
					--over;
					continue;
				}
				int to = count++ * 4;
				reader.rows[to] = values[at * stride + (touches ? a : 0)] *
						sx;
				reader.rows[to + 1] = values[at * stride +
						(touches ? b : 1)] * sy;
				reader.rows[to + 2] = touches ? tags[at]
						: values[at * stride + 2];
				reader.rows[to + 3] = previous == NONE ? 0
						: (times[at] - previous) / 1e9f;
				previous = times[at];
			}
		}
		reader.count = missing ? -1 : count;
		if (take) {
			reader.of = this;
			reader.epoch = epoch;
			reader.seen = snapshot.end;
			reader.last = previous;
			System.arraycopy(known, 0, reader.known, 0, known.length);
			reader.knows = knows;
		}
	}

	@NonNull
	private static float[] rows(@Nullable float[] rows, int count) {
		return rows != null && rows.length == count * 4 ? rows
				: new float[count * 4];
	}
}
