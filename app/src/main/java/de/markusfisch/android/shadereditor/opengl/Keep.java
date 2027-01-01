package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.KeptWorld;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.Seconds;
import de.markusfisch.android.shadereditor.project.SharedState;

// What the outputs with keep=yes of one shader held last: bytes under names
// (KeptStore), whose meaning only the shader knows. The bytes are in memory
// only on their way: from the GPU until they are written, from the storage
// until a build has them, and while the app is out of sight, as the context
// may go then. What was kept under names the text no longer has waits, as
// somebody who types a name or a size writes many that are none.
//
// A shader can have several states (KeptStore), and this is always of the one
// that runs: going to another writes it first. All that was begun for the one
// before is of an earlier turn and is left out, also in another window.
//
// Beside what is written, the last seconds are kept in memory (Seconds): a look
// that only takes those comes every second, one that writes comes apart from
// them as described below. They reach the storage when the app is left.
public final class Keep {
	// Used on one thread of Keep's own.
	public interface Storage {
		@NonNull
		KeptStore.Kept read() throws IOException;

		// Any thread.
		@Nullable
		byte[] bytes(@NonNull KeptStore.Value value) throws IOException;

		// Returns what it holds now, or null when the shader is deleted: it
		// is asked again, as that may be undone.
		@Nullable
		Map<String, KeptStore.Value> write(
				@NonNull Map<String, KeptStore.Value> values,
				@NonNull KeptStore.Bytes bytes,
				@NonNull KeptStore.Since since) throws IOException;

		// See KeptStore.leave() and undo().
		void leave(boolean again) throws IOException;

		void undo() throws IOException;

		// Whether fewer than bytes are free.
		default boolean lacks(long bytes) throws IOException {
			return false;
		}

		// See KeptStore: the last seconds of the state that runs.
		default List<byte[]> seconds() throws IOException {
			return List.of();
		}

		default void saveSeconds(@NonNull List<Integer> ids,
				@NonNull Map<Integer, byte[]> fresh) throws IOException {
		}

		default void setThumb(@NonNull byte[] picture) throws IOException {
		}

		default boolean hasThumb() throws IOException {
			return true;
		}

		@Nullable
		default byte[] thumb(@NonNull Map<String, KeptStore.Value> values)
				throws IOException {
			return null;
		}

		default List<KeptStore.Picture> earlier() throws IOException {
			return List.of();
		}

		default void goBack(int id) throws IOException {
			throw new UnsupportedOperationException();
		}

		default void goBack(@NonNull Map<String, KeptStore.Value> values,
				@NonNull KeptStore.Bytes bytes, long when) throws IOException {
			throw new UnsupportedOperationException();
		}

		// See KeptStore, for a shader that has states.
		default List<KeptStore.State> states() throws IOException {
			throw new UnsupportedOperationException();
		}

		default int running() throws IOException {
			throw new UnsupportedOperationException();
		}

		default int next() throws IOException {
			throw new UnsupportedOperationException();
		}

		default void run(int number) throws IOException {
			throw new UnsupportedOperationException();
		}

		default Map<String, KeptStore.Value> write(int number,
				@NonNull Map<String, KeptStore.Value> values,
				@NonNull KeptStore.Bytes bytes) throws IOException {
			throw new UnsupportedOperationException();
		}

		default int copy(int number) throws IOException {
			throw new UnsupportedOperationException();
		}

		default void delete(int number) throws IOException {
			throw new UnsupportedOperationException();
		}

		default void restore(int number) throws IOException {
			throw new UnsupportedOperationException();
		}

		default void remove(int number) throws IOException {
			throw new UnsupportedOperationException();
		}

		default SharedState.Outgoing pin(int number,
				@NonNull Set<String> names, @NonNull String called)
				throws IOException {
			throw new UnsupportedOperationException();
		}

		// Whether it is only read, as by the wallpaper: every start is from
		// what it holds.
		default boolean isReadOnly() {
			return false;
		}

		// Whether it is of a wallpaper's copy, which other pictures read and
		// write too. It is looked at only as it goes out of sight, all of it
		// or nothing is read, the window of a world stands, and its runtime is
		// kept with it.
		default boolean isCopy() {
			return false;
		}

		@NonNull
		default Storage onlyRead() {
			throw new UnsupportedOperationException();
		}

		// Any thread. Whether a world may grow.
		default boolean hasRoom() {
			return true;
		}

		default boolean isNew() throws IOException {
			return false;
		}

		default void setNew(boolean untouched) throws IOException {
			throw new UnsupportedOperationException();
		}
	}

	// What delete() took, for restore(): the state that ran then, the one that
	// runs since, and whether that one was begun for it.
	public record Deleted(int number, int ran, int instead, boolean begun) {
	}

	private record Move(@NonNull ProjectPath from, @NonNull ProjectPath to) {
	}

	/** The small picture of what is on the screen, made when it is written. */
	interface Shot {
		@Nullable
		byte[] encode();
	}

	/** An earlier picture as the sheet shows it. */
	public record Earlier(int id, long when, long stood, boolean left,
			@Nullable byte[] thumb) {
	}

	/**
	 * Where one can go back to from now: present is what is kept now, by the
	 * names of the store; walk the last seconds, null where there are none;
	 * earlier the earlier pictures, the one left last first, then the newest;
	 * turn the turn() all of it is of.
	 */
	public record Way(@NonNull Map<String, byte[]> present,
			@Nullable Seconds.Walk walk, @NonNull List<Earlier> earlier,
			int turn) {
		public boolean isEmpty() {
			return walk == null && earlier.isEmpty();
		}
	}

	// The clock on the wall.
	interface Clock {
		long millis();
	}

	// What a Restart is still to leave, the first one or one after it.
	private enum Leaving {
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
	// Most bytes a state holds beside its picture: what waits under names the
	// text does not have, and nothing else so far.
	private static final long MOST_BESIDE = 1 << 24;

