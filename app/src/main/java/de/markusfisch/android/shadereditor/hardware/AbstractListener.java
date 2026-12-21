package de.markusfisch.android.shadereditor.hardware;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

public abstract class AbstractListener implements SensorEventListener {
	long last = 0;

	private final SensorManager sensorManager;

	private boolean listening = false;
	private Sensor sensor;

	AbstractListener(Context context) {
		sensorManager = (SensorManager) context.getSystemService(
				Context.SENSOR_SERVICE);
	}

	public void unregister() {
		if (sensor == null || !listening) {
			return;
		}

		sensorManager.unregisterListener(this);
		listening = false;
	}

	@Override
	public void onAccuracyChanged(Sensor sensor, int accuracy) {
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		last = event.timestamp;
	}

	boolean register(int type) {
		if (listening || sensorManager == null || (sensor == null &&
				(sensor = sensorManager.getDefaultSensor(type)) == null)) {
			return false;
		}

		last = 0;
		listening = sensorManager.registerListener(this, sensor,
				samplingPeriod(type));

		return listening;
	}

	// In microseconds. The 0.8/0.2 smoothing of the accelerometer and the
	// compass counts readings, not time, so they get fewer of them.
	static int samplingPeriod(int type) {
		return switch (type) {
			case Sensor.TYPE_GYROSCOPE,
					Sensor.TYPE_GRAVITY,
					Sensor.TYPE_LINEAR_ACCELERATION,
					Sensor.TYPE_ROTATION_VECTOR,
					Sensor.TYPE_GAME_ROTATION_VECTOR -> 5000;
			case Sensor.TYPE_ACCELEROMETER,
					Sensor.TYPE_MAGNETIC_FIELD -> 20000;
			default -> SensorManager.SENSOR_DELAY_NORMAL;
		};
	}
}
