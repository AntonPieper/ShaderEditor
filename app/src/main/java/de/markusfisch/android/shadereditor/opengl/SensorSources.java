package de.markusfisch.android.shadereditor.opengl;

import android.hardware.SensorManager;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.hardware.AccelerometerListener;
import de.markusfisch.android.shadereditor.hardware.GravityListener;
import de.markusfisch.android.shadereditor.hardware.GyroscopeListener;
import de.markusfisch.android.shadereditor.hardware.LightListener;
import de.markusfisch.android.shadereditor.hardware.LinearAccelerationListener;
import de.markusfisch.android.shadereditor.hardware.MagneticFieldListener;
import de.markusfisch.android.shadereditor.hardware.PressureListener;
import de.markusfisch.android.shadereditor.hardware.ProximityListener;
import de.markusfisch.android.shadereditor.hardware.RotationVectorListener;

// Each source copies its listener's latest sample in update(), so a frame
// sees whole vectors, and sources that read other sources update after them.
final class SensorSources {
	// Serves both the gravity and the linear acceleration fallback.
	static final class Accelerometer implements UniformSource {
		static final Key<Accelerometer> KEY = Accelerometer::new;

		@Nullable
		float[] gravity;
		@Nullable
		float[] linear;
		private final float[] sample = new float[6];
		private AccelerometerListener listener;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new AccelerometerListener(sources.sensors());
			sources.motion(listener);
			if (listener.register()) {
				gravity = new float[3];
				linear = new float[3];
			}
		}

		@Override
		public void stop() {
			listener.unregister();
			gravity = null;
			linear = null;
		}

