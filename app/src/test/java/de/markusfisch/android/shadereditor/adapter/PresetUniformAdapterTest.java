package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.ListWords;

@RunWith(RobolectricTestRunner.class)
public class PresetUniformAdapterTest {
	private static final List<PresetUniformAdapter.Uniform> UNIFORMS =
			PresetUniformAdapter.createUniforms(id -> "#" + id);

	@Test
	public void listsEveryBuiltinSortedByName() {
		var expected = new ArrayList<String>();
		for (var uniform : UniformTable.BUILTINS) {
			expected.add(uniform.getDeclarator());
		}
		for (var list : ListWords.LISTS) {
			expected.add(list + "[32]");
		}
		expected.addAll(ListWords.SAMPLES);
		expected.sort(String::compareTo);
		var names = new ArrayList<String>();
		for (var uniform : UNIFORMS) {
			names.add(uniform.name);
		}
		assertEquals(expected, names);
		assertEquals(List.of(
				"accelerometerReadings[32]",
				"backbuffer",
				"battery",
				"batteryReadings[32]",
				"cameraAddent",
				"cameraBack",
				"cameraBackExposures[32]",
				"cameraBackFrameCount",
				"cameraFront",
				"cameraFrontExposures[32]",
				"cameraFrontFrameCount",
				"cameraOrientation",
				"coveredEdges",
				"date",
				"daytime",
				"frame",
				"frameRate",
				"ftime",
				"gravity",
				"gyroscope",
				"gyroscopeReadings[32]",
				"gyroscopeUncalibratedReadings[32]",
				"inclination",
				"inclinationMatrix",
				"lastNotificationTime",
				"light",
				"lightReadings[32]",
				"linear",
				"location",
				"magnetic",
				"magneticReadings[32]",
				"magneticUncalibratedReadings[32]",
				"mediaVolume",
				"micAmplitude",
				"microphoneSamples",
				"mipLevel",
				"mouse",
				"nightMode",
				"notificationCount",
				"notificationEvents[32]",
				"offset",
				"orientation",
				"pictureResolution",
				"playbackSamples",
				"pointerCount",
				"pointers[10]",
				"powerConnected",
				"pressure",
				"pressureReadings[32]",
				"proximity",
				"proximityReadings[32]",
				"resolution",
				"rotationMatrix",
				"rotationVector",
				"runtime",
				"screenLocked",
				"screenTurn",
				"second",
				"soundPosition",
				"soundRate",
				"soundSamples",
				"startRandom",
				"subsecond",
				"time",
				"timeDelta",
				"touch",
				"touchEvents[32]",
				"touchStart",
				"utcOffset",
				"wallpaperMode",
				"weatherAge",
				"weatherCloudCover",
				"weatherRain",
				"weatherSnow",
				"weatherTemperature",
				"weatherThunder",
				"weatherVisibility",
				"weatherWind",
				"windowMoved",
				"windowOrigin"), names);
	}

	@Test
	public void eachListAndRowOfSamplesHasItsCount() {
		var counted = new ArrayList<>(ListWords.LISTS);
		counted.addAll(ListWords.SAMPLES);
		var counts = new ArrayList<String>();
		for (var name : counted) {
			counts.add(ListWords.countOf(name));
		}
		assertEquals(List.of(
				"touchEventCount",
				"accelerometerReadingCount",
				"gyroscopeReadingCount",
				"gyroscopeUncalibratedReadingCount",
				"magneticReadingCount",
				"magneticUncalibratedReadingCount",
				"lightReadingCount",
				"pressureReadingCount",
				"proximityReadingCount",
				"notificationEventCount",
				"cameraBackExposureCount",
				"cameraFrontExposureCount",
				"batteryReadingCount",
				"microphoneSampleCount",
				"playbackSampleCount",
				"soundSampleCount"),
				counts);
	}

