package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// GL thread. Times the passes with the GPU's own timer while a host
// watches them: a query around each draw of a pass, in about one frame of
// EVERY, read when the GPU answered and never waited for.
//
// Some devices have a timer that answers nonsense, so its values decide
// and no list of GPUs: the times are believed as long as most of the last
// ROUNDS measurements are usable, which is not disjoint, not zero for
// every pass, and together no longer than one and a half times the frames
// they are of. Once they are not, the timer is left alone in this context.
final class PassTimer {
	// A pass is timed again after this many frames.
	static final int EVERY = 10;
	// The frames a pass's share of draws is counted over.
	static final int FRAMES = 120;
	// Fewer do not say how often a pass is drawn, nor how long a frame is.
	static final int ENOUGH_FRAMES = 30;
	// The draws of a pass whose median is its time.
	static final int SAMPLES = 9;
	static final int ROUNDS = 10;
	// An answer later than this many frames never comes.
	static final int LATE = 120;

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
	// By frame counted, the last FRAMES of them: which passes it drew and
	// when it began.
	private final boolean[][] drew = new boolean[FRAMES][];
	private final long[] began = new long[FRAMES];
	private int frames;
	@Nullable
	private long[] costs;

	PassTimer(@NonNull GlDevice device) {
		this.device = device;
	}

	// Before the passes of a frame of a running picture are drawn.
	void start(int passes, long now) {
		if (!isAvailable()) {
			return;
		}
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
		int at = frames++ % FRAMES;
		drew[at] = new boolean[passes];
		began[at] = now;
		counting = true;
	}

	// Before a pass is drawn, in each turn of its loop.
	void begin(int pass) {
		if (!counting) {
			return;
		}
		drew[(frames - 1) % FRAMES][pass] = true;
		if (frame < due[pass]) {
			return;
		}
		if (round == null) {
			// Forgets what was disjoint before; it was so for these too.
			if (device.wasDisjoint()) {
				drop();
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

	// Whether a frame has to come for answers to be read.
	boolean isWaiting() {
		return !waiting.isEmpty();
	}

	// The picture stands: its times stay, and the frames after it are
	// counted anew, as the time that it stood is no frame's.
	void pause() {
		drop();
		frames = 0;
	}

	// Other passes, or of other sizes, are drawn from now on.
	void restart() {
		pause();
		samples = new long[0][];
		costs = null;
	}

	// Nobody watches any more.
	void stop() {
		if (samples.length == 0 && free.isEmpty() && waiting.isEmpty()) {
			return;
		}
		restart();
		for (int query : free) {
			device.deleteQuery(query);
		}
		free.clear();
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

	// By pass, in nanoseconds a frame; null while one is not known.
	@Nullable
	long[] costs() {
		if (frames >= ENOUGH_FRAMES || costs == null) {
			var found = find();
			if (found != null) {
				costs = found;
			}
		}
		return 2 * bad() > verdicts.size() ? null : costs;
	}

	// The median of a pass's draws times the share of frames that drew it.
	@Nullable
	private long[] find() {
		int counted = Math.min(frames, FRAMES);
		if (counted == 0) {
			return null;
		}
		var found = new long[samples.length];
		for (int pass = 0; pass < found.length; ++pass) {
			int draws = 0;
			for (int i = 0; i < counted; ++i) {
				draws += drew[i][pass] ? 1 : 0;
			}
			if (draws == 0) {
				continue;
			} else if (taken[pass] == 0) {
				return null;
			}
			var sorted = Arrays.copyOf(samples[pass],
					Math.min(taken[pass], SAMPLES));
			Arrays.sort(sorted);
			found[pass] = sorted[sorted.length / 2] * draws / counted;
		}
		return found;
	}

	private void take() {
		var ready = new ArrayList<Round>();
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
		var found = frames >= ENOUGH_FRAMES ? find() : null;
		if (found == null) {
			return true;
		}
		sum = 0;
		for (long nanos : found) {
			sum += nanos;
		}
		int counted = Math.min(frames, FRAMES);
		long mean = (began[(frames - 1) % FRAMES] -
				began[(frames - counted) % FRAMES]) / (counted - 1);
		return sum <= mean + mean / 2;
	}

	private void judge(boolean usable) {
		verdicts.add(usable);
		if (verdicts.size() > ROUNDS) {
			verdicts.poll();
		}
		if (2 * bad() > ROUNDS) {
			refuse();
		}
	}

	private int bad() {
		int bad = 0;
		for (boolean usable : verdicts) {
			bad += usable ? 0 : 1;
		}
		return bad;
	}

	private void refuse() {
		refused = true;
		counting = false;
		stop();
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
