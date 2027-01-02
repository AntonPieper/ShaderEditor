package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLongArray;

// What a shader's sound is heard through: its maker makes blocks of BLOCK
// pairs of left and right where next() says there is room, a thread here
// writes them to the loudspeaker, and the picture asks which sample is
// heard now. Unheard, the picture's time is the loudspeaker. Nobody waits
// for a time: the maker waits for room, the writer for the loudspeaker
// or the picture's time, the picture for nothing.
public final class SoundPlayer {
	public static final int BLOCK = 256;
	// What next() returns instead of a sample.
	public static final long WOKEN = -1;
	public static final long ENDED = -2;
	// About 10 ms.
	private static final float FADE = 2 * BLOCK;
	// How many blocks are made before they are due: at first, and at most
	// after gaps. Unheard, as many are due before a picture shows them.
	private static final int LEAD = 2;
	private static final int MOST_LEAD = 16;
	private static final int UNHEARD = 4;
	// The blocks in the ring, over half a second.
	private static final int MARKS = 128;
	// The most samples() copies.
	private static final int READ = 2048;

	// Why it is silent other than by who set it audible.
	public enum Loss {
		// Another app sounds, or a call does.
		APP,
		// The loudspeaker does not open or take anything, or the GPU fails.
		FAILED
	}

	// Only the thread that opened it writes and closes it.
	public interface Speaker {
		// How many pairs it may hold that are not heard yet.
		int buffer();

		// Blocks until it took the pairs; false if it failed.
		boolean write(@NonNull short[] pairs);

		// Any thread, also after close(): how many pairs were heard.
		long played();

		// Whether it stands while nothing is made, as a film does, so that
		// a late maker leaves no gap.
		default boolean waits() {
			return false;
		}

		void close();
	}

	public interface Opener {
		// Pairs a second.
		int rate();

		// Null when it cannot sound now. lost is called on any thread when
		// another app takes the sound away, or has it already.
		@Nullable
		Speaker open(@NonNull Consumer<Loss> lost);

		// The same for a sound known long before it is heard: it is held
		// longer, so that a writer kept from the CPU leaves no gap.
		@NonNull
		default Opener patient() {
			return this;
		}
	}

	/** Gets what the loudspeaker gets, on the thread that writes it. */
	public interface Tap {
		// pairs are the writer's: copy what is kept. place is that of the
		// first of them, as of place(). Silence where they may be made of
		// what the microphone or other apps say.
		void written(long place, @NonNull short[] pairs);
	}

	// Where nothing is heard, as long as a pass reads the samples.
	private final class Picture implements Speaker {
		private double due;
		private long written;

		@Override
		public int buffer() {
			return 0;
		}

		@Override
		public boolean write(@NonNull short[] pairs) {
			synchronized (SoundPlayer.this) {
				written += BLOCK;
				return true;
			}
		}

		@Override
		public long played() {
			return Math.min((long) due, written);
		}

		// Whether the writer waits for the picture's time, so as not to
		// run ahead of it.
		private boolean full() {
			return written >= due + UNHEARD * BLOCK;
		}

		@Override
		public void close() {
		}
	}

	// What a restart makes anew: where the sound is, where in the ring it
	// begins, the first sample of each block, and the guard's memory.
	private final class Run {
		private final SoundGuard guard = new SoundGuard(rate);
		// Of each block in the ring, the first sample, or ~sample for a
		// gap before that sample.
		private final AtomicLongArray marks = new AtomicLongArray(MARKS);
		// The samples made and not written are from taken to next.
		private long taken;
		private long next;
		// What is new fades in over the block before this one.
		private long faded;
		private double heard;
		// An empty queue after a jump is no gap.
		private boolean jumped = true;
		// Unknown until the writer takes its first block; before it the
		// picture sees silence.
		private long begins = Long.MAX_VALUE;

		private boolean begun() {
			return begins != Long.MAX_VALUE;
		}
	}

	private final Opener opener;
	private final Consumer<Loss> silenced;
	private final boolean guarded;
	private final int rate;
	// What was written, gaps too.
	private final SoundRing ring = new SoundRing(MARKS * BLOCK, 0);
	// The samples made and not written, a second.
	private final float[] queue;
	// Of each block of those, whether the room may be in it.
	private final boolean[] rooms;
	private final int second;
	private Run run;
	private int lead = LEAD;
	private boolean audible;
	private boolean playing = true;
	private boolean read;
	private boolean ahead;
	private boolean filling;
	private boolean woken;
	private boolean ended;
	// Another app has the sound of the open loudspeaker: it is muted and
	// given up, also if the player is audible again before it closed.
	private boolean givenUp;
	// Unheard, what the writer waits for: 0 nothing, 1 blocks, 2 the
	// picture's time.
	private int waits;
	@Nullable
	private Thread writer;
	@Nullable
	private Speaker speaker;
	@Nullable
	private volatile Tap tap;
	// Of what hold() told this speaker, in pairs: all, what was written, as
	// whole blocks of silence that are in no ring and no tap, and what was
	// heard of it; and where these blocks are that were not heard yet.
	private double held;
	private long waited;
	private long stood;
	private final ArrayDeque<Long> holds = new ArrayDeque<>();
	private boolean silent;
	// The places in the ring of the first pair it plays, and of the one
	// the picture shows.
	private long start;
	private long shown;
	// What samples() gives, copied when the picture came there: the writer
	// is free to write over it in the ring. How often that was, and where.
	private final float[] left = new float[READ];
	private final float[] right = new float[READ];
	private long copied;
	private long copiedBegins = -1;
	private long copiedShown = -1;

