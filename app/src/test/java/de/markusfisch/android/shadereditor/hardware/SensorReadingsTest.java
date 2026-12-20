package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.hardware.Sensor;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

// What a sensor may do that Android's documentation allows.
public class SensorReadingsTest {
	private static class Registry implements SensorRegistry {
		final AtomicInteger registered = new AtomicInteger();
		final AtomicInteger unregistered = new AtomicInteger();

		@Override
		public boolean register(@NonNull SensorEventListener listener, int type, int period) {
			registered.incrementAndGet();
			return true;
		}

		@Override
		public void unregister(@NonNull SensorEventListener listener) {
			unregistered.incrementAndGet();
		}
	}

	private static float[] read(AbstractListener listener, int size) {
		float[] out = new float[size];
		listener.sample.read(out);
		return out;
	}

	@Test
	public void nanAndTooFewNumbersAreNoReading() {
		var registry = new Registry();
		var accelerometer = new AccelerometerListener(registry);
		accelerometer.register();
		accelerometer.onSensorChanged(SensorEvents.of(1, 0f, 0f, 9.81f));
		accelerometer.onSensorChanged(SensorEvents.of(2, 0f, 0f, 9.81f));
		float[] before = read(accelerometer, 6);
		accelerometer.onSensorChanged(SensorEvents.of(3, 0f, Float.NaN, 9.81f));
		accelerometer.onSensorChanged(SensorEvents.of(4, 1f, Float.POSITIVE_INFINITY, 0f));
		accelerometer.onSensorChanged(SensorEvents.of(5, 1f, 2f));
		accelerometer.onSensorChanged(SensorEvents.of(6));
		assertArrayEquals(before, read(accelerometer, 6), 0f);
		// The filter is not poisoned: the next good reading moves it on.
		accelerometer.onSensorChanged(SensorEvents.of(7, 0f, 0f, 9.81f));
		assertEquals(before[2] * .8f + 9.81f * .2f, read(accelerometer, 6)[2], 1e-4f);

		var compass = new MagneticFieldListener(registry);
		compass.register();
		compass.onSensorChanged(SensorEvents.of(1, 0f, 30f, 0f));
		compass.onSensorChanged(SensorEvents.of(2, Float.NaN, 30f, 0f));
		compass.onSensorChanged(SensorEvents.of(3, 1f));
		assertArrayEquals(new float[]{0f, 30f, 0f, 0f, 6f, 0f}, read(compass, 6), 1e-5f);

		var gravity = new GravityListener(registry);
		gravity.register();
		gravity.onSensorChanged(SensorEvents.of(1, 1f, 2f));
		gravity.onSensorChanged(SensorEvents.of(2, 1f, 2f, Float.NaN));
		assertArrayEquals(new float[3], read(gravity, 3), 0f);
		gravity.onSensorChanged(SensorEvents.of(3, 1f, 2f, 3f));
		assertArrayEquals(new float[]{1f, 2f, 3f}, read(gravity, 3), 0f);

		var light = new LightListener(registry);
		light.register();
		light.onSensorChanged(SensorEvents.of(1));
		light.onSensorChanged(SensorEvents.of(2, Float.NaN));
		assertArrayEquals(new float[1], read(light, 1), 0f);
		light.onSensorChanged(SensorEvents.of(3, 120f));
		assertArrayEquals(new float[]{120f}, read(light, 1), 0f);
	}

	@Test
	public void aBrokenRotationVectorIsNoStartAndNoTurn() {
		var listener = new RotationVectorListener(new Registry(), false);
		listener.register();
		listener.onSensorChanged(SensorEvents.of(1, .1f, .2f));
		listener.onSensorChanged(SensorEvents.of(2, .1f, Float.NaN, .3f));
		listener.onSensorChanged(SensorEvents.of(3, .1f, .2f, .3f, Float.NaN));
		assertArrayEquals(new float[4], read(listener, 4), 0f);
		listener.onSensorChanged(SensorEvents.of(4, .1f, .2f, .3f, .9273618f, .01f));
		assertArrayEquals(new float[]{.1f, .2f, .3f, .9273618f}, read(listener, 4), 1e-6f);

		var gyroscope = new GyroscopeListener(new Registry());
		gyroscope.register();
		float[] pose = {0f, 0f, 0f, 1f};
		gyroscope.onVector(new float[]{Float.NaN, 0f, 0f, 1f});
		gyroscope.onVector(pose);
		gyroscope.onVector(new float[]{0f, Float.NaN, 0f, 1f});
		gyroscope.onVector(new float[]{0f, 0f});
		assertArrayEquals(new float[]{1f, 1f, 1f}, read(gyroscope, 3), 0f);
	}

