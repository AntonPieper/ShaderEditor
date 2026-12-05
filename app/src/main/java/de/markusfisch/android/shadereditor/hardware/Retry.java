package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

/**
 * Tries to start a device again when an event says it may work now: the
 * user granted its permission, or another app stopped recording. No
 * event reaches a listener when a permission is granted in the settings
 * or with adb; the host's next start runs its sources again, and they
 * check then.
 */
public final class Retry {
	public interface Attempt {
		// Returns true when no other attempt is needed.
		boolean run();
	}

	@NonNull
	private final Attempt attempt;
	// Guarded by this.
	private boolean done;

	public Retry(@NonNull Attempt attempt) {
		this.attempt = attempt;
	}

	// Any thread. Tries once more unless an attempt succeeded or it
	// stopped, and returns whether no other attempt is needed.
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
