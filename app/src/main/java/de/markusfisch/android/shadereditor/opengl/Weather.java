package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.Said;

// The weather at the place somebody set. Any thread.
public interface Weather {
	// In degrees, to a tenth.
	record Place(float latitude, float longitude) {
	}

	// In the units of the uniforms (SPEC 3.2); wind is where it blows to.
	record Now(float age, float temperature, float rain, float snow,
			float cloudCover, float windEast, float windNorth,
			float visibility, boolean thunder) {
		// What is not known reads a mild, dry, clear, calm day.
		static final Now UNKNOWN = new Now(-1f, 15f, 0f, 0f, 0f, 0f, 0f,
				100000f, false);
	}

	// Where nobody can set a place.
	Weather NONE = new Weather() {
	};

	// Null while none is set.
	@Nullable
	default Place place() {
		return null;
	}

	// Null where it is not known for then.
	@Nullable
	default Now at(long millis) {
		return null;
	}

	// Why at() knows nothing, where a person can do something about it.
	@Nullable
	default Said lack(long millis) {
		return null;
	}

	// A picture that is drawn at millis reads the weather, or else the place
	// alone: what is kept may be too old. The answer comes as a change.
	default void wanted(long millis, boolean weather) {
	}

	// Calls changed, on any thread, when place() or at() or lack() says
	// something else than before, until what returns runs.
	@NonNull
	default Runnable watch(@NonNull Runnable changed) {
		return () -> {
		};
	}
}
