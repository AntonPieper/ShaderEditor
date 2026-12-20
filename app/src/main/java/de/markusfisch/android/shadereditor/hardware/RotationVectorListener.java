package de.markusfisch.android.shadereditor.hardware;

import android.hardware.Sensor;
import android.hardware.SensorEvent;

import androidx.annotation.NonNull;

// The sample is the quaternion (x, y, z, w), whatever the sensor sends.
public class RotationVectorListener extends AbstractListener {
	private final boolean north;
	private final float[] quaternion = new float[4];

	// North: only the one that has the compass in it.
	public RotationVectorListener(SensorRegistry sensors, boolean north) {
		super(sensors, 4);
		this.north = north;
	}

	public boolean register() {
		if (north) {
			return register(Sensor.TYPE_ROTATION_VECTOR, SensorRegistry.MOTION);
		}
		// The game rotation vector does not depend on a geomagnetic sensor.
		return register(Sensor.TYPE_GAME_ROTATION_VECTOR, SensorRegistry.MOTION) ||
				register(Sensor.TYPE_ROTATION_VECTOR, SensorRegistry.MOTION);
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		if (!Sample.usable(event.values, 3)) {
			return;
		}
		quaternion(event.values, quaternion);
		sample.publish(quaternion);
	}

	// Sensors send three numbers, four, or on Android 6 and some phones
	// five (the last is an error estimate). SensorManager gets always four.
	static void quaternion(@NonNull float[] values, @NonNull float[] quaternion) {
		float x = values[0];
		float y = values[1];
		float z = values[2];
		quaternion[0] = x;
		quaternion[1] = y;
		quaternion[2] = z;
		quaternion[3] = values.length > 3
				? values[3]
				: (float) Math.sqrt(Math.max(0f, 1f - x * x - y * y - z * z));
	}
}
