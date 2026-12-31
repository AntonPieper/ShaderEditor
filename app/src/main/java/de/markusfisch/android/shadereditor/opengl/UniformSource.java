package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

interface UniformSource {
	interface Key<S extends UniformSource> {
		@NonNull
		S create();

		@NonNull
		@SuppressWarnings("unchecked")
		default S cast(@NonNull UniformSource source) {
			return (S) source;
		}
	}

	// A source of a builtin with Change.TOLD, SENSED or CLOCK_MINUTE calls
	// sources.changed() for every new value it has for update().
	void start(@NonNull EngineHost host, @NonNull UniformSources sources);

	void stop();

	default void update(long now) {
	}

	// GL thread, once the host is in sight again: what was refused may have
	// been allowed meanwhile, and nothing else tells of it.
	default void retry() {
	}
}
