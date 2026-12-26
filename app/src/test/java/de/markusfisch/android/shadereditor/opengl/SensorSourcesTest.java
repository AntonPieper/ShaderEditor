package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.hardware.Sensor;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.hardware.AbstractListener;
import de.markusfisch.android.shadereditor.hardware.AccelerometerListener;
import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.Sample;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Accelerometer;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Gyroscope;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Inclination;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Magnetic;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Rotation;
import de.markusfisch.android.shadereditor.opengl.SensorSources.RotationVector;

public class SensorSourcesTest {
	private static final float EPSILON = 1e-6f;
	private static final int ACCELEROMETER = Sensor.TYPE_ACCELEROMETER;
	private static final int GRAVITY = Sensor.TYPE_GRAVITY;
	private static final int LINEAR = Sensor.TYPE_LINEAR_ACCELERATION;
	private static final int MAGNETIC = Sensor.TYPE_MAGNETIC_FIELD;
	private static final int ROTATION_VECTOR = Sensor.TYPE_ROTATION_VECTOR;
	private static final int GAME_VECTOR = Sensor.TYPE_GAME_ROTATION_VECTOR;

	// Real sources on a device that has only the given sensor types.
	private static final class Device extends FakeSensors {
		final UniformSources sources = new UniformSources(UniformSourcesTest.HOST, this);

		Device(int... sensorTypes) {
			super(sensorTypes);
		}

		final List<ScreenTurn> watching = new ArrayList<>();

		@NonNull
		@Override
		public Runnable watchScreenTurn(@NonNull ScreenTurn onTurn) {
			watching.add(onTurn);
			onTurn.onTurn(Surface.ROTATION_0);
			return () -> watching.remove(onTurn);
		}

		void link(String... names) {
			Map<String, GlUniform> uniforms = new HashMap<>();
			for (int i = 0; i < names.length; ++i) {
				uniforms.put(names[i], UniformSourcesTest.declared(
						UniformTable.BUILTINS, names[i], i));
			}
			new ActiveBuiltins(UniformTable.BUILTINS, uniforms, sources,
					new LinkOutput());
		}

		@NonNull
		Sample sample(int sensorType) {
			return ((AbstractListener) listeners.get(sensorType)).sample;
		}

		int registrationsOf(int sensorType) {
			int count = 0;
			for (int registration : registrations) {
				if (registration == sensorType) {
					++count;
				}
			}
			return count;
		}
	}

	@Test
	public void motionComesEvery5msAndWhatIsSmoothedPerReadingEvery20() {
		var device = new Device(ACCELEROMETER, GRAVITY, LINEAR, MAGNETIC,
				Sensor.TYPE_GAME_ROTATION_VECTOR,
				Sensor.TYPE_LIGHT, Sensor.TYPE_PRESSURE, Sensor.TYPE_PROXIMITY);
		device.link("gravity", "linear", "gyroscope", "rotationVector", "magnetic",
				"light", "pressure", "proximity");
		assertEquals(5_000, (int) device.periods.get(GRAVITY));
		assertEquals(5_000, (int) device.periods.get(LINEAR));
		assertEquals(5_000, (int) device.periods.get(Sensor.TYPE_GAME_ROTATION_VECTOR));
		// Without a game vector the gyroscope's own rate is added up.
		var bareGyroscope = new Device(Sensor.TYPE_GYROSCOPE);
		bareGyroscope.link("gyroscope");
		assertEquals(5_000, (int) bareGyroscope.periods.get(Sensor.TYPE_GYROSCOPE));
		assertEquals(20_000, (int) device.periods.get(MAGNETIC));
		for (int slow : new int[]{Sensor.TYPE_LIGHT, Sensor.TYPE_PRESSURE,
				Sensor.TYPE_PROXIMITY}) {
			assertEquals(SensorRegistry.SLOW, (int) device.periods.get(slow));
		}
		var bare = new Device(ACCELEROMETER);
		bare.link("gravity");
		assertEquals(20_000, (int) bare.periods.get(ACCELEROMETER));
	}

