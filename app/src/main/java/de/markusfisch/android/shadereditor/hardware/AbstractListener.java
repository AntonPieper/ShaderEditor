package de.markusfisch.android.shadereditor.hardware;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public abstract class AbstractListener implements SensorEventListener {
	public final Sample sample;

	// Written by the thread that registers, read by the one that reads.
	volatile long last = 0;

	@Nullable
	private final SensorRegistry sensors;

	private boolean listening = false;
	// What registered last, for resume().
	private int type;
	private int period;
	// Hears of every reading that publish() finds new.
	@Nullable
	private Runnable onChange;

	AbstractListener(@Nullable SensorRegistry sensors, int sampleSize) {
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

	// Registers again as before, after unregister(): the next reading is
	// the first one again. Nothing is registered that never was.
	public boolean resume() {
		if (type == 0) {
			return false;
		}
		return register(type, period);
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
		if (listening) {
			this.type = type;
			this.period = period;
		}

		return listening;
	}
}
