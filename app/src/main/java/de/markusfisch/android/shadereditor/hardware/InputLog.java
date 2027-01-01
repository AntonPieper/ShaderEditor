package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// What fingers, sensors and the microphone said for a while, each thing with
// when it came, to be heard again. In memory alone. Any thread.
public final class InputLog {
	public interface Clock {
		long nanoTime();
	}

	public interface To {
		void hear(@NonNull Object said);
	}

	private record Row(long at, @NonNull Object said) {
	}

	// from: who says it. The picture and its sound may both listen.
	private record Channel(@NonNull Object from, @NonNull List<Row> rows) {
	}

	private final Map<Object, Channel> channels = new HashMap<>();
	private final Clock clock;
	private long until;

	// Nothing that comes after until is in it.
	public InputLog(@NonNull Clock clock, long until) {
		this.clock = clock;
		this.until = until;
	}

	// Returns when it ended, now or before.
	public synchronized long end() {
		return until = Math.min(until, clock.nanoTime());
	}

	long now() {
		return clock.nanoTime();
	}

	// state: what was so before, if anything.
	public synchronized void begin(@NonNull Object key, @NonNull Object from,
			@Nullable Object state) {
		if (!channels.containsKey(key)) {
			channels.put(key, new Channel(from, new ArrayList<>()));
			if (state != null) {
				add(key, from, Long.MIN_VALUE, state);
			}
		}
	}

	public synchronized void add(@NonNull Object key, @NonNull Object from,
			long at, @NonNull Object said) {
		var channel = channels.get(key);
		if (channel != null && channel.from == from &&
				clock.nanoTime() <= until) {
			channel.rows.add(new Row(at, said));
		}
	}

	// Once through it.
	public final class Replay {
		private final Map<To, Channel> heard = new HashMap<>();
		private final Map<To, Integer> next = new HashMap<>();
		private long until = Long.MIN_VALUE;

		// It hears what was so before at once. False where none was written.
		public synchronized boolean give(@NonNull Object key, @NonNull To to) {
			var channel = channels.get(key);
			if (channel != null) {
				heard.put(to, channel);
				next.put(to, 0);
				go(to, channel.rows);
			}
			return channel != null;
		}

		public boolean give(@NonNull AbstractListener to, int type,
				int period) {
			return give(to.key(type, period), to::hearAgain);
		}

		// All hear what came until then, before this returns.
		public synchronized void goTo(long until) {
			this.until = until;
			for (var each : heard.entrySet()) {
				go(each.getKey(), each.getValue().rows);
			}
		}

		private void go(To to, List<Row> rows) {
			int i = next.get(to);
			while (i < rows.size() && rows.get(i).at <= until) {
				to.hear(rows.get(i++).said);
			}
			next.put(to, i);
		}
	}
}