	@Test
	public void aRestUnregistersTheMotionSensorsAndNotTheSlowOnes() {
		var device = new Device(GRAVITY, LINEAR, MAGNETIC, ROTATION_VECTOR,
				Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_LIGHT);
		device.link("gravity", "linear", "magnetic", "light", "rotationMatrix",
				"gyroscope");
		device.sources.rest(true, false);
		assertEquals(Set.of(GRAVITY, LINEAR, MAGNETIC, ROTATION_VECTOR,
				Sensor.TYPE_GAME_ROTATION_VECTOR), new HashSet<>(device.unregistrations));
		assertEquals(1, device.registrationsOf(Sensor.TYPE_LIGHT));
		// Resting again unregisters nothing twice that is unregistered.
		device.sources.rest(true, false);
		device.sources.rest(false, false);
		assertEquals(2, device.registrationsOf(GRAVITY));
		assertEquals(5_000, (int) device.periods.get(GRAVITY));
		assertEquals(20_000, (int) device.periods.get(MAGNETIC));
		assertEquals(1, device.registrationsOf(Sensor.TYPE_LIGHT));
	}

	// Home and back, the screen off and on, a wallpaper hidden and shown:
	// the sources stop and start again, every registration ended.
	@Test
	public void sourcesStopAndStartAgain() {
		var device = new Device(GRAVITY, MAGNETIC, ROTATION_VECTOR, Sensor.TYPE_LIGHT);
		var keys = Set.<UniformSource.Key<?>>of(SensorSources.GRAVITY, Magnetic.KEY,
				Rotation.KEY, SensorSources.LIGHT);
		for (int round = 1; round <= 3; ++round) {
			device.sources.run(keys);
			assertEquals(round, device.registrationsOf(GRAVITY));
			assertEquals(round, device.registrationsOf(ROTATION_VECTOR));
			assertEquals(1, device.watching.size());
			device.sources.stop();
			assertEquals(4 * round, device.unregistrations.size());
			assertTrue(device.watching.isEmpty());
		}
	}

	// The app and its wallpaper read the same sensor, each its own.
	@Test
	public void twoEnginesReadOneSensorEachItsOwn() {
		var device = new Device(GRAVITY);
		var other = new UniformSources(UniformSourcesTest.HOST, device);
		device.sources.start(SensorSources.GRAVITY);
		other.start(SensorSources.GRAVITY);
		assertEquals(2, device.registrationsOf(GRAVITY));
		other.stop();
		assertNotNull(device.sources.get(SensorSources.GRAVITY).values);
		assertNull(other.get(SensorSources.GRAVITY));
		device.sources.stop();
	}

	@Test
	public void restingWithNoMotionSensorAndStoppedSourcesIsHarmless() {
		var device = new Device();
		device.link("gravity", "linear", "rotationMatrix");
		device.sources.rest(true, false);
		device.sources.rest(false, false);
		device.sources.stop();
		device.sources.rest(true, false);
		device.sources.rest(false, false);
	}

	// A paused picture keeps the motion sensors, so a Step has fresh
	// values; the microphone, which Android shows, rests there too.
	@Test
	public void aPausedPictureRestsTheListeningAndNotTheMotion() {
		var device = new Device(GRAVITY, ACCELEROMETER);
		device.link("gravity");
		var microphone = new AccelerometerListener(device);
		assertTrue(microphone.register());
		device.sources.listening(microphone);
		assertEquals(List.of(), device.unregistrations);
		device.sources.rest(false, true);
		assertEquals(List.of(ACCELEROMETER), device.unregistrations);
		device.sources.rest(false, false);
		assertEquals(2, device.registrationsOf(ACCELEROMETER));
		assertEquals(1, device.registrationsOf(GRAVITY));
		// Standing rests both, whether paused or not.
		device.sources.rest(true, true);
		assertEquals(List.of(ACCELEROMETER, GRAVITY, ACCELEROMETER),
				device.unregistrations);
	}