	// What the runtime is kept under: of no file.
	private static final String RAN = "\n.ran";
	// So long in sight, and longer for each megabyte, a copy is not written
	// again: an hour writes 900 MB at most, however large the world is.
	private static final long APART_NS = 10 * SHORTEST_NS;
	private static final long APART_A_MEGABYTE_NS = 4 * SHORTEST_NS;

	// A look comes a second later for every so many bytes the last one took.
	private static final int BYTES_A_SECOND = 1 << 16;

	// Those whose seconds a lack of memory lets go. On DISK only.
	private static final Set<Keep> LIVE =
			Collections.newSetFromMap(new WeakHashMap<>());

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
	@NonNull
	private final Clock clock;
	// For the earlier pictures (KeptStore.Since): the last look, whether it
	// found all as before, what changed since the last write, how long the
	// one before stood, and when a hand first came. On DISK only, but still.
	private long lookedAt;
	private long changedFor;
	private long stoodUntil;
	private volatile boolean still = true;
	private volatile long handAt;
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
	private Leaving leaving = Leaving.NOTHING;
	// What the storage would hold as left, had it been written: only here,
	// until Undo or another Restart. On DISK only.
	@Nullable
	private Unwritten lost;
	// The states left while they could not be written, and what could not be
	// of the one delete() took last. On DISK only.
	private final Map<Integer, Unwritten> left = new HashMap<>();
	@Nullable
	private Unwritten deleted;
	// Whether nobody has touched the state that runs since it was begun.
	private volatile boolean untouched;
	// How often another state was gone to.
	private volatile int turn;
	// Of the looks begun, the newest that was taken.
	private int looks;
	private int taken;
	// How many looks with a world are not compared yet, by its name, and the
	// last one that was and is to be written; that on DISK only.
	private final Map<String, Integer> worlds = new HashMap<>();
	@Nullable
	private WorldPages.Save saved;
	// The renames so far, as a build has the names of when it was made; how
	// many of them, and of the Restarts, values does not know yet.
	private final List<Move> moves = new ArrayList<>();
	private int moving;
	private int restarting;
	// The turn() the last of them was asked in.
	private int restartingTurn;
	// Whether what was left is from a Restart of this run of the app.
	private boolean undoable;
	@Nullable
	private Said problem;
	private volatile Runnable onProblem = () -> {
	};
	// Whether a build may still ask for held.
	private volatile boolean needed;
	private volatile boolean changing;
	private volatile long pause = SHORTEST_NS;
	// The last seconds, null until they are wanted; on DISK only. timed:
	// whether this picture has them, and lookPause how far apart its looks
	// are then.
	@Nullable
	private Seconds seconds;
	private volatile boolean timed;
	private volatile long lookPause = SHORTEST_NS;
	// Of a copy: the runtime that what was read is of, -1 for none; that of
	// the last look, or what it began at; and the bytes found by then.
	private volatile long ranKept = -1;
	private volatile long ran;
	private volatile long size;
	// GL thread. How long a copy was in sight since the last look, also at
	// rest, where no runtime goes by.
	private long seen;
	// The picture of the last look that writes; on DISK only.
	@Nullable
	private Shot shot;

	public Keep(@NonNull Storage storage) {
		this(storage, System::currentTimeMillis);
	}

	Keep(@NonNull Storage storage, @NonNull Clock clock) {
		this.storage = storage;
		this.clock = clock;
		DISK.execute(() -> LIVE.add(this));
	}

	// Any thread, where the device lacks memory: the last seconds go to the
	// storage, and are read back when they are wanted.
	public static void trimMemory() {
		DISK.execute(() -> {
			for (var keep : LIVE) {
				keep.writeSeconds();
				keep.seconds = null;
			}
		});
	}

	static void later(@NonNull Runnable work) {
		DISK.execute(work);
	}

	/** The same of the storage, and nothing is written to it. */
	@NonNull
	public Keep onlyRead() {
		return new Keep(storage.onlyRead());
	}

	// A build will ask for it, until done().
	void need() {
		needed = true;
	}

	// Whether get() has all of names without a load().
	// Whether a Restart of the state that runs is still under way: one of a
	// state that was left empties none.
	private boolean isRestarting() {
		return restarting > 0 && restartingTurn == turn;
	}

	synchronized boolean isLoaded(@NonNull Collection<String> names) {
		if (values == null || moving > 0) {
			return unread;
		}
		for (var asked : names) {
			var name = KeptWorld.among(values.keySet(), asked);
			// What a Restart left is nobody's to wait for.
			if (worlds.containsKey(KeptWorld.among(worlds.keySet(), asked)) &&
					!isRestarting()) {
				return false;
			}
			var value = isRestarting() ? null : values.get(name);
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
				// Another picture may have written it since.
				if (storage.isCopy() && !unwritten && worlds.isEmpty()) {
					values = null;
				}
			}
			if (values == null) {
				var kept = storage.read();
				untouched = storage.isNew();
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
			if (storage.isCopy()) {
				read(RAN);
			}
			synchronized (this) {
				var of = this.values != null
						? held.get(this.values.get(RAN)) : null;
				ranKept = of != null && of.length == Long.SIZE / 8
						? ByteBuffer.wrap(of).getLong() : -1;
				size = this.values != null ? length(this.values.values()) : 0;
				// The build that asked may have gone meanwhile.
				drop();
			}
		} catch (IOException | OutOfMemoryError e) {
			unreadable();
		}
	}

