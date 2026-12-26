package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

// What the outputs with keep=yes of one shader held last: bytes under names
// (KeptStore), whose meaning only the shader knows. The bytes are in memory
// only on their way: from the GPU until they are written, from the storage
// until a build has them, and while the app is out of sight, as the context
// may go then. What was kept under names the text no longer has waits, as
// somebody who types a name or a size writes many that are none.
public final class Keep {
	// Used on one thread of Keep's own.
	public interface Storage {
		@NonNull
		KeptStore.Kept read() throws IOException;

		@Nullable
		byte[] bytes(@NonNull KeptStore.Value value) throws IOException;

		// Returns what it holds now, or null when the shader is deleted: it
		// is asked again, as that may be undone.
		@Nullable
		Map<String, KeptStore.Value> write(
				@NonNull Map<String, KeptStore.Value> values,
				@NonNull KeptStore.Bytes bytes) throws IOException;

		// See KeptStore.setAside().
		void setAside(boolean again) throws IOException;

		void back() throws IOException;
	}

	private record Move(@NonNull ProjectPath from, @NonNull ProjectPath to) {
	}

	// What a Restart is still to put aside, the first one or one after it.
	private enum Aside {
		NOTHING, FIRST, AGAIN
	}

	// What was kept as the storage could not take it, and the bytes it lacks.
	private record Unwritten(@NonNull Map<String, KeptStore.Value> values,
			@NonNull Map<KeptStore.Value, byte[]> held) {
	}

	/** A picture (ShaderEngine.setPlan) of a shader that can keep. */
	public interface Holder {
		@NonNull
		Keep keep();
	}

	// Between two looks at what it draws: doubled while each finds it
	// changed, as a world that always moves need not be written every second.
	private static final long SHORTEST_NS = 1000000000L;
	private static final long LONGEST_NS = 64 * SHORTEST_NS;
	// Most bytes that wait under names the text does not have.
	private static final long MOST_WAITING = 1 << 24;

	// In the order they were asked for, also of two screens: the next reads
	// what the one before wrote.
	private static final ExecutorService DISK =
			Executors.newSingleThreadExecutor(runnable -> {
				var thread = new Thread(runnable, "ShaderKeep");
				thread.setDaemon(true);
				return thread;
			});

	@NonNull
	private final Storage storage;
	// What is kept, the one that changed last at the end; null until it was
	// read, and where it could not be: it is not written over then, and not
	// read again, as the shader started without it.
	@Nullable
	private Map<String, KeptStore.Value> values;
	// The bytes of some of them, and by name what looks found that is not
	// compared with them yet.
	private final Map<KeptStore.Value, byte[]> held = new HashMap<>();
	private Map<String, byte[]> found = new HashMap<>();
	// The names of the build that was looked at last.
	@NonNull
	private Map<String, Boolean> running = Map.of();
	private boolean unread;
	private boolean unwritten;
	// Until that is done nothing is written over it. On DISK only.
	@NonNull
	private Aside aside = Aside.NOTHING;
	// What aside in the storage would have, had it been written: only here,
	// until Undo or another Restart. On DISK only.
	@Nullable
	private Unwritten lost;
	// Of the looks begun, the newest that was taken.
	private int looks;
	private int taken;
	// The renames so far, as a build has the names of when it was made; how
	// many of them, and of the Restarts, values does not know yet.
	private final List<Move> moves = new ArrayList<>();
	private int moving;
	private int restarting;
	// Whether what went aside is from a Restart of this run of the app.
	private boolean undoable;
	@Nullable
	private Said problem;
	private volatile Runnable onProblem = () -> {
	};
	// Whether a build may still ask for held.
	private volatile boolean needed;
	private volatile boolean changing;
	private volatile long pause = SHORTEST_NS;

	public Keep(@NonNull Storage storage) {
		this.storage = storage;
	}

	static void later(@NonNull Runnable work) {
		DISK.execute(work);
	}