	@Test
	public void gravityAndLinearShareOneAccelerometer() {
		for (var order : List.of(
				List.of(SensorSources.GRAVITY, SensorSources.LINEAR),
				List.of(SensorSources.LINEAR, SensorSources.GRAVITY))) {
			var device = new Device(ACCELEROMETER);
			for (var key : order) {
				device.sources.start(key);
			}
			var accelerometer = device.sources.get(Accelerometer.KEY);
			assertNotNull(accelerometer);
			assertNotNull(accelerometer.gravity);
			assertSame(accelerometer.gravity, device.sources.get(SensorSources.GRAVITY).values);
			assertSame(accelerometer.linear, device.sources.get(SensorSources.LINEAR).values);
			assertEquals(1, device.registrationsOf(ACCELEROMETER));
			device.sources.stop();
		}
		var device = new Device(ACCELEROMETER);
		device.link("gravity", "linear");
		assertNotNull(device.sources.get(SensorSources.GRAVITY).values);
		assertNotNull(device.sources.get(SensorSources.LINEAR).values);
	}

	@Test
	public void eachFallbackAloneUsesTheAccelerometer() {
		var gravity = new Device(ACCELEROMETER);
		gravity.link("gravity");
		assertSame(gravity.sources.get(Accelerometer.KEY).gravity,
				gravity.sources.get(SensorSources.GRAVITY).values);

		var linear = new Device(ACCELEROMETER);
		linear.link("linear");
		assertSame(linear.sources.get(Accelerometer.KEY).linear,
				linear.sources.get(SensorSources.LINEAR).values);
	}

	@Test
	public void sensorsNeedNoAccelerometer() {
		var device = new Device(GRAVITY,
				LINEAR,
				ACCELEROMETER);
		device.link("gravity", "linear");
		assertNotNull(device.sources.get(SensorSources.GRAVITY).values);
		assertNotNull(device.sources.get(SensorSources.LINEAR).values);
		assertNull(device.sources.get(Accelerometer.KEY));
		assertEquals(0, device.registrationsOf(ACCELEROMETER));
	}

	@Test
	public void gravitySensorAndLinearFallback() {
		var device = new Device(GRAVITY, ACCELEROMETER);
		device.link("gravity", "linear");
		var accelerometer = device.sources.get(Accelerometer.KEY);
		assertNotSame(accelerometer.gravity, device.sources.get(SensorSources.GRAVITY).values);
		assertNotNull(device.sources.get(SensorSources.GRAVITY).values);
		assertSame(accelerometer.linear, device.sources.get(SensorSources.LINEAR).values);
	}

	@Test
	public void noAccelerometerLeavesBothEmpty() {
		var device = new Device();
		device.link("gravity", "linear");
		assertNull(device.sources.get(SensorSources.GRAVITY).values);
		assertNull(device.sources.get(SensorSources.LINEAR).values);
		assertEquals(1, device.registrationsOf(ACCELEROMETER));
	}

	@Test
	public void linearWithRotationAndNoGravityUniform() {
		for (var order : List.of(
				List.of(SensorSources.LINEAR, Rotation.KEY),
				List.of(Rotation.KEY, SensorSources.LINEAR))) {
			var device = new Device(ACCELEROMETER,
					MAGNETIC);
			for (var key : order) {
				device.sources.start(key);
			}
			var accelerometer = device.sources.get(Accelerometer.KEY);
			var rotation = device.sources.get(Rotation.KEY);
			assertSame(accelerometer.linear, device.sources.get(SensorSources.LINEAR).values);
			assertSame(accelerometer.gravity, rotation.gravity.values);
			assertNull(rotation.vector);
			assertEquals(1, device.registrationsOf(ACCELEROMETER));
			device.sources.stop();
		}
		var device = new Device(ACCELEROMETER, MAGNETIC);
		device.link("linear", "orientation");
		assertNotNull(device.sources.get(SensorSources.LINEAR).values);
		assertNotNull(device.sources.get(Rotation.KEY).gravity.values);
	}

	// The fused rotation vector has the compass in it: nothing else runs.
	@Test
	public void rotationFromTheFusedVectorRunsNoCompass() {
		var device = new Device(GRAVITY, MAGNETIC, ACCELEROMETER, ROTATION_VECTOR,
				GAME_VECTOR);
		device.link("rotationMatrix", "orientation");
		var rotation = device.sources.get(Rotation.KEY);
		assertTrue(rotation.heading.registered);
		assertNull(rotation.gravity);
		assertNull(rotation.magnetic);
		assertNull(rotation.vector);
		assertEquals(List.of(ROTATION_VECTOR), device.registrations);
		assertEquals(5_000, (int) device.periods.get(ROTATION_VECTOR));
	}