	private void read(@NonNull String asked) throws IOException {
		KeptStore.Value value;
		String name;
		synchronized (this) {
			name = values != null ? KeptWorld.among(values.keySet(), asked)
					: asked;
			value = values != null ? values.get(name) : null;
			if (value == null || held.containsKey(value)) {
				return;
			}
		}
		var bytes = storage.bytes(value);
		var pieces = new HashMap<KeptStore.Value, byte[]>();
		if (KeptWorld.isWorld(name)) {
			var world = world(name, bytes);
			bytes = world != null ? bytes : null;
			// What the first frame shows, as that waits for no storage.
			for (var page : world != null ? world.shown()
					: List.<KeptStore.Value>of()) {
				var piece = storage.bytes(page);
				if (piece != null) {
					pieces.put(page, piece);
				} else if (storage.isCopy()) {
					bytes = null;
				}
			}
		}
		synchronized (this) {
			if (bytes != null) {
				held.putAll(pieces);
				held.put(value, bytes);
			} else if (values != null && storage.isCopy()) {
				values.clear();
				held.clear();
			} else if (values != null) {
				values.remove(name);
			}
		}
		if (bytes == null) {
			note(Said.Kind.KEEP_DAMAGED);
		}
	}

	// Null for one that is not what name says, as it can come from anybody:
	// asked before any page is loaded.
	@Nullable
	private static KeptWorld world(@NonNull String name,
			@Nullable byte[] bytes) {
		var world = KeptWorld.parse(bytes);
		return world != null && world.isOf(name, WorldPages.SIDE) ? world
				: null;
	}

	// GL thread. What is kept under name, or null; waits only for what
	// load() was not asked for. Checked and taken at once: done() of another
	// screen's build drops the bytes at any time, also while load() returns.
	@Nullable
	byte[] get(@NonNull String name) {
		return named(name).bytes;
	}

	// What get() gives, and what a world is called there: its pages have the
	// outputs in that order.
	record Named(@NonNull String name, @Nullable byte[] bytes) {
	}

	@NonNull
	Named named(@NonNull String asked) {
		while (true) {
			synchronized (this) {
				needed = true;
				if (isLoaded(List.of(asked)) ||
						Thread.currentThread().isInterrupted()) {
					var bytes = found.get(asked);
					if (bytes != null || values == null || isRestarting()) {
						return new Named(asked, bytes);
					}
					var name = KeptWorld.among(values.keySet(), asked);
					return new Named(name, held.get(values.get(name)));
				}
			}
			load(List.of(asked));
		}
	}

	// Whether a world is on its way to the storage: another look would only
	// take more memory.
	synchronized boolean isSaving() {
		return !worlds.isEmpty();
	}

	// Whether something is kept under name.
	synchronized boolean has(@NonNull String name) {
		return !isRestarting() && (worlds.containsKey(
				KeptWorld.among(worlds.keySet(), name)) ||
				found.containsKey(name) || values != null &&
				values.containsKey(KeptWorld.among(values.keySet(), name)));
	}

	// Not on DISK, which may be busy with the pages of the same world: a
	// page of a world, or null where it is gone. Throws where it is there but
	// cannot be read now. Both are told.
	@Nullable
	byte[] piece(@NonNull KeptStore.Value value) throws IOException {
		synchronized (this) {
			var bytes = held.get(value);
			if (bytes != null) {
				return bytes;
			}
		}
		try {
			var bytes = storage.bytes(value);
			if (bytes == null) {
				damaged();
			} else {
				pageRead(true);
			}
			return bytes;
		} catch (IOException e) {
			pageRead(false);
			throw e;
		}
	}

	// Any thread. Whether what is there of a world could be read just now.
	void pageRead(boolean read) {
		if (!read) {
			DISK.execute(() -> {
				synchronized (this) {
					// That nothing is kept says more, and stays.
					if (values == null) {
						return;
					}
				}
				set(Said.of(Said.Kind.WORLD_NOT_READ));
			});
		} else if (isTold(Said.Kind.WORLD_NOT_READ)) {
			DISK.execute(() -> takeBack(Said.Kind.WORLD_NOT_READ));
		}
	}

	private synchronized boolean isTold(@NonNull Said.Kind kind) {
		return problem != null && problem.kind() == kind;
	}

	// What is there cannot be read, so a build starts without it: nothing is
	// written over it.
	void unreadable() {
		synchronized (this) {
			unread = true;
			values = null;
			held.clear();
		}
		note(Said.Kind.KEEP_NOT_READ);
	}

	// Any thread.
	void damaged() {
		DISK.execute(() -> set(Said.of(Said.Kind.KEEP_DAMAGED)));
	}

