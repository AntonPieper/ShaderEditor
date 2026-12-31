package de.markusfisch.android.shadereditor.service;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

// The notifications that stand, as notificationEvents lists them (SPEC
// 3.2.1): each has a number while it stands. Of a notification only the
// colour and whether it is ongoing are handed on. Android's key is kept, in
// memory alone, to know one again. Any thread.
public final class NotificationList {
	// One that stands beyond these waits for a number.
	public static final int MOST = 32;
	// What happens to one, as a row says it.
	public static final int COMES = 1;
	public static final int THERE = 2;
	public static final int GOES = 3;

	public interface Listener {
		void row(int number, int what, int colour, boolean ongoing);

		// The rows of one change are told, or the access changed.
		void changed();
	}

	// time is when it was posted last: posted again, it is another one.
	public record Standing(@NonNull String key, int colour, boolean ongoing,
			long time) {
	}

	private static final class Entry {
		private int number = -1;
		private Standing is;
	}

	// In the order they came.
	private static final Map<String, Entry> entries = new LinkedHashMap<>();
	private static final Set<Listener> listeners = new CopyOnWriteArraySet<>();

	// all is what stands now.
	public static synchronized void sync(@NonNull List<Standing> all) {
		var now = new LinkedHashMap<String, Standing>();
		for (var standing : all) {
			now.put(standing.key(), standing);
		}
		// Those that went first: their numbers are free for the others.
		for (var key : new ArrayList<>(entries.keySet())) {
			if (!now.containsKey(key)) {
				var gone = entries.remove(key);
				if (gone.number >= 0) {
					tell(gone, GOES);
				}
			}
		}
		for (var standing : now.values()) {
			var entry = entries.get(standing.key());
			if (entry == null) {
				entry = new Entry();
				entries.put(standing.key(), entry);
			}
			boolean news = !standing.equals(entry.is);
			entry.is = standing;
			if (entry.number >= 0 && news) {
				tell(entry, THERE);
			}
		}
		for (var entry : entries.values()) {
			if (entry.number < 0 && (entry.number = free()) >= 0) {
				tell(entry, COMES);
			}
		}
		tellChanged();
	}

	// The access changed, the list did not.
	public static synchronized void tellChanged() {
		for (var listener : listeners) {
			listener.changed();
		}
	}

	// listener is told of those that stand, as coming.
	public static synchronized void add(@NonNull Listener listener) {
		for (var entry : entries.values()) {
			if (entry.number >= 0) {
				listener.row(entry.number, COMES, entry.is.colour(),
						entry.is.ongoing());
			}
		}
		listeners.add(listener);
	}

	public static synchronized void remove(@NonNull Listener listener) {
		listeners.remove(listener);
	}

	private static void tell(@NonNull Entry entry, int what) {
		for (var listener : listeners) {
			listener.row(entry.number, what, entry.is.colour(),
					entry.is.ongoing());
		}
	}

	private static int free() {
		var taken = new boolean[MOST];
		for (var entry : entries.values()) {
			if (entry.number >= 0) {
				taken[entry.number] = true;
			}
		}
		for (int i = 0; i < MOST; ++i) {
			if (!taken[i]) {
				return i;
			}
		}
		return -1;
	}

	private NotificationList() {
	}
}
