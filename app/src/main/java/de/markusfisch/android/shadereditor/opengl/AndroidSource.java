package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.hardware.AndroidValues;
import de.markusfisch.android.shadereditor.project.AndroidName;

// A number Android has a name for, for the lines that ask (SPEC 3.2.2).
final class AndroidSource implements UniformSource {
	// Less than a second, so that a frame a second asks every time.
	private static final long EVERY = 900_000_000L;

	record Key(@NonNull String name) implements UniformSource.Key<AndroidSource> {
		@NonNull
		@Override
		public AndroidSource create() {
			return new AndroidSource(name);
		}
	}

	private final String name;
	@Nullable
	private AndroidValues values;
	private long asked;
	private boolean missing;
	private UniformSources sources;
	// Whether this host is one of Android.
	boolean here = true;

	private AndroidSource(@NonNull String name) {
		this.name = name;
	}

	@Override
	public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
		this.sources = sources;
		here = host.hasAndroid();
		var asks = here ? AndroidName.of(name) : null;
		if (asks != null) {
			values = new AndroidValues(host.context(), asks, sources::changed);
			values.ask();
			asked = host.nanoTime();
		}
		missing = count() < 0;
	}

	float value() {
		return values != null ? values.value() : 0f;
	}

	int count() {
		return values != null ? values.count() : -1;
	}

	// What polls has to be drawn now and then to be asked.
	boolean polls() {
		return values != null && values.polls();
	}

	@Override
	public void update(long now) {
		if (values != null) {
			if (values.polls() && now - asked >= EVERY) {
				asked = now;
				values.ask();
			}
			boolean none = values.count() < 0;
			if (none != missing) {
				missing = none;
				sources.lacksChanged();
			}
		}
	}

	@Override
	public void stop() {
		if (values != null) {
			values.stop();
		}
	}
}
