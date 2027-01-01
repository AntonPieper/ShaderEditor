package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// What fingers, sensors and the microphone said for a while, each thing with
// when it came, to be heard again. In memory alone. Any thread.
public final class InputLog {
	private record Row(long at, @NonNull Object said) {
	}

	private static final class Channel {
		// Who says it. The picture and its sound may both listen.
		private final Object from;
		private final List<Row> rows = new ArrayList<>();
		// What it says now is in no picture until then.
		private long after = Long.MIN_VALUE;

		private Channel(@NonNull Object from) {
			this.from = from;
		}
	}

	private final Map<Object, Channel> channels = new HashMap<>();
	private final Supplier<Long> clock;
	private long until;

	// Nothing that comes after until is in it.
	public InputLog(@NonNull Supplier<Long> clock, long until) {
		this.clock = clock;
		this.until = until;
	}

	// Returns when it ended, now or before.
	public synchronized long end() {
		return until = Math.min(until, clock.get());
	}

	// Nothing of it is left, also where it is being heard, and nothing comes.
	public synchronized void forget() {
		for (var channel : channels.values()) {
			channel.rows.clear();
		}
		channels.clear();
		until = Long.MIN_VALUE;
	}

	public synchronized boolean holds(long nanos) {
		return nanos <= until;
	}

	public long now() {
		return clock.get();
	}

	// state: what was so before, if anything.
	public synchronized void begin(@NonNull Object key, @NonNull Object from,
			@Nullable Object state) {
		if (!channels.containsKey(key)) {
			channels.put(key, new Channel(from));
			if (state != null) {
				add(key, from, Long.MIN_VALUE, state);
			}
		}
	}

	public synchronized void add(@NonNull Object key, @NonNull Object from,
			long at, @NonNull Object said) {
		var channel = channels.get(key);
		if (channel != null && channel.from == from &&
				holds(clock.get())) {
			channel.rows.add(new Row(Math.max(at, channel.after), said));
		}
	}

	// The picture at nanos has all that from said until now, whenever that
	// was, and nothing of what it says later, though it may have been before.
	public synchronized void seen(@NonNull Object from, long nanos) {
		for (var channel : channels.values()) {
			var rows = channel.rows;
			for (int i = rows.size() - 1; channel.from == from && i >= 0 &&
					rows.get(i).at > nanos; --i) {
				rows.set(i, new Row(nanos, rows.get(i).said));
			}
			channel.after = channel.from == from ? nanos + 1 : channel.after;
		}
	}

	// Once through it, under the lock of the log.
	public final class Replay {
		private final Map<Consumer<Object>, Channel> heard = new HashMap<>();
		private final Map<Consumer<Object>, Integer> next = new HashMap<>();
		private long until = Long.MIN_VALUE;

		// It hears what was so before at once. False where none was written.
		public boolean give(@NonNull Object key,
				@NonNull Consumer<Object> to) {
			synchronized (InputLog.this) {
				var channel = channels.get(key);
				if (channel != null) {
					heard.put(to, channel);
					next.put(to, 0);
					go(to, channel.rows);
				}
				return channel != null;
			}
		}

		public boolean give(@NonNull AbstractListener to, int type,
				int period) {
			return give(to.key(type, period), to::hearAgain);
		}

		// All hear what came until then, before this returns.
		public void goTo(long until) {
			synchronized (InputLog.this) {
				this.until = until;
				for (var each : heard.entrySet()) {
					go(each.getKey(), each.getValue().rows);
				}
			}
		}

		private void go(Consumer<Object> to, List<Row> rows) {
			int i = next.get(to);
			while (i < rows.size() && rows.get(i).at <= until) {
				to.accept(rows.get(i++).said);
			}
			next.put(to, i);
		}
	}
}
