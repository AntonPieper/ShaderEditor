package de.markusfisch.android.shadereditor.hardware;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;

public class RotationVectorListener extends AbstractListener {
	public final float[] values = new float[]{0, 0, 0};
	public final float[] quaternion = new float[]{0, 0, 0, 0};

	private final boolean compass;

	public RotationVectorListener(Context context) {
		this(context, false);
	}

	public RotationVectorListener(Context context, boolean compass) {
		super(context);
		this.compass = compass;
	}

	public boolean register() {
		if (compass) {
			return register(Sensor.TYPE_ROTATION_VECTOR);
		}

		// Prefer TYPE_GAME_ROTATION_VECTOR if possible because it doesn't
		// depend from a geomagnetic sensor.
		return register(Sensor.TYPE_GAME_ROTATION_VECTOR) ||
				register(Sensor.TYPE_ROTATION_VECTOR);
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		System.arraycopy(event.values, 0, values, 0, 3);
		quaternion(event.values, quaternion);
	}

	// Sensors send three numbers, four or, on some phones, five. The last
	// of five is an error estimate. SensorManager wants x, y, z and w.
	static void quaternion(float[] values, float[] quaternion) {
		System.arraycopy(values, 0, quaternion, 0, 3);
		quaternion[3] = values.length > 3 ? values[3] : (float) Math.sqrt(
				Math.max(0f, 1f - values[0] * values[0] -
						values[1] * values[1] - values[2] * values[2]));
	}
}
