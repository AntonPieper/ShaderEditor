package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;

/**
 * Keeps a file the app ended on for lack of memory from opening by itself
 * again: opening it may take the memory once more, at every start. The
 * file open is noted as the app ends, and held until the user opens a file.
 * A small one is not: it took no memory to speak of.
 */
final class MemoryGuard implements Thread.UncaughtExceptionHandler {
	// Characters of the smallest text that may be at fault.
	static final int LARGE = 1 << 18;

	// Kept between starts, written right away; "" for none.
	interface Store {
		@NonNull
		String ended();

		void setEnded(@NonNull String file);
	}

	@NonNull
	private final Store store;
	@Nullable
	private final Thread.UncaughtExceptionHandler next;
	// Any thread may end the app.
	@NonNull
	private volatile String open = "";
	// Let go as the app ends: the note takes memory too.
	private volatile byte[] reserve = new byte[1 << 18];

	MemoryGuard(@NonNull Store store,
			@Nullable Thread.UncaughtExceptionHandler next) {
		this.store = store;
		this.next = next;
	}

	// In place of the one of a screen before, which it does not keep.
	@NonNull
	static MemoryGuard install() {
		Thread.UncaughtExceptionHandler now =
				Thread.getDefaultUncaughtExceptionHandler();
		MemoryGuard guard = new MemoryGuard(new Store() {
			@NonNull
			@Override
			public String ended() {
				return ShaderEditorApp.preferences.getOutOfMemoryFile();
			}

			@Override
			public void setEnded(@NonNull String file) {
				ShaderEditorApp.preferences.setOutOfMemoryFile(file);
			}
		}, now instanceof MemoryGuard before ? before.next : now);
		Thread.setDefaultUncaughtExceptionHandler(guard);
		return guard;
	}

	boolean holds(@NonNull String key, @NonNull String path) {
		return store.ended().equals(file(key, path));
	}

	// Opened, of that many characters; what is held is not anymore.
	void open(@NonNull String key, @NonNull String path, int length) {
		open = length < LARGE ? "" : file(key, path);
		if (!store.ended().isEmpty()) {
			store.setEnded("");
		}
	}

	void close() {
		open = "";
	}

	@Override
	public void uncaughtException(@NonNull Thread thread,
			@NonNull Throwable thrown) {
		reserve = null;
		try {
			if (!open.isEmpty() && isOutOfMemory(thrown)) {
				store.setEnded(open);
			}
		} catch (OutOfMemoryError e) {
			// The app ends all the same.
		} finally {
			if (next != null) {
				next.uncaughtException(thread, thrown);
			}
		}
	}

	// Android wraps what a click or an inflated view threw.
	private static boolean isOutOfMemory(@NonNull Throwable thrown) {
		for (Throwable t = thrown; t != null; t = t.getCause()) {
			if (t instanceof OutOfMemoryError) {
				return true;
			}
		}
		return false;
	}

	@NonNull
	private static String file(@NonNull String key, @NonNull String path) {
		return key + "\n" + path;
	}
}
