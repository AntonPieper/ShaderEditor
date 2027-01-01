package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// GL thread. Times the passes with the GPU's own timer while a host
// watches them or a wallpaper counts: a query around each draw of a pass,
// in about one frame of EVERY, read when it is answered, never waited for.
//
// Some devices have a timer that answers nonsense, so its values decide
// and no list of GPUs: the times are believed as long as most of the last
// ROUNDS measurements are usable, which is not disjoint, not zero for
// every pass, and together no longer than one and a half times the frames
// they are of. Until they are again there are no times, and after DOUBT_NS
// the timer is left alone, until somebody watches anew.
final class PassTimer {
	// A pass is timed again after this many frames.
	static final int EVERY = 10;
	// A pass's share of draws is counted over this many frames and this
	// long, about, at least: fps= draws a pass once a second or more often.
	static final int FRAMES = 120;
	static final long SPAN_NS = 1_990_000_000L;
	// The most of them, enough for the span at 500 Hz.
	private static final int KEPT = 1024;
	// Fewer do not say how often a pass is drawn, nor how long a frame is.
	static final int ENOUGH_FRAMES = 30;
	// The draws of a pass whose median is its time.
	static final int SAMPLES = 9;
	static final int ROUNDS = 10;
	// An answer later than this many frames never comes.
	static final int LATE = 120;
	// The clocks of a GPU may change for a second or two.
	static final long DOUBT_NS = 5_000_000_000L;

	// Costs that are none: drawn, but the GPU counted its work elsewhere,
	// and not known yet.
	static final long UNKNOWN = PassTimes.UNKNOWN;
	static final long PENDING = -2;

	// The queries of one frame, a pass of a loop with one for each turn.
	private static final class Round {
		final long frame;
		final List<Integer> passes = new ArrayList<>();
		final List<Integer> queries = new ArrayList<>();
		final long[] sums;
		int answered;

		Round(long frame, int passes) {
			this.frame = frame;
			sums = new long[passes];
		}
	}

	@NonNull
	private final GlDevice device;
	private final ArrayDeque<Integer> free = new ArrayDeque<>();
	private final ArrayDeque<Round> waiting = new ArrayDeque<>();
	// Those just answered; kept, as a wallpaper is timed for hours.
	private final List<Round> ready = new ArrayList<>();
	// Of the frame being drawn; null while none of its passes was timed.
	@Nullable
	private Round round;
	private boolean counting;
	private boolean running;
	// Whether the context was asked for a timer, and has none to believe.
	private boolean asked;
	private boolean refused;
	// Whether each of the last ROUNDS measurements was usable.
	private final ArrayDeque<Boolean> verdicts = new ArrayDeque<>();
	// Since when most of them are not, or NEVER.
	private static final long NEVER = Long.MIN_VALUE;
	private long doubtedSince = NEVER;
	private long now;
	// Counts on over everything, so that no answer is taken for another's.
	private long frame;

	// By pass: its last times, how many there ever were, and the frame it
	// is timed again in.
	@NonNull
	private long[][] samples = new long[0][];
	@NonNull
	private int[] taken = new int[0];
	@NonNull
	private long[] due = new long[0];
	// By frame counted, the last KEPT of them: which passes it drew and
	// when it began.
	private final boolean[][] drew = new boolean[KEPT][];
	private final long[] began = new long[KEPT];
	private int frames;
	// Whether the frame drew a pass that has no time yet.
	private boolean untimed;
	// Whether the frame came for the times of a picture that rests: to
	// time it anew would ask for more of them, without an end.
	private boolean owed;
	@Nullable
	private long[] costs;

	PassTimer(@NonNull GlDevice device) {
		this.device = device;
	}

	// Before the passes of a frame of a running picture are drawn. owed:
	// it comes for the times alone.
	void start(int passes, long now, boolean owed) {
		if (!isAvailable()) {
			return;
		}
		this.now = now;
		this.owed = owed;
		if (samples.length != passes) {
			restart();
			samples = new long[passes][SAMPLES];
			taken = new int[passes];
			due = new long[passes];
		}
		++frame;
		take();
		if (refused) {
			return;
		}
		untimed = false;
		int at = frames++ % KEPT;
		if (drew[at] == null || drew[at].length != passes) {
			drew[at] = new boolean[passes];
		}
		Arrays.fill(drew[at], false);
		began[at] = now;
		counting = true;
	}

	// Before a pass is drawn, in each turn of its loop.
	void begin(int pass) {
		if (!counting) {
			return;
		}
		drew[(frames - 1) % KEPT][pass] = true;
		untimed |= taken[pass] == 0;
		if (frame < due[pass] || owed && taken[pass] > 0 && !isDoubted()) {
			return;
		}
		if (round == null) {
			// Forgets what was disjoint before; it was so for these too.
			if (device.wasDisjoint() && !waiting.isEmpty()) {
				drop();
				judge(false);
				if (refused) {
					return;
				}
			}
			round = new Round(frame, samples.length);
		}
		var kept = free.poll();
		int query = kept != null ? kept : device.createQuery();
		if (query == 0) {
			refuse();
			return;
		}
		round.passes.add(pass);
		round.queries.add(query);
		device.beginTimer(query);
		running = true;
	}

	// After it was drawn.
	void end() {
		if (running) {
			device.endTimer();
			running = false;
		}
	}

	// After the passes of the frame.
	void finish() {
		counting = false;
		if (round != null) {
			for (int pass : round.passes) {
				due[pass] = frame + EVERY;
			}
			waiting.add(round);
			round = null;
		}
	}

	// Whether frames have to come for the times to be known, or for the
	// timer to be refused.
	boolean isWaiting() {
		return !refused && (!waiting.isEmpty() || untimed || isDoubted());
	}

