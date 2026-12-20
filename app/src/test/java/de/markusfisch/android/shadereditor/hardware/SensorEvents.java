package de.markusfisch.android.shadereditor.hardware;

import android.hardware.SensorEvent;

// Sensor events for a JVM run: the framework's class has no public
// constructor and no values.
public final class SensorEvents {
	private SensorEvents() {
	}

	public static SensorEvent of(long timestamp, float... values) {
		try {
			var constructor = SensorEvent.class.getDeclaredConstructor();
			constructor.setAccessible(true);
			var event = constructor.newInstance();
			var field = SensorEvent.class.getField("values");
			field.setAccessible(true);
			field.set(event, values);
			SensorEvent.class.getField("timestamp").setLong(event, timestamp);
			return event;
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}
}