	// A build will ask for it, until done().
	void need() {
		needed = true;
	}

	// Whether get() has all of names without a load().
	synchronized boolean isLoaded(@NonNull Collection<String> names) {
		if (values == null || moving > 0) {
			return unread;
		}
		for (var name : names) {
			var value = restarting > 0 ? null : values.get(name);
			if (value != null && !found.containsKey(name) &&
					!held.containsKey(value)) {
				return false;
			}
		}
		return true;
	}

	// Waits for the storage.
	void load(@NonNull Collection<String> names) {
		try {
			DISK.submit(() -> read(names)).get();
		} catch (ExecutionException e) {
			throw new IllegalStateException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void read(@NonNull Collection<String> names) {
		try {
			Map<String, KeptStore.Value> values;
			synchronized (this) {
				values = this.values;
				if (unread) {
					return;
				}
			}
			if (values == null) {
				var kept = storage.read();
				synchronized (this) {
					this.values = kept.values();
				}
				if (kept.damaged()) {
					note(Said.Kind.KEEP_DAMAGED);
				}
			}
			for (var name : names) {
				read(name);
			}
			synchronized (this) {
				// The build that asked may have gone meanwhile.
				drop();
			}
		} catch (IOException | OutOfMemoryError e) {
			synchronized (this) {
				unread = true;
				values = null;
				held.clear();
			}
			note(Said.Kind.KEEP_NOT_READ);
		}
	}

	private void read(@NonNull String name) throws IOException {
		KeptStore.Value value;
		synchronized (this) {
			value = values != null ? values.get(name) : null;
			if (value == null || held.containsKey(value)) {
				return;
			}
		}
		var bytes = storage.bytes(value);
		synchronized (this) {
			if (bytes != null) {
				held.put(value, bytes);
			} else if (values != null) {
				values.remove(name);
			}
		}
		if (bytes == null) {
			note(Said.Kind.KEEP_DAMAGED);
		}
	}

	// GL thread. What is kept under name, or null; waits only for what
	// load() was not asked for.
	@Nullable
	byte[] get(@NonNull String name) {
		needed = true;
		if (!isLoaded(List.of(name))) {
			load(List.of(name));
		}
		synchronized (this) {
			var bytes = found.get(name);
			return bytes != null || values == null || restarting > 0
					? bytes : held.get(values.get(name));
		}
	}

	// How many renames there were: what a build made now knows.
	synchronized int era() {
		return moves.size();
	}

	// What file was called then is now.
	@NonNull
	synchronized ProjectPath now(@NonNull ProjectPath file, int era) {
		for (var move : moves.subList(era, moves.size())) {
			file = KeptStore.renamed(file, move.from, move.to);
		}
		return file;
	}

	@VisibleForTesting
	synchronized int held() {
		return held.size() + found.size();
	}

	boolean isNeeded() {
		return needed;
	}

	// The build that draws has what it asked for.
	synchronized void done() {
		needed = false;
		drop();
	}

	private void drop() {
		if (!needed && !unwritten) {
			held.clear();
		}
	}

	synchronized int nextLook() {
		return ++looks;
	}

	// Any thread. What look found of all the build keeps, under the names of
	// era; an older look than was taken is dropped. needed: a build may ask
	// for it soon.
	synchronized void take(int look, int era,
			@NonNull Map<String, byte[]> all, boolean needed) {
		if (values == null || look <= taken) {
			return;
		}
		taken = look;
		for (var move : moves.subList(era, moves.size())) {
			all = KeptStore.renamed(all, move.from, move.to);
		}
		found.putAll(all);
		this.needed |= needed;
		var named = all;
		DISK.execute(() -> compare(named));
	}

	// GL thread. What was to be kept could not be read: told until a look
	// can. Behind the looks before it, which would take that back.
	void missed() {
		DISK.execute(() -> {
			synchronized (this) {
				// Else it is told that nothing is kept.
				if (values == null) {
					return;
				}
			}
			set(Said.of(Said.Kind.KEEP_NOT_WRITTEN));
		});
	}

	private void compare(@NonNull Map<String, byte[]> all) {
		boolean stored;
		var now = new HashMap<String, KeptStore.Value>();
		for (var one : all.entrySet()) {
			now.put(one.getKey(), KeptStore.Value.of(one.getValue()));
		}
		synchronized (this) {
			// By identity: not what a newer look found.
			found.values().removeAll(all.values());
			if (values == null) {
				return;
			}
			var names = new HashMap<String, Boolean>();
			boolean changed = false;
			for (var one : now.entrySet()) {
				names.put(one.getKey(), true);
				held.put(one.getValue(), all.get(one.getKey()));
				if (!one.getValue().equals(values.get(one.getKey()))) {
					values.remove(one.getKey());
					values.put(one.getKey(), one.getValue());
					changed = true;
				}
			}
			held.keySet().retainAll(values.values());
			running = names;
			unwritten |= changed;
			changing = unwritten;
			stored = !unwritten;
			pause = changing ? Math.min(2 * pause, LONGEST_NS) : SHORTEST_NS;
		}
		write();
		if (stored) {
			takeBack(Said.Kind.KEEP_NOT_WRITTEN);
		}
	}

	// GL thread. Restart: all that is kept goes aside, with what the look
	// just taken found, and nothing is kept of a look begun before. again:
	// what the Restart before put aside stays there, if it did. False where
	// there is nothing to undo.
	synchronized boolean restart(boolean again) {
		taken = looks;
		boolean stays = again && undoable;
		if (values == null || values.isEmpty() && found.isEmpty()) {
			undoable = stays;
			return stays;
		}
		found = new HashMap<>();
		undoable = true;
		++restarting;
		DISK.execute(() -> {
			if (!stays) {
				write();
			}
			synchronized (this) {
				--restarting;
				if (!stays) {
					lost = unwritten && values != null
							? new Unwritten(new LinkedHashMap<>(values),
									new HashMap<>(held)) : null;
				}
				// Null where a load before this one failed.
				if (values != null) {
					values.clear();
				}
				held.clear();
				pause = SHORTEST_NS;
				// One that is still to be done has the painting.
				aside = aside == Aside.FIRST || !stays
						? Aside.FIRST : Aside.AGAIN;
				unwritten = values != null;
			}
			write();
			takeBack(Said.Kind.KEEP_DAMAGED);
		});
		return true;
	}

	// GL thread. Undo of the last restart(): what went aside is kept again,
	// in place of what was found since. Waits for the storage. False where
	// that cannot be done, and what runs is kept as before.
	boolean back() {
		synchronized (this) {
			if (!undoable) {
				return false;
			}
			taken = looks;
			found = new HashMap<>();
			needed = true;
		}
		try {
			return DISK.submit(this::bringBack).get();
		} catch (ExecutionException e) {
			throw new IllegalStateException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	private boolean bringBack() {
		// Else it never went.
		if (aside != Aside.FIRST) {
			try {
				storage.back();
			} catch (IOException e) {
				// Nothing went aside where nothing was ever written.
				if (lost == null) {
					set(Said.of(Said.Kind.KEEP_NOT_WRITTEN));
					return false;
				}
			}
		}
		aside = Aside.NOTHING;
		var lost = this.lost;
		this.lost = null;
		synchronized (this) {
			// They are read anew.
			undoable = false;
			values = lost != null ? lost.values : null;
			unread = false;
			held.clear();
			unwritten = lost != null;
			if (lost != null) {
				held.putAll(lost.held);
			}
			pause = SHORTEST_NS;
		}
		if (lost != null) {
			// Undo does not wait for that.
			DISK.execute(this::write);
			return true;
		}
		// What could not be written is not wanted anymore.
		takeBack(Said.Kind.KEEP_NOT_WRITTEN);
		// So that a Restart right after it knows that something is kept.
		read(List.of());
		return true;
	}

	private void write() {
		Map<String, KeptStore.Value> all;
		Map<KeptStore.Value, byte[]> bytes;
		synchronized (this) {
			if (!unwritten || values == null) {
				drop();
				return;
			}
			dropWaiting(values);
			all = new LinkedHashMap<>(values);
			bytes = new HashMap<>(held);
			unwritten = false;
		}
		Map<String, KeptStore.Value> written = null;
		boolean failed = false;
		try {
			if (aside != Aside.NOTHING) {
				storage.setAside(aside == Aside.AGAIN);
				aside = Aside.NOTHING;
			}
			// Nothing kept is no list.
			written = all.isEmpty() ? all : storage.write(all, bytes::get);
		} catch (IOException e) {
			failed = true;
		}
		synchronized (this) {
			if (written == null) {
				unwritten = true;
				// A build that was done meanwhile had them dropped.
				held.putAll(bytes);
			} else if (values != null) {
				// Gone behind its back: the next look brings it again.
				for (var one : all.entrySet()) {
					if (!written.containsKey(one.getKey()) &&
							one.getValue().equals(values.get(one.getKey()))) {
						values.remove(one.getKey());
					}
				}
			}
			drop();
		}
		if (failed) {
			set(Said.of(Said.Kind.KEEP_NOT_WRITTEN));
		} else if (written != null) {
			takeBack(Said.Kind.KEEP_NOT_WRITTEN);
		}
	}

	// What waits longest goes first.
	private void dropWaiting(@NonNull Map<String, KeptStore.Value> values) {
		long waiting = 0;
		for (var one : values.entrySet()) {
			waiting += running.containsKey(one.getKey()) ? 0
					: one.getValue().length();
		}
		for (Iterator<Map.Entry<String, KeptStore.Value>> it =
				values.entrySet().iterator(); waiting > MOST_WAITING; ) {
			var one = it.next();
			if (!running.containsKey(one.getKey())) {
				waiting -= one.getValue().length();
				it.remove();
			}
		}
	}

	// Any thread, once the project renamed from. What is under way has the
	// names of before.
	public synchronized void renamed(@NonNull ProjectPath from,
			@NonNull ProjectPath to) {
		moves.add(new Move(from, to));
		found = KeptStore.renamed(found, from, to);
		++moving;
		DISK.execute(() -> {
			synchronized (this) {
				--moving;
				if (values != null) {
					values = KeptStore.renamed(values, from, to);
					unwritten = true;
				}
				if (lost != null) {
					lost = new Unwritten(KeptStore.renamed(lost.values,
							from, to), lost.held);
				}
				running = KeptStore.renamed(running, from, to);
			}
			write();
		});
	}

	// Nanoseconds from one look to the next.
	long pause() {
		return pause;
	}

	// Whether the last look found another than the one before, or what it
	// found is still to be written.
	boolean isChanging() {
		return changing;
	}

	// The one that hears of a new problem(), or that there is none now, on
	// any thread.
	void setOnProblem(@NonNull Runnable onProblem) {
		this.onProblem = onProblem;
	}

	// While a build waits for load(), which has it told once it draws.
	private synchronized void note(@NonNull Said.Kind kind) {
		problem = Said.of(kind);
	}

	private void takeBack(@NonNull Said.Kind kind) {
		synchronized (this) {
			if (problem == null || problem.kind() != kind) {
				return;
			}
		}
		set(null);
	}

	private void set(@Nullable Said said) {
		synchronized (this) {
			if (said != null && said.equals(problem)) {
				return;
			}
			problem = said;
		}
		onProblem.run();
	}

	// What there is to tell now, null for nothing.
	@Nullable
	synchronized Said problem() {
		return problem;
	}
}
