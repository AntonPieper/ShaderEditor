package de.markusfisch.android.shadereditor.hardware;

import android.hardware.Sensor;
import android.hardware.SensorEvent;

public class RotationVectorListener extends AbstractListener {
	public RotationVectorListener(SensorRegistry sensors) {
		super(sensors, 3);
	}

	public boolean register() {
		// The game rotation vector does not depend on a geomagnetic sensor.
		return register(Sensor.TYPE_GAME_ROTATION_VECTOR, SensorRegistry.MOTION) ||
				register(Sensor.TYPE_ROTATION_VECTOR, SensorRegistry.MOTION);
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		sample.publish(event.values);
	}
}
