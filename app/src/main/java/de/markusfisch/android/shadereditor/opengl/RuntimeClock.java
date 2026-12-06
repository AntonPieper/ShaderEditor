package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Tracks rendered time without pauses and without a GL context. */
final class RuntimeClock {
	@Nullable
	private Object owner;
	private long elapsedNanos;
	private long lastFrameNanos;
	private boolean hasLastFrame;

	synchronized long advance(long now) {
		if (hasLastFrame) {
			elapsedNanos += now - lastFrameNanos;
		}
		lastFrameNanos = now;
		hasLastFrame = true;
		return elapsedNanos;
	}

	synchronized void pause() {
		hasLastFrame = false;
	}

	// The time counted, without counting the time since the last frame.
	synchronized long elapsed() {
		return elapsedNanos;
	}

	// Counts nanos more, as one frame of a paused picture's Step.
	synchronized long add(long nanos) {
		elapsedNanos += Math.max(0, nanos);
		return elapsedNanos;
	}

	synchronized long getElapsedNanos(@NonNull Object owner) {
		return owner == this.owner ? elapsedNanos : -1;
	}

	synchronized void start(@NonNull Object owner, long nanos) {
		this.owner = owner;
		elapsedNanos = Math.max(0, nanos);
		hasLastFrame = false;
	}
}
