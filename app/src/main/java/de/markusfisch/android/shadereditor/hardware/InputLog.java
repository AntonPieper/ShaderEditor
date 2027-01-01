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
	// Hears what came by then, or not yet, and says whether it did.
	private interface Ear {
		boolean hear(@NonNull Object said, boolean came);
	}

	private record Row(long at, @NonNull Object said) {
	}

	// from: who says it. The picture and its sound may both listen.
	private record Channel(@NonNull Object from, @NonNull List<Row> rows) {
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
				holds(clock.get())) {
			channel.rows.add(new Row(at, said));
		}
	}

	// Once through it, under the lock of the log.
	public final class Replay {
		private final Map<Ear, Channel> heard = new HashMap<>();
		private final Map<Ear, Integer> next = new HashMap<>();
		private long until = Long.MIN_VALUE;

		// It hears what was so before at once. False where none was written.
		public boolean give(@NonNull Object key,
				@NonNull Consumer<Object> to) {
			return give(key, (Ear) (said, came) -> {
				if (came) {
					to.accept(said);
				}
				return came;
			});
		}

		private boolean give(@NonNull Object key, @NonNull Ear to) {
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
			return give(to.key(type, period), (Ear) to::hearAgain);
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

		private void go(Ear to, List<Row> rows) {
			int i = next.get(to);
			while (i < rows.size() && to.hear(rows.get(i).said,
					rows.get(i).at <= until)) {
				++i;
			}
			next.put(to, i);
		}
	}
}
