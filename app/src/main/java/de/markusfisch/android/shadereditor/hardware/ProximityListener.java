package de.markusfisch.android.shadereditor.hardware;

import android.hardware.Sensor;
import android.hardware.SensorEvent;

public class ProximityListener extends AbstractListener {
	public ProximityListener(SensorRegistry sensors) {
		super(sensors, 1);
	}

	public boolean register() {
		return register(Sensor.TYPE_PROXIMITY, SensorRegistry.SLOW);
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		publish(event.values);
	}
}




