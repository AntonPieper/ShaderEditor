package de.markusfisch.android.shadereditor.hardware;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public abstract class AbstractListener implements SensorEventListener {
	public final Sample sample;

	long last = 0;

	private final SensorRegistry sensors;

	private boolean listening = false;
	// Hears of every reading that publish() finds new.
	@Nullable
	private Runnable onChange;

	AbstractListener(SensorRegistry sensors, int sampleSize) {
		this.sensors = sensors;
		sample = new Sample(sampleSize);
	}

	// Before it is registered.
	public void setOnChange(@NonNull Runnable onChange) {
		this.onChange = onChange;
	}

	// Any thread.
	public void publish(@NonNull float[] values) {
		if (sample.publish(values) && onChange != null) {
			onChange.run();
		}
	}

	public void unregister() {
		if (!listening) {
			return;
		}

		sensors.unregister(this);
		listening = false;
	}

	@Override
	public void onAccuracyChanged(Sensor sensor, int accuracy) {
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		last = event.timestamp;
	}

	boolean register(int type, int period) {
		if (listening) {
			return false;
		}

		last = 0;
		listening = sensors.register(this, type, period);

		return listening;
	}
}
