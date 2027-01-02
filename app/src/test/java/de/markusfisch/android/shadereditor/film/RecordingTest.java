package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.film.Recording.Stretch;

public class RecordingTest {
	private static final long END = Long.MAX_VALUE;

	// Ten frames a second and a key frame each second; there is a gap where
	// two are further apart.
	private static List<Stretch> taken(int seconds, long... missing) {
		var shown = new ArrayList<Long>();
		var keys = new ArrayList<Integer>();
		for (long at = 0; at < seconds * 1000000L; at += 100000) {
			if (at % 1000000 == 0) {
				keys.add(shown.size());
			}
			boolean there = true;
			for (long gap : missing) {
				there &= at != gap;
			}
			if (there) {
				shown.add(at);
			}
		}
		return Recording.stretches(shown, keys, (nanos, from, to) -> {
			for (int i = from + 1; i <= to && i < nanos.length; ++i) {
				if (nanos[i] - nanos[i - 1] > 150000000) {
					return true;
				}
			}
			return false;
		});
	}

	@Test
	public void whatRanSmoothlyIsTakenFromKeyFrameToKeyFrame() {
		assertEquals(List.of(new Stretch(0, END)), taken(5));
		assertEquals(List.of(new Stretch(0, 2000000),
				new Stretch(3000000, END)), taken(5, 2500000));
		// The one before the key frame is missing.
		assertEquals(List.of(new Stretch(0, 2000000),
				new Stretch(3000000, END)), taken(5, 2900000));
		assertEquals(List.of(new Stretch(1000000, 4000000)),
				taken(5, 500000, 4500000));
		assertEquals(List.of(new Stretch(1000000, 2000000),
						new Stretch(3000000, 4000000)),
				taken(5, 500000, 2500000, 4500000));
		assertEquals(List.of(), taken(2, 500000, 1500000));
		assertEquals(List.of(), taken(0));
	}
}
