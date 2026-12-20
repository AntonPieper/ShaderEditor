package de.markusfisch.android.shadereditor.hardware;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorManager;

// The vector (1, 1, 1) turned like the device since the listener started.
// From the game rotation vector, which Android corrects against drift;
// without one, from the rate of the gyroscope, added up.
public class GyroscopeListener extends AbstractListener {
	private final float[] rotation = new float[]{1f, 1f, 1f};
	// How the device lay at the first reading, as a quaternion.
	private final float[] start = new float[4];
	private final float[] quaternion = new float[4];
	private volatile boolean viaVector;
	private volatile boolean started;

	private static final float NS2S = 1f / 1000000000f;
	// A reading comes every 5 ms; later than this the sensor was not ours.
	private static final float MAX_GAP = .25f;
	// Only guards the division below: any larger speed normalizes to a
	// unit axis in float, and below it the rotation is negligible.
	private static final float EPSILON = 1e-6f;

	private final float[] deltaRotationVector = new float[4];
	private final float[] deltaRotationMatrix = new float[9];

	public GyroscopeListener(SensorRegistry sensors) {
		super(sensors, 3);
	}

	public boolean register() {
		rotation[0] = rotation[1] = rotation[2] = 1f;
		sample.publish(rotation);
		started = false;
		// Set before registering: the first reading may arrive on the
		// reading thread before register() returns.
		viaVector = true;
		if (register(Sensor.TYPE_GAME_ROTATION_VECTOR, SensorRegistry.MOTION)) {
			return true;
		}
		viaVector = false;
		return register(Sensor.TYPE_GYROSCOPE, SensorRegistry.MOTION);
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		if (viaVector) {
			onVector(event.values);
			return;
		}

		if (!Sample.usable(event.values, 3)) {
			return;
		}
		// A gap, or a timestamp that goes back (the phone slept), is no
		// time to turn in.
		final float dT = (event.timestamp - last) * NS2S;
		if (last > 0 && dT > 0f && dT <= MAX_GAP) {

			deltaRotation(
					deltaRotationVector,
					event.values[0],
					event.values[1],
					event.values[2],
					dT);

			SensorManager.getRotationMatrixFromVector(
					deltaRotationMatrix,
					deltaRotationVector);

			float r0 = rotation[0];
			float r1 = rotation[1];
			float r2 = rotation[2];
			rotation[0] = r0 * deltaRotationMatrix[0] +
					r1 * deltaRotationMatrix[1] +
					r2 * deltaRotationMatrix[2];
			rotation[1] = r0 * deltaRotationMatrix[3] +
					r1 * deltaRotationMatrix[4] +
					r2 * deltaRotationMatrix[5];
			rotation[2] = r0 * deltaRotationMatrix[6] +
					r1 * deltaRotationMatrix[7] +
					r2 * deltaRotationMatrix[8];
			sample.publish(rotation);
		}

		last = event.timestamp;
	}

	// The first reading is where the turn starts: the sample stays (1, 1, 1).
	void onVector(float[] values) {
		if (!Sample.usable(values, 3)) {
			return;
		}
		RotationVectorListener.quaternion(values, quaternion);
		if (!Sample.usable(quaternion, 4)) {
			return;
		}
		if (!started) {
			System.arraycopy(quaternion, 0, start, 0, 4);
			started = true;
			return;
		}
		turned(start, quaternion, rotation);
		sample.publish(rotation);
	}

	// (1, 1, 1) turned by the rotation from the quaternion start to now,
	// in the device's own axes: conj(start) * now, applied as q v q*.
	static void turned(float[] start, float[] now, float[] out) {
		float ax = -start[0], ay = -start[1], az = -start[2], aw = start[3];
		float x = aw * now[0] + ax * now[3] + ay * now[2] - az * now[1];
		float y = aw * now[1] - ax * now[2] + ay * now[3] + az * now[0];
		float z = aw * now[2] + ax * now[1] - ay * now[0] + az * now[3];
		float w = aw * now[3] - ax * now[0] - ay * now[1] - az * now[2];
		float length = (float) Math.sqrt(x * x + y * y + z * z + w * w);
		if (length > 0f) {
			x /= length;
			y /= length;
			z /= length;
			w /= length;
		}
		// t = 2 (r x v) for v = (1, 1, 1); v' = v + w t + r x t.
		float tx = 2f * (y - z);
		float ty = 2f * (z - x);
		float tz = 2f * (x - y);
		out[0] = 1f + w * tx + (y * tz - z * ty);
		out[1] = 1f + w * ty + (z * tx - x * tz);
		out[2] = 1f + w * tz + (x * ty - y * tx);
	}

	// The rotation by the rate (axisX, axisY, axisZ) in rad/s over dT
	// seconds, as a quaternion (x, y, z, w).
	static void deltaRotation(
			float[] quaternion,
			float axisX,
			float axisY,
			float axisZ,
			float dT) {
		float omegaMagnitude = (float) Math.sqrt(
				axisX * axisX + axisY * axisY + axisZ * axisZ);

		if (omegaMagnitude > EPSILON) {
			axisX /= omegaMagnitude;
			axisY /= omegaMagnitude;
			axisZ /= omegaMagnitude;
		}

		float thetaOverTwo = omegaMagnitude * dT / 2.0f;
		float sinThetaOverTwo = (float) Math.sin(thetaOverTwo);
		float cosThetaOverTwo = (float) Math.cos(thetaOverTwo);
		quaternion[0] = sinThetaOverTwo * axisX;
		quaternion[1] = sinThetaOverTwo * axisY;
		quaternion[2] = sinThetaOverTwo * axisZ;
		quaternion[3] = cosThetaOverTwo;
	}
}
