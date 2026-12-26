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
		float[] rows = new float[4];
		int count;

		// Is as far as other, with rows of its own.
		void follow(@NonNull Reader other) {
			of = other.of;
			epoch = other.epoch;
			seen = other.seen;
			last = other.last;
		}

		// The next rows are the first ones.
		void forget() {
			of = null;
		}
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
	// The same when skip() was called last.
	private final boolean[] skippedDown;
	private final float[] skippedAt;
	private final float[] newest;
	private long newestNanos;
	private long beforeNanos;
	private boolean told;
	// Whether skip() was called since.
	private boolean broken;
	private int newestTag;
	private boolean stays;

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
		skippedDown = new boolean[down.length];
		skippedAt = new float[at.length];
		newest = new float[stride];
	}

	void setMissing() {
		missing = true;
	}

	// It tells only what changed: its newest reading holds until the next.
	synchronized void setStays() {
		stays = true;
	}

	boolean isMissing() {
		return missing;
	}

	// A reading of a sensor; values it lacks are 0.
	synchronized void add(@NonNull float[] from, long nanos) {
		put(from, 0, nanos);
	}

	// What a finger does; its values in the order of Touch.AXES. A move
	// that changed none of them is left out, so all lists have the same rows.
	synchronized void add(int finger, int what, @NonNull float[] from,
			long nanos) {
		if (finger < 0 || finger >= FINGERS ||
				what != COMES && !down[finger] ||
				what == THERE && isAt(finger, from)) {
			return;
		}
		put(from, 4 * finger + what, nanos);
		down[finger] = what == COMES || what == THERE;
		System.arraycopy(from, 0, at, finger * stride, stride);
	}

	private boolean isAt(int finger, @NonNull float[] values) {
		for (int i = 0; i < stride; ++i) {
			if (at[finger * stride + i] != values[i]) {
				return false;
			}
		}
		return true;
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
	// again with its next frame, from the fingers that are down now, or the
	// reading that still holds.
	synchronized void skip() {
		int keep = stays ? Math.min(size, 1) : 0;
		if (keep > 0) {
			System.arraycopy(values, (size - 1) * stride, values, 0, stride);
			times[0] = times[size - 1];
			order[0] = order[size - 1];
		}
		size = keep;
		others = 0;
		System.arraycopy(down, 0, skippedDown, 0, down.length);
		System.arraycopy(at, 0, skippedAt, 0, at.length);
		broken = true;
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
		beforeNanos = told && !broken ? newestNanos : nanos;
		broken = false;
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
	// first. a and b are the two values in x and y, scaled by sx and sy.
	synchronized void newest(@NonNull Reader reader,
			@NonNull Snapshot snapshot, int a, int b, float sx, float sy) {
		reader.rows = rows(reader.rows, 1);
		reader.count = missing ? -1 : snapshot.told ? 1 : 0;
		float[] row = reader.rows;
		if (!snapshot.told) {
			Arrays.fill(row, 0);
			return;
		}
		row[0] = snapshot.newest[a] * sx;
		row[1] = snapshot.newest[b] * sy;
		row[2] = touches ? snapshot.tag : snapshot.newest[2];
		row[3] = (snapshot.newestNanos - snapshot.beforeNanos) / 1e9f;
	}

	// The readings since reader was given some, up to snapshot and at most
	// rows of them, the newest. begins: the file does, and nothing of it
	// remembers a finger. take: the frame draws them.
	synchronized void read(@NonNull Reader reader, @NonNull Snapshot snapshot,
			int most, int a, int b, float sx, float sy, boolean begins,
			boolean take) {
		boolean knew = !begins && reader.of == this;
		boolean goesOn = knew && reader.epoch == epoch;
		int room = Math.min(most, MOST + OTHERS);
		reader.rows = rows(reader.rows, room);
		int until = size;
		while (until > 0 && order[until - 1] >= snapshot.end) {
			--until;
		}
		int from = 0;
		while (goesOn && from < until && order[from] < reader.seen) {
			++from;
		}
		if (!knew) {
			// Of a sensor the newest reading alone.
			from = touches ? until : Math.max(0, until - 1);
		}
		// The rows by their places here, and before them the fingers as
		// they were, finger f as ~f: the ones that are gone, then the others.
		var chosen = new int[2 * FINGERS + until - from];
		int n = 0;
		var were = knew ? skippedDown : snapshot.down;
		var wereAt = knew ? skippedAt : snapshot.at;
		for (int f = 0; touches && !goesOn && !begins && f < FINGERS; ++f) {
			if (!were[f]) {
				chosen[n++] = ~f;
			}
		}
		int gone = n;
		for (int f = 0; touches && !goesOn && f < FINGERS; ++f) {
			if (were[f]) {
				chosen[n++] = ~f;
			}
		}
		for (int i = from; i < until; ++i) {
			chosen[n++] = i;
		}
		// Where there is not room, fingers that are gone go first, then
		// moves, then the oldest.
		int over = Math.max(0, n - room);
		int skipped = Math.min(over, gone);
		over -= skipped;
		int moves = 0;
		for (int i = from; touches && i < until; ++i) {
			moves += (tags[i] & 3) == THERE ? 1 : 0;
		}
		moves = Math.min(moves, over);
		over -= moves;
		long previous = goesOn ? reader.last : NONE;
		int count = 0;
		for (int i = skipped; i < n; ++i) {
			int at = chosen[i];
			if (at >= 0 && touches && (tags[at] & 3) == THERE && moves > 0) {
				--moves;
				continue;
			} else if (over > 0) {
				--over;
				continue;
			}
			int to = count++ * 4;
			if (at < 0) {
				boolean is = were[~at];
				reader.rows[to] = is ? wereAt[~at * stride + a] * sx : 0;
				reader.rows[to + 1] = is ? wereAt[~at * stride + b] * sy : 0;
				reader.rows[to + 2] = 4 * ~at + (is ? THERE : GONE);
				reader.rows[to + 3] = 0;
				continue;
			}
			reader.rows[to] = values[at * stride + a] * sx;
			reader.rows[to + 1] = values[at * stride + b] * sy;
			reader.rows[to + 2] = touches ? tags[at] : values[at * stride + 2];
			reader.rows[to + 3] = previous == NONE ? 0
					: (times[at] - previous) / 1e9f;
			previous = times[at];
		}
		reader.count = missing ? -1 : count;
		if (take) {
			reader.of = this;
			reader.epoch = epoch;
			reader.seen = snapshot.end;
			reader.last = previous;
		}
	}

	@NonNull
	private static float[] rows(@Nullable float[] rows, int count) {
		return rows != null && rows.length == count * 4 ? rows
				: new float[count * 4];
	}
}
