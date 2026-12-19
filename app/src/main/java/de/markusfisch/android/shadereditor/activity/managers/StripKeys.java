package de.markusfisch.android.shadereditor.activity.managers;

/**
 * The arithmetic of the keys of the strip, in pixels: how wide a key is
 * and where the room for keys that do not all fit ends.
 */
final class StripKeys {
	private StripKeys() {
	}

	/**
	 * The width of one of count keys with a hairline between each two in
	 * a strip room wide: as wide as the room allows, between min and max.
	 * It follows from nothing but these, so a key never changes its
	 * width while one types.
	 */
	static int width(int room, int count, int hairline, int min, int max) {
		if (count < 1) {
			return max;
		}
		int fit = (room - (count - 1) * hairline) / count;
		return Math.max(min, Math.min(max, fit));
	}

	/**
	 * What room, for cells of width key one after the other, with keys
	 * their width in all, has to give up so that its end cuts a key in
	 * half, through its symbol, which stands in the middle of the key:
	 * nothing where they all fit, nor where the end already cuts one
	 * between 45 % and 55 % of its width; never a sliver.
	 */
	static int halfKey(int room, int keys, int key, int hairline) {
		int pitch = key + hairline;
		if (keys <= room || room <= key) {
			return 0;
		}
		int rest = room % pitch;
		if (rest >= key * 45 / 100 && rest <= key * 55 / 100) {
			return 0;
		}
		return ((rest - key / 2) % pitch + pitch) % pitch;
	}
}
