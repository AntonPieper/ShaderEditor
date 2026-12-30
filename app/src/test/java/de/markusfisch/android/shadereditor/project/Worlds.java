package de.markusfisch.android.shadereditor.project;

import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** A world to be kept, for tests outside this package. */
public final class Worlds {
	private Worlds() {
	}

	/**
	 * Adds to values and bytes a world of file with pages of length bytes
	 * each, all alike in size, and returns its name. Where length is more
	 * than a pass may hold, a page only claims it and takes a few bytes.
	 */
	public static String put(Map<String, KeptStore.Value> values,
			Map<KeptStore.Value, byte[]> bytes, String file, int pages,
			int length) {
		var random = new Random(1);
		var one = new byte[length];
		Map<Long, KeptStore.Value> all = new TreeMap<>();
		for (int i = 0; i < pages; ++i) {
			// Few large ones differ; many small ones are one piece.
			if (i == 0 || length > 1024) {
				one = new byte[Math.min(length, 1024)];
				if (length <= SharedState.MOST_PASS) {
					one = new byte[length];
				}
				random.nextBytes(one);
			}
			var page = KeptStore.Value.of(one);
			if (length > SharedState.MOST_PASS) {
				page = new KeptStore.Value(page.content(), length);
			}
			bytes.put(page, one);
			all.put(KeptWorld.at(i * 4, 0), page);
		}
		byte[] index = new KeptWorld(0, 0, 4, 4, 4, all).bytes();
		bytes.put(KeptStore.Value.of(index), index);
		String name = KeptWorld.name(file, "4x4 of 64x64 1\n" + file +
				"\nc R8 1");
		values.put(name, KeptStore.Value.of(index));
		return name;
	}
}
