package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

// Which row a picture gets: its own by the time stamp, or one that says
// that nothing is known.
public class ExposuresTest {
	private final Exposures exposures = new Exposures();
	private final List<String> rows = new ArrayList<>();

	@Test
	public void aPictureGetsWhatWasToldWithItsStamp() {
		// 20 is never shown, and 30 is told of before 25 would be.
		tell(10, 100);
		tell(20, 200);
		tell(30, 300);
		exposures.picture(10);
		assertRows(0, "10 0.01 100.0");
		exposures.picture(30);
		assertRows(0, "30 0.01 300.0");
		assertRows(0);
	}

	@Test
	public void aPictureThatIsShownFirstWaits() {
		exposures.picture(10);
		assertRows(1);
		tell(9, 90);
		assertRows(1);
		exposures.picture(20);
		assertRows(2);
		tell(10, 100);
		assertRows(1, "10 0.01 100.0");
		tell(20, 200);
		assertRows(0, "20 0.01 200.0");
	}

	@Test
	public void onceALaterOneIsToldAPictureHasNone() {
		exposures.picture(10);
		exposures.picture(20);
		tell(20, 200);
		assertRows(0, "10 -1.0 -1.0", "20 0.01 200.0");
	}

	// A camera whose stamps are of another clock, before or behind.
	@Test
	public void stampsThatNeverMeetGiveNoNumber() {
		tell(1000, 100);
		exposures.picture(10);
		assertRows(0, "10 -1.0 -1.0");

		for (int i = 0; i < Exposures.MOST_WAITING; ++i) {
			tell(1001 + i, 100);
			exposures.picture(5000 + i);
		}
		assertRows(Exposures.MOST_WAITING);
		exposures.picture(6000);
		assertRows(Exposures.MOST_WAITING, "5000 -1.0 -1.0");
	}

	@Test
	public void atTheEndThoseThatWaitAreGivenToo() {
		exposures.picture(10);
		assertEquals(0, exposures.take(true, this::add));
		assertEquals(List.of("10 -1.0 -1.0"), rows);
	}

	// Ten seconds from one frame to the next.
	@Test
	public void aSlowShaderGetsTheRowOfItsPicture() {
		exposures.picture(1);
		assertRows(1);
		for (int i = 1; i <= 300; ++i) {
			tell(i, 100);
		}
		assertRows(0, "1 0.01 100.0");
	}

	@Test
	public void whatIsToldLongAgoGoes() {
		for (int i = 1; i <= Exposures.MOST_TOLD + 1; ++i) {
			tell(i, 100);
		}
		exposures.picture(1);
		exposures.picture(2);
		assertRows(0, "1 -1.0 -1.0", "2 0.01 100.0");
	}

	@Test
	public void eachThatIsNotToldIsMinusOneAndTheBoostIsInTheIso() {
		exposures.tell(1, null, null, null);
		exposures.tell(2, 10_000_000L, null, 200);
		exposures.tell(3, null, 100, null);
		exposures.tell(4, 0L, 0, 100);
		exposures.tell(5, 10_000_000L, 100, 250);
		for (int i = 1; i <= 5; ++i) {
			exposures.picture(i);
		}
		assertRows(0, "1 -1.0 -1.0", "2 0.01 -1.0", "3 -1.0 100.0",
				"4 -1.0 -1.0", "5 0.01 250.0");
	}

	private void tell(long stamp, int iso) {
		exposures.tell(stamp, 10_000_000L, iso, null);
	}

	private void add(long stamp, float seconds, float iso) {
		rows.add(stamp + " " + seconds + " " + iso);
	}

	private void assertRows(int waiting, String... expected) {
		rows.clear();
		assertEquals(waiting, exposures.take(false, this::add));
		assertEquals(List.of(expected), rows);
	}
}