	// The sum of the gyroscope's rate, for a phone without a game vector.
	@Test
	public void aGapOrATimestampGoingBackTurnsNothing() {
		var registry = new Registry() {
			@Override
			public boolean register(@NonNull SensorEventListener l, int type, int period) {
				return type == Sensor.TYPE_GYROSCOPE;
			}
		};
		var listener = new GyroscopeListener(registry);
		listener.register();
		listener.onSensorChanged(SensorEvents.of(10_000_000_000L, 0f, 0f, 3f));
		// The phone slept for an hour with a rate in the last reading.
		listener.onSensorChanged(SensorEvents.of(3_610_000_000_000L, 0f, 0f, 3f));
		assertArrayEquals(new float[]{1f, 1f, 1f}, read(listener, 3), 0f);
		// The clock went back.
		listener.onSensorChanged(SensorEvents.of(2_000_000_000L, 0f, 0f, 3f));
		assertArrayEquals(new float[]{1f, 1f, 1f}, read(listener, 3), 0f);
		listener.onSensorChanged(SensorEvents.of(2_000_000_000L, Float.NaN, 0f, 3f));
		assertArrayEquals(new float[]{1f, 1f, 1f}, read(listener, 3), 0f);
	}

	@Test
	public void registeringAndUnregisteringInQuickSuccessionStaysBalanced() {
		var registry = new Registry();
		var listener = new GravityListener(registry);
		assertTrue(listener.register());
		// Registered already: nothing twice.
		assertFalse(listener.register());
		listener.unregister();
		listener.unregister();
		assertTrue(listener.register());
		listener.unregister();
		assertEquals(2, registry.registered.get());
		assertEquals(2, registry.unregistered.get());
		// Never registered: nothing to resume.
		assertFalse(new GravityListener(registry).resume());
		assertEquals(2, registry.registered.get());
	}

	// A reading after unregister (one was under way) is harmless.
	@Test
	public void aReadingAfterUnregisterIsWholeAndHarmless() {
		var listener = new GravityListener(new Registry());
		listener.register();
		listener.unregister();
		listener.onSensorChanged(SensorEvents.of(1, 1f, 2f, 3f));
		assertArrayEquals(new float[]{1f, 2f, 3f}, read(listener, 3), 0f);
	}

	// Readings go on and come out whole on a thread of their own while the
	// one that holds the test (the main thread's role) does nothing.
	@Test
	public void readingsComeOutWholeWhileAnotherThreadIsHeld() throws Exception {
		var listener = new GravityListener(new Registry());
		listener.register();
		var held = new CountDownLatch(1);
		var done = new AtomicBoolean();
		var torn = new AtomicInteger();
		var reads = new AtomicInteger();
		var reader = new Thread(() -> {
			float[] out = new float[3];
			while (!done.get()) {
				listener.sample.read(out);
				reads.incrementAndGet();
				if (out[0] != out[1] || out[1] != out[2]) {
					torn.incrementAndGet();
				}
			}
		});
		var sensor = new Thread(() -> {
			for (int i = 1; i <= 200_000; ++i) {
				listener.onSensorChanged(SensorEvents.of(i, i, i, i));
			}
			held.countDown();
		});
		reader.start();
		sensor.start();
		held.await();
		done.set(true);
		reader.join();
		sensor.join();
		assertEquals(0, torn.get());
		assertArrayEquals(new float[]{200_000f, 200_000f, 200_000f}, read(listener, 3), 0f);
	}

	// With a thread of its own the first reading can arrive before
	// register() returns: a quaternion is not a rate.
	@Test
	public void aReadingDuringRegisterIsAQuaternion() {
		var listener = new GyroscopeListener(new Registry() {
			@Override
			public boolean register(@NonNull SensorEventListener l, int type, int period) {
				// What registered is the listener itself.
				((GyroscopeListener) l).onSensorChanged(
						SensorEvents.of(1, 0f, 0f, 0f, 1f));
				((GyroscopeListener) l).onSensorChanged(
						SensorEvents.of(2, 0f, 0f, 0f, 1f));
				return true;
			}
		});
		listener.register();
		assertArrayEquals(new float[]{1f, 1f, 1f}, read(listener, 3), 0f);
	}
}
