package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ListWords;

// What the back or the front camera measured with its pictures, for the
// files that list it (SPEC 3.2.1). The camera's source has the rows.
final class CameraExposures implements ListSource {
	record Key(@NonNull String word) implements UniformSource.Key<ListSource> {
		@NonNull
		@Override
		public ListSource create() {
			return new CameraExposures(word);
		}
	}

	// Of the camera that is not there, or not the open one.
	private final Readings none = new Readings(1, false);
	private final Readings.Snapshot snapshot = new Readings.Snapshot();
	private final String count;
	private CameraSource camera;

	private CameraExposures(@NonNull String word) {
		count = ListWords.countOf(word);
		none.setMissing(true);
	}

	@Override
	public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
		camera = sources.start(CameraSource.KEY);
		camera.listed = true;
	}

	@Override
	public void stop() {
	}

	// After the camera's.
	@Override
	public void update(long now) {
		readings().snapshot(snapshot);
		snapshot.waiting = camera.waiting;
	}

	@NonNull
	@Override
	public Readings readings() {
		return camera.lacks(count) ? none : camera.exposures;
	}

	@NonNull
	@Override
	public Readings.Snapshot snapshot() {
		return snapshot;
	}
}
