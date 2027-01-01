package de.markusfisch.android.shadereditor.hardware;

import android.hardware.Sensor;
import android.hardware.SensorEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

// Hears a sensor of any kind, and hands each reading on as it is, but a
// turn by its half with a scalar that is not negative.
public final class AnySensorListener extends AbstractListener {
	public interface Heard {
		void heard(@NonNull float[] values, long nanos);
	}

	@NonNull
	private final Heard heard;
	private final boolean turns;
	@Nullable
	private volatile Reading newest;

	private record Reading(@NonNull float[] values, long nanos) {
	}

	public AnySensorListener(@NonNull SensorRegistry sensors, int type,
			@NonNull Heard heard) {
		super(sensors, 1);
		this.heard = heard;
		turns = type == Sensor.TYPE_ROTATION_VECTOR ||
				type == Sensor.TYPE_GAME_ROTATION_VECTOR ||
				type == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR;
	}

	public boolean register(@NonNull SensorRegistry.Found found) {
		return register(found.type(), found.period());
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		super.onSensorChanged(event);
		var values = event.values;
		if (turns && values.length > 3 && values[3] < 0) {
			// The same turn, whose scalar follows from the three.
			values = new float[]{-values[0], -values[1], -values[2]};
		}
		newest = new Reading(values.clone(), event.timestamp);
		say(newest);
		heard.heard(values, event.timestamp);
	}

	@Nullable
	@Override
	Object state() {
		return newest;
	}

	@Override
	void hearAgain(@NonNull Object said) {
		var reading = (Reading) said;
		heard.heard(reading.values, reading.nanos);
	}
}
