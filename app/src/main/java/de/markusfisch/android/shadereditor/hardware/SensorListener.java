package de.markusfisch.android.shadereditor.hardware;

import android.hardware.SensorEvent;

// A sensor whose reading is its values as they come: light, pressure,
// proximity, gravity, linear acceleration.
public final class SensorListener extends AbstractListener {
	private final int type;
	private final int period;

	public SensorListener(SensorRegistry sensors, int type, int period, int size) {
		super(sensors, size);
		this.type = type;
		this.period = period;
	}

	public boolean register() {
		return register(type, period);
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		publish(event.values);
	}
}
