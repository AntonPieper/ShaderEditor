package de.markusfisch.android.shadereditor.hardware;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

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
	@Nullable
	private volatile InputLog log;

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
		if (log != null) {
			say(values.clone());
		}
		if (sample.publish(values) && onChange != null) {
			onChange.run();
		}
	}

	// Any thread. What it hears from now on goes to log too, until null.
	public void writeDown(@Nullable InputLog log) {
		if (log != null) {
			log.begin(key(type, period), this, state());
		}
		this.log = log;
	}

	final void say(@NonNull Object said) {
		var log = this.log;
		if (log != null) {
			log.add(key(type, period), this, log.now(), said);
		}
	}

	@NonNull
	Object key(int type, int period) {
		return List.of(getClass(), type, period);
	}

	// As it would say() what holds now, or null.
	@Nullable
	Object state() {
		return sample.copy();
	}

	// What another one said.
	void hearAgain(@NonNull Object said) {
		publish((float[]) said);
	}

	// The same, where it came by then. Returns whether it was heard.
	boolean hearAgain(@NonNull Object said, boolean came) {
		if (came) {
			hearAgain(said);
		}
		return came;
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
