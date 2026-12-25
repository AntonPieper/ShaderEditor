package de.markusfisch.android.shadereditor.activity.managers;

/**
 * The arithmetic of the signs of the row, in pixels: how wide one is and
 * where the room for signs that do not all fit ends.
 */
final class StripKeys {
	private StripKeys() {
	}

	/**
	 * The width of one of count signs in room: as wide as it allows,
	 * between min and max, and where not all fit, so wide that the last one
	 * shown is cut in half. It follows from nothing but these, so a sign
	 * never changes its width while one types.
	 */
	static int width(int room, int count, int min, int max) {
		if (count < 1) {
			return max;
		} else if (room / count >= min) {
			return Math.min(max, room / count);
		}
		// Halves shown, an odd number: 3 for a sign and a half.
		int halves = Math.max(1, (2 * room / min - 1) / 2) * 2 + 1;
		return Math.max(min, Math.min(max, 2 * room / halves));
	}

	/**
	 * What room, for signs of width key one after the other, with keys
	 * their width in all, has to give up so that its end cuts one in half,
	 * through its symbol, which stands in the middle: nothing where they
	 * all fit, nor where the end already cuts one between 45 % and 55 % of
	 * its width; never a sliver. The first stays whole: with less than one
	 * and a half, the end cuts the second where it is, or shows none of it.
	 */
	static int halfKey(int room, int keys, int key) {
		if (keys <= room || room <= key) {
			return 0;
		}
		int rest = room % key;
		if (rest >= key * 45 / 100 && rest <= key * 55 / 100) {
			return 0;
		}
		if (room < key + key / 2) {
			return rest * 4 >= key ? 0 : rest;
		}
		return ((rest - key / 2) % key + key) % key;
	}
}