	// The picture stands: its times stay, and the frames after it are
	// counted anew, as the time that it stood is no frame's.
	void pause() {
		drop();
		frames = 0;
		untimed = false;
		doubtedSince = NEVER;
	}

	// Other passes, or of other sizes, are drawn from now on.
	void restart() {
		pause();
		samples = new long[0][];
		costs = null;
	}

	// Nobody watches any more, or somebody else. Who watches next asks the
	// timer anew, also one that was refused.
	void stop() {
		if (!asked) {
			return;
		}
		release();
		asked = refused = false;
	}

	private void release() {
		restart();
		for (int query : free) {
			device.deleteQuery(query);
		}
		free.clear();
		verdicts.clear();
	}

	// After the context was lost with its queries.
	void discard() {
		waiting.clear();
		free.clear();
		round = null;
		restart();
		counting = running = false;
		asked = refused = false;
		verdicts.clear();
	}

	boolean isAvailable() {
		if (!asked) {
			asked = true;
			refused = !device.hasTimer();
		}
		return !refused;
	}

	// By pass, in nanoseconds a frame, UNKNOWN or PENDING; null while none
	// is known.
	@Nullable
	long[] costs() {
		if (frames >= ENOUGH_FRAMES ||
				frames > 0 && (costs == null || isPending(costs))) {
			var found = find();
			for (int pass = 0; costs != null && pass < found.length; ++pass) {
				if (found[pass] == PENDING) {
					found[pass] = costs[pass];
				}
			}
			costs = found;
		}
		return isDoubted() ? null : costs;
	}

	private static boolean isPending(@NonNull long[] costs) {
		for (long cost : costs) {
			if (cost == PENDING) {
				return true;
			}
		}
		return false;
	}

	// How many of the last frames a share is counted over.
	private int counted() {
		int counted = Math.min(frames, FRAMES);
		while (counted < Math.min(frames, KEPT) &&
				span(counted + 1) < SPAN_NS) {
			++counted;
		}
		return counted;
	}

	// From the beginning of the first of the last count frames to that of
	// the last.
	private long span(int count) {
		return count == 0 ? 0 : began[(frames - 1) % KEPT] -
				began[(frames - count) % KEPT];
	}

	// The median of a pass's draws times the share of frames that drew it.
	@NonNull
	private long[] find() {
		int counted = counted();
		var found = new long[samples.length];
		for (int pass = 0; pass < found.length; ++pass) {
			int draws = 0;
			for (int i = 0; i < counted; ++i) {
				draws += drew[(frames - 1 - i) % KEPT][pass] ? 1 : 0;
			}
			if (draws == 0) {
				// 0 is what did not run, not what is yet to come.
				found[pass] = counted == frames ? PENDING : 0;
				continue;
			} else if (taken[pass] == 0) {
				found[pass] = PENDING;
				continue;
			}
			var sorted = Arrays.copyOf(samples[pass],
					Math.min(taken[pass], SAMPLES));
			Arrays.sort(sorted);
			long median = sorted[sorted.length / 2];
			// It was drawn, so it took some time, whatever is said.
			found[pass] = median == 0 ? UNKNOWN
					: Math.max(1, median * draws / counted);
		}
		return found;
	}

	private void take() {
		ready.clear();
		while (!waiting.isEmpty() && isAnswered(waiting.peek())) {
			ready.add(waiting.poll());
		}
		if (!waiting.isEmpty() && frame - waiting.peek().frame > LATE) {
			refuse();
			return;
		}
		if (ready.isEmpty()) {
			return;
		}
		// Asked after they were read: it holds for all until now.
		if (device.wasDisjoint()) {
			drop();
			judge(false);
			return;
		}
		for (var round : ready) {
			judge(keep(round));
		}
	}

	private boolean isAnswered(@NonNull Round round) {
		for (; round.answered < round.queries.size(); ++round.answered) {
			int query = round.queries.get(round.answered);
			long nanos = device.takeTime(query);
			if (nanos < 0) {
				return false;
			}
			round.sums[round.passes.get(round.answered)] += nanos;
			free.add(query);
		}
		return true;
	}

	// Whether the times of round are plausible.
	private boolean keep(@NonNull Round round) {
		long sum = 0;
		for (long nanos : round.sums) {
			sum += nanos;
		}
		if (sum == 0) {
			return false;
		}
		for (int pass = 0; pass < samples.length; ++pass) {
			if (round.passes.contains(pass)) {
				samples[pass][taken[pass]++ % SAMPLES] = round.sums[pass];
			}
		}
		if (frames < ENOUGH_FRAMES) {
			return true;
		}
		sum = 0;
		for (long nanos : find()) {
			sum += Math.max(0, nanos);
		}
		int counted = counted();
		long mean = span(counted) / (counted - 1);
		return sum <= mean + mean / 2;
	}

	private void judge(boolean usable) {
		verdicts.add(usable);
		if (verdicts.size() > ROUNDS) {
			verdicts.poll();
		}
		if (!isDoubted()) {
			doubtedSince = NEVER;
		} else if (doubtedSince == NEVER) {
			doubtedSince = now;
		} else if (now - doubtedSince >= DOUBT_NS) {
			refuse();
		}
	}

	private boolean isDoubted() {
		int bad = 0;
		for (boolean usable : verdicts) {
			bad += usable ? 0 : 1;
		}
		return 2 * bad > verdicts.size();
	}

	private void refuse() {
		refused = true;
		counting = false;
		release();
	}

	// The queries under way go unread.
	private void drop() {
		if (round != null) {
			waiting.add(round);
			round = null;
		}
		for (var round : waiting) {
			for (int i = round.answered; i < round.queries.size(); ++i) {
				device.deleteQuery(round.queries.get(i));
			}
		}
		waiting.clear();
	}
}