	@Test
	public void theCompassRunsForTheInclinationsOnly() {
		var device = new Device(GRAVITY, MAGNETIC, ROTATION_VECTOR);
		device.link("inclination", "inclinationMatrix");
		assertNotNull(device.sources.get(Inclination.KEY));
		assertNull(device.sources.get(Rotation.KEY));
		assertEquals(List.of(GRAVITY, MAGNETIC), device.registrations);
		assertTrue(device.watching.isEmpty());

		// Both together: one gravity, one compass.
		var both = new Device(GRAVITY, MAGNETIC, ROTATION_VECTOR);
		both.link("inclination", "rotationMatrix");
		assertEquals(List.of(ROTATION_VECTOR, GRAVITY, MAGNETIC), both.registrations);
	}

	// No fused vector: today's way, gravity and the compass.
	@Test
	public void withoutTheFusedVectorGravityAndCompassTurn() {
		var device = new Device(GRAVITY, MAGNETIC, GAME_VECTOR);
		device.link("rotationMatrix");
		var rotation = device.sources.get(Rotation.KEY);
		assertFalse(rotation.heading.registered);
		assertSame(device.sources.get(SensorSources.GRAVITY).values, rotation.gravity.values);
		assertNotNull(rotation.magnetic.filtered);
		assertNull(rotation.vector);
		assertEquals(0, device.registrationsOf(GAME_VECTOR));
	}

	// Neither: the game vector, which has no north.
	@Test
	public void withoutFusedVectorAndCompassTheGameVectorTurns() {
		for (var missing : List.of(
				new int[]{GRAVITY, GAME_VECTOR},
				new int[]{MAGNETIC, GAME_VECTOR},
				new int[]{GAME_VECTOR})) {
			var device = new Device(missing);
			device.link("rotationMatrix");
			var rotation = device.sources.get(Rotation.KEY);
			assertFalse(rotation.heading.registered);
			assertSame(device.sources.get(RotationVector.KEY), rotation.vector);
			assertNotNull(rotation.vector.values);
			assertEquals(5_000, (int) device.periods.get(GAME_VECTOR));
		}
	}

	// When gravity and the field give no matrix, such as in free fall, the
	// rotation uses a game vector that runs anyway.
	@Test
	public void rotationFallsBackOnAVectorThatRuns() {
		for (var order : List.of(
				List.of(RotationVector.KEY, Rotation.KEY),
				List.of(Rotation.KEY, RotationVector.KEY))) {
			var device = new Device(GAME_VECTOR);
			for (var key : order) {
				device.sources.start(key);
			}
			assertSame(device.sources.get(RotationVector.KEY),
					device.sources.get(Rotation.KEY).vector);
			assertEquals(1, device.registrationsOf(GAME_VECTOR));
		}
	}

	@Test
	public void rotationIsUnavailableWithoutSensors() {
		var device = new Device();
		device.link("rotationMatrix", "inclination");
		var rotation = device.sources.get(Rotation.KEY);
		rotation.update(1L);
		assertFalse(rotation.available);
		var inclination = device.sources.get(Inclination.KEY);
		inclination.update(1L);
		assertFalse(inclination.inclined);
	}

	@Test
	public void theScreenTurnIsHeardUntilTheSourceStops() {
		var device = new Device(ROTATION_VECTOR);
		device.link("rotationMatrix");
		var rotation = device.sources.get(Rotation.KEY);
		assertEquals(1, device.watching.size());
		assertEquals(Surface.ROTATION_0, rotation.screenTurn);
		device.watching.get(0).onTurn(Surface.ROTATION_270);
		assertEquals(Surface.ROTATION_270, rotation.screenTurn);
		device.watching.get(0).onTurn(Surface.ROTATION_90);
		assertEquals(Surface.ROTATION_90, rotation.screenTurn);
		device.sources.stop();
		assertTrue(device.watching.isEmpty());
	}

