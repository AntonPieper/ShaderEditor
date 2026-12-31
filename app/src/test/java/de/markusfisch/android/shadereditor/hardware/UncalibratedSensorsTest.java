package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.util.ReflectionHelpers;

// Android 6 has the uncalibrated sensors under the same names.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, application = android.app.Application.class)
public class UncalibratedSensorsTest {
	@Test
	public void theyAreFoundByAndroidsNames() {
		Context context = RuntimeEnvironment.getApplication();
		var registry = SensorRegistry.of(context);
		assertNull(registry.find("magneticUncalibratedReadings"));
		var manager = (SensorManager) context.getSystemService(
				Context.SENSOR_SERVICE);
		add(manager, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED,
				"android.sensor.magnetic_field_uncalibrated");
		add(manager, Sensor.TYPE_GYROSCOPE_UNCALIBRATED,
				"android.sensor.gyroscope_uncalibrated");
		assertEquals(14, registry.find("magneticUncalibratedReadings").type());
		assertEquals(16, registry.find("gyroscopeUncalibratedReadings").type());
		// The calibrated names do not take them.
		assertNull(registry.find("magneticReadings"));
		assertNull(registry.find("gyroscopeReadings"));
	}

	private static void add(SensorManager manager, int type, String name) {
		var sensor = ShadowSensor.newInstance(type);
		ReflectionHelpers.setField(sensor, "mStringType", name);
		shadowOf(manager).addSensor(sensor);
	}
}
