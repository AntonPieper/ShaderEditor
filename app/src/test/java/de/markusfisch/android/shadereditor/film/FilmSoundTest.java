package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

// Every pair says its place at the loudspeaker, left as thousands, right
// as the rest; silence is 0.
public class FilmSoundTest {
	private static final int RATE = 48000;
	private static final int BLOCK = 256;
	private static final long SECOND = 1_000_000_000L;
	private static final int FRAME = RATE / 60;

	private final int[] film = new int[40 * RATE];
	private int length;
	private final FilmSound sound = new FilmSound(RATE, this::take);

	private void take(short[] pairs) {
		for (int i = 0; i < pairs.length; i += 2) {
			film[length++] = pairs[i] * 1000 + pairs[i + 1];
		}
	}

	private static FilmSound.Block block(long place) {
		var pairs = new short[2 * BLOCK];
		for (int i = 0; i < BLOCK; ++i) {
			pairs[2 * i] = (short) ((place + i) / 1000);
			pairs[2 * i + 1] = (short) ((place + i) % 1000);
		}
		return new FilmSound.Block(place, pairs);
	}

	// From place on, with a frame at each 60th of a second; the pair heard
	// at the film's start is that at zero.
	private long play(long place, int frame, int frames, long zero,
			double clock) {
		for (int i = frame; i < frame + frames; ++i) {
			long heard = zero + Math.round(i * FRAME * clock);
			// Two blocks ahead of what is heard.
			while (place < heard + FRAME + 2 * BLOCK) {
				sound.add(block(place));
				place += BLOCK;
			}
			sound.frame(i * SECOND / 60, heard);
		}
		return place;
	}

	private void assertAt(int pair, long place, int off) {
		assertEquals("pair " + pair, place, film[pair], off);
	}

	@Test
	public void eachPairIsAtTheFrameItWasHeardWith() {
		play(1024, 0, 120, 1500, 1);
		sound.end(2 * SECOND);
		assertTrue(length >= 2 * RATE);
		for (int i = 0; i < length - FRAME; ++i) {
			assertAt(i, 1500 + i, 0);
		}
	}

	@Test
	public void whatWasNotGivenToItIsSilence() {
		// Its tap came when the pair at 1500 was heard, the first block
		// it got is at 2048.
		play(2048, 0, 60, 1500, 1);
		sound.end(SECOND);
		assertAt(547, 0, 0);
		assertAt(548, 2048, 0);
	}

	@Test
	public void clocksThatGoApartAreFollowedWithoutAGap() {
		double clock = 1 - .0017;
		play(0, 0, 1800, 1024, clock);
		sound.end(30 * SECOND);
		assertTrue(length >= 30 * RATE);
		for (int i = 0; i < length - FRAME; ++i) {
			assertAt(i, 1024 + Math.round(i * clock), RATE / 200);
			if (i > 0) {
				int step = film[i] - film[i - 1];
				assertTrue("step at " + i, step == 0 || step == 1);
			}
		}
	}

	@Test
	public void andWhereTheLoudspeakerIsTheFasterOne() {
		double clock = 1.0017;
		play(0, 0, 1800, 1024, clock);
		sound.end(30 * SECOND);
		for (int i = 1; i < length - FRAME; ++i) {
			assertAt(i, 1024 + Math.round(i * clock), RATE / 200);
			int step = film[i] - film[i - 1];
			assertTrue("step at " + i, step == 1 || step == 2);
		}
	}

	@Test
	public void aFrameThatIsToldWronglyMovesNothing() {
		long place = play(1024, 0, 60, 1024, 1);
		sound.frame(SECOND, 1024 + RATE + RATE / 10);
		play(place, 61, 59, 1024, 1);
		sound.end(2 * SECOND);
		assertAt(2 * RATE - FRAME, 1024 + 2 * RATE - FRAME, 0);
	}

	@Test
	public void aPauseOfTheSoundIsAsLongInTheFilm() {
		long place = play(1024, 0, 60, 1024, 1);
		// For a second nothing is heard, then it goes on.
		for (int i = 60; i < 120; ++i) {
			sound.frame(i * SECOND / 60, place);
		}
		long zero = place - 2 * RATE;
		play(place, 120, 60, zero, 1);
		sound.end(3 * SECOND);
		assertTrue(length >= 3 * RATE);
		assertAt(RATE + RATE / 2, 0, 0);
		assertAt(5 * RATE / 2, zero + 5 * RATE / 2, RATE / 200);
	}

	// Never: it is as long as the picture at each frame, so that the file
	// waits for nothing.
	@Test
	public void aSoundThatIsOffIsSilenceUpToThePicture() {
		for (int i = 0; i < 60; ++i) {
			// What reads the samples unheard goes on too.
			sound.frame(i * SECOND / 60, i * 256);
			assertEquals(i * FRAME, length);
		}
	}

	@Test
	public void oneTurnedOnLaterIsWhereItIsHeard() {
		for (int i = 0; i < 60; ++i) {
			sound.frame(i * SECOND / 60, 5120);
		}
		// The loudspeaker opens: the pair at 5120 is the first it plays.
		play(5120, 60, 60, 5120 - RATE, 1);
		sound.end(2 * SECOND);
		assertAt(RATE - 1, 0, 0);
		for (int i = RATE; i < 2 * RATE - FRAME; ++i) {
			assertAt(i, 5120 + i - RATE, 0);
		}
	}

	// A loudspeaker by radio says for a while that nothing was heard yet.
	@Test
	public void oneTurnedOnLaterIsWhereASlowLoudspeakerIsHeard() {
		for (int late : new int[]{3, 6, 9, 12, 18}) {
			length = 0;
			var sound = new FilmSound(RATE, this::take);
			for (int i = 0; i < 60; ++i) {
				sound.frame(i * SECOND / 60, 5120);
			}
			long place = 5120;
			for (int i = 60; i < 180; ++i) {
				while (place < 5120 + (i - 59) * FRAME + 2 * BLOCK) {
					sound.add(block(place));
					place += BLOCK;
				}
				sound.frame(i * SECOND / 60,
						5120 + Math.max(0, i - 60 - late) * FRAME);
			}
			sound.end(3 * SECOND);
			int begins = RATE + late * FRAME;
			assertAt(begins - 1, 0, 0);
			for (int i = begins; i < 5 * RATE / 2; ++i) {
				assertAt(i, 5120 + i - begins, 0);
			}
		}
	}

	// As a busy phone draws: the film has every block, whatever the frames.
	@Test
	public void framesThatComeSeldomTakeNothingFromTheSound() {
		var random = new Random(1);
		long place = 1024;
		long nanos = 0;
		while (nanos < 20 * SECOND) {
			long heard = 1024 + nanos * RATE / SECOND;
			sound.frame(nanos, heard);
			// 8 to 18 a second.
			nanos += SECOND / (8 + random.nextInt(11));
			while (place < 1024 + nanos * RATE / SECOND + 2 * BLOCK) {
				sound.add(block(place));
				place += BLOCK;
			}
		}
		sound.end(nanos);
		for (int i = FRAME; i < 20 * RATE; ++i) {
			assertAt(i, 1024 + i, 1);
		}
	}

	@Test
	public void aFilmUnderFifteenFramesHasItsSoundToo() {
		play(1024, 0, 5, 1024, 1);
		sound.end(SECOND);
		assertEquals(RATE, length);
		assertAt(100, 1124, 0);
	}

	@Test
	public void withoutAnyFrameItIsSilent() {
		sound.add(block(0));
		sound.end(SECOND);
		assertEquals(RATE, length);
		assertAt(5, 0, 0);
	}
}
