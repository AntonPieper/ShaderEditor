package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The earlier pictures of one state, in one small file beside its list: what
 * a write would delete stays, with the time it was written, the seconds in
 * which the state had changed by then and how long it stood. They lie further
 * apart the older they are, counted in seconds of change, and the ones where
 * somebody stopped stay longer. The one gone back from last is marked and
 * stays until one goes back the next time. KeptStore says where it lies;
 * the bytes are files in the same folder, shared with the lists.
 */
final class Earlier {
	/** Over one of these, one goes; the state that runs counts too. */
	static final long MOST_BYTES = 12_000_000;
	static final int MOST_PICTURES = 24;
	// So that the youngest do not count as far apart.
	private static final double YOUNG_S = 32;
	// What was gone back from once stands as if it had ten minutes.
	private static final double LEFT_S = 600;

	/**
	 * One picture: its values, and common, what was shared then, only of one
	 * that was left. quiet: how long nothing came in from a hand after the
	 * look that took such an input in, -1 while nothing has yet, 0 where it
	 * took none.
	 */
	static final class Shot {
		final int id;
		final long when;
		final long run;
		final long stood;
		long quiet;
		boolean left;
		boolean was;
		// Left by a Restart, the last one: its shared pictures come back
		// with it.
		boolean restarted;
		final Map<String, KeptStore.Value> values;
		final Map<String, KeptStore.Value> common;

		Shot(int id, long when, long run, long stood, long quiet,
				boolean left, Map<String, KeptStore.Value> values,
				Map<String, KeptStore.Value> common) {
			this.id = id;
			this.when = when;
			this.run = run;
			this.stood = stood;
			this.quiet = quiet;
			this.left = left;
			this.values = values;
			this.common = common;
		}

		boolean holdsWorld() {
			return KeptWorld.isIn(values.keySet());
		}

		/** How long it stood, as far as now says. */
		long stoodAt(long now) {
			return Math.max(stood, quiet < 0 ? Math.max(0, now - when) : quiet);
		}
	}

	// The oldest first.
	final List<Shot> shots = new ArrayList<>();
	// Of the picture in the list now: when it was written, 0 if not known,
	// the milliseconds of change so far, and whether input came in for it.
	long when;
	long run;
	boolean took;
	// When the list got it: later than when, where one went back to it.
	long arrived;
	private int last;

	/**
	 * The list holds another picture than before. lost: the old one holds
	 * something the new one does not, so it stays as an earlier one.
	 */
	Shot replaced(Map<String, KeptStore.Value> before, boolean lost,
			KeptStore.Since since) {
		if (since.handAt() != 0) {
			for (Shot shot : shots) {
				if (shot.quiet < 0) {
					shot.quiet = Math.max(0, since.handAt() - shot.when);
				}
			}
		}
		Shot added = null;
		if (lost) {
			added = add(before, null, when, since.stoodUntil() > arrived
							? since.stoodUntil() - arrived : 0,
					!took ? 0 : since.handAt() == 0 ? -1
							: Math.max(0, since.handAt() - arrived), false);
		}
		run += Math.max(0, since.run());
		put(since.now(), since.now());
		took = since.handAt() != 0;
		return added;
	}

	/** The list holds a picture of when from now on. */
	void put(long when, long now) {
		this.when = when;
		arrived = now;
		took = false;
	}

	/** Adds the picture in values; left marks it as the one gone back from. */
	Shot add(Map<String, KeptStore.Value> values,
			Map<String, KeptStore.Value> common, long when, long stood,
			long quiet, boolean left) {
		boolean was = false;
		boolean restarted = false;
		// The same again, as after a write that was cut off, is one.
		for (int i = shots.size() - 1; i >= 0; --i) {
			Shot shot = shots.get(i);
			if (shot.values.equals(values) &&
					(common == null ? shot.common == null
							: common.equals(shot.common))) {
				was = shot.was || shot.left;
				restarted |= shot.restarted;
				shots.remove(i);
			}
		}
		if (left) {
			for (Shot shot : shots) {
				if (shot.left) {
					shot.left = false;
					shot.was = true;
				}
			}
		}
		Shot shot = new Shot(++last, when, run, stood, quiet, left,
				new LinkedHashMap<>(values),
				common != null ? new LinkedHashMap<>(common) : null);
		shot.was = was;
		shot.restarted = restarted;
		shots.add(shot);
		return shot;
	}

	/** The one marked as left, or null. */
	Shot left() {
		for (Shot shot : shots) {
			if (shot.left) {
				return shot;
			}
		}
		return null;
	}

	Shot shot(int id) {
		for (Shot shot : shots) {
			if (shot.id == id) {
				return shot;
			}
		}
		return null;
	}

