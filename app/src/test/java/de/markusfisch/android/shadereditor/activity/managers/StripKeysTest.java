package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StripKeysTest {
	// Tab and ( ) ; / = * { }
	private static final int KEYS = 9;

	private static int px(double dp, double density) {
		return (int) Math.round(dp * density);
	}

	// A strip dp wide at density with inset px of padding at each side,
	// 4 dp of its own, as the layout has them.
	private static int room(int dp, double density, int inset) {
		return px(dp, density) - 2 * (px(4, density) + inset);
	}

	private static int key(int dp, double density, int count, int inset) {
		return StripKeys.width(room(dp, density, inset), count,
				px(1, density), px(36, density), px(44, density));
	}

	private static int hairline(double density) {
		return px(1, density);
	}

	private static void assertAllShow(int dp, double density, int count,
			int inset) {
		int key = key(dp, density, count, inset);
		int keys = count * key + (count - 1) * hairline(density);
		int room = room(dp, density, inset);
		assertTrue(dp + " dp: " + keys + " of " + room, keys <= room);
		assertEquals(0, StripKeys.halfKey(room, keys, key, hairline(density)));
	}

	@Test
	public void everyKeyShowsWholeOnOrdinaryPhones() {
		assertAllShow(360, 3.0, KEYS, 0);
		assertAllShow(384, 2.8125, KEYS, 0);
		assertAllShow(393, 2.75, KEYS, 0);
		assertAllShow(411, 2.625, KEYS, 0);
		assertAllShow(448, 2.5, KEYS, 0);
		// Without Tab.
		assertAllShow(360, 3.0, KEYS - 1, 0);
	}

	@Test
	public void aKeyIsAsWideAsTheRoomAllowsAtMost44dp() {
		assertEquals(px(44, 2.5), key(448, 2.5, KEYS, 0));
		assertEquals(px(44, 3.0), key(420, 3.0, 8, 0));
		// 360 dp: (352 - 8) / 9 = 38.2 dp
		assertEquals(38 * 3, key(360, 3.0, KEYS, 0));
	}

	@Test
	public void aKeyIsAt36dpAtLeast() {
		assertEquals(px(36, 3.0), key(320, 3.0, KEYS, 0));
		assertEquals(px(36, 3.0), key(340, 3.0, KEYS, 0));
		assertEquals(px(36, 3.0), key(200, 3.0, KEYS, 0));
	}

	@Test
	public void aSideInsetTakesRoomOfTheKeys() {
		int inset = px(24, 3.0);
		assertTrue(key(393, 2.75, KEYS, inset) <= key(393, 2.75, KEYS, 0));
		assertAllShow(393, 3.0, KEYS, inset);
	}

	@Test
	public void on320dpTheLastKeyEndsOnHalfAKey() {
		double density = 3.0;
		int key = key(320, density, KEYS, 0);
		int keys = KEYS * key + (KEYS - 1) * hairline(density);
		int room = room(320, density, 0);
		assertTrue(keys > room);
		int room2 = room - StripKeys.halfKey(room, keys, key,
				hairline(density));
		int rest = room2 % (key + hairline(density));
		assertTrue(rest >= key * 45 / 100 && rest <= key * 55 / 100);
	}

	@Test
	public void keysThatFitGiveUpNothing() {
		assertEquals(0, StripKeys.halfKey(1000, 900, 100, 3));
		// An edge already cutting at 50 % stays.
		assertEquals(0, StripKeys.halfKey(103 + 50, 900, 100, 3));
	}
}