		@Override
		public void update(long now) {
			if (gravity != null && linear != null) {
				listener.sample.read(sample);
				System.arraycopy(sample, 0, gravity, 0, 3);
				System.arraycopy(sample, 3, linear, 0, 3);
			}
		}
	}

	static final class Gravity implements UniformSource {
		static final Key<Gravity> KEY = Gravity::new;

		@Nullable
		float[] values;
		private GravityListener listener;
		private boolean registered;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new GravityListener(sources.sensors());
			sources.motion(listener);
			registered = listener.register();
			values = registered
					? new float[3]
					: sources.start(Accelerometer.KEY).gravity;
		}

		@Override
		public void stop() {
			listener.unregister();
			registered = false;
			values = null;
		}

		@Override
		public void update(long now) {
			if (registered) {
				listener.sample.read(values);
			}
		}
	}

	static final class Linear implements UniformSource {
		static final Key<Linear> KEY = Linear::new;

		@Nullable
		float[] values;
		private LinearAccelerationListener listener;
		private boolean registered;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new LinearAccelerationListener(sources.sensors());
			sources.motion(listener);
			registered = listener.register();
			values = registered
					? new float[3]
					: sources.start(Accelerometer.KEY).linear;
		}

		@Override
		public void stop() {
			listener.unregister();
			registered = false;
			values = null;
		}

		@Override
		public void update(long now) {
			if (registered) {
				listener.sample.read(values);
			}
		}
	}

	static final class Gyroscope implements UniformSource {
		static final Key<Gyroscope> KEY = Gyroscope::new;

		@Nullable
		float[] values;
		private GyroscopeListener listener;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new GyroscopeListener(sources.sensors());
			sources.motion(listener);
			values = listener.register() ? new float[3] : null;
		}

		@Override
		public void stop() {
			listener.unregister();
			values = null;
		}

		@Override
		public void update(long now) {
			if (values != null) {
				listener.sample.read(values);
			}
		}
	}

	static final class Magnetic implements UniformSource {
		static final Key<Magnetic> KEY = Magnetic::new;

		@Nullable
		float[] values;
		@Nullable
		float[] filtered;
		private final float[] sample = new float[6];
		private MagneticFieldListener listener;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new MagneticFieldListener(sources.sensors());
			sources.motion(listener);
			if (listener.register()) {
				values = new float[3];
				filtered = new float[3];
			}
		}

		@Override
		public void stop() {
			listener.unregister();
			values = null;
			filtered = null;
		}

		@Override
		public void update(long now) {
			if (values != null && filtered != null) {
				listener.sample.read(sample);
				System.arraycopy(sample, 0, values, 0, 3);
				System.arraycopy(sample, 3, filtered, 0, 3);
			}
		}
	}

	static final class Light implements UniformSource {
		static final Key<Light> KEY = Light::new;

		boolean registered;
		float ambient;
		private final float[] sample = new float[1];
		private LightListener listener;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new LightListener(sources.sensors());
			listener.setOnChange(sources::changed);
			registered = listener.register();
		}

		@Override
		public void stop() {
			listener.unregister();
			registered = false;
		}

		@Override
		public void update(long now) {
			if (registered) {
				listener.sample.read(sample);
				ambient = sample[0];
			}
		}
	}

	static final class Pressure implements UniformSource {
		static final Key<Pressure> KEY = Pressure::new;

		boolean registered;
		float pressure;
		private final float[] sample = new float[1];
		private PressureListener listener;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new PressureListener(sources.sensors());
			listener.setOnChange(sources::changed);
			registered = listener.register();
		}

		@Override
		public void stop() {
			listener.unregister();
			registered = false;
		}

		@Override
		public void update(long now) {
			if (registered) {
				listener.sample.read(sample);
				pressure = sample[0];
			}
		}
	}

	static final class Proximity implements UniformSource {
		static final Key<Proximity> KEY = Proximity::new;

		boolean registered;
		float centimeters;
		private final float[] sample = new float[1];
		private ProximityListener listener;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new ProximityListener(sources.sensors());
			listener.setOnChange(sources::changed);
			registered = listener.register();
		}

		@Override
		public void stop() {
			listener.unregister();
			registered = false;
		}

		@Override
		public void update(long now) {
			if (registered) {
				listener.sample.read(sample);
				centimeters = sample[0];
			}
		}
	}

	static final class RotationVector implements UniformSource {
		static final Key<RotationVector> KEY = RotationVector::new;

		@Nullable
		float[] values;
		// What SensorManager reads: all four numbers.
		final float[] quaternion = new float[4];
		private RotationVectorListener listener;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new RotationVectorListener(sources.sensors(), false);
			sources.motion(listener);
			values = listener.register() ? new float[3] : null;
		}

		@Override
		public void stop() {
			listener.unregister();
			values = null;
		}

		@Override
		public void update(long now) {
			if (values != null) {
				listener.sample.read(quaternion);
				System.arraycopy(quaternion, 0, values, 0, 3);
			}
		}
	}

	// The rotation vector that has the compass in it: north is north.
	static final class Heading implements UniformSource {
		static final Key<Heading> KEY = Heading::new;

		boolean registered;
		final float[] quaternion = new float[4];
		private RotationVectorListener listener;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			listener = new RotationVectorListener(sources.sensors(), true);
			sources.motion(listener);
			registered = listener.register();
		}

		@Override
		public void stop() {
			listener.unregister();
			registered = false;
		}

		@Override
		public void update(long now) {
			if (registered) {
				listener.sample.read(quaternion);
			}
		}
	}

	// rotationMatrix and orientation: the fused rotation vector; without
	// one, gravity and the compass; without those, the game rotation vector.
	static final class Rotation implements UniformSource {
		static final Key<Rotation> KEY = Rotation::new;

		final float[] matrix = new float[9];
		final float[] orientation = new float[]{0, 0, 0};
		private final float[] remapped = new float[9];
		private final float[] columns = new float[9];
		boolean available;
		Heading heading;
		@Nullable
		Gravity gravity;
		@Nullable
		Magnetic magnetic;
		@Nullable
		RotationVector vector;
		private UniformSources sources;
		private Runnable unwatch;
		volatile int screenTurn;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			this.sources = sources;
			heading = sources.start(Heading.KEY);
			if (!heading.registered) {
				gravity = sources.start(Gravity.KEY);
				magnetic = sources.start(Magnetic.KEY);
				if (!fields()) {
					vector = sources.start(RotationVector.KEY);
				}
			}
			unwatch = sources.sensors().watchScreenTurn(turn -> screenTurn = turn);
		}

		@Override
		public void stop() {
			unwatch.run();
		}

		@Override
		public void update(long now) {
			if (heading.registered) {
				available = lookedAt(heading.quaternion) &&
						fromVector(heading.quaternion);
			} else {
				available = (fields() && SensorManager.getRotationMatrix(
						matrix, null, gravity.values, magnetic.filtered)) ||
						fromVector();
			}
			if (!available) {
				return;
			}

			int deviceRotation = screenTurn;
			if (deviceRotation != Surface.ROTATION_0) {
				record AxisPair(int x, int y) {
				}
				@SuppressWarnings("SuspiciousNameCombination")
				var rotation = switch (deviceRotation) {
					case Surface.ROTATION_90 ->
							new AxisPair(SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X);
					case Surface.ROTATION_180 ->
							new AxisPair(SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y);
					case Surface.ROTATION_270 ->
							new AxisPair(SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X);
					default -> new AxisPair(SensorManager.AXIS_X, SensorManager.AXIS_Y);
				};
				// In place, remapCoordinateSystem would overwrite values it
				// still reads.
				SensorManager.remapCoordinateSystem(
						matrix,
						rotation.x(),
						rotation.y(),
						remapped);
				System.arraycopy(remapped, 0, matrix, 0, 9);
			}
		}

		private boolean fields() {
			return gravity != null && gravity.values != null &&
					magnetic != null && magnetic.filtered != null;
		}

		// The game rotation vector, the one it started without gravity and
		// the field or the one another uniform runs, when gravity and the
		// field give no matrix.
		private boolean fromVector() {
			var vector = this.vector != null
					? this.vector
					: sources.get(RotationVector.KEY);
			return vector != null && vector.values != null &&
					lookedAt(vector.quaternion) &&
					fromVector(vector.quaternion);
		}

		private boolean fromVector(float[] quaternion) {
			SensorManager.getRotationMatrixFromVector(matrix, quaternion);
			return true;
		}

		// Before its first reading a quaternion is all zero.
		static boolean lookedAt(@NonNull float[] quaternion) {
			return quaternion[0] * quaternion[0] + quaternion[1] * quaternion[1] +
					quaternion[2] * quaternion[2] + quaternion[3] * quaternion[3] > .5f;
		}

		@NonNull
		float[] columns() {
			return SensorSources.columns(matrix, columns);
		}

		@NonNull
		float[] getOrientation() {
			return SensorManager.getOrientation(matrix, orientation);
		}
	}

	// inclinationMatrix and inclination: gravity and the compass, and only
	// for these.
	static final class Inclination implements UniformSource {
		static final Key<Inclination> KEY = Inclination::new;

		final float[] matrix = new float[9];
		boolean inclined;
		private Gravity gravity;
		private Magnetic magnetic;
		private final float[] columns = new float[9];

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			gravity = sources.start(Gravity.KEY);
			magnetic = sources.start(Magnetic.KEY);
		}

		@Override
		public void stop() {
			inclined = false;
		}

		@Override
		public void update(long now) {
			inclined = gravity.values != null &&
					magnetic.filtered != null &&
					SensorManager.getRotationMatrix(
							null,
							matrix,
							gravity.values,
							magnetic.filtered);
		}

		@NonNull
		float[] columns() {
			return SensorSources.columns(matrix, columns);
		}

		float getInclination() {
			return SensorManager.getInclination(matrix);
		}
	}

	// SensorManager fills matrices row by row.
	@NonNull
	private static float[] columns(@NonNull float[] rows, @NonNull float[] columns) {
		for (int row = 0; row < 3; ++row) {
			for (int column = 0; column < 3; ++column) {
				columns[column * 3 + row] = rows[row * 3 + column];
			}
		}
		return columns;
	}

	private SensorSources() {
	}
}
