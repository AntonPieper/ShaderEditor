package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;

// Samples in, samples out. The test is the maker and the loudspeaker
// takes a block when the test says, so nothing waits for a time.
public class SoundPlayerTest {
	private static final int RATE = 48000;
	private static final int BLOCK = SoundPlayer.BLOCK;
	// 250 Hz of .25 does not change more than this from sample to sample.
	private static final double STEEPEST = .0083;

	private static final class Fake implements SoundPlayer.Opener,
			SoundPlayer.Speaker {
		final List<short[]> written = Collections.synchronizedList(
				new ArrayList<>());
		// A write began, and may return; it closed.
		final Semaphore began = new Semaphore(0);
		final Semaphore take = new Semaphore(0);
		final Semaphore closed = new Semaphore(0);
		final Semaphore refused = new Semaphore(0);
		final AtomicInteger opened = new AtomicInteger();
		volatile boolean free = true;
		volatile boolean works = true;
		volatile long played;
		volatile Consumer<Loss> lost;
		// What happens while it opens.
		volatile Runnable opening = () -> {
		};

		@Override
		public int rate() {
			return RATE;
		}

		@Nullable
		@Override
		public SoundPlayer.Speaker open(@NonNull Consumer<Loss> lost) {
			opened.incrementAndGet();
			this.lost = lost;
			opening.run();
			if (!free) {
				refused.release();
				return null;
			}
			return this;
		}

		@Override
		public int buffer() {
			return 2 * BLOCK;
		}

		@Override
		public boolean write(@NonNull short[] pairs) {
			written.add(pairs.clone());
			began.release();
			take.acquireUninterruptibly();
			return works;
		}

		@Override
		public long played() {
			return played;
		}

		@Override
		public void close() {
			closed.release();
		}

		// The write under way returns, and the next one began.
		void step() {
			take.release();
			began.acquireUninterruptibly();
		}

		double[] left() {
			var all = new double[written.size() * BLOCK];
			for (int i = 0; i < all.length; ++i) {
				all[i] = written.get(i / BLOCK)[i % BLOCK * 2] / 32767.0;
			}
			return all;
		}

		void assertNoClick() {
			var all = left();
			double before = 0;
			for (int i = 0; i < all.length; ++i) {
				assertEquals("at " + i, before, all[i], STEEPEST + 1e-4);
				before = all[i];
			}
		}
	}

	private final Fake speaker = new Fake();
	private final Semaphore silenced = new Semaphore(0);
	private volatile Loss why;
	private final SoundPlayer player = new SoundPlayer(speaker, loss -> {
		why = loss;
		silenced.release();
	}, true);

	private static float[] sine(long first) {
		var pairs = new float[2 * BLOCK];
		for (int i = 0; i < BLOCK; ++i) {
			pairs[2 * i] = .25f * (float) Math.sin(
					2 * Math.PI * 250 * (first + i) / RATE);
			pairs[2 * i + 1] = -pairs[2 * i];
		}
		return pairs;
	}

	private long make() {
		long first = player.next();
		player.put(first, sine(first), false);
		return first;
	}

	// As many blocks as there is room for, which is count.
	private void make(int count) {
		for (int i = 0; i < count; ++i) {
			make();
		}
		player.wake();
		assertEquals(SoundPlayer.WOKEN, player.next());
	}

	// Audible, with a first block of silence under way.
	private void start() {
		player.setAudible(true);
		speaker.began.acquireUninterruptibly();
		speaker.played = 0;
	}

	private void play(int blocks) {
		for (int i = 0; i < blocks; ++i) {
			make();
			speaker.step();
		}
	}

	@Test
	public void nothingIsOpenedOrMadeUntilItIsToldTo() {
		player.wake();
		assertEquals(SoundPlayer.WOKEN, player.next());
		assertEquals(0, speaker.opened.get());
		// The picture's time goes on all the same.
		assertEquals(0, player.heard(0));
		assertEquals(48000, player.heard(1));
		assertEquals(50400, player.heard(.05));
	}