	/**
	 * Drops pictures while there are too many or too large ones beside
	 * current, the one in the list. length: the bytes a value takes.
	 */
	void thin(Map<String, KeptStore.Value> current, long now, Length length,
			Beside beside) {
		while (shots.size() + 1 > MOST_PICTURES ||
				bytes(current, length, beside) > MOST_BYTES) {
			int at = weakest(shots, run, now);
			if (at < 0) {
				return;
			}
			shots.remove(at);
		}
	}

	/** Drops the one that is missed least, also what thin() never does. */
	Shot dropWeakest(long now) {
		return shots.remove(Math.max(0, weakest(shots, run, now)));
	}

	interface Length {
		long of(KeptStore.Value value);
	}

	/** What the small picture beside a shot takes. */
	interface Beside {
		long of(Map<String, KeptStore.Value> values);
	}

	private long bytes(Map<String, KeptStore.Value> current, Length length,
			Beside beside) {
		Set<String> counted = new HashSet<>();
		long bytes = 0;
		for (Shot shot : shots) {
			bytes += beside.of(shot.values);
		}
		List<Map<String, KeptStore.Value>> all = new ArrayList<>();
		all.add(current);
		for (Shot shot : shots) {
			all.add(shot.values);
			if (shot.common != null) {
				all.add(shot.common);
			}
		}
		for (Map<String, KeptStore.Value> values : all) {
			for (KeptStore.Value value : values.values()) {
				if (counted.add(value.content())) {
					bytes += length.of(value);
				}
			}
		}
		return bytes;
	}

	/**
	 * Which one goes: the one whose going leaves the smallest step, as the
	 * age of its older neighbour over that of its newer one, and a step
	 * counts for more the longer the picture stood. Never the first, nor the
	 * one left, nor the newest, which is the one in the list (run: its
	 * seconds of change); -1 where none can.
	 */
	static int weakest(List<Shot> shots, long run, long now) {
		int weakest = -1;
		double least = Double.POSITIVE_INFINITY;
		for (int i = 1; i < shots.size(); ++i) {
			Shot shot = shots.get(i);
			// Nobody gets a world back that somebody left and that went.
			if (shot.left || shot.was && shot.holdsWorld()) {
				continue;
			}
			long newer = i + 1 < shots.size() ? shots.get(i + 1).run : run;
			double step = Math.log(
					((run - shots.get(i - 1).run) / 1000.0 + YOUNG_S) /
							((run - newer) / 1000.0 + YOUNG_S));
			double stood = shot.stoodAt(now) / 1000.0;
			if (shot.was) {
				stood = Math.max(stood, LEFT_S);
			}
			step *= 1 + Math.log(1 + stood / 8) / Math.log(2);
			if (step < least) {
				least = step;
				weakest = i;
			}
		}
		return weakest;
	}

	/** An empty one where file is not there or is not whole. */
	static Earlier read(File file) throws IOException {
		byte[] bytes = StateFile.read(file);
		return bytes != null ? parse(bytes) : new Earlier();
	}

	static Earlier parse(byte[] bytes) throws KeptStore.Newer {
		var earlier = new Earlier();
		try (var data = KeptStore.opened(bytes)) {
			earlier.when = data.readLong();
			earlier.run = data.readLong();
			earlier.took = data.readBoolean();
			earlier.arrived = data.readLong();
			earlier.last = data.readInt();
			for (int i = data.readInt(); i > 0; --i) {
				int id = data.readInt();
				long when = data.readLong();
				long run = data.readLong();
				long stood = data.readLong();
				long quiet = data.readLong();
				boolean left = data.readBoolean();
				boolean was = data.readBoolean();
				boolean restarted = data.readBoolean();
				var values = KeptStore.values(data);
				var common = data.readBoolean() ? KeptStore.values(data)
						: null;
				var shot = new Shot(id, when, run, stood, quiet, left, values,
						common);
				shot.was = was;
				shot.restarted = restarted;
				earlier.shots.add(shot);
			}
			return earlier;
		} catch (KeptStore.Newer e) {
			throw e;
		} catch (IOException e) {
			return new Earlier();
		}
	}

	byte[] serialize() throws IOException {
		var body = new ByteArrayOutputStream();
		var data = new DataOutputStream(body);
		data.writeLong(when);
		data.writeLong(run);
		data.writeBoolean(took);
		data.writeLong(arrived);
		data.writeInt(last);
		data.writeInt(shots.size());
		for (Shot shot : shots) {
			data.writeInt(shot.id);
			data.writeLong(shot.when);
			data.writeLong(shot.run);
			data.writeLong(shot.stood);
			data.writeLong(shot.quiet);
			data.writeBoolean(shot.left);
			data.writeBoolean(shot.was);
			data.writeBoolean(shot.restarted);
			KeptStore.write(data, shot.values);
			data.writeBoolean(shot.common != null);
			if (shot.common != null) {
				KeptStore.write(data, shot.common);
			}
		}
		return KeptStore.sealed(body);
	}
}