	// The surface keeps its size from one landscape to the other. The host
	// is on another display than the default one, which the watch tells of.
	@Test
	public void theCameraTakesATurnWithoutANewSurface() {
		var device = new Device();
		var hostTurn = new AtomicInteger(Surface.ROTATION_90);
		var sources = new UniformSources(new EngineHost() {
			@NonNull
			@Override
			public Context context() {
				throw new UnsupportedOperationException();
			}

			@Override
			public boolean onPermissionNeeded(@NonNull String permission,
					@NonNull Runnable granted, @NonNull Runnable denied) {
				return false;
			}

			@Override
			public boolean onNotificationAccessNeeded() {
				return false;
			}

			@NonNull
			@Override
			public LifecycleOwner cameraOwner() {
				return () -> {
					throw new UnsupportedOperationException();
				};
			}

			@Override
			public int screenTurn() {
				return hostTurn.get();
			}
		}, device);
		sources.setDeviceRotation(Surface.ROTATION_90);
		sources.start(CameraSource.KEY);
		sources.update(1L);
		assertEquals(Surface.ROTATION_90, sources.getDeviceRotation());
		hostTurn.set(Surface.ROTATION_270);
		device.watching.get(0).onTurn(Surface.ROTATION_0);
		assertEquals(Surface.ROTATION_90, sources.getDeviceRotation());
		sources.update(2L);
		assertEquals(Surface.ROTATION_270, sources.getDeviceRotation());
		sources.stop();
		assertTrue(device.watching.isEmpty());
	}

	// A picture that rests is drawn for a reading that is another one.
	@Test
	public void theSlowSensorsTellOfEveryNewReading() {
		for (var sensor : Map.of("light", Sensor.TYPE_LIGHT, "pressure",
				Sensor.TYPE_PRESSURE, "proximity", Sensor.TYPE_PROXIMITY)
				.entrySet()) {
			var device = new Device(sensor.getValue());
			int[] told = new int[1];
			device.sources.setOnChange(change -> {
				assertEquals(Change.SENSED, change);
				++told[0];
			});
			device.link(sensor.getKey());
			var listener = (AbstractListener) device.listeners.get(sensor.getValue());
			// Android gives more values than the sensor has.
			for (float reading : new float[]{3f, 3f, 4f, 4f, 3f}) {
				listener.publish(new float[]{reading, told[0], 0f});
			}
			assertEquals(sensor.getKey(), 3, told[0]);
		}
	}

	@Test
	public void framesSeeGravityAndLinearFromOneAccelerometerSample() throws Exception {
		var device = new Device(ACCELEROMETER);
		device.link("gravity", "linear");
		var gravity = device.sources.get(SensorSources.GRAVITY);
		var linear = device.sources.get(SensorSources.LINEAR);
		var sample = device.sample(ACCELEROMETER);
		var done = new AtomicBoolean();
		var publisher = new Thread(() -> {
			float[] values = new float[6];
			for (int i = 1; !done.get(); ++i) {
				Arrays.fill(values, i);
				sample.publish(values);
			}
		});
		publisher.start();
		try {
			for (int frame = 0; frame < 100000; ++frame) {
				device.sources.update(frame);
				float value = gravity.values[0];
				assertArrayEquals(new float[]{value, value, value}, gravity.values, 0f);
				assertArrayEquals(new float[]{value, value, value}, linear.values, 0f);
			}
		} finally {
			done.set(true);
			publisher.join();
		}
	}