	@Test
	public void itFadesInAndIsTheGuardedSoundSampleBySample() {
		start();
		play(8);
		speaker.assertNoClick();
		var guard = new SoundGuard(RATE);
		for (int b = 0; b < 8; ++b) {
			var expected = sine(b * BLOCK);
			guard.run(expected);
			if (b > 1) {
				var out = speaker.written.get(b + 1);
				for (int i = 0; i < out.length; ++i) {
					assertEquals(expected[i], out[i] / 32767f, 1e-4f);
				}
			}
		}
	}

	@Test
	public void thePictureHasTheSampleAtTheLoudspeakerNotTheOneMade() {
		start();
		play(12);
		// The first block was silence before sample 0.
		speaker.played = 100;
		assertEquals(0, player.heard(0));
		speaker.played = BLOCK + 10 * BLOCK + 17;
		assertEquals(10 * BLOCK + 17, player.heard(0));
		// Its clock is the loudspeaker's, not the picture's.
		assertEquals(10 * BLOCK + 17, player.heard(.5));
		var left = new float[2048];
		var right = new float[2048];
		long place = player.samples(left, right);
		assertEquals(place, player.samples(left, right));
		var out = speaker.left();
		for (int i = 0; i < 2048; ++i) {
			assertEquals(out[(int) speaker.played - 2048 + i], left[i], 1e-4);
			assertEquals(-left[i], right[i], 1e-4);
		}
		// A loudspeaker never says that a sample is unheard again, nor
		// that one is that was not written.
		speaker.played = 5;
		assertEquals(10 * BLOCK + 17, player.heard(0));
		speaker.played = 100 * BLOCK;
		assertEquals(12 * BLOCK, player.heard(0));
	}

	@Test
	public void aTapGetsWhatTheLoudspeakerGetsAndWhereItIs() {
		var tapped = Collections.synchronizedList(new ArrayList<short[]>());
		var places = Collections.synchronizedList(new ArrayList<Long>());
		player.setTap((place, pairs) -> {
			places.add(place);
			tapped.add(pairs.clone());
		});
		start();
		play(8);
		for (int i = 0; i < 8; ++i) {
			assertEquals(i * BLOCK, (long) places.get(i));
			assertArrayEquals(speaker.written.get(i), tapped.get(i));
		}
		speaker.played = 5 * BLOCK + 17;
		player.heard(0);
		assertEquals(5 * BLOCK + 17, player.place());
	}

	// A film's time stood for three blocks: what is heard stops for them,
	// what the film gets goes on without a gap, and its places with it.
	@Test
	public void whatIsHeardWaitsForAFilmAndTheFilmHasItAll() {
		var tapped = Collections.synchronizedList(new ArrayList<short[]>());
		var places = Collections.synchronizedList(new ArrayList<Long>());
		player.setTap((place, pairs) -> {
			places.add(place);
			tapped.add(pairs.clone());
		});
		start();
		play(6);
		make(2);
		int before = speaker.written.size();
		assertEquals(before, tapped.size());
		player.hold(3.0 * BLOCK / RATE, false);
		for (int i = 0; i < 3; ++i) {
			speaker.step();
		}
		assertEquals(before + 3, speaker.written.size());
		assertEquals(before, tapped.size());
		for (int i = 0; i < 5; ++i) {
			speaker.step();
			make();
		}
		speaker.assertNoClick();
		assertEquals(0, speaker.written.get(before + 1)[BLOCK]);
		for (int i = 0; i < tapped.size(); ++i) {
			assertEquals(i * BLOCK, (long) places.get(i));
		}
		// As if nothing had been held.
		var guard = new SoundGuard(RATE);
		for (int b = 0; b < tapped.size() - 1; ++b) {
			var expected = sine(b * BLOCK);
			guard.run(expected);
			for (int i = 0; b > 1 && i < expected.length; ++i) {
				assertEquals(expected[i], tapped.get(b + 1)[i] / 32767f,
						1e-4f);
			}
		}
		// The film is three blocks behind at once, and stays as far: what
		// the loudspeaker holds comes before that silence.
		speaker.played = (before - 1) * BLOCK;
		player.heard(0);
		assertEquals(speaker.played - 3 * BLOCK, player.place());
		speaker.played = (before + 1) * BLOCK + 9;
		long heard = player.heard(0);
		assertEquals((before - 1) * BLOCK, heard);
		assertEquals(speaker.played - 3 * BLOCK, player.place());
		speaker.played = (before + 4) * BLOCK + 9;
		assertEquals(before * BLOCK + 9, player.heard(0));
		assertEquals(speaker.played - 3 * BLOCK, player.place());
	}