	boolean hasRoom() {
		return storage.hasRoom();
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

	// The number of a look at what the textures of turn() hold, or one that
	// take() leaves out where that is of the turn before. Taken before they
	// are read.
	synchronized int nextLook(int turn) {
		return turn == this.turn ? ++looks : 0;
	}

	@VisibleForTesting
	synchronized int nextLook() {
		return ++looks;
	}

	// Nothing is looked at then, and nothing written.
	boolean isReadOnly() {
		return storage.isReadOnly();
	}

	// Whether it is looked at while it runs, and a world's window goes on.
	boolean looks() {
		return !storage.isReadOnly() && !storage.isCopy();
	}

	boolean isCopy() {
		return storage.isCopy();
	}

	// GL thread, as the picture begins with what was read: what its runtime
	// starts at, nanos where none is kept.
	long ranFrom(long nanos) {
		ran = ranKept >= 0 ? ranKept : nanos;
		return storage.isCopy() ? ran : nanos;
	}

	// GL thread, out of sight after nanos more: whether to look at it.
	boolean isDue(long nanos) {
		seen += nanos;
		return !storage.isCopy() || seen >= APART_NS +
				(size >> 20) * APART_A_MEGABYTE_NS;
	}

	// GL thread, before a look at what was drawn at nanos of runtime.
	void ranTo(long nanos) {
		ran = nanos;
		seen = 0;
	}

	// Changes when another state runs: what was drawn until then is of the
	// one before, and a picture starts anew.
	public int turn() {
		return turn;
	}

	@VisibleForTesting
	void take(int look, int era, @NonNull Map<String, byte[]> all,
			boolean needed) {
		take(look, era, all, needed, true, null);
	}

	// Any thread. What look found of all the build keeps, under the names of
	// era; an older look than was taken is dropped. needed: a build may ask
	// for it soon. write: whether it is also to be written, not only to add to
	// the last seconds. shot: the screen then, null for none.
	void take(int look, int era,
			@NonNull Map<String, byte[]> all, boolean needed,
			boolean write, @Nullable Shot shot) {
		take(look, era, all, needed, write, shot, null, null);
	}

	// The same with what world is saved of it, once that is there.
	synchronized void take(int look, int era,
			@NonNull Map<String, byte[]> all, boolean needed,
			boolean write, @Nullable Shot shot, @Nullable String world,
			@Nullable WorldPages.Save save) {
		if (values == null || look <= taken) {
			return;
		}
		taken = look;
		for (var move : moves.subList(era, moves.size())) {
			all = KeptStore.renamed(all, move.from, move.to);
		}
		var file = world != null ? Map.of(world, true)
				: Map.<String, Boolean>of();
		for (var move : moves.subList(era, moves.size())) {
			file = KeptStore.renamed(file, move.from, move.to);
		}
		var worldNow = file.keySet();
		for (var name : worldNow) {
			var before = worlds.get(name);
			worlds.put(name, before != null ? before + 1 : 1);
		}
		if (storage.isCopy()) {
			all = new LinkedHashMap<>(all);
			all.put(RAN, ByteBuffer.allocate(Long.SIZE / 8).putLong(ran).array());
		}
		found.putAll(all);
		this.needed |= needed;
		var named = all;
		int of = turn;
		DISK.execute(() -> {
			try {
				// Another state runs by now: this one was written before.
				if (of == turn) {
					if (write) {
						this.shot = shot;
					}
					compare(save == null ? named
							: with(named, worldNow, save), write);
				}
			} catch (InterruptedException | IOException e) {
				// All of one frame or nothing.
				synchronized (this) {
					found.values().removeAll(named.values());
				}
				missed();
			} finally {
				synchronized (this) {
					for (var name : worldNow) {
						int left = worlds.get(name) - 1;
						if (left > 0) {
							worlds.put(name, left);
						} else {
							worlds.remove(name);
						}
					}
				}
			}
		});
	}

	// What a look found, and the world, which the pages packed meanwhile.
	private Map<String, byte[]> with(@NonNull Map<String, byte[]> found,
			@NonNull Set<String> world, @NonNull WorldPages.Save save)
			throws InterruptedException, IOException {
		var index = save.await();
		if (index == null) {
			throw new IOException("no memory");
		}
		var all = new LinkedHashMap<>(found);
		for (var name : world) {
			all.put(name, index);
		}
		synchronized (this) {
			held.putAll(save.pieces);
		}
		saved = save;
		return all;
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

	// Of a look that found the picture changed, or as before: the seconds it
	// changed count no longer than the pause to a look, and what stood until
	// the change is told with the next write.
	private void looked(boolean changed) {
		long now = clock.millis();
		if (changed) {
			long most = still ? SHORTEST_NS : LONGEST_NS;
			changedFor += lookedAt == 0 ? SHORTEST_NS / 1000000
					: Math.max(0, Math.min(now - lookedAt, most / 1000000));
			if (stoodUntil == 0 && still) {
				stoodUntil = now;
			}
		}
		still = !changed;
		lookedAt = now;
	}

	// Another picture than the one looked at last is about to run.
	private void forgetPace() {
		lookedAt = 0;
		changedFor = 0;
		stoodUntil = 0;
		still = true;
		handAt = 0;
		shot = null;
	}

	private void compare(@NonNull Map<String, byte[]> all, boolean write) {
		var own = KeptStore.part(all, false);
		long length = 0;
		for (var bytes : own.values()) {
			length += bytes.length;
		}
		// A world went on meanwhile, so it has none.
		timed = !storage.isCopy() &&
				!own.isEmpty() && length <= Seconds.LARGEST &&
				!KeptWorld.isIn(own.keySet());
		try {
			if (timed) {
				prepareSeconds(own);
			} else {
				seconds = null;
			}
		} catch (OutOfMemoryError e) {
			seconds = null;
		}
		boolean stored;
		long found = 0;
		for (var piece : saved != null ? saved.pieces.values()
				: List.<byte[]>of()) {
			found += piece.length;
		}
		var now = new HashMap<String, KeptStore.Value>();
		for (var one : all.entrySet()) {
			now.put(one.getKey(), KeptStore.Value.of(one.getValue()));
			found += one.getValue().length;
		}
		size = found;
		synchronized (this) {
			// By identity: not what a newer look found.
			this.found.values().removeAll(all.values());
			if (values == null) {
				return;
			}
			var names = new HashMap<String, Boolean>();
			boolean changed = false;
			for (var one : now.entrySet()) {
				names.put(one.getKey(), true);
				held.put(one.getValue(), all.get(one.getKey()));
				if (!one.getValue().equals(values.get(one.getKey()))) {
					// Also where its pages lay in another order.
					values.remove(KeptWorld.among(values.keySet(),
							one.getKey()));
					values.put(one.getKey(), one.getValue());
					changed = true;
				}
			}
			var wanted = new HashSet<>(values.values());
			for (var one : values.entrySet()) {
				var world = KeptWorld.isWorld(one.getKey())
						? KeptWorld.parse(held.get(one.getValue())) : null;
				if (world != null) {
					wanted.addAll(world.pages().values());
				}
			}
			held.keySet().retainAll(wanted);
			looked(changed);
			// A picture of what was there before shows the wrong one.
			if (changed && !write) {
				shot = null;
			}
			running = names;
			unwritten |= changed;
			changing = unwritten;
			stored = !unwritten;
			if (write) {
				pause = changing ? Math.min(2 * pause, LONGEST_NS)
						: SHORTEST_NS;
			}
		}
		if (timed && seconds != null) {
			int took = 0;
			try {
				took = seconds.add(own, now, clock.millis());
			} catch (OutOfMemoryError e) {
				// What is kept now goes on without them.
				seconds = null;
			}
			long apart = (took + (long) BYTES_A_SECOND - 1) / BYTES_A_SECOND;
			lookPause = SHORTEST_NS * Math.max(1,
					Math.min(apart, LONGEST_NS / SHORTEST_NS));
		}
		if (write) {
			write();
		} else {
			synchronized (this) {
				drop();
			}
		}
		if (stored) {
			takeBack(Said.Kind.KEEP_NOT_WRITTEN);
		}
	}

	// The seconds as they were left, and what they are compared with: the
	// picture before this look, from memory or else from the storage.
	private void prepareSeconds(@NonNull Map<String, byte[]> own) {
		Map<String, KeptStore.Value> before;
		synchronized (this) {
			if (values == null) {
				return;
			}
			before = KeptStore.part(values, false);
		}
		if (seconds == null) {
			List<byte[]> files;
			try {
				files = storage.seconds();
			} catch (IOException e) {
				files = List.of();
			}
			seconds = Seconds.read(files, before);
		}
		if (!seconds.needsBase()) {
			return;
		}
		var base = new LinkedHashMap<String, byte[]>();
		for (var name : own.keySet()) {
			var value = before.get(name);
			if (value == null) {
				continue;
			}
			byte[] bytes;
			synchronized (this) {
				bytes = held.get(value);
			}
			try {
				bytes = bytes != null ? bytes : storage.bytes(value);
			} catch (IOException e) {
				return;
			}
			if (bytes != null) {
				base.put(name, bytes);
			}
		}
		if (!base.isEmpty()) {
			seconds.base(base, lookedAt != 0 ? lookedAt : clock.millis());
		}
	}

	// Waits for the storage, behind what was looked at: call it once what is
	// on the screen was (ShaderEngine.keepNow()).
	@NonNull
	public Way way() throws IOException {
		return onDisk(() -> {
			read(List.of());
			Map<String, KeptStore.Value> now;
			Map<String, Boolean> names;
			synchronized (this) {
				if (values == null) {
					throw new IOException("what is kept cannot be read");
				}
				now = new LinkedHashMap<>(values);
				names = running;
			}
			var present = new LinkedHashMap<String, byte[]>();
			for (var one : now.entrySet()) {
				if (!names.isEmpty() && !names.containsKey(one.getKey())) {
					continue;
				}
				byte[] bytes;
				synchronized (this) {
					bytes = held.get(one.getValue());
				}
				if (bytes == null) {
					bytes = storage.bytes(one.getValue());
				}
				if (bytes != null) {
					present.put(one.getKey(), bytes);
					putShown(present, one.getKey(), bytes);
				}
			}
			var own = KeptStore.part(present, false);
			long length = 0;
			for (var bytes : own.values()) {
				length += bytes.length;
			}
			Seconds.Walk walk = null;
			if (!own.isEmpty() && length <= Seconds.LARGEST &&
					!KeptWorld.isIn(own.keySet())) {
				prepareSeconds(own);
				walk = seconds != null && !seconds.isEmpty()
						? seconds.walk() : null;
			}
			var earlier = new ArrayList<Earlier>();
			for (var picture : storage.earlier()) {
				var one = new Earlier(picture.id(), picture.when(),
						picture.stood(), picture.left(),
						storage.thumb(picture.values()));
				earlier.add(one);
			}
			// The one that was left first, then by age.
			Collections.sort(earlier, (a, b) -> a.left != b.left
					? a.left ? -1 : 1 : Long.compare(b.when, a.when));
			return new Way(present, walk, earlier, turn);
		});
	}

	// With world, the pages its window shows, each under its content.
	private void putShown(@NonNull Map<String, byte[]> picture,
			@NonNull String name, @NonNull byte[] world) throws IOException {
		var index = KeptWorld.isWorld(name) ? world(name, world) : null;
		for (var page : index != null ? index.shown()
				: List.<KeptStore.Value>of()) {
			byte[] bytes = storage.bytes(page);
			if (bytes != null) {
				picture.put(page.content(), bytes);
			}
		}
	}

	// The earlier picture id, of what present names; what it has not stays
	// as it is now.
	@NonNull
	public Map<String, byte[]> picture(@NonNull Way way, int id)
			throws IOException {
		return onDisk(() -> {
			var picture = new LinkedHashMap<>(way.present);
			for (var earlier : storage.earlier()) {
				if (earlier.id() != id) {
					continue;
				}
				for (var one : earlier.values().entrySet()) {
					var now = KeptWorld.among(picture.keySet(), one.getKey());
					if (!picture.containsKey(now)) {
						continue;
					}
					byte[] bytes = storage.bytes(one.getValue());
					if (bytes != null) {
						picture.remove(now);
						picture.put(one.getKey(), bytes);
						putShown(picture, one.getKey(), bytes);
					}
				}
				return picture;
			}
			throw new IOException("that picture is gone");
		});
	}

	// Goes back to the earlier picture id of way; what was is kept as left,
	// and undo() brings it back. Call it once what is on the screen was looked
	// at, as goTo(). The last seconds stay: the next look adds the way back to
	// them as one more step, as after a Restart.
	public void goBack(@NonNull Way way, int id) throws IOException {
		onDisk(() -> {
			writeFor(way);
			storage.goBack(id);
			wentBack();
			return null;
		});
	}

	// What runs has to be on the storage: going back lets go of it here.
	private void writeFor(@NonNull Way way) throws IOException {
		if (way.turn != turn) {
			throw new IOException("another state runs");
		}
		write();
		synchronized (this) {
			if (unwritten || values == null) {
				throw new IOException("what runs is not written");
			}
		}
	}

	// The same to a place of way's walk; way is used up.
	public void goBackTo(@NonNull Way way, int place) throws IOException {
		var walk = Objects.requireNonNull(way.walk);
		onDisk(() -> {
			writeFor(way);
			// The sheet may still be on its way to a place.
			synchronized (walk) {
				var picture = walk.to(place);
				Map<String, KeptStore.Value> now;
				synchronized (this) {
					if (values == null) {
						throw new IOException("what is kept cannot be read");
					}
					now = new LinkedHashMap<>(KeptStore.part(values, false));
				}
				var bytes = new HashMap<KeptStore.Value, byte[]>();
				for (var one : picture.entrySet()) {
					if (now.containsKey(one.getKey())) {
						var value = KeptStore.Value.of(one.getValue());
						now.put(one.getKey(), value);
						bytes.put(value, one.getValue());
					}
				}
				if (bytes.isEmpty()) {
					throw new IOException("its files are called otherwise now");
				}
				storage.goBack(now, bytes::get, walk.when(place));
			}
			wentBack();
			return null;
		});
	}

	// The picture starts anew from what the storage holds, and that can be
	// undone as a Restart can.
	private void wentBack() {
		reload(null, null);
		synchronized (this) {
			undoable = true;
		}
	}

	// Any thread, as the app is left: what is new of the last seconds goes
	// to the storage, behind what was taken before.
	void saveSeconds() {
		DISK.execute(this::writeSeconds);
	}

	private void writeSeconds() {
		if (seconds == null || storage.isReadOnly()) {
			return;
		}
		try {
			storage.saveSeconds(seconds.ids(), seconds.unsaved());
			seconds.saved();
		} catch (IOException | OutOfMemoryError e) {
			// The next leaving tries again.
		}
	}

	// Another state than theirs is about to run.
	private void forgetSeconds() {
		seconds = null;
		lookPause = SHORTEST_NS;
	}

	// GL thread. Restart: all that is kept is left, with what the look
	// just taken found, and nothing is kept of a look begun before. again:
	// what the Restart before left stays marked, if it did. False where
	// there is nothing to undo.
	synchronized boolean restart(boolean again) {
		return restart(again, turn);
	}

	// The same, asked in the state of of: false once another one runs.
	synchronized boolean restart(boolean again, int of) {
		if (of != turn) {
			return false;
		}
		taken = looks;
		boolean stays = again && undoable;
		// A world is in neither until it is written.
		if (values == null || values.isEmpty() && found.isEmpty() &&
				worlds.isEmpty()) {
			undoable = stays;
			return stays;
		}
		found = new HashMap<>();
		undoable = true;
		++restarting;
		restartingTurn = of;
		DISK.execute(() -> {
			// It was asked of a state that was left meanwhile.
			if (of != turn) {
				synchronized (this) {
					--restarting;
				}
				return;
			}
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
				saved = null;
				pause = SHORTEST_NS;
				forgetPace();
				// One that is still to be done has the painting.
				leaving = leaving == Leaving.FIRST || !stays
						? Leaving.FIRST : Leaving.AGAIN;
				unwritten = values != null;
			}
			write();
			takeBack(Said.Kind.KEEP_DAMAGED);
		});
		return true;
	}

	// GL thread. Undo of the last restart(): what was left is kept again,
	// in place of what was found since. Waits for the storage. False where
	// that cannot be done, and what runs is kept as before.
	boolean undo() {
		int of;
		synchronized (this) {
			of = turn;
			if (!undoable) {
				return false;
			}
			taken = looks;
			found = new HashMap<>();
			needed = true;
		}
		try {
			return DISK.submit(() -> of == turn && bringBack()).get();
		} catch (ExecutionException e) {
			throw new IllegalStateException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	private boolean bringBack() {
		// Else it never was.
		if (leaving != Leaving.FIRST) {
			try {
				storage.undo();
			} catch (IOException e) {
				// Nothing was left where nothing was ever written.
				if (lost == null) {
					set(Said.of(Said.Kind.KEEP_NOT_WRITTEN));
					return false;
				}
			}
		}
		leaving = Leaving.NOTHING;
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
			forgetPace();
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
		if (storage.isReadOnly()) {
			// Also a Restart empties only what runs.
			return;
		}
		writeLeft();
		Map<String, KeptStore.Value> all;
		Map<KeptStore.Value, byte[]> bytes;
		boolean stored;
		synchronized (this) {
			stored = !unwritten && values != null;
		}
		if (stored) {
			// What is stored may have none yet, as after going back to the
			// last seconds.
			pictureStored();
		}
		synchronized (this) {
			if (!unwritten || values == null) {
				drop();
				if (stored && saved != null) {
					saved.stored();
				}
				saved = null;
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
			if (leaving != Leaving.NOTHING) {
				storage.leave(leaving == Leaving.AGAIN);
				leaving = Leaving.NOTHING;
			}
			// Nothing kept is no list.
			if (all.isEmpty()) {
				written = all;
			} else {
				long hand = handAt;
				written = storage.write(all, bytes::get, new KeptStore.Since(
						clock.millis(), changedFor, stoodUntil, hand));
				if (written != null) {
					changedFor = 0;
					stoodUntil = 0;
					// One that came meanwhile is for the next.
					if (handAt == hand) {
						handAt = 0;
					}
				}
			}
		} catch (IOException e) {
			failed = true;
		}
		if (written != null && !all.isEmpty()) {
			takePicture();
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
		if (written != null && saved != null) {
			saved.stored();
			saved = null;
		}
		if (failed) {
			set(Said.of(Said.Kind.KEEP_NOT_WRITTEN));
		} else if (written != null) {
			takeBack(Said.Kind.KEEP_NOT_WRITTEN);
		}
	}

	private void pictureStored() {
		try {
			if (shot != null && !storage.hasThumb()) {
				takePicture();
			}
		} catch (IOException e) {
			// As below.
		}
	}

	// The picture of the screen at the last look that writes, for what the
	// storage holds now.
	private void takePicture() {
		if (shot == null) {
			return;
		}
		try {
			byte[] picture = shot.encode();
			if (picture != null) {
				storage.setThumb(picture);
			}
			shot = null;
		} catch (IOException | OutOfMemoryError e) {
			// That one shows its time alone.
		}
	}

	// What waits longest goes first.
	private void dropWaiting(@NonNull Map<String, KeptStore.Value> values) {
		var waiting = new LinkedHashMap<>(values);
		waiting.keySet().removeAll(running.keySet());
		long bytes = length(waiting.values());
		for (var it = waiting.keySet().iterator(); bytes > MOST_BESIDE; ) {
			bytes -= values.remove(it.next()).length();
		}
	}

	// What all of values take, as counts against MOST_BESIDE.
	private static long length(@NonNull Collection<KeptStore.Value> values) {
		long length = 0;
		for (var value : values) {
			length += value.length();
		}
		return length;
	}

	// What could not be written when its state was left, once more.
	private void writeLeft() {
		for (var it = left.entrySet().iterator(); it.hasNext(); ) {
			var one = it.next();
			try {
				writeLeft(one.getKey(), one.getValue());
				it.remove();
			} catch (IOException e) {
				// The next write tries again.
			}
		}
	}

	private void writeLeft(int number, @NonNull Unwritten state)
			throws IOException {
		if (storage.write(number, state.values, state.held::get) == null) {
			throw new IOException("the shader is gone");
		}
	}

	private interface Work<T> {
		T run() throws IOException;
	}

	// Waits for the storage, behind all it was asked before.
	private <T> T onDisk(@NonNull Work<T> work) throws IOException {
		try {
			return DISK.submit(work::run).get();
		} catch (ExecutionException e) {
			if (e.getCause() instanceof IOException cause) {
				throw cause;
			} else if (e.getCause() instanceof OutOfMemoryError) {
				throw new IOException(e.getCause());
			}
			throw new IllegalStateException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted");
		}
	}

	// Whether this has read what its shader keeps: else it never ran with
	// keep=yes.
	public synchronized boolean isUsed() {
		return values != null;
	}

	// Once all that was looked at so far is written, or cannot be.
	public void settle() {
		try {
			onDisk(() -> null);
		} catch (IOException e) {
			// Interrupted: what is written is all there is.
		}
	}

	@NonNull
	public List<KeptStore.State> states() throws IOException {
		return onDisk(storage::states);
	}

	public int running() throws IOException {
		return onDisk(storage::running);
	}

	// Goes to the state number, after what runs was written. An IOException
	// leaves all as it was. Call it once what is on the screen was looked at
	// (ShaderEngine.keepNow()).
	public void goTo(int number) throws IOException {
		onDisk(() -> {
			go(number);
			return null;
		});
	}

	// Goes to a new state, which starts as the shader does the first time.
	// Where the one that runs was begun so and nobody has touched it, no
	// second one is made: it stays, and its number is returned. The caller
	// empties it with Restart, so not where that would empty what is shared.
	public int begin() throws IOException {
		return onDisk(() -> {
			read(List.of());
			if (untouched && !hasShared()) {
				return storage.running();
			}
			int number = storage.next();
			go(number);
			markNew();
			return number;
		});
	}

	private synchronized boolean hasShared() {
		return values != null && !KeptStore.part(values, true).isEmpty();
	}

	// Only spares a second New, so a mark that cannot be written fails
	// nothing.
	private void markNew() {
		try {
			storage.setNew(true);
			untouched = true;
		} catch (IOException e) {
			// The next New makes another state.
		}
	}

	// Any thread: something came in from a hand (Change.fromHand()).
	public void hand() {
		if (handAt == 0) {
			handAt = clock.millis();
		}
	}

	// Any thread: a finger came down on the picture, or a saved one was
	// put into it.
	public void touched() {
		if (untouched && !storage.isReadOnly()) {
			untouched = false;
			DISK.execute(() -> {
				try {
					storage.setNew(false);
				} catch (IOException e) {
					// Asked again by the next one after a start of the app.
				}
			});
		}
	}

	// A twin of the state number. What runs stays.
	public int copy(int number) throws IOException {
		return onDisk(() -> {
			read(List.of());
			if (number == storage.running()) {
				write();
				synchronized (this) {
					if (unwritten || values == null) {
						throw new IOException("what runs is not written");
					}
				}
			} else if (left.containsKey(number)) {
				writeLeft(number, left.get(number));
				left.remove(number);
			}
			return storage.copy(number);
		});
	}

	// Deletes the state number; where it runs, the one before it runs first,
	// or the one after it, or a new one where it is the only one.
	@NonNull
	public Deleted delete(int number) throws IOException {
		return onDisk(() -> {
			int ran = storage.running();
			boolean begun = false;
			if (number == ran) {
				int other = 0;
				for (var state : storage.states()) {
					if (state.number() != number &&
							(other == 0 || state.number() < number)) {
						other = state.number();
					}
				}
				go(other == 0 ? storage.next() : other);
				if (other == 0) {
					markNew();
					begun = true;
				}
			}
			storage.delete(number);
			deleted = left.remove(number);
			return new Deleted(number, ran, storage.running(), begun);
		});
	}

	// Undo of delete(). A state that ran then runs again if nothing else was
	// gone to since. One begun for it goes again, unless somebody touched or
	// named it or made more states since.
	public void restore(@NonNull Deleted was) throws IOException {
		onDisk(() -> {
			int now = storage.running();
			storage.restore(was.number);
			if (deleted != null) {
				left.put(was.number, deleted);
				deleted = null;
			}
			if (was.number == was.ran && now == was.instead) {
				boolean blank = was.begun && untouched;
				go(was.number);
				if (blank && isSpare(now)) {
					storage.remove(now);
					left.remove(now);
				}
			}
			return null;
		});
	}

	// Whether number has no name and only one other state is beside it.
	private boolean isSpare(int number) throws IOException {
		var states = storage.states();
		for (var state : states) {
			if (state.number() == number && state.name() != null) {
				return false;
			}
		}
		return states.size() == 2;
	}

	// Undo of a state that arrived: ran runs again, and number is gone.
	public void drop(int number, int ran) throws IOException {
		onDisk(() -> {
			go(ran);
			storage.remove(number);
			left.remove(number);
			return null;
		});
	}

	// What the storage holds of the state that runs was written by another:
	// what is in memory is let go, and the picture starts anew from it.
	public void forget() throws IOException {
		onDisk(() -> {
			forgetSeconds();
			reload(null, null);
			return null;
		});
	}

	// The state number, with what of it the text marks, pinned in the store:
	// what runs is written before. names: those of what keeps now.
	@NonNull
	public SharedState.Outgoing pin(int number, @NonNull Set<String> names,
			@NonNull String called) throws IOException {
		return onDisk(() -> {
			read(List.of());
			if (number == storage.running()) {
				write();
				synchronized (this) {
					if (unwritten || values == null) {
						long bytes = 0;
						for (byte[] all : held.values()) {
							bytes += all.length;
						}
						if (values != null && storage.lacks(bytes)) {
							throw new KeptStore.NoRoom(bytes);
						}
						throw new IOException("what runs is not written");
					}
				}
			} else if (left.containsKey(number)) {
				writeLeft(number, left.get(number));
				left.remove(number);
			}
			return storage.pin(number, names, called);
		});
	}

	private void go(int number) throws IOException {
		read(List.of());
		synchronized (this) {
			if (values == null) {
				throw new IOException("what is kept cannot be read");
			}
		}
		int before = storage.running();
		if (number == before) {
			return;
		}
		write();
		Unwritten pending;
		synchronized (this) {
			pending = unwritten && values != null ? new Unwritten(
					new LinkedHashMap<>(values), new HashMap<>(held)) : null;
		}
		writeSeconds();
		// The one rename: an IOException leaves all as it was.
		storage.run(number);
		forgetSeconds();
		untouched = storage.isNew();
		// What is shared and could not be written goes with the states.
		Unwritten common = null;
		if (pending != null) {
			left.put(before, new Unwritten(
					KeptStore.part(pending.values, false), pending.held));
			common = new Unwritten(KeptStore.part(pending.values, true),
					pending.held);
		}
		var back = left.remove(number);
		if (!reload(back, common) && back != null) {
			left.put(number, back);
		}
	}

	// Another state is the one that runs: its pictures start anew from back,
	// what could not be written of it, or from the storage. common: what is
	// shared and could not be written. False where the storage cannot be read
	// for the rest: nothing is kept then, as that would be written over.
	private boolean reload(@Nullable Unwritten back,
			@Nullable Unwritten common) {
		Map<String, KeptStore.Value> mixed = null;
		boolean known = true;
		if (back != null || common != null) {
			Map<String, KeptStore.Value> stored = Map.of();
			try {
				stored = storage.read().values();
			} catch (IOException e) {
				known = back != null && common != null;
			}
			mixed = new LinkedHashMap<>(back != null ? back.values
					: KeptStore.part(stored, false));
			mixed.putAll(common != null ? common.values
					: KeptStore.part(stored, true));
		}
		synchronized (this) {
			values = known ? mixed : null;
			held.clear();
			if (known && back != null) {
				held.putAll(back.held);
			}
			if (known && common != null) {
				held.putAll(common.held);
			}
			unwritten = values != null;
			found = new HashMap<>();
			taken = looks;
			undoable = false;
			unread = !known;
			changing = false;
			pause = SHORTEST_NS;
			forgetPace();
			// What was left unwritten is still to be told.
			problem = !known ? Said.of(Said.Kind.KEEP_NOT_READ)
					: left.isEmpty() ? null
					: Said.of(Said.Kind.KEEP_NOT_WRITTEN);
			++turn;
		}
		leaving = Leaving.NOTHING;
		lost = null;
		saved = null;
		onProblem.run();
		read(List.of());
		return known;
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
				lost = renamed(lost, from, to);
				deleted = renamed(deleted, from, to);
				for (var one : left.entrySet()) {
					one.setValue(renamed(one.getValue(), from, to));
				}
				running = KeptStore.renamed(running, from, to);
			}
			if (seconds != null) {
				seconds.renamed(from, to);
			}
			write();
		});
	}

	private static Unwritten renamed(@Nullable Unwritten state,
			@NonNull ProjectPath from, @NonNull ProjectPath to) {
		return state == null ? null : new Unwritten(
				KeptStore.renamed(state.values, from, to), state.held);
	}

	// Nanoseconds from one look to the next.
	long pause() {
		// Never later than what is to be written.
		return timed ? Math.min(lookPause, pause) : pause;
	}

	// From one look that writes to the next.
	long writePause() {
		return pause;
	}

	// Whether the last look found another than the one before, or what it
	// found is still to be written.
	boolean isChanging() {
		return changing;
	}

	// The one that hears of a new problem(), or that there is none now, on
	// any thread.
	synchronized void setOnProblem(@NonNull Runnable onProblem) {
		this.onProblem = onProblem;
	}

	// The one that heard is gone; another one may have taken its place.
	synchronized void dropOnProblem(@NonNull Runnable gone) {
		if (onProblem == gone) {
			onProblem = () -> {
			};
		}
	}

	// While a build waits for load(), which has it told once it draws.
	private synchronized void note(@NonNull Said.Kind kind) {
		problem = Said.of(kind);
	}

	// On DISK only.
	private void takeBack(@NonNull Said.Kind kind) {
		if (kind == Said.Kind.KEEP_NOT_WRITTEN && !left.isEmpty()) {
			return;
		}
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
