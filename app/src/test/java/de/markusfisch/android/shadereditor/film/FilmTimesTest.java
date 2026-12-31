package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class FilmTimesTest {
	private static final long SECOND = 1_000_000_000L;
	// Any time of the phone's clock.
	private static final long NOW = 123_456_789_012L;

	private final FilmTimes times = new FilmTimes();

	private int taken(int fps, int seconds, long jitter) {
		var random = new Random(1);
		int taken = 0;
		for (int i = 0; i < fps * seconds; ++i) {
			long at = i * SECOND / fps + (i == 0 || jitter == 0 ? 0
					: random.nextLong() % jitter);
			if (times.frame(NOW + at, true) != FilmTimes.SKIPPED) {
				++taken;
			}
		}
		return taken;
	}

	@Test
	public void aSlowShaderKeepsItsSpeed() {
		for (int i = 0; i < 48; ++i) {
			long at = i * SECOND / 24;
			assertEquals(at, times.frame(NOW + at, true));
		}
	}

	@Test
	public void everyFrameOfAScreenOf60IsTaken() {
		assertEquals(600, taken(60, 10, 0));
	}

	@Test
	public void alsoWhereTheyComeUnevenly() {
		assertEquals(600, taken(60, 10, 3_000_000L), 3);
	}

	@Test
	public void ofAFasterScreenAtMost60ASecond() {
		assertEquals(600, taken(120, 10, 0), 1);
	}

	@Test
	public void whatTheEncoderDoesNotTakeIsLeftOutAndMovesNothing() {
		assertEquals(0, times.frame(NOW, true));
		assertEquals(FilmTimes.SKIPPED,
				times.frame(NOW + SECOND / 60, false));
		assertEquals(2 * SECOND / 60,
				times.frame(NOW + 2 * SECOND / 60, true));
	}

	@Test
	public void itBeginsWithTheFirstFrameThatIsTaken() {
		times.frame(NOW, false);
		assertFalse(times.hasBegun());
		assertEquals(0, times.frame(NOW + SECOND, true));
		assertTrue(times.hasBegun());
	}

	@Test
	public void itIsOverAfterItsLongestTime() {
		times.frame(NOW, true);
		assertFalse(times.isOver(NOW + FilmTimes.LONGEST));
		assertTrue(times.isOver(NOW + FilmTimes.LONGEST + 1));
		assertEquals(FilmTimes.SKIPPED,
				times.frame(NOW + FilmTimes.LONGEST + 1, true));
	}

	@Test
	public void onlyAPictureThatRestsHasALastFrame() {
		assertFalse(times.wantsLast(NOW));
		times.frame(NOW, true);
		assertFalse(times.wantsLast(NOW + SECOND / 60));
		assertTrue(times.wantsLast(NOW + 5 * SECOND));
		assertEquals(5 * SECOND, times.end(NOW + 5 * SECOND));
		assertEquals(5 * SECOND, times.last());
	}

	@Test
	public void theLastFrameIsWithinTheLongestTime() {
		times.frame(NOW, true);
		assertEquals(FilmTimes.LONGEST, times.end(NOW + 31 * SECOND));
	}
}