	@Test
	public void sampleIsCapturedOnlyByUpdate() {
		var device = new Device(GRAVITY, LINEAR, MAGNETIC,
				Sensor.TYPE_GYROSCOPE, ROTATION_VECTOR,
				Sensor.TYPE_LIGHT, Sensor.TYPE_PRESSURE, Sensor.TYPE_PROXIMITY);
		device.link("gravity", "linear", "magnetic", "gyroscope", "rotationVector",
				"light", "pressure", "proximity");
		for (int type : device.listeners.keySet()) {
			device.sample(type).publish(new float[]{1f, 2f, 3f, 4f, 5f, 6f});
		}
		device.sources.update(1L);
		for (int type : device.listeners.keySet()) {
			device.sample(type).publish(new float[]{7f, 8f, 9f, 10f, 11f, 12f});
		}

		float[] vector = {1f, 2f, 3f};
		assertArrayEquals(vector, device.sources.get(SensorSources.GRAVITY).values, 0f);
		assertArrayEquals(vector, device.sources.get(SensorSources.LINEAR).values, 0f);
		assertArrayEquals(vector, device.sources.get(Gyroscope.KEY).values, 0f);
		assertArrayEquals(vector, device.sources.get(RotationVector.KEY).values, 0f);
		var magnetic = device.sources.get(Magnetic.KEY);
		assertArrayEquals(vector, magnetic.values, 0f);
		assertArrayEquals(new float[]{4f, 5f, 6f}, magnetic.filtered, 0f);
		assertEquals(1f, device.sources.get(SensorSources.LIGHT).values[0], 0f);
		assertEquals(1f, device.sources.get(SensorSources.PRESSURE).values[0], 0f);
		assertEquals(1f, device.sources.get(SensorSources.PROXIMITY).values[0], 0f);

		device.sources.update(2L);
		assertArrayEquals(new float[]{10f, 11f, 12f}, magnetic.filtered, 0f);
		assertEquals(7f, device.sources.get(SensorSources.LIGHT).values[0], 0f);
	}

	// SensorManager is not available here, so this checks what Rotation
	// derives from: the gravity and field its dependencies captured.
	@Test
	public void rotationDerivesFromTheFramesCapturedSet() {
		var device = new Device(GRAVITY, MAGNETIC);
		var rotation = device.sources.start(Rotation.KEY);
		device.sample(GRAVITY).publish(new float[]{1f, 2f, 3f});
		device.sample(MAGNETIC).publish(new float[]{4f, 5f, 6f, 7f, 8f, 9f});
		rotation.gravity.update(1L);
		rotation.magnetic.update(1L);
		device.sample(GRAVITY).publish(new float[]{10f, 11f, 12f});
		device.sample(MAGNETIC).publish(new float[]{13f, 14f, 15f, 16f, 17f, 18f});

		assertArrayEquals(new float[]{1f, 2f, 3f}, rotation.gravity.values, 0f);
		assertArrayEquals(new float[]{7f, 8f, 9f}, rotation.magnetic.filtered, 0f);
	}

	@Test
	public void writesVectorSensors() {
		var gravity = new SensorSources.Motion(GRAVITY, false);
		assertNotWritten("gravity", gravity);
		gravity.values = new float[]{1f, 2f, 3f};
		assertWritten("gravity", gravity, "vec3", 1f, 2f, 3f);

		var linear = new SensorSources.Motion(LINEAR, true);
		assertNotWritten("linear", linear);
		linear.values = new float[]{4f, 5f, 6f};
		assertWritten("linear", linear, "vec3", 4f, 5f, 6f);

		var gyroscope = new Gyroscope();
		assertNotWritten("gyroscope", gyroscope);
		gyroscope.values = new float[]{1f, 1f, 1f};
		assertWritten("gyroscope", gyroscope, "vec3", 1f, 1f, 1f);

		var magnetic = new Magnetic();
		assertNotWritten("magnetic", magnetic);
		magnetic.values = new float[]{7f, 8f, 9f};
		magnetic.filtered = new float[]{0f, 0f, 0f};
		assertWritten("magnetic", magnetic, "vec3", 7f, 8f, 9f);

		var vector = new RotationVector();
		assertNotWritten("rotationVector", vector);
		vector.values = new float[]{.1f, .2f, .3f};
		assertWritten("rotationVector", vector, "vec3", .1f, .2f, .3f);
	}

	@Test
	public void writesScalarSensors() {
		for (var name : List.of("light", "pressure", "proximity")) {
			var reading = new SensorSources.Reading(0);
			assertNotWritten(name, reading);
			reading.values = new float[]{120f};
			assertWritten(name, reading, "float", 120f);
		}
	}

