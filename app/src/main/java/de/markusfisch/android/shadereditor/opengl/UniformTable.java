package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.GlslType.FLOAT;
import static de.markusfisch.android.shadereditor.opengl.GlslType.INT;
import static de.markusfisch.android.shadereditor.opengl.GlslType.IVEC2;
import static de.markusfisch.android.shadereditor.opengl.GlslType.MAT2;
import static de.markusfisch.android.shadereditor.opengl.GlslType.MAT3;
import static de.markusfisch.android.shadereditor.opengl.GlslType.SAMPLER_2D;
import static de.markusfisch.android.shadereditor.opengl.GlslType.SAMPLER_EXTERNAL_OES;
import static de.markusfisch.android.shadereditor.opengl.GlslType.VEC2;
import static de.markusfisch.android.shadereditor.opengl.GlslType.VEC3;
import static de.markusfisch.android.shadereditor.opengl.GlslType.VEC4;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Gyroscope;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Inclination;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Magnetic;
import de.markusfisch.android.shadereditor.opengl.SensorSources.Rotation;
import de.markusfisch.android.shadereditor.opengl.SensorSources.RotationVector;
import de.markusfisch.android.shadereditor.opengl.SystemSources.Battery;
import de.markusfisch.android.shadereditor.opengl.SystemSources.Clock;
import de.markusfisch.android.shadereditor.opengl.SystemSources.LockScreen;
import de.markusfisch.android.shadereditor.opengl.SystemSources.MediaVolume;
import de.markusfisch.android.shadereditor.opengl.SystemSources.Microphone;
import de.markusfisch.android.shadereditor.opengl.SystemSources.NightMode;
import de.markusfisch.android.shadereditor.opengl.SystemSources.Notifications;
import de.markusfisch.android.shadereditor.opengl.SystemSources.SoundRate;
import de.markusfisch.android.shadereditor.project.Builtins;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

public final class UniformTable {
	public static final String BACKBUFFER = "backbuffer";
	static final String CAMERA_BACK = "cameraBack";
	static final String CAMERA_FRONT = "cameraFront";
	static final String CAMERA_BACK_FRAME_COUNT = "cameraBackFrameCount";
	static final String CAMERA_FRONT_FRAME_COUNT = "cameraFrontFrameCount";

