package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps a file that the app ended on from running by itself again. A
 * file is pending from the moment it is handed to the engine until its
 * first frame, or until it failed to build, which draws nothing. It is
 * stored while the engine draws, which it does only in front: left and
 * back, a file still pending is stored again. An app that starts with a
 * file stored ended in between, and holds that file: it is shown, and
 * runs once the user asks. A file that drew a frame since the app
 * started is not pending again. A file left stored by an end the shader
 * cannot have caused, as an update, is dropped before this reads it, see
 * {@code CrashMarks}.
 */
public final class RunGuard {
	// Kept between starts; "" for none.
	public interface Store {
		@NonNull
		String pending();

		void setPending(@NonNull String file);

		@NonNull
		String held();

		void setHeld(@NonNull String file);
	}

	@NonNull
	private final Store store;
	// What the engine has that did not draw yet, "" for none.
	@NonNull
	private String pending = "";
	// As the store has it: pending while the engine draws, else "".
	@NonNull
	private String stored = "";
	private boolean draws;
	@NonNull
	private String held;
	// Since the app started.
	@NonNull
	private final Set<String> drew = new HashSet<>();

	public RunGuard(@NonNull Store store) {
		this.store = store;
		String left = store.pending();
		if (left.isEmpty()) {
			held = store.held();
		} else {
			held = left;
			store.setHeld(left);
			store.setPending("");
		}
	}

	// key: the session of its folder.
	public synchronized boolean holds(@NonNull String key,
			@NonNull String path) {
		return held.equals(file(key, path));
	}

	// The controls of a file that the panel is offered: none while it is
	// held, as every build of the panel runs it.
	@NonNull
	public synchronized <T> List<T> offered(@NonNull String key,
			@NonNull String path, @NonNull List<T> controls) {
		return holds(key, path) ? List.of() : controls;
	}

	public synchronized void running(@NonNull String key,
			@NonNull String path) {
		String file = file(key, path);
		pending = drew.contains(file) ? "" : file;
		keep();
	}

	public synchronized void ran() {
		if (!pending.isEmpty()) {
			drew.add(pending);
			none();
		}
	}

	// The engine has no file that may draw: its build failed, or nothing
	// or something else runs. Pending again when run again, as it never
	// drew.
	public synchronized void none() {
		pending = "";
		keep();
	}

	// Whether the engine draws what it has, or will once it is back.
	public synchronized void setDraws(boolean draws) {
		this.draws = draws;
		keep();
	}

	public synchronized void release() {
		if (!held.isEmpty()) {
			held = "";
			store.setHeld("");
		}
	}

	private void keep() {
		String now = draws ? pending : "";
		if (!now.equals(stored)) {
			stored = now;
			store.setPending(now);
		}
	}

	@NonNull
	private static String file(@NonNull String key, @NonNull String path) {
		return key + "\n" + path;
	}
}