	@Test
	public void entriesCarryTypeAndDescription() {
		assertUniform("backbuffer", "sampler2D", R.string.previous_frame);
		assertUniform("cameraBack", "samplerExternalOES", R.string.camera_back);
		assertUniform("mouse", "vec2", R.string.normalized_touch_position);
		assertUniform("windowOrigin", "highp ivec2", R.string.world_origin);
		assertUniform("pointers[10]", "vec3", R.string.positions_of_touches);
		assertUniform("rotationMatrix", "mat3", R.string.device_rotation_matrix);
		assertUniform("time", "float", R.string.time_in_seconds_since_load);
	}

	@Test
	public void onlySamplersAreSamplers() {
		assertTrue(find("backbuffer").isSampler());
		assertTrue(find("cameraFront").isSampler());
		assertFalse(find("cameraOrientation").isSampler());
	}

	private static final List<PresetUniformAdapter.Uniform> DESCRIBED =
			PresetUniformAdapter.createUniforms(id ->
					id == R.string.previous_frame
							? "The LAST frame, a TIME ago"
							: id == R.string.touch_position_in_pixels
							? "first touching finger"
							: "other");

	@Test
	public void findsByDescriptionToo() {
		assertEquals(List.of("touch"),
				names(PresetUniformAdapter.search(DESCRIBED, "finger")));
	}

	@Test
	public void namesComeFirstThenDescriptions() {
		assertEquals(List.of(
				"daytime", "ftime", "lastNotificationTime", "runtime", "time",
				"timeDelta", "backbuffer"),
				names(PresetUniformAdapter.search(DESCRIBED, "time")));
	}

	@Test
	public void findsTheClockAndTheTiltInEnglish() {
		var english = PresetUniformAdapter.createUniforms(
				RuntimeEnvironment.getApplication()::getString);
		var clock = names(PresetUniformAdapter.search(english, "clock"));
		assertTrue(clock.toString(),
				clock.containsAll(List.of("date", "daytime")));
		assertTrue(names(PresetUniformAdapter.search(english, "tilt"))
				.contains("gravity"));
	}

	@Test
	public void soundFindsTheMicrophone() {
		var english = PresetUniformAdapter.createUniforms(
				RuntimeEnvironment.getApplication()::getString);
		var found = names(PresetUniformAdapter.search(english, "sound"));
		assertTrue(found.toString(), found.containsAll(
				List.of("micAmplitude", "microphoneSamples")));
	}

	@Test
	public void capitalLettersAreAlikeOnBothSides() {
		assertEquals(List.of("cameraOrientation", "orientation"),
				names(PresetUniformAdapter.search(UNIFORMS, "Orientation")));
		assertEquals(List.of("touch"),
				names(PresetUniformAdapter.search(DESCRIBED, "FINGER")));
		assertEquals(List.of("backbuffer"),
				names(PresetUniformAdapter.search(DESCRIBED, "the last FRAME")));
	}

	@Test
	public void theTurkishDefaultLocaleDoesNotSpoilTheSearch() {
		var saved = Locale.getDefault();
		Locale.setDefault(Locale.forLanguageTag("tr"));
		try {
			assertEquals(List.of("cameraOrientation", "orientation"),
					names(PresetUniformAdapter.search(UNIFORMS, "ORIENTATION")));
		} finally {
			Locale.setDefault(saved);
		}
	}

	@Test
	public void noSearchListsAllAndNothingFoundIsEmpty() {
		assertEquals(UNIFORMS, PresetUniformAdapter.search(UNIFORMS, ""));
		assertEquals(UNIFORMS, PresetUniformAdapter.search(UNIFORMS, null));
		assertTrue(PresetUniformAdapter.search(UNIFORMS, "xyzzy").isEmpty());
	}

	private static List<String> names(List<PresetUniformAdapter.Uniform> list) {
		var names = new ArrayList<String>();
		for (var uniform : list) {
			names.add(uniform.name);
		}
		return names;
	}

	private static void assertUniform(String name, String type, int description) {
		var uniform = find(name);
		assertEquals(type, uniform.type);
		assertEquals("#" + description, uniform.rationale);
	}

	private static PresetUniformAdapter.Uniform find(String name) {
		for (var uniform : UNIFORMS) {
			if (uniform.name.equals(name)) {
				return uniform;
			}
		}
		throw new AssertionError("No uniform " + name);
	}
}
