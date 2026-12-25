package de.markusfisch.android.shadereditor.navigation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.Shot;

/**
 * A shader the person opened: the folder opened before it lies in, by
 * its key, and its path. from says where that is and name what it is
 * called, both null for the person's own library; opened when that was,
 * in milliseconds since the epoch, 0 for one that never was.
 */
public record LastOpened(@NonNull String key, @NonNull String path,
		@Nullable String from, @Nullable String name, @Nullable Shot shot,
		long opened) {
	// Before the key of a row that stands for a file of another folder.
	private static final String SEEN = "\u0000seen ";

	/** The key of its row where it is not of the library. */
	@NonNull
	String rowKey() {
		return SEEN + key + "/" + path;
	}

	/** Where the row with key leads, or null for any other row. */
	@Nullable
	public static Item.Place place(@Nullable String rowKey) {
		if (rowKey == null || !rowKey.startsWith(SEEN)) {
			return null;
		}
		int slash = rowKey.indexOf('/');
		return Item.Place.file(rowKey.substring(SEEN.length(), slash),
				rowKey.substring(slash + 1));
	}

	/**
	 * The shaders as Recent lists them: those opened, the last one first;
	 * while none is known to have been, as after an update, mine by their
	 * change. One of mine that is gone from latest is left out.
	 *
	 * @param library the key of the library, whose shaders latest lists
	 */
	@NonNull
	static List<LastOpened> order(@NonNull List<LastOpened> opened,
			@NonNull List<Contents.Entry> latest, @NonNull String library) {
		Map<String, Contents.Entry> mine = new HashMap<>();
		for (Contents.Entry entry : latest) {
			mine.put(entry.path(), entry);
		}
		List<LastOpened> order = new ArrayList<>();
		for (LastOpened one : opened) {
			if (one.from != null || mine.remove(one.path) != null) {
				order.add(one);
			}
		}
		if (order.isEmpty()) {
			for (Contents.Entry entry : latest) {
				order.add(new LastOpened(library, entry.path(), null, null,
						null, 0));
			}
		}
		return order;
	}
}
