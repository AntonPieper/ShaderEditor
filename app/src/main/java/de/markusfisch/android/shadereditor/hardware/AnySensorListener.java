package de.markusfisch.android.shadereditor.hardware;

import android.hardware.SensorEvent;

import androidx.annotation.NonNull;

// Hears a sensor of any kind, and hands each reading on as it is.
public final class AnySensorListener extends AbstractListener {
	public interface Heard {
		void heard(@NonNull float[] values, long nanos);
	}

	@NonNull
	private final Heard heard;

	public AnySensorListener(@NonNull SensorRegistry sensors,
			@NonNull Heard heard) {
		super(sensors, 1);
		this.heard = heard;
	}

	public boolean register(@NonNull SensorRegistry.Found found) {
		return register(found.type(), found.period());
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		super.onSensorChanged(event);
		heard.heard(event.values, event.timestamp);
	}
}
