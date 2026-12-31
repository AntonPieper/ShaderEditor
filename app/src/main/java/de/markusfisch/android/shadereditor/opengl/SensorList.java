package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.hardware.AnySensorListener;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;

// A sensor of ListWords.SENSORS, as the host has it: its readings, for the
// files that list them (SPEC 3.2.1).
final class SensorList implements ListSource {
	record Key(@NonNull String word) implements UniformSource.Key<ListSource> {
		@NonNull
		@Override
		public ListSource create() {
			return new SensorList(word);
		}
	}

	private final Readings readings = new Readings(3, false);
	private final Readings.Snapshot snapshot = new Readings.Snapshot();
	private final String word;
	@Nullable
	private AnySensorListener listener;

	// As the uniforms light, proximity and pressure.
	@NonNull
	static Change change(@NonNull String word) {
		return switch (word) {
			case "lightReadings", "proximityReadings", "pressureReadings" -> Change.SENSED;
			default -> Change.TOLD;
		};
	}

	private SensorList(@NonNull String word) {
		this.word = word;
	}

	@Override
	public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
		var found = sources.sensors().find(word);
		if (found != null) {
			listener = new AnySensorListener(sources.sensors(),
					found.type(), (values, nanos) -> {
						readings.add(values, nanos);
						sources.changed(change(word));
					});
		}
		if (found == null || !listener.register(found)) {
			readings.setMissing(true);
		} else if (found.wakes()) {
			readings.setStays();
			sources.reading(listener);
		} else {
			sources.moving(listener);
		}
	}

	@Override
	public void stop() {
		if (listener != null) {
			listener.unregister();
		}
	}

	@Override
	public void update(long now) {
		readings.snapshot(snapshot);
	}

	@NonNull
	@Override
	public Readings readings() {
		return readings;
	}

	@NonNull
	@Override
	public Readings.Snapshot snapshot() {
		return snapshot;
	}
}
