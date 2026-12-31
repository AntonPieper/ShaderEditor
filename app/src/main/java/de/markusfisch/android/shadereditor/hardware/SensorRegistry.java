package de.markusfisch.android.shadereditor.hardware;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Display;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

// Registers sensor listeners, so a test can decide which sensors exist.
public interface SensorRegistry {
	// 200 readings a second, the most Android gives without a permission.
	int MOTION = 5_000;
	// For what is smoothed per reading, not per time: 50 a second.
	int STEADY = 20_000;
	// For what changes slowly and wakes a resting picture.
	int SLOW = SensorManager.SENSOR_DELAY_NORMAL;

	// False when the device has no sensor of this type. The period is in
	// microseconds, or one of SensorManager's SENSOR_DELAY constants.
	boolean register(@NonNull SensorEventListener listener, int sensorType, int period);

	void unregister(@NonNull SensorEventListener listener);

	// wakes: it tells only what changed, so a picture may rest till then.
	record Found(int type, int period, boolean wakes) {
	}

	// The sensor of a word of ListWords.SENSORS, or null where the device
	// has none, or none that is read this way.
	@Nullable
	default Found find(@NonNull String word) {
		return null;
	}

	interface ScreenTurn {
		// A Surface.ROTATION_*.
		void onTurn(int rotation);
	}

	// Tells the screen's rotation now and whenever the screen turns, on any
	// thread. Running the result ends it.
	@NonNull
	default Runnable watchScreenTurn(@NonNull ScreenTurn onTurn) {
		onTurn.onTurn(Surface.ROTATION_0);
		return () -> {
		};
	}

	// The thread the readings of all sensors arrive on, so that they do not
	// wait for the main thread, which a long file or a drawer keeps busy,
	// and it does not wait for them: 200 a second for each sensor. It runs
	// while a sensor is registered.
	Shared<Handler> READINGS = new Shared<>() {
		@Override
		Handler create() {
			var thread = new HandlerThread("SensorReadings");
			thread.start();
			return new Handler(thread.getLooper());
		}

		@Override
		void end(Handler handler) {
			handler.getLooper().quitSafely();
		}
	};

	@NonNull
	static SensorRegistry of(@NonNull Context context) {
		SensorManager sensorManager = (SensorManager) context.getSystemService(
				Context.SENSOR_SERVICE);
		return new SensorRegistry() {
			@Override
			public boolean register(@NonNull SensorEventListener listener, int sensorType,
					int period) {
				Sensor sensor;
				if (sensorManager == null ||
						(sensor = sensorManager.getDefaultSensor(sensorType)) == null) {
					return false;
				}
				if (sensorManager.registerListener(listener, sensor, period,
						READINGS.acquire())) {
					return true;
				}
				READINGS.release();
				return false;
			}

			@Nullable
			@Override
			public Found find(@NonNull String word) {
				String type = type(word);
				if (sensorManager == null || type == null) {
					return null;
				}
				for (var sensor : sensorManager.getSensorList(Sensor.TYPE_ALL)) {
					int reports = sensor.getReportingMode();
					// A one-shot sensor is asked for in another way.
					if (!type.equals(sensor.getStringType()) ||
							reports == Sensor.REPORTING_MODE_ONE_SHOT) {
						continue;
					}
					boolean wakes = reports != Sensor.REPORTING_MODE_CONTINUOUS;
					return new Found(sensor.getType(), wakes ? SLOW : MOTION,
							wakes);
				}
				return null;
			}

			// Android's name for the sensor of a word.
			private static String type(String word) {
				return switch (word) {
					case "accelerometerReadings" ->
							Sensor.STRING_TYPE_ACCELEROMETER;
					case "gyroscopeReadings" -> Sensor.STRING_TYPE_GYROSCOPE;
					case "magneticReadings" -> Sensor.STRING_TYPE_MAGNETIC_FIELD;
					// Without Android's guess at the drift and the iron
					// around: the reading alone, the bias beside it dropped.
					case "gyroscopeUncalibratedReadings" ->
							Sensor.STRING_TYPE_GYROSCOPE_UNCALIBRATED;
					case "magneticUncalibratedReadings" ->
							Sensor.STRING_TYPE_MAGNETIC_FIELD_UNCALIBRATED;
					case "lightReadings" -> Sensor.STRING_TYPE_LIGHT;
					case "pressureReadings" -> Sensor.STRING_TYPE_PRESSURE;
					case "proximityReadings" -> Sensor.STRING_TYPE_PROXIMITY;
					default -> null;
				};
			}

			@Override
			public void unregister(@NonNull SensorEventListener listener) {
				sensorManager.unregisterListener(listener);
				READINGS.release();
			}

			@NonNull
			@Override
			public Runnable watchScreenTurn(@NonNull ScreenTurn onTurn) {
				var displays = (DisplayManager) context.getSystemService(
						Context.DISPLAY_SERVICE);
				if (displays == null) {
					return SensorRegistry.super.watchScreenTurn(onTurn);
				}
				var listener = new DisplayManager.DisplayListener() {
					@Override
					public void onDisplayAdded(int displayId) {
					}

					@Override
					public void onDisplayRemoved(int displayId) {
					}

					@Override
					public void onDisplayChanged(int displayId) {
						if (displayId == Display.DEFAULT_DISPLAY) {
							tell(displays, onTurn);
						}
					}
				};
				displays.registerDisplayListener(listener,
						new Handler(Looper.getMainLooper()));
				tell(displays, onTurn);
				return () -> displays.unregisterDisplayListener(listener);
			}

			private static void tell(DisplayManager displays, ScreenTurn onTurn) {
				var display = displays.getDisplay(Display.DEFAULT_DISPLAY);
				onTurn.onTurn(display != null ? display.getRotation() : Surface.ROTATION_0);
			}
		};
	}
}
