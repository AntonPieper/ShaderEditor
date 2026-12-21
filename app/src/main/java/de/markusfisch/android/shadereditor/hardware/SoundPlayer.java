package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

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
	private static final int RING = MARKS * BLOCK;
	// The most samples() copies: unheard, the writer never writes over
	// as many before the one shown.
	public static final int READ = 2048;

	// Only the thread that opened it writes and closes it.
	public interface Speaker {
		// How many pairs it may hold that are not heard yet.
		int buffer();

		// Blocks until it took the pairs; false if it failed.
		boolean write(@NonNull short[] pairs);

		// Any thread, also after close(): how many pairs were heard.
		long played();

		void close();
	}

	public interface Opener {
		// Pairs a second.
		int rate();

		// Null when it cannot sound now. lost is called on any thread when
		// another app or the person takes the sound away.
		@Nullable
		Speaker open(@NonNull Runnable lost);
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
	private final Runnable silenced;
	private final int rate;
	// What was written, gaps too.
	private final SoundRing ring = new SoundRing(MARKS * BLOCK, 0);
	// The samples made and not written, a second.
	private final float[] queue;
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
	// Unheard, what the writer waits for: 0 nothing, 1 blocks, 2 the
	// picture's time.
	private int waits;
	@Nullable
	private Thread writer;
	@Nullable
	private Speaker speaker;
	// The places in the ring of the first pair it plays, and of the one
	// the picture shows.
	private long start;
	private long shown;
	// What samples() gave last, and for which.
	private long copied;
	private long copiedBegins = -1;
	private long copiedShown = -1;

	// silenced is told, on any thread, when it is not audible any more
	// other than by setAudible() or end().
	public SoundPlayer(@NonNull Opener opener, @NonNull Runnable silenced) {
		this.opener = opener;
		this.silenced = silenced;
		rate = opener.rate();
		second = rate / BLOCK * BLOCK;
		queue = new float[2 * second];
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
	// second is made at once. What was made before is made again.
	public synchronized void setAhead(boolean ahead) {
		this.ahead = ahead;
		run.next = Math.min(run.next, run.taken + lead * BLOCK);
		changed();
	}

	// Nothing of the sound before stays: not its place, not what the
	// picture saw of it, not the guard's memory of it.
	public synchronized void restart() {
		run = new Run();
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
	public synchronized void put(long first, @NonNull float[] pairs) {
		if (first == run.next) {
			System.arraycopy(pairs, 0, queue, (int) (2 * (first % second)),
					2 * BLOCK);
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
		if (speaker == null) {
			shown = ring.written();
			run.heard += frames;
		} else {
			if (!(speaker instanceof Picture picture)) {
				shown = Math.min(ring.written(),
						Math.max(shown, start + speaker.played()));
			} else if (frames > 0 && run.begun()) {
				// A Step, of no time, shows what it showed.
				picture.due = due(picture.due, picture.written, frames,
						second / 2.0);
				shown = Math.min(ring.written(),
						Math.max(shown, start + picture.played()));
				skip(picture);
				waits = 0;
				notifyAll();
			}
			if (shown > Math.max(start, run.begins)) {
				long mark = run.marks.get((int) ((shown - 1) / BLOCK % MARKS));
				run.heard = mark < 0 ? ~mark : mark + (shown - 1) % BLOCK + 1;
			}
		}
		return (long) run.heard;
	}

	// Unheard, what the ring cannot hold before the picture's time without
	// writing over what the picture sees is never made: a sound is the
	// same of its sample, so it goes on after the gap.
	private void skip(@NonNull Picture picture) {
		long room = shown + RING - READ - ring.written();
		long wanted = (long) picture.due + UNHEARD * BLOCK - picture.written;
		if (wanted > room) {
			long gap = (wanted - room + BLOCK - 1) / BLOCK * BLOCK;
			run.taken += gap;
			run.next = run.taken;
			run.jumped = true;
			picture.due -= gap;
		}
	}

	// Unheard, whether the writer waits for the picture's time, so as not
	// to run ahead of it or write over what it sees.
	private boolean full(@NonNull Picture picture) {
		return picture.written >= picture.due + UNHEARD * BLOCK ||
				ring.written() + BLOCK > shown + RING - READ;
	}

	// Unheard, the sample due after a frame of frames samples, of written
	// so far. Half a second behind, or a frame where frames are longer, it
	// goes on from there.
	static double due(double due, long written, double frames, double half) {
		return Math.min(due + frames, written + Math.max(half, frames));
	}

	// The picture's, after heard(): the samples up to the one heard now,
	// the newest last. Returns a number that is the same for the same.
	public synchronized long samples(@NonNull float[] left,
			@NonNull float[] right) {
		ring.copy(run.begins, shown, left, right);
		if (run.begins != copiedBegins || shown != copiedShown) {
			copiedBegins = run.begins;
			copiedShown = shown;
			++copied;
		}
		return copied;
	}

	private boolean hasRoom() {
		long made = run.next - run.taken;
		filling = made < (filling ? second : second / 2);
		return speaker != null && (ahead ? filling : made < lead * BLOCK);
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

	private void silence() {
		synchronized (this) {
			if (!audible) {
				return;
			}
			audible = false;
			changed();
		}
		silenced.run();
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
			}
			var opened = sounds ? opener.open(this::silence) : new Picture();
			if (opened == null || !play(opened)) {
				silence();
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
		long due = 0;
		boolean took = true;
		while (took) {
			boolean goes;
			boolean follows;
			synchronized (this) {
				// The picture's time waits for the maker, and the writer for
				// the picture's time.
				while (unheard && read && !sounds() && !ended) {
					if (this.run.taken == this.run.next) {
						rest(false);
					} else if (this.run.begun() &&
							full((Picture) speaker)) {
						rest(true);
					} else {
						break;
					}
				}
				waits = 0;
				run = this.run;
				long taken = run.taken;
				goes = unheard ? read && !sounds() && !ended : sounds();
				if (!goes && (unheard || level == 0f)) {
					break;
				}
				follows = taken < run.next && (level == 0f || taken == due);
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
					due = run.taken += BLOCK;
				} else if (goes && level > 0f && !run.jumped &&
						taken == run.next) {
					lead = Math.min(lead + 1, MOST_LEAD);
				}
				notifyAll();
			}
			if (follows) {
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
			took = write(run, speaker, pairs, follows ? due - BLOCK : ~due);
		}
		// What it holds is heard before it closes.
		Arrays.fill(pairs, (short) 0);
		synchronized (this) {
			run = this.run;
		}
		for (int i = speaker.buffer(); took && i > 0; i -= BLOCK) {
			took = write(run, speaker, pairs, ~due);
		}
		synchronized (this) {
			this.run.heard = this.run.taken;
			this.speaker = null;
		}
		speaker.close();
		return took || speaker.played() > 0;
	}

	private boolean write(@NonNull Run run, @NonNull Speaker speaker,
			@NonNull short[] pairs, long mark) {
		run.marks.set((int) (ring.written() / BLOCK % MARKS), mark);
		ring.appendPairs(pairs);
		return speaker.write(pairs);
	}
}