	private void makeAlways() {
		var maker = new Thread(() -> {
			while (make() >= 0) {
				Thread.yield();
			}
		});
		maker.setDaemon(true);
		maker.start();
	}

	// A phone at 25 a second, for 20 s.
	@Test(timeout = 60000)
	public void manyShortStallsAddUp() {
		var tapped = new AtomicInteger();
		player.setTap((place, pairs) -> tapped.incrementAndGet());
		start();
		play(6);
		makeAlways();
		double lag = .04 - 1 / 30.;
		for (int i = 0; i < 500; ++i) {
			player.hold(lag, false);
			for (int b = 0; b < 8; ++b) {
				speaker.step();
			}
			speaker.played = (speaker.written.size() - 2) * BLOCK;
			player.heard(0);
			assertEquals(speaker.played - (i + 1) * lag * RATE,
					player.place(), 1.01);
		}
		assertEquals(500 * lag * RATE / BLOCK,
				speaker.written.size() - tapped.get(), 1.01);
		speaker.assertNoClick();
		player.end();
	}

	// A new shader after a build of 2 s: its sound begins with it.
	@Test(timeout = 60000)
	public void aNewSoundDoesNotWaitForTheStallOfTheOld() {
		start();
		play(6);
		make(2);
		player.hold(2, false);
		player.restart();
		int before = speaker.written.size();
		makeAlways();
		for (int i = 0; i < 30; ++i) {
			speaker.step();
		}
		boolean heard = false;
		for (int i = before + 1; i < speaker.written.size(); ++i) {
			heard |= !Arrays.equals(new short[2 * BLOCK],
					speaker.written.get(i));
		}
		assertTrue("silent for 30 blocks", heard);
		player.end();
	}

	@Test
	public void whereItWaitsAllTheTimeTheFilmAloneHasIt() {
		var tapped = Collections.synchronizedList(new ArrayList<short[]>());
		player.setTap((place, pairs) -> tapped.add(pairs.clone()));
		start();
		play(6);
		player.hold(0, true);
		play(6);
		var silence = new short[2 * BLOCK];
		assertArrayEquals(silence, speaker.written.get(
				speaker.written.size() - 1));
		assertFalse(Arrays.equals(silence, tapped.get(tapped.size() - 1)));
		player.hold(0, false);
		play(6);
		speaker.assertNoClick();
		assertArrayEquals(tapped.get(tapped.size() - 1),
				speaker.written.get(speaker.written.size() - 1));
	}

	// The loudspeaker plays the room, a tap gets silence for it, also for
	// the fade where nothing follows it.
	@Test
	public void aTapGetsSilenceForWhatMayBeTheRoom() {
		var tapped = Collections.synchronizedList(new ArrayList<short[]>());
		player.setTap((place, pairs) -> tapped.add(pairs.clone()));
		start();
		for (int i = 0; i < 2; ++i) {
			long first = player.next();
			player.put(first, sine(first), i == 1);
		}
		for (int i = 0; i < 4; ++i) {
			speaker.step();
		}
		// Whatever gap came before the first.
		var silence = new short[2 * BLOCK];
		int first = 0;
		while (Arrays.equals(silence, speaker.written.get(first))) {
			++first;
		}
		assertArrayEquals(speaker.written.get(first), tapped.get(first));
		assertFalse(Arrays.equals(silence, speaker.written.get(first + 1)));
		for (int i = first + 1; i < 4; ++i) {
			assertArrayEquals(silence, tapped.get(i));
		}
	}

