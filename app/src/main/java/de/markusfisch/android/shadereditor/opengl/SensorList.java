package de.markusfisch.android.shadereditor.opengl;

import android.hardware.Sensor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.hardware.AnySensorListener;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;

// Whatever sensor the device has, by the type Android gives it: its
// readings, for the files that ask (SPEC 3.2.1).
final class SensorList implements UniformSource {
	record Key(@NonNull String type) implements UniformSource.Key<SensorList> {
		@NonNull
		@Override
		public SensorList create() {
			return new SensorList(type);
		}
	}

	final Readings readings = new Readings(3, false);
	final Readings.Snapshot snapshot = new Readings.Snapshot();
	private final String type;
	@Nullable
	private AnySensorListener listener;

	// As the uniforms light, proximity and pressure.
	@NonNull
	static Change change(@NonNull String type) {
		return switch (type) {
			case Sensor.STRING_TYPE_LIGHT, Sensor.STRING_TYPE_PROXIMITY,
					Sensor.STRING_TYPE_PRESSURE -> Change.SENSED;
			default -> Change.TOLD;
		};
	}

	private SensorList(@NonNull String type) {
		this.type = type;
	}

	@Override
	public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
		var found = sources.sensors().find(type);
		if (found != null) {
			listener = new AnySensorListener(sources.sensors(),
					found.type(), (values, nanos) -> {
						readings.add(values, nanos);
						sources.changed(change(type));
					});
		}
		if (found == null || !listener.register(found)) {
			readings.setMissing();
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
}
