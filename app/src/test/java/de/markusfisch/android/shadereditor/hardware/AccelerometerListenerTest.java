package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;

import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;

import org.junit.Test;

public class AccelerometerListenerTest {
	private static final SensorRegistry REGISTRY = new SensorRegistry() {
		@Override
		public boolean register(@NonNull SensorEventListener listener, int type, int period) {
			return true;
		}

		@Override
		public void unregister(@NonNull SensorEventListener listener) {
		}
	};

	// After a rest the filter starts from the first reading: gravity as
	// it lies then, no linear acceleration, not a gravity of long ago.
	@Test
	public void afterARestTheFirstReadingIsGravity() {
		var listener = new AccelerometerListener(REGISTRY);
		listener.register();
		for (int i = 1; i <= 50; ++i) {
			listener.onSensorChanged(SensorEvents.of(i * 20_000_000L, 0f, 0f, 9.81f));
		}
		listener.unregister();
		listener.resume();
		listener.onSensorChanged(SensorEvents.of(10_000_000_000L, 9.81f, 0f, 0f));
		float[] out = new float[6];
		listener.sample.read(out);
		assertArrayEquals(new float[]{9.81f, 0f, 0f, 0f, 0f, 0f}, out, 0f);
	}

	@Test
	public void afterARestTheCompassStartsFromTheFirstReading() {
		var listener = new MagneticFieldListener(REGISTRY);
		listener.register();
		for (int i = 0; i < 50; ++i) {
			listener.onSensorChanged(SensorEvents.of(i, 0f, 30f, 0f));
		}
		listener.unregister();
		listener.resume();
		listener.onSensorChanged(SensorEvents.of(99, 30f, 0f, 0f));
		float[] out = new float[6];
		listener.sample.read(out);
		assertArrayEquals(new float[]{30f, 0f, 0f, 30f, 0f, 0f}, out, 1e-5f);
	}
}