	@Test
	public void aTapGetsNothingThatIsNotHeard() {
		player.setTap((place, pairs) -> {
			throw new AssertionError("tapped unheard");
		});
		player.setRead(true);
		long made = feed(0, 10);
		player.heard(.01);
		assertTrue(feed(made, 10) > 0);
		assertEquals(0, speaker.opened.get());
	}

	@Test
	public void aGapFadesGoesOnFromItsSampleAndMakesTheLeadLonger() {
		start();
		make(2);
		speaker.step();
		speaker.step();
		// Nothing was made in time, twice.
		speaker.step();
		speaker.step();
		speaker.assertNoClick();
		assertEquals(0, speaker.written.get(4)[2 * BLOCK - 2]);
		speaker.played = 5 * BLOCK;
		assertEquals(2 * BLOCK, player.heard(0));
		// One gap, however long: there is room for one block more.
		make(3);
		speaker.step();
		speaker.assertNoClick();
		speaker.played = 5 * BLOCK + 3;
		assertEquals(2 * BLOCK + 3, player.heard(0));
	}

	@Test
	public void theLeadDoesNotGrowForEver() {
		start();
		for (int gap = 0; gap < 40; ++gap) {
			make();
			speaker.step();
			speaker.step();
		}
		make(16);
	}

	@Test
	public void pausedItFadesClosesAndGoesOnFromItsSample() {
		start();
		play(6);
		make(2);
		player.setPlaying(false);
		// Two blocks fade, two the loudspeaker holds play out, and one
		// was under way.
		for (int i = 0; i < 4; ++i) {
			speaker.step();
		}
		speaker.take.release();
		speaker.closed.acquireUninterruptibly();
		speaker.assertNoClick();
		assertEquals(0, speaker.written.get(8)[2 * BLOCK - 2], 1);
		assertEquals(0, silenced.availablePermits());
		long at = player.heard(0);
		assertEquals(8 * BLOCK, at);
		assertEquals(at, player.heard(1 / 60.0));
		player.setPlaying(true);
		speaker.began.acquireUninterruptibly();
		assertEquals(2, speaker.opened.get());
		assertEquals(at, make());
	}

	@Test
	public void restartBeginsAtSampleZeroWithoutAClickAndIsNoGap() {
		start();
		play(6);
		make(2);
		player.restart();
		assertEquals(0, player.next());
		speaker.step();
		make(2);
		speaker.step();
		speaker.step();
		speaker.assertNoClick();
		// What the loudspeaker plays of before is heard as sample 0, as
		// the picture's time is 0 again.
		speaker.played = 8 * BLOCK;
		assertEquals(0, player.heard(0));
		speaker.played = 8 * BLOCK + 5;
		assertEquals(5, player.heard(0));
	}

	// As a sound that was made anew does when its picture goes on.
	@Test
	public void itStartsAtABlockThatIsNotBeforeASample() {
		player.startAt(10 * BLOCK + 17);
		assertEquals(11 * BLOCK, player.heard(0));
		start();
		assertEquals(11 * BLOCK, player.next());
	}

	@Test
	public void aBlockOfBeforeARestartIsDropped() {
		start();
		make();
		long first = player.next();
		player.restart();
		player.put(first, sine(first), false);
		assertEquals(0, player.next());
	}

	@Test
	public void whatTakesTheSoundAwaySilencesItAndSaysSoOnce() {
		start();
		play(4);
		make(2);
		speaker.lost.accept(Loss.APP);
		speaker.lost.accept(Loss.FAILED);
		silenced.acquireUninterruptibly();
		assertEquals(Loss.APP, why);
		for (int i = 0; i < 4; ++i) {
			speaker.step();
		}
		speaker.take.release();
		speaker.closed.acquireUninterruptibly();
		speaker.assertNoClick();
		assertEquals(0, silenced.availablePermits());
		assertEquals(1, speaker.opened.get());
	}

