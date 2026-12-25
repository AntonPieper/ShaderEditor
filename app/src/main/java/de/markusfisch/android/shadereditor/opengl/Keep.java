package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What the outputs with keep=yes of one shader held last, in memory while it
// runs and in its storage: bytes under names, whose meaning only the shader
// knows. What it holds of names the text no longer has stays, as somebody
// who types a name or a size writes many that are none, and the picture is
// built meanwhile; only Restart clears it.
public final class Keep {
	// Reads and writes on one thread of its own.
	public interface Storage {
		@NonNull
		KeptStore.Kept read() throws IOException;

		void write(@NonNull Map<String, byte[]> values) throws IOException;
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
	// Never changed, only replaced; null until load().
	@Nullable
	private Map<String, byte[]> values;
	private boolean unwritten;
	// Whether a build has the values or is about to.
	private boolean used;
	// Of the looks begun, and the newest that was taken.
	private int looks;
	private int taken;
	@Nullable
	private String problem;
	// Whether the storage could not be written the last time.
	private boolean full;
	private volatile boolean changing;
	private volatile long pause = SHORTEST_NS;

	public Keep(@NonNull Storage storage) {
		this.storage = storage;
	}

	static void later(@NonNull Runnable work) {
		DISK.execute(work);
	}

	// Any thread but one that draws, before values() are asked for.
	void load() {
		try {
			DISK.submit(this::read).get();
		} catch (ExecutionException e) {
			throw new IllegalStateException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	// Whether values() are there without a load(), as after an edit or a
	// lost context, so that no frame stays black for it.
	synchronized boolean isLoaded() {
		used = values != null;
		return used;
	}

	private void read() {
		synchronized (this) {
			used = true;
			if (values != null) {
				return;
			}
		}
		KeptStore.Kept kept = null;
		try {
			kept = storage.read();
		} catch (IOException e) {
			// It may be there the next time, so it is not written over.
		}
		synchronized (this) {
			values = kept != null ? kept.values() : null;
			if (kept == null) {
				problem = "What this shader kept cannot be read now, so it " +
						"starts anew and keeps nothing this time";
			} else if (kept.damaged()) {
				problem = "Some of what this shader kept cannot be read, so " +
						"that starts anew";
			}
		}
	}

	@NonNull
	synchronized Map<String, byte[]> values() {
		return values != null ? values : Map.of();
	}

	synchronized int nextLook() {
		return ++looks;
	}

	// Any thread. What look found; an older one than was taken is dropped.
	synchronized void take(int look, @NonNull Map<String, byte[]> found) {
		if (values == null || look <= taken) {
			return;
		}
		taken = look;
		Map<String, byte[]> next = null;
		for (var value : found.entrySet()) {
			if (!Arrays.equals(value.getValue(),
					values.get(value.getKey()))) {
				next = next != null ? next : new LinkedHashMap<>(values);
				next.put(value.getKey(), value.getValue());
			}
		}
		changing = next != null;
		pause = changing ? Math.min(2 * pause, LONGEST_NS) : SHORTEST_NS;
		if (next != null) {
			values = next;
			unwritten = true;
		}
		if (unwritten) {
			DISK.execute(this::write);
		}
	}

	// Back to nothing kept, and no look that is under way counts.
	synchronized void forget() {
		taken = looks;
		values = new LinkedHashMap<>();
		pause = SHORTEST_NS;
		unwritten = true;
		DISK.execute(this::write);
	}

	private void write() {
		Map<String, byte[]> written;
		synchronized (this) {
			if (!unwritten || values == null) {
				return;
			}
			written = values;
			unwritten = false;
		}
		boolean failed = false;
		try {
			storage.write(written);
		} catch (IOException e) {
			failed = true;
		}
		synchronized (this) {
			unwritten |= failed;
			if (failed && !full) {
				problem = "What this shader keeps cannot be written, as the " +
						"phone may be full; it is lost once the app ends";
			}
			full = failed;
		}
	}

	// Another shader runs: once it is written it need not be in memory.
	synchronized void letGo() {
		used = false;
		DISK.execute(() -> {
			synchronized (this) {
				if (!unwritten && !used) {
					values = null;
				}
			}
		});
	}

	// Its storage follows by itself.
	public synchronized void renamed(@NonNull ProjectPath from,
			@NonNull ProjectPath to) {
		if (values != null) {
			values = KeptStore.renamed(values, from, to);
		}
	}

	// Nanoseconds from one look to the next.
	long pause() {
		return pause;
	}

	// Whether the last look found another than the one before.
	boolean isChanging() {
		return changing;
	}

	// Once each time.
	@Nullable
	synchronized String takeProblem() {
		var told = problem;
		problem = null;
		return told;
	}
}