	public static final List<UniformDef> BUILTINS = List.of(
			uniform("time", FLOAT, R.string.time_in_seconds_since_load,
					(in, out) -> out.setFloat(in.time))
					.on(Change.CLOCK),
			uniform("runtime", FLOAT, R.string.rendered_runtime,
					(in, out) -> out.setFloat(in.runtime)),
			uniform("second", INT, R.string.int_seconds_since_load,
					(in, out) -> out.setInt((int) in.time))
					.on(Change.PICTURE_SECOND),
			uniform("subsecond", FLOAT, R.string.fractional_part_of_seconds_since_load,
					(in, out) -> out.setFloat(in.time - (int) in.time))
					.on(Change.CLOCK),
			uniform("frame", INT, R.string.frame_number,
					(in, out) -> out.setInt(in.frame)),
			uniform("timeDelta", FLOAT, R.string.time_delta,
					(in, out) -> out.setFloat(in.timeDelta * in.speed))
					.on(Change.CLOCK),
			uniform("frameRate", FLOAT, R.string.frame_rate,
					(in, out) -> out.setFloat(in.frameRate)),
			uniform("ftime", FLOAT, R.string.time_in_cycle,
					(in, out) -> out.setFloat((in.time % in.fTimeMax) / in.fTimeMax * 2f - 1f))
					.on(Change.CLOCK),
			uniform("resolution", VEC2, R.string.resolution_in_pixels,
					(in, out) -> out.setVec2(in.width, in.height))
					.on(Change.BUILD),
			uniform("pictureResolution", VEC2, R.string.screen_in_pixels,
					(in, out) -> out.setVec2(in.screenWidth, in.screenHeight))
					.on(Change.BUILD),
			uniform("screenTurn", INT, R.string.screen_turn, SystemSources.Screen.KEY,
					(screen, out) -> out.setInt(screen.turn))
					.on(Change.TOLD),
			uniform("wallpaperMode", INT, R.string.is_wallpaper, SystemSources.Screen.KEY,
					(screen, out) -> out.setInt(screen.wallpaper ? 1 : 0))
					.on(Change.BUILD),
			uniform("mipLevel", INT, R.string.level_drawn,
					(in, out) -> out.setInt(in.level))
					.on(Change.BUILD),
			// While the window moves, frames come by themselves.
			uniform("windowOrigin", IVEC2, R.string.world_origin,
					(in, out) -> out.setIvec2(in.originX, in.originY))
					.on(Change.TOLD),
			uniform("windowMoved", IVEC2, R.string.world_moved,
					(in, out) -> out.setIvec2(in.movedX, in.movedY))
					.on(Change.TOLD),
			uniform("touch", VEC2, R.string.touch_position_in_pixels,
					(in, out) -> out.setVec2(in.touchX, in.touchY))
					.on(Change.TOUCH),
			uniform("touchStart", VEC2, R.string.touch_start_position_in_pixels,
					(in, out) -> out.setVec2(in.touchStartX, in.touchStartY))
					.on(Change.TOUCH),
			uniform("mouse", VEC2, R.string.normalized_touch_position,
					(in, out) -> out.setVec2(in.mouseX, in.mouseY))
					.on(Change.TOUCH)
					// As ShaderToy has it: where the touch is, in pixels,
					// and where it began; z is negative once it ended,
					// and w is positive only in the frame it began in.
					.orAs(VEC4, (in, out) -> out.setVec4(
							in.touchX, in.touchY,
							(in.down ? 1 : -1) * in.touchStartX,
							(in.touchBegan ? 1 : -1) * in.touchStartY)),
			uniform("pointerCount", INT, R.string.number_of_touches,
					(in, out) -> out.setInt(in.pointerCount))
					.on(Change.TOUCH),
			array("pointers", VEC3, FrameInputs.MAX_POINTERS, R.string.positions_of_touches,
					(in, out) -> {
						if (in.pointerCount > 0) {
							out.setVec3Array(in.pointers, in.pointerCount);
						}
					})
					.on(Change.TOUCH),
			uniform("offset", VEC2, R.string.wallpaper_offset,
					(in, out) -> out.setVec2(in.offsetX, in.offsetY))
					.on(Change.OFFSET),
			uniform("startRandom", FLOAT, R.string.start_random,
					(in, out) -> out.setFloat(in.startRandom))
					.on(Change.BUILD),
			uniform("gravity", VEC3, R.string.gravity_vector, SensorSources.GRAVITY,
					(gravity, out) -> setVec3(out, gravity.values)),
			uniform("linear", VEC3, R.string.linear_acceleration_vector, SensorSources.LINEAR,
					(linear, out) -> setVec3(out, linear.values)),
			uniform("gyroscope", VEC3, R.string.gyroscope, Gyroscope.KEY,
					(gyroscope, out) -> setVec3(out, gyroscope.values)),
			uniform("magnetic", VEC3, R.string.magnetic_field, Magnetic.KEY,
					(magnetic, out) -> setVec3(out, magnetic.values)),
			uniform("light", FLOAT, R.string.light, SensorSources.LIGHT,
					(light, out) -> setFloat(out, light.values))
					.on(Change.SENSED),
			uniform("pressure", FLOAT, R.string.pressure, SensorSources.PRESSURE,
					(pressure, out) -> setFloat(out, pressure.values))
					.on(Change.SENSED),
			uniform("proximity", FLOAT, R.string.proximity, SensorSources.PROXIMITY,
					(proximity, out) -> setFloat(out, proximity.values))
					.on(Change.SENSED),
			uniform("rotationVector", VEC3, R.string.device_rotation_vector,
					RotationVector.KEY,
					(vector, out) -> setVec3(out, vector.values)),
			uniform("rotationMatrix", MAT3, R.string.device_rotation_matrix, Rotation.KEY,
					(rotation, out) -> {
						if (rotation.available) {
							out.setMat3(rotation.columns());
						}
					}),
			uniform("orientation", VEC3, R.string.device_orientation, Rotation.KEY,
					(rotation, out) -> {
						if (rotation.available) {
							setVec3(out, rotation.getOrientation());
						}
					}),
			uniform("inclinationMatrix", MAT3, R.string.device_inclination_matrix,
					Inclination.KEY,
					(rotation, out) -> {
						if (rotation.inclined) {
							out.setMat3(rotation.columns());
						}
					}),
			uniform("inclination", FLOAT, R.string.device_inclination, Inclination.KEY,
					(rotation, out) -> {
						if (rotation.inclined) {
							out.setFloat(rotation.getInclination());
						}
					}),
			uniform("nightMode", INT, R.string.night_mode, NightMode.KEY,
					(nightMode, out) -> out.setInt(nightMode.night ? 1 : 0))
					.on(Change.TOLD),
			uniform("notificationCount", INT, R.string.notification_count, Notifications.KEY,
					(notifications, out) -> out.setInt(notifications.count))
					.on(Change.TOLD),
			uniform("lastNotificationTime", FLOAT, R.string.last_notification_time,
					Notifications.KEY,
					(notifications, out) -> out.setFloat(notifications.secondsSinceLast)),
			uniform("battery", FLOAT, R.string.battery_level, Battery.KEY,
					(battery, out) -> out.setFloat(battery.level))
					.on(Change.TOLD),
			uniform("powerConnected", INT, R.string.power_connected, Battery.KEY,
					(battery, out) -> out.setInt(battery.connected ? 1 : 0))
					.on(Change.TOLD),
			// The last component goes on with its fraction, in every frame.
			uniform("date", VEC4, R.string.date_time, Clock.KEY,
					(clock, out) -> out.setVec4(
							clock.year, clock.month, clock.day, clock.secondOfDay))
					.on(Change.CLOCK_SECOND, "xyzrgbstp"),
			uniform("daytime", VEC3, R.string.daytime, Clock.KEY,
					(clock, out) -> out.setVec3(clock.hour, clock.minute, clock.second))
					.on(Change.CLOCK_SECOND),
			// With date, so that date.w - utcOffset is UTC.
			uniform("utcOffset", INT, R.string.utc_offset, Clock.KEY,
					(clock, out) -> out.setInt(clock.utcOffset))
					.on(Change.CLOCK_SECOND),
			// In the pixels of the pass that reads it, as touch.
			UniformDef.scaled("coveredEdges", VEC4, R.string.covered,
					SystemSources.Cover.KEY, (cover, in, out) -> {
						int[] c = cover.covered;
						float x = in.surfaceWidth > 0
								? in.width / in.surfaceWidth : 0;
						float y = in.surfaceHeight > 0
								? in.height / in.surfaceHeight : 0;
						out.setVec4(c[0] * x, c[1] * y, c[2] * x, c[3] * y);
					}).on(Change.TOLD),
			uniform("screenLocked", INT, R.string.lock_screen, LockScreen.KEY,
					(lock, out) -> out.setInt(lock.locked ? 1 : 0))
					.on(Change.TOLD),
			uniform("weatherAge", FLOAT, R.string.weather_age, WeatherSource.KEY,
					(weather, out) -> out.setFloat(weather.now.age()))
					.on(Change.CLOCK_MINUTE),
			uniform("weatherTemperature", FLOAT, R.string.weather_temperature, WeatherSource.KEY,
					(weather, out) -> out.setFloat(weather.now.temperature()))
					.on(Change.CLOCK_MINUTE),
			uniform("weatherRain", FLOAT, R.string.weather_rain, WeatherSource.KEY,
					(weather, out) -> out.setFloat(weather.now.rain()))
					.on(Change.CLOCK_MINUTE),
			uniform("weatherSnow", FLOAT, R.string.weather_snow, WeatherSource.KEY,
					(weather, out) -> out.setFloat(weather.now.snow()))
					.on(Change.CLOCK_MINUTE),
			uniform("weatherCloudCover", FLOAT, R.string.weather_cloud_cover, WeatherSource.KEY,
					(weather, out) -> out.setFloat(weather.now.cloudCover()))
					.on(Change.CLOCK_MINUTE),
			uniform("weatherWind", VEC2, R.string.weather_wind, WeatherSource.KEY,
					(weather, out) -> out.setVec2(
							weather.now.windEast(), weather.now.windNorth()))
					.on(Change.CLOCK_MINUTE),
			uniform("weatherVisibility", FLOAT, R.string.weather_visibility, WeatherSource.KEY,
					(weather, out) -> out.setFloat(weather.now.visibility()))
					.on(Change.CLOCK_MINUTE),
			uniform("weatherThunder", INT, R.string.weather_thunder, WeatherSource.KEY,
					(weather, out) -> out.setInt(weather.now.thunder() ? 1 : 0))
					.on(Change.CLOCK_MINUTE),
			uniform("location", VEC3, R.string.location, WeatherSource.PLACE,
					(weather, out) -> out.setVec3(weather.latitude,
							weather.longitude, weather.placed ? 1f : 0f))
					.on(Change.CLOCK_MINUTE),
			uniform("mediaVolume", FLOAT, R.string.media_volume_level, MediaVolume.KEY,
					(volume, out) -> out.setFloat(volume.level))
					.on(Change.CLOCK_SECOND),
			uniform("micAmplitude", FLOAT, R.string.microphone_amplitude, Microphone.KEY,
					(mic, out) -> {
						if (mic.recording) {
							out.setFloat(mic.amplitude);
						}
					}),
			uniform("soundPosition", INT, R.string.sound_sample,
					(in, out) -> out.setInt(in.soundPosition)),
			uniform("soundRate", INT, R.string.sound_rate, SoundRate.KEY,
					(sound, out) -> out.setInt(sound.rate))
					.on(Change.BUILD),
			uniform("cameraOrientation", MAT2, R.string.camera_orientation, CameraSource.KEY,
					(camera, out) -> {
						if (camera.open) {
							out.setMat2(camera.orientation);
						}
					}),
			uniform("cameraAddent", VEC2, R.string.camera_addent, CameraSource.KEY,
					(camera, out) -> {
						if (camera.open) {
							out.setVec2(camera.addent[0], camera.addent[1]);
						}
					}),
			// Each program that reads one gets its own, see AskedUniforms.
			declaration(CAMERA_BACK_FRAME_COUNT, INT,
					R.string.camera_back_count, CameraSource.KEY),
			declaration(CAMERA_FRONT_FRAME_COUNT, INT,
					R.string.camera_front_count, CameraSource.KEY),
			// What it shows is the pass's previous picture, which its
			// binding answers for.
			declaration(BACKBUFFER, SAMPLER_2D,
					R.string.previous_frame, null)
					.on(Change.BUILD),
			declaration(CAMERA_BACK, SAMPLER_EXTERNAL_OES,
					R.string.camera_back, CameraSource.KEY),
			declaration(CAMERA_FRONT, SAMPLER_EXTERNAL_OES,
					R.string.camera_front, CameraSource.KEY));