	// silenced is told, on any thread, when it is not audible any more
	// other than by setAudible() or end(). guarded: by SoundGuard.
	public SoundPlayer(@NonNull Opener opener,
			@NonNull Consumer<Loss> silenced, boolean guarded) {
		this.opener = opener;
		this.silenced = silenced;
		this.guarded = guarded;
		rate = opener.rate();
		second = rate / BLOCK * BLOCK;
		queue = new float[2 * second];
		rooms = new boolean[second / BLOCK];
		run = new Run();
	}

	public synchronized void setAudible(boolean audible) {
		this.audible = audible && !ended;
		changed();
	}

	// Not playing, it fades out and stays at its sample.
	public synchronized void setPlaying(boolean playing) {
		this.playing = playing;
		changed();
	}

	// Whether a pass reads the samples, so that they are made unheard too.
	public synchronized void setRead(boolean read) {
		this.read = read;
		changed();
	}

	// Whether the sound is the same whenever it is made: then up to a
	// second is made at once, and made again when this is told. Not the
	// block in which what was told before fades in: the one before that has
	// the older sound still, and would be followed by a step.
	public synchronized void setAhead(boolean ahead) {
		if (this.ahead) {
			run.next = Math.min(run.next,
					Math.max(run.taken + lead * BLOCK, run.faded));
			run.faded = run.next + BLOCK;
		}
		this.ahead = ahead;
		changed();
	}

	// Nothing of the sound before stays: not its place, not what the
	// picture saw of it, not the guard's memory of it, nor what it was to
	// wait for.
	public synchronized void restart() {
		run = new Run();
		held = waited;
		changed();
	}

	// As restart(), from the first block not before sample on.
	public synchronized void startAt(long sample) {
		run = new Run();
		run.taken = run.next = (sample + BLOCK - 1) / BLOCK * BLOCK;
		run.heard = run.next;
		held = waited;
		changed();
	}

	// next() returns, so that the maker sees what is new.
	public synchronized void wake() {
		woken = true;
		changed();
	}

	// For good: what is heard fades out.
	public synchronized void end() {
		ended = true;
		audible = false;
		changed();
	}

	// The maker's. Waits until there is room, and returns the first sample
	// of the block to make, or WOKEN or ENDED.
	public synchronized long next() {
		while (!ended && !woken && !hasRoom()) {
			await();
		}
		boolean told = woken;
		woken = false;
		return ended ? ENDED : told ? WOKEN : run.next;
	}

	// The maker's, while it has nothing to make. Returns WOKEN or ENDED.
	public synchronized long sleep() {
		while (!ended && !woken) {
			await();
		}
		woken = false;
		return ended ? ENDED : WOKEN;
	}

	// The maker's. Dropped when the sound jumped since next().
	// room: whether what the microphone or other apps say may be in it.
	public synchronized void put(long first, @NonNull float[] pairs,
			boolean room) {
		if (first == run.next) {
			System.arraycopy(pairs, 0, queue, (int) (2 * (first % second)),
					2 * BLOCK);
			rooms[(int) (first % second) / BLOCK] = room;
			run.next += BLOCK;
			run.jumped = false;
			waits = 0;
			changed();
		}
	}

	// The picture's, once a frame. seconds is how far its time went since
	// the frame before. Returns the sample heard now.
	public synchronized long heard(double seconds) {
		double frames = seconds * rate;
		long before = shown;
		if (speaker == null) {
			shown = ring.written();
			// Only while nobody wants it: else the sound waits for what it
			// is heard through, and is not left behind.
			if (!audible && !read) {
				run.heard += frames;
			}
		} else {
			if (!(speaker instanceof Picture picture)) {
				shown = Math.min(ring.written(),
						Math.max(shown, start + unheld(speaker.played())));
			} else if (frames > 0 && run.begun()) {
				// A Step, of no time, shows what it showed.
				picture.due = due(picture.due, picture.written, frames,
						second / 2.0);
				shown = Math.min(ring.written(),
						Math.max(shown, start + picture.played()));
				waits = 0;
				notifyAll();
			}
			// Where it stays, its mark may be written over.
			if (shown > before && shown > Math.max(start, run.begins)) {
				long mark = run.marks.get((int) ((shown - 1) / BLOCK % MARKS));
				run.heard = mark < 0 ? ~mark : mark + (shown - 1) % BLOCK + 1;
			}
		}
		if (run.begins != copiedBegins || shown != copiedShown) {
			ring.copy(run.begins, shown, left, right);
			copiedBegins = run.begins;
			copiedShown = shown;
			++copied;
		}
		return (long) run.heard;
	}

