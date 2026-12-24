package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StripKeysTest {
	private static final int MIN = 36 * 3;
	private static final int MAX = 44 * 3;
	private static final int KEYS = 10;

	private static int width(int dp, int count) {
		return StripKeys.width(dp * 3, count, MIN, MAX);
	}

	@Test
	public void signsThatFitAreWholeAndAtMost44dp() {
		assertEquals(MAX, width(600, KEYS));
		assertEquals(40 * 3, width(400, KEYS));
		assertEquals(MIN, width(360, KEYS));
	}

	@Test
	public void whereNotAllFitTheLastIsCutInHalf() {
		for (int dp = 60; dp < 360; ++dp) {
			int key = width(dp, KEYS);
			assertTrue(dp + " dp: " + key, key >= MIN && key <= MAX);
			int end = dp * 3 - StripKeys.halfKey(dp * 3, KEYS * key, key);
			int rest = end % key;
			assertTrue(dp + " dp: " + rest + " of " + key,
					end > 0 && rest >= key * 45 / 100 &&
							rest <= key * 55 / 100);
		}
	}

	@Test
	public void signsThatFitGiveUpNothing() {
		assertEquals(0, StripKeys.halfKey(1000, 900, 100));
		assertEquals(0, StripKeys.halfKey(150, 900, 100));
	}
}
