package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

/**
 * Tries to start a device again when an event says it may work now: the
 * user granted its permission, or another app stopped recording. A grant
 * in the settings or with adb sends no event; the sources check again on
 * the host's next start.
 */
public final class Retry {
	public interface Attempt {
		// True when no other attempt is needed.
		boolean run();
	}

	@NonNull
	private final Attempt attempt;
	// Guarded by this.
	private boolean done;

	public Retry(@NonNull Attempt attempt) {
		this.attempt = attempt;
	}

	// Any thread. True when no other attempt is needed.
	public synchronized boolean again() {
		// A stop within the attempt holds.
		if (!done && attempt.run()) {
			done = true;
		}
		return done;
	}

	// Any thread. After an attempt that runs already ended, none runs.
	public synchronized void stop() {
		done = true;
	}
}
