package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;

import android.hardware.Sensor;
import android.hardware.SensorManager;

import org.junit.Test;

public class AbstractListenerTest {
	@Test
	public void motionSensorsAskForTwoHundredReadingsASecond() {
		for (int type : new int[]{
				Sensor.TYPE_GYROSCOPE,
				Sensor.TYPE_GRAVITY,
				Sensor.TYPE_LINEAR_ACCELERATION,
				Sensor.TYPE_ROTATION_VECTOR,
				Sensor.TYPE_GAME_ROTATION_VECTOR}) {
			assertEquals(5000, AbstractListener.samplingPeriod(type));
		}
	}

	@Test
	public void smoothedSensorsAskForFiftyReadingsASecond() {
		assertEquals(20000,
				AbstractListener.samplingPeriod(Sensor.TYPE_ACCELEROMETER));
		assertEquals(20000,
				AbstractListener.samplingPeriod(Sensor.TYPE_MAGNETIC_FIELD));
	}

	@Test
	public void slowSensorsStayAtNormal() {
		for (int type : new int[]{
				Sensor.TYPE_LIGHT,
				Sensor.TYPE_PRESSURE,
				Sensor.TYPE_PROXIMITY}) {
			assertEquals(SensorManager.SENSOR_DELAY_NORMAL,
					AbstractListener.samplingPeriod(type));
		}
	}
}