	// A tap on Play before the muted loudspeaker closed gets a new one.
	@Test
	public void audibleAgainBeforeItClosedItOpensAnother() {
		start();
		play(4);
		speaker.lost.accept(Loss.APP);
		player.setAudible(true);
		for (int i = 0; i < 20 && speaker.opened.get() < 2; ++i) {
			speaker.step();
		}
		assertEquals(2, speaker.opened.get());
		player.end();
		speaker.take.release(100);
	}

	// The track is muted even where Stop came first, so Play needs a new one.
	@Test
	public void lostWhileItFadesAfterStopItOpensAnother() {
		start();
		play(4);
		player.setAudible(false);
		speaker.lost.accept(Loss.APP);
		player.setAudible(true);
		for (int i = 0; i < 20 && speaker.opened.get() < 2; ++i) {
			speaker.step();
		}
		assertEquals(2, speaker.opened.get());
		player.end();
		speaker.take.release(100);
	}

	@Test
	public void withoutALoudspeakerItIsSilentAndSaysSo() {
		speaker.free = false;
		player.setAudible(true);
		silenced.acquireUninterruptibly();
		assertEquals(Loss.FAILED, why);
		assertEquals(1, speaker.opened.get());
		assertEquals(4800, player.heard(.1));
	}

	// Nobody shows it as heard where Play finds no loudspeaker any more.
	@Test
	public void withoutALoudspeakerAfterAPauseItSaysSoToo() {
		start();
		player.setPlaying(false);
		speaker.take.release(100);
		speaker.closed.acquireUninterruptibly();
		assertEquals(0, silenced.availablePermits());
		speaker.free = false;
		player.setPlaying(true);
		silenced.acquireUninterruptibly();
		assertEquals(Loss.FAILED, why);
		assertEquals(2, speaker.opened.get());
	}

	// The reason it gave stays: that it has no speaker then says less.
	@Test
	public void anotherAppThatKeepsTheSoundIsToldOnce() {
		speaker.free = false;
		speaker.opening = () -> speaker.lost.accept(Loss.APP);
		player.setAudible(true);
		speaker.refused.acquireUninterruptibly();
		silenced.acquireUninterruptibly();
		player.end();
		assertEquals(Loss.APP, why);
		assertFalse(silenced.tryAcquire());
	}

	@Test
	public void aLoudspeakerThatFailsIsOpenedAgainOnlyIfItEverWorked() {
		start();
		play(3);
		speaker.played = 2 * BLOCK;
		speaker.works = false;
		speaker.step();
		speaker.closed.acquireUninterruptibly();
		assertEquals(2, speaker.opened.get());
		assertFalse(silenced.tryAcquire());
		speaker.played = 0;
		speaker.take.release();
		silenced.acquireUninterruptibly();
		assertEquals(2, speaker.opened.get());
	}

	@Test
	public void unheardAPassSeesTheSamplesOfThePicturesTime() {
		player.setRead(true);
		var expected = new SoundGuard(RATE);
		var all = new ArrayList<float[]>();
		long sample = 0;
		for (int frame = 0; frame < 40; ++frame) {
			// More than a frame of 60 a second takes is made before it.
			while (all.size() * BLOCK < sample + 4 * BLOCK) {
				long first = make();
				assertEquals((long) all.size() * BLOCK, first);
				var block = sine(first);
				expected.run(block);
				all.add(block);
			}
			long heard = player.heard(1 / 60.0);
			assertTrue(heard >= sample && heard <= (frame + 1) * 800);
			sample = heard;
		}
		assertEquals(0, speaker.opened.get());
		player.end();
		assertEquals(SoundPlayer.ENDED, player.next());
	}

	// A restart, unheard, begins at sample 0 on the next frame, not at the
	// blocks the picture had before.
	@Test
	public void unheardARestartBeginsAtSampleZero() {
		player.setRead(true);
		long sample = 0;
		long made = 0;
		for (int frame = 0; frame < 20; ++frame) {
			while (made < sample + 4 * BLOCK) {
				make();
				made += BLOCK;
			}
			sample = player.heard(1 / 60.0);
		}
		assertTrue(sample > 10 * BLOCK);
		player.restart();
		assertTrue(player.heard(1 / 60.0) <= BLOCK);
		assertEquals(0, make());
		assertTrue(player.heard(1 / 60.0) <= BLOCK);
		player.end();
	}