	// Of played pairs, those that are no hold.
	private long unheld(long played) {
		while (!holds.isEmpty() && holds.peek() + BLOCK <= played) {
			holds.poll();
		}
		stood = waited - holds.size() * (long) BLOCK +
				(holds.isEmpty() ? 0 : Math.max(0, played - holds.peek()));
		return played - stood;
	}

	// Any thread. The sample heard as of the last frame.
	public synchronized long at() {
		return (long) run.heard;
	}

	// Unheard, the sample due after a frame of frames samples, of written
	// so far. Half a second behind, or a frame where frames are longer, it
	// goes on from there.
	static double due(double due, long written, double frames, double half) {
		return Math.min(due + frames, written + Math.max(half, frames));
	}

	public void setTap(@Nullable Tap tap) {
		this.tap = tap;
	}

	// The picture's, before heard(), while a film goes on slower than the
	// phone: its time stood for seconds, so what is heard waits as long, but
	// not in the film. silent: nothing is heard, as it waits all the time.
	public synchronized void hold(double seconds, boolean silent) {
		this.silent = silent;
		if (speaker != null && !(speaker instanceof Picture)) {
			held += seconds * rate;
		}
	}

	// The picture's, after heard(): the pair heard now, of all that a tap
	// ever got, once all that hold() was told of has been waited for.
	public synchronized long place() {
		return shown + stood - (long) held;
	}

	// The picture's, after heard(): the samples up to the one heard now,
	// the newest last, no more than READ. Returns a number that is the
	// same for the same.
	public synchronized long samples(@NonNull float[] left,
			@NonNull float[] right) {
		int n = left.length;
		System.arraycopy(this.left, READ - n, left, 0, n);
		System.arraycopy(this.right, READ - n, right, 0, n);
		return copied;
	}

	// Not while it fades out for good or a pause: that takes what was made,
	// and what it reads may rest already.
	private boolean hasRoom() {
		long made = run.next - run.taken;
		filling = made < (filling ? second : second / 2);
		return speaker != null && (sounds() || read) &&
				(ahead ? filling : made < lead * BLOCK);
	}

	private boolean sounds() {
		return audible && playing;
	}

	private void changed() {
		if (writer == null && !ended && (sounds() || read)) {
			writer = new Thread(this::run, "sound");
			writer.setDaemon(true);
			writer.start();
		}
		notifyAll();
	}

	// For a test, which must not wait for a time: blocks until the
	// unheard writer waits, and says whether it waits for the picture's
	// time, so that more blocks would not be taken, or for blocks.
	synchronized boolean awaitRest() {
		while (writer != null && !ended && waits == 0) {
			await();
		}
		return waits != 1;
	}

	// Of a speaker that waits: blocks until it has more than was played and
	// the maker rests. False where it is silent.
	public synchronized boolean awaitMade() {
		while (sounds() && (speaker == null ||
				ring.written() <= start + speaker.played() || hasRoom())) {
			await();
		}
		return sounds();
	}

	private void rest(boolean forThePicture) {
		waits = forThePicture ? 2 : 1;
		notifyAll();
		await();
	}

	private void await() {
		try {
			wait();
		} catch (InterruptedException e) {
			ended = true;
		}
	}

	private void silence(@NonNull Loss why) {
		synchronized (this) {
			givenUp = true;
			if (!audible) {
				return;
			}
			audible = false;
			changed();
		}
		silenced.accept(why);
	}

	private void run() {
		while (true) {
			boolean sounds;
			synchronized (this) {
				sounds = sounds();
				if (ended || !sounds && !read) {
					writer = null;
					return;
				}
				givenUp = false;
			}
			var opened = sounds ? opener.open(this::silence) : new Picture();
			if (opened == null || !play(opened)) {
				silence(Loss.FAILED);
			}
		}
	}

