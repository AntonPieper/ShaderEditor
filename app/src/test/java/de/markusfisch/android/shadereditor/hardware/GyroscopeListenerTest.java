package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.hardware.Sensor;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class GyroscopeListenerTest {
	private static final float EPSILON = 1e-6f;

	@Test
	public void slowTurnIntegratesItsFullAngle() {
		// 0.3 rad/s about z for one second, in 100 steps.
		float angle = 0f;
		float[] q = new float[4];
		for (int i = 0; i < 100; ++i) {
			GyroscopeListener.deltaRotation(q, 0f, 0f, .3f, .01f);
			assertEquals(1f, length(q), EPSILON);
			angle += 2f * (float) Math.atan2(q[2], q[3]);
		}
		assertEquals(.3f, angle, 1e-4f);
	}

	@Test
	public void rotatesAboutTheRateAxis() {
		float[] q = new float[4];
		GyroscopeListener.deltaRotation(q, .03f, 0f, .04f, 2f);
		// |rate| = 0.05 rad/s for 2 s: 0.1 rad about (0.6, 0, 0.8).
		float s = (float) Math.sin(.05);
		assertArrayEquals(new float[]{.6f * s, 0f, .8f * s, (float) Math.cos(.05)},
				q, EPSILON);
	}

	@Test
	public void noRateIsNoRotation() {
		float[] q = new float[4];
		GyroscopeListener.deltaRotation(q, 0f, 0f, 0f, .01f);
		assertArrayEquals(new float[]{0f, 0f, 0f, 1f}, q, 0f);
	}

	private static float length(float[] q) {
		return (float) Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
	}

	// Today's code: add up the rate, each step multiplied on the left.
	// getRotationMatrixFromVector is Android's own, copied: it is not
	// available in a JVM run.
	private static float[] today(float[] axis, float rate, float seconds, int steps) {
		float[] rotation = {1f, 1f, 1f};
		float[] q = new float[4];
		for (int i = 0; i < steps; ++i) {
			GyroscopeListener.deltaRotation(q, axis[0] * rate, axis[1] * rate,
					axis[2] * rate, seconds / steps);
			float[] m = matrix(q);
			rotation = new float[]{
					m[0] * rotation[0] + m[1] * rotation[1] + m[2] * rotation[2],
					m[3] * rotation[0] + m[4] * rotation[1] + m[5] * rotation[2],
					m[6] * rotation[0] + m[7] * rotation[1] + m[8] * rotation[2]};
		}
		return rotation;
	}

	private static float[] matrix(float[] v) {
		float q0 = v[3], q1 = v[0], q2 = v[1], q3 = v[2];
		float sq1 = 2 * q1 * q1, sq2 = 2 * q2 * q2, sq3 = 2 * q3 * q3;
		float q1q2 = 2 * q1 * q2, q3q0 = 2 * q3 * q0, q1q3 = 2 * q1 * q3;
		float q2q0 = 2 * q2 * q0, q2q3 = 2 * q2 * q3, q1q0 = 2 * q1 * q0;
		return new float[]{1 - sq2 - sq3, q1q2 - q3q0, q1q3 + q2q0,
				q1q2 + q3q0, 1 - sq1 - sq3, q2q3 - q1q0,
				q1q3 - q2q0, q2q3 + q1q0, 1 - sq1 - sq2};
	}

	// The quaternion a game rotation vector gives after the phone, that
	// lay as `lie`, turned by the angle about its own axis.
	private static float[] lying(float[] lie, float[] axis, float angle) {
		float s = (float) Math.sin(angle / 2), c = (float) Math.cos(angle / 2);
		float bx = axis[0] * s, by = axis[1] * s, bz = axis[2] * s;
		return new float[]{
				lie[3] * bx + lie[0] * c + lie[1] * bz - lie[2] * by,
				lie[3] * by - lie[0] * bz + lie[1] * c + lie[2] * bx,
				lie[3] * bz + lie[0] * by - lie[1] * bx + lie[2] * c,
				lie[3] * c - lie[0] * bx - lie[1] * by - lie[2] * bz};
	}

	private static float[] lie() {
		// Any start: 40 degrees about (1, 2, 3).
		float n = (float) Math.sqrt(14), s = (float) Math.sin(Math.toRadians(20));
		return new float[]{s / n, 2 * s / n, 3 * s / n,
				(float) Math.cos(Math.toRadians(20))};
	}

	@Test
	public void aTurnAboutOneAxisGivesTheNumbersOfToday() {
		float[][] axes = {{1f, 0f, 0f}, {0f, 1f, 0f}, {0f, 0f, 1f}};
		for (float[] axis : axes) {
			for (float seconds : new float[]{.5f, 3f, 12f}) {
				float rate = 1.7f;
				float[] expected = today(axis, rate, seconds, 600);
				float[] out = new float[3];
				GyroscopeListener.turned(lie(), lying(lie(), axis, rate * seconds), out);
				assertArrayEquals(expected, out, 2e-3f);
			}
		}
	}

	@Test
	public void backWhereItStartedIsOnesAgainAlsoWithTheOtherSign() {
		float[] out = new float[3];
		float[] q = lying(lie(), new float[]{.6f, 0f, .8f}, 2f * (float) Math.PI);
		GyroscopeListener.turned(lie(), q, out);
		assertArrayEquals(new float[]{1f, 1f, 1f}, out, 1e-4f);
		for (int i = 0; i < 4; ++i) {
			q[i] = -q[i];
		}
		GyroscopeListener.turned(lie(), q, out);
		assertArrayEquals(new float[]{1f, 1f, 1f}, out, 1e-4f);
	}

	@Test
	public void theResultDependsOnHowItLiesNotOnTheWayTaken() {
		float[] viaX = lying(lying(lie(), new float[]{1f, 0f, 0f}, 1f),
				new float[]{0f, 1f, 0f}, .5f);
		float[] viaY = lying(lying(lie(), new float[]{0f, 1f, 0f}, .5f),
				new float[]{1f, 0f, 0f}, 1f);
		float[] a = new float[3];
		float[] b = new float[3];
		GyroscopeListener.turned(lie(), viaX, a);
		GyroscopeListener.turned(lie(), viaY, b);
		// Different poses give different values ...
		assertEquals(false, java.util.Arrays.equals(a, b));
		// ... and one pose always the same, whichever way it was reached.
		float[] again = new float[3];
		GyroscopeListener.turned(lie(), viaX.clone(), again);
		assertArrayEquals(a, again, 0f);
	}

	private static final class Registry implements SensorRegistry {
		final Set<Integer> present;
		final List<Integer> registered = new ArrayList<>();
		int unregistered;

		Registry(Integer... types) {
			present = Set.of(types);
		}

		@Override
		public boolean register(@NonNull SensorEventListener listener, int type, int period) {
			if (present.contains(type)) {
				registered.add(type);
			}
			return present.contains(type);
		}

		@Override
		public void unregister(@NonNull SensorEventListener listener) {
			++unregistered;
		}
	}

	@Test
	public void theGameVectorIsUsedAndWithoutOneTheGyroscope() {
		var withVector = new Registry(Sensor.TYPE_GAME_ROTATION_VECTOR,
				Sensor.TYPE_GYROSCOPE);
		assertEquals(true, new GyroscopeListener(withVector).register());
		assertEquals(List.of(Sensor.TYPE_GAME_ROTATION_VECTOR), withVector.registered);

		var without = new Registry(Sensor.TYPE_GYROSCOPE);
		assertEquals(true, new GyroscopeListener(without).register());
		assertEquals(List.of(Sensor.TYPE_GYROSCOPE), without.registered);

		assertEquals(false, new GyroscopeListener(new Registry()).register());
	}

	@Test
	public void startsAtOnesAndTheFirstReadingMovesNothing() {
		var listener = new GyroscopeListener(new Registry(Sensor.TYPE_GAME_ROTATION_VECTOR));
		listener.register();
		float[] out = new float[3];
		listener.sample.read(out);
		assertArrayEquals(new float[]{1f, 1f, 1f}, out, 0f);
		listener.onVector(lie());
		listener.sample.read(out);
		assertArrayEquals(new float[]{1f, 1f, 1f}, out, 0f);
		listener.onVector(lying(lie(), new float[]{0f, 0f, 1f}, .5f));
		listener.sample.read(out);
		assertArrayEquals(today(new float[]{0f, 0f, 1f}, .5f, 1f, 100), out, 1e-3f);
	}

	// After Home and back the sources start again: ones, the pose then
	// is the new start.
	@Test
	public void afterHomeAndBackItStartsAgainFromWhereThePhoneLies() {
		var registry = new Registry(Sensor.TYPE_GAME_ROTATION_VECTOR);
		var listener = new GyroscopeListener(registry);
		listener.register();
		listener.onVector(lie());
		listener.onVector(lying(lie(), new float[]{1f, 0f, 0f}, 1f));
		listener.unregister();
		assertEquals(1, registry.unregistered);

		float[] later = lying(lie(), new float[]{0f, 1f, 0f}, 2f);
		listener.register();
		float[] out = new float[3];
		listener.sample.read(out);
		assertArrayEquals(new float[]{1f, 1f, 1f}, out, 0f);
		listener.onVector(later);
		listener.sample.read(out);
		assertArrayEquals(new float[]{1f, 1f, 1f}, out, 0f);
	}

	// The screen's turn is no input: the phone has not moved, the value stays.
	@Test
	public void theScreenTurningChangesNothing() {
		var listener = new GyroscopeListener(new Registry(Sensor.TYPE_GAME_ROTATION_VECTOR));
		listener.register();
		listener.onVector(lie());
		float[] pose = lying(lie(), new float[]{0f, 1f, 0f}, 1f);
		listener.onVector(pose);
		float[] before = new float[3];
		listener.sample.read(before);
		listener.onVector(pose);
		float[] after = new float[3];
		listener.sample.read(after);
		assertArrayEquals(before, after, 0f);
	}
}