	private UniformTable() {
	}

	// As preparing a project asks about them.
	@NonNull
	public static Builtins builtins() {
		var names = new HashSet<String>();
		var samplers = new HashMap<String, TextureKind>();
		for (var builtin : BUILTINS) {
			names.add(builtin.getName());
			if (builtin.getType() == SAMPLER_2D) {
				samplers.put(builtin.getName(), TextureKind.FLAT);
			} else if (builtin.getType() == SAMPLER_EXTERNAL_OES) {
				samplers.put(builtin.getName(), TextureKind.EXTERNAL);
			}
		}
		return new Builtins(names, samplers);
	}

	@NonNull
	static UniformDef get(@NonNull String name) {
		for (var uniform : BUILTINS) {
			if (uniform.getName().equals(name)) {
				return uniform;
			}
		}
		throw new IllegalArgumentException("No builtin uniform " + name);
	}

	private static void setFloat(@NonNull UniformOutput out, @Nullable float[] values) {
		if (values != null) {
			out.setFloat(values[0]);
		}
	}

	private static void setVec3(@NonNull UniformOutput out, @Nullable float[] values) {
		if (values != null) {
			out.setVec3(values[0], values[1], values[2]);
		}
	}

	@NonNull
	private static UniformDef uniform(
			@NonNull String name,
			@NonNull GlslType type,
			@StringRes int description,
			@NonNull UniformDef.Writer writer) {
		return new UniformDef(name, type, 0, description, writer);
	}

	@NonNull
	private static <S extends UniformSource> UniformDef uniform(
			@NonNull String name,
			@NonNull GlslType type,
			@StringRes int description,
			@NonNull UniformSource.Key<S> source,
			@NonNull UniformDef.SourceWriter<S> writer) {
		return new UniformDef(name, type, 0, description, source, writer);
	}

	@NonNull
	private static UniformDef declaration(
			@NonNull String name,
			@NonNull GlslType type,
			@StringRes int description,
			@Nullable UniformSource.Key<?> source) {
		return new UniformDef(name, type, description, source);
	}

	@NonNull
	private static UniformDef array(
			@NonNull String name,
			@NonNull GlslType type,
			int length,
			@StringRes int description,
			@NonNull UniformDef.Writer writer) {
		return new UniformDef(name, type, length, description, writer);
	}
}