	@Test
	public void shaderSeesRotationMatricesRowByRow() {
		var device = new Device();
		var rotation = device.sources.start(Rotation.KEY);
		var inclination = device.sources.start(Inclination.KEY);
		for (var name : List.of("rotationMatrix", "orientation")) {
			assertNotWritten(name, rotation);
		}
		for (var name : List.of("inclinationMatrix", "inclination")) {
			assertNotWritten(name, inclination);
		}

		// SensorManager's row-major matrices; a shader indexes m[column][row].
		float[] matrix = {1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9f};
		System.arraycopy(matrix, 0, rotation.matrix, 0, 9);
		rotation.available = true;
		assertShaderSees(matrix, uploadedMatrix("rotationMatrix", rotation));
		assertNotWritten("inclinationMatrix", inclination);

		float[] inclined = {9f, 7f, 8f, 6f, 5f, 4f, 3f, 1f, 2f};
		System.arraycopy(inclined, 0, inclination.matrix, 0, 9);
		inclination.inclined = true;
		assertShaderSees(inclined, uploadedMatrix("inclinationMatrix", inclination));
		assertShaderSees(matrix, uploadedMatrix("rotationMatrix", rotation));
	}

	@Test
	public void aQuaternionBeforeItsFirstReadingIsNoRotation() {
		assertFalse(Rotation.lookedAt(new float[4]));
		assertTrue(Rotation.lookedAt(new float[]{.1f, .2f, .3f, .9273618f}));
	}

	@Test
	public void describesSensorDeclarations() {
		assertDeclared("gravity", "vec3", R.string.gravity_vector);
		assertDeclared("gyroscope", "vec3", R.string.gyroscope);
		assertDeclared("inclination", "float", R.string.device_inclination);
		assertDeclared("inclinationMatrix", "mat3", R.string.device_inclination_matrix);
		assertDeclared("light", "float", R.string.light);
		assertDeclared("linear", "vec3", R.string.linear_acceleration_vector);
		assertDeclared("magnetic", "vec3", R.string.magnetic_field);
		assertDeclared("orientation", "vec3", R.string.device_orientation);
		assertDeclared("pressure", "float", R.string.pressure);
		assertDeclared("proximity", "float", R.string.proximity);
		assertDeclared("rotationMatrix", "mat3", R.string.device_rotation_matrix);
		assertDeclared("rotationVector", "vec3", R.string.device_rotation_vector);
	}

	@NonNull
	private static float[] uploadedMatrix(String name, UniformSource source) {
		var out = new UniformTableTest.RecordingOutput();
		UniformTable.get(name).write(new FrameInputs(), source, out);
		assertEquals(List.of("mat3"), out.calls);
		return out.values.get(0);
	}

	// GL reads an untransposed upload column by column: m[column][row].
	private static void assertShaderSees(float[] rows, float[] uploaded) {
		for (int row = 0; row < 3; ++row) {
			for (int column = 0; column < 3; ++column) {
				assertEquals(rows[row * 3 + column], uploaded[column * 3 + row], EPSILON);
			}
		}
	}

	private static void assertNotWritten(String name, UniformSource source) {
		var out = new UniformTableTest.RecordingOutput();
		UniformTable.get(name).write(new FrameInputs(), source, out);
		assertTrue(out.calls.isEmpty());
	}

	private static void assertWritten(
			String name,
			UniformSource source,
			String call,
			float... expected) {
		var out = new UniformTableTest.RecordingOutput();
		UniformTable.get(name).write(new FrameInputs(), source, out);
		assertEquals(List.of(call), out.calls);
		assertArrayEquals(expected, out.values.get(0), EPSILON);
	}

	private static void assertDeclared(String name, String type, int description) {
		var uniform = UniformTable.get(name);
		assertEquals(type, uniform.getType().getKeyword());
		assertEquals(name, uniform.getDeclarator());
		assertEquals(description, uniform.getDescription());
	}

	private static final class LinkOutput
			extends UniformTableTest.RecordingOutput
			implements ActiveBuiltins.Output {
		@Override
		public void begin() {
		}

		@Override
		public void setLocation(int location) {
		}
	}
}