	// A restart whose sound never comes, as one that does not build, shows
	// silence, not the end of the sound before.
	@Test
	public void afterARestartThePictureSeesNoSampleOfBefore() {
		player.setRead(true);
		long sample = 0;
		long made = 0;
		for (int frame = 0; frame < 20; ++frame) {
			while (made < sample + 4 * BLOCK) {
				make();
				made += BLOCK;
			}
			sample = player.heard(1 / 60.0);
		}
		player.restart();
		player.heard(1 / 60.0);
		var left = new float[2048];
		var right = new float[2048];
		player.samples(left, right);
		for (int i = 0; i < left.length; ++i) {
			assertEquals("at " + i, 0f, left[i], 0f);
		}
		player.end();
	}

	// Unheard, frames of 60 a second with these pairs in every block made,
	// from a restart or the start, until the sample heard is at least
	// until, or twice the frames that takes. Returns it.
	private long frames(@NonNull float[] pairs, long until) {
		long sample = 0;
		long made = 0;
		for (long frame = 0; frame < 2 * (until / 800 + 4) && sample < until;
				++frame) {
			while (made < sample + 4 * BLOCK) {
				long first = player.next();
				player.put(first, pairs, false);
				made = first + BLOCK;
			}
			sample = player.heard(1 / 60.0);
		}
		return sample;
	}

	// A restart that nobody heard or read, and a pass that reads the sound
	// later, when its time is far from 0: the pass sees the sound.
	@Test
	public void aPassThatReadsAfterAnUnheardRestartSeesTheSound() {
		player.restart();
		player.heard(1);
		player.setRead(true);
		var loud = new float[2 * BLOCK];
		for (int i = 0; i < loud.length; ++i) {
			loud[i] = (i / 2 % 64 < 32) ? .25f : -.25f;
		}
		frames(loud, RATE + 10 * BLOCK);
		var left = new float[2048];
		player.samples(left, new float[2048]);
		float most = 0f;
		for (float sample : left) {
			most = Math.max(most, Math.abs(sample));
		}
		assertTrue("loudest " + most, most > .1f);
		player.end();
	}

	// What the guard took in before a restart is gone: silence after one
	// is silence, not the end of a filter's memory.
	@Test
	public void aRestartForgetsWhatTheGuardHeardBefore() {
		player.setRead(true);
		var steady = new float[2 * BLOCK];
		Arrays.fill(steady, .5f);
		frames(steady, 2 * RATE);
		player.restart();
		// Of the 2048 samples a pass sees, the first after the restart.
		frames(new float[2 * BLOCK], 600);
		var left = new float[2048];
		player.samples(left, new float[2048]);
		assertArrayEquals(new float[2048], left, 1e-4f);
		player.end();
	}

	// Unheard: a block whenever the writer waits for one, until it waits
	// for the picture's time or got most of them. Each begins where the
	// one before ended, at made: a shader may read the block before.
	// Returns the end of the last.
	private long feed(long made, int most) {
		for (int i = 0; i < most && !player.awaitRest(); ++i) {
			assertEquals(made, make());
			made += BLOCK;
		}
		return made;
	}

	// A loudspeaker takes its time to open, and pictures are drawn then:
	// the sound waits for it, and no block is left out.
	@Test
	public void nothingIsLeftOutWhenWhatWasReadIsHeard() {
		player.setRead(true);
		long made = feed(0, 2 * RATE / BLOCK);
		player.heard(1 / 60.0);
		made = feed(made, 2 * RATE / BLOCK);
		speaker.opening = () -> player.heard(1);
		player.setAudible(true);
		speaker.began.acquireUninterruptibly();
		// Those made and not written yet, until there is room.
		for (int i = 0; i < 5; ++i) {
			speaker.step();
		}
		assertEquals(made, make());
		player.end();
		speaker.take.release(100);
	}