	// False when the loudspeaker failed and nothing was heard.
	private boolean play(@NonNull Speaker speaker) {
		boolean unheard = speaker instanceof Picture;
		synchronized (this) {
			if (run.next < run.heard) {
				run.taken = run.next = (long) run.heard / BLOCK * BLOCK;
			}
			shown = start = ring.written();
			lead = LEAD;
			this.speaker = speaker;
			notifyAll();
		}
		var block = new float[2 * BLOCK];
		var pairs = new short[2 * BLOCK];
		Run run;
		float level = 0f;
		// What is heard of that.
		float loud = 1f;
		var heard = new short[2 * BLOCK];
		long due = 0;
		long given = 0;
		// Of the block taken last, which a gap fades out.
		boolean room = false;
		boolean took = true;
		while (took) {
			boolean goes;
			boolean follows;
			boolean holds;
			boolean quiet;
			synchronized (this) {
				// The picture's time waits for the maker, and the writer for
				// the picture's time.
				while (!ended && (unheard ? read && !sounds()
						: speaker.waits() && sounds() && !givenUp)) {
					if (this.run.taken == this.run.next) {
						rest(false);
					} else if (unheard && this.run.begun() &&
							((Picture) speaker).full()) {
						rest(true);
					} else {
						break;
					}
				}
				waits = 0;
				run = this.run;
				long taken = run.taken;
				goes = unheard ? read && !sounds() && !ended
						: sounds() && !givenUp;
				if (!goes && (unheard || level == 0f)) {
					break;
				}
				quiet = silent;
				holds = goes && !unheard && held - waited >= BLOCK;
				if (holds) {
					this.holds.add(given);
					waited += BLOCK;
				}
				given += BLOCK;
				follows = !holds && taken < run.next &&
						(level == 0f || taken == due);
				if (follows) {
					if (!run.begun()) {
						// Only this thread appends: the ring goes on here,
						// and the picture's time from what it was written.
						run.begins = ring.written();
						if (speaker instanceof Picture picture) {
							picture.due = picture.written;
						}
					}
					System.arraycopy(queue, (int) (2 * (taken % second)),
							block, 0, 2 * BLOCK);
					room = rooms[(int) (taken % second) / BLOCK];
					due = run.taken += BLOCK;
				} else if (!holds && goes && level > 0f && !run.jumped &&
						taken == run.next) {
					lead = Math.min(lead + 1, MOST_LEAD);
				}
				notifyAll();
			}
			if (holds) {
				for (int i = 0; i < heard.length; ++i) {
					heard[i] = (short) (block[i & 1] * level * loud *
							(BLOCK - 1 - i / 2) / BLOCK * Short.MAX_VALUE);
				}
				loud = 0f;
				took = speaker.write(heard);
				continue;
			}
			if (follows && guarded) {
				run.guard.run(block);
			}
			for (int i = 0; i < pairs.length; ++i) {
				if (!follows) {
					// A gap or a jump: from the last pair to silence.
					pairs[i] = (short) (block[i & 1] * level *
							(BLOCK - 1 - i / 2) / BLOCK * Short.MAX_VALUE);
					continue;
				} else if ((i & 1) == 0) {
					level = goes ? Math.min(1f, level + 1 / FADE)
							: Math.max(0f, level - 1 / FADE);
				}
				pairs[i] = (short) (block[i] * level * Short.MAX_VALUE);
			}
			if (follows) {
				block[0] = block[pairs.length - 2];
				block[1] = block[pairs.length - 1];
			} else {
				level = 0f;
			}
			for (int i = 0; i < pairs.length; ++i) {
				if ((i & 1) == 0) {
					loud = quiet ? Math.max(0f, loud - 1 / FADE)
							: Math.min(1f, loud + 1 / FADE);
				}
				heard[i] = (short) (pairs[i] * loud);
			}
			took = write(run, speaker, pairs, heard, room,
					follows ? due - BLOCK : ~due);
		}
		// What it holds is heard before it closes.
		Arrays.fill(pairs, (short) 0);
		synchronized (this) {
			run = this.run;
		}
		for (int i = speaker.buffer(); took && i > 0; i -= BLOCK) {
			took = write(run, speaker, pairs, pairs, room, ~due);
		}
		synchronized (this) {
			this.run.heard = this.run.taken;
			this.speaker = null;
			held = waited = stood = 0;
			holds.clear();
		}
		speaker.close();
		return took || speaker.played() > 0;
	}

	// heard: pairs as loud as they are heard.
	private boolean write(@NonNull Run run, @NonNull Speaker speaker,
			@NonNull short[] pairs, @NonNull short[] heard, boolean room,
			long mark) {
		run.marks.set((int) (ring.written() / BLOCK % MARKS), mark);
		var tap = this.tap;
		if (tap != null && !(speaker instanceof Picture)) {
			tap.written(ring.written(), room ? new short[pairs.length] : pairs);
		}
		ring.appendPairs(pairs);
		if (speaker.waits()) {
			synchronized (this) {
				notifyAll();
			}
		}
		return speaker.write(heard);
	}
}
