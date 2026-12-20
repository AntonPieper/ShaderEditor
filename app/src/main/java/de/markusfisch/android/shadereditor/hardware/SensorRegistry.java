package de.markusfisch.android.shadereditor.hardware;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

import androidx.annotation.NonNull;

// Registers sensor listeners, so a test can decide which sensors exist.
public interface SensorRegistry {
	// 200 readings a second, the most Android gives without a permission.
	int MOTION = 5_000;
	// For what is smoothed per reading, not per time: 50 a second.
	int STEADY = 20_000;
	// For what changes slowly and wakes a resting picture.
	int SLOW = SensorManager.SENSOR_DELAY_NORMAL;

	// False when the device has no sensor of this type. The period is in
	// microseconds, or one of SensorManager's SENSOR_DELAY constants.
	boolean register(@NonNull SensorEventListener listener, int sensorType, int period);

	void unregister(@NonNull SensorEventListener listener);

	@NonNull
	static SensorRegistry of(@NonNull Context context) {
		SensorManager sensorManager = (SensorManager) context.getSystemService(
				Context.SENSOR_SERVICE);
		return new SensorRegistry() {
			@Override
			public boolean register(@NonNull SensorEventListener listener, int sensorType,
					int period) {
				Sensor sensor;
				return sensorManager != null &&
						(sensor = sensorManager.getDefaultSensor(sensorType)) != null &&
						sensorManager.registerListener(listener, sensor, period);
			}

			@Override
			public void unregister(@NonNull SensorEventListener listener) {
				sensorManager.unregisterListener(listener);
			}
		};
	}
}