	// What reads the block before is never made ahead. After gaps more of
	// it is made before it is due; none of that is made again.
	@Test
	public void whatIsNotMadeAheadIsNeverMadeAgain() {
		start();
		for (int gap = 0; gap < 8; ++gap) {
			make();
			speaker.step();
			speaker.step();
		}
		make(10);
		player.setPlaying(false);
		// It was silent after the last gap: nothing of the ten fades out.
		speaker.take.release(3);
		speaker.closed.acquireUninterruptibly();
		speaker.began.drainPermits();
		player.setPlaying(true);
		speaker.began.acquireUninterruptibly();
		player.setAhead(false);
		// One of them is under way and one stays: there is room.
		for (int i = 0; i < 8; ++i) {
			speaker.step();
		}
		assertEquals(18 * BLOCK, make());
	}

	// Frames longer than the ring, as at fps=1: every block is made, the
	// time goes on a second a frame and loses nothing, and a Step, of no
	// time, moves nothing: not the sample, not what a pass sees.
	@Test
	public void unheardFramesLongerThanTheRingKeepWhatThePictureSees() {
		player.setRead(true);
		// The first of three is taken, so the picture's time began.
		long made = 0;
		for (; made < 3 * BLOCK; made += BLOCK) {
			assertEquals(made, make());
		}
		for (int frame = 0; frame < 60; ++frame) {
			made = feed(made, 2 * RATE / BLOCK);
			long heard = player.heard(1);
			// What was made for the frame before, up to a block more.
			long least = (long) frame * RATE + 4 * BLOCK;
			assertTrue(heard + " in frame " + frame, heard >= least &&
					heard < least + BLOCK);
		}
		long sample = player.heard(0);
		var left = new float[2048];
		var right = new float[2048];
		long seen = player.samples(left, right);
		var before = left.clone();
		feed(made, 2 * RATE / BLOCK);
		assertEquals(sample, player.heard(0));
		assertEquals(seen, player.samples(left, right));
		assertArrayEquals(before, left, 0f);
		player.end();
	}

	// A maker that cannot make a second in a second: the picture goes on
	// by what was made, and no block is left out.
	@Test
	public void unheardAMakerTooSlowForTheFramesMakesTheTimeSlower() {
		player.setRead(true);
		long made = feed(0, 2 * RATE / BLOCK);
		player.heard(1);
		for (int frame = 0; frame < 10; ++frame) {
			made = feed(made, 10);
			// Until all of them are written.
			player.awaitRest();
			assertEquals(made, player.heard(1));
		}
		player.end();
	}

	@Test
	public void madeAheadItIsASecondAndAskedForAgainAfterHalfOfIt() {
		player.setAhead(true);
		start();
		int second = RATE / BLOCK;
		make(second);
		for (int i = 0; i < second / 2; ++i) {
			speaker.step();
		}
		player.wake();
		assertEquals(SoundPlayer.WOKEN, player.next());
		speaker.step();
		make(second / 2 + 1);
		// Told that it changed, it makes all but the next blocks again.
		player.setAhead(false);
		speaker.step();
		assertEquals((second / 2 + 1 + 2) * BLOCK, make());
	}

	@Test
	public void theEndFadesAndSaysNothing() {
		start();
		play(4);
		make(2);
		player.end();
		assertEquals(SoundPlayer.ENDED, player.next());
		for (int i = 0; i < 4; ++i) {
			speaker.step();
		}
		speaker.take.release();
		speaker.closed.acquireUninterruptibly();
		speaker.assertNoClick();
		player.setAudible(true);
		assertEquals(1, speaker.opened.get());
		assertEquals(0, silenced.availablePermits());
	}

	@Test
	public void theRingHasSilenceBeforeTheFirstSample() {
		var left = new float[2048];
		player.heard(0);
		player.samples(left, new float[2048]);
		assertArrayEquals(new float[2048], left, 0f);
	}
}
