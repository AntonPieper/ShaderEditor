package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

// When the value of a builtin changes, and when a picture that reads it
// is drawn next.
public class ChangeTest {
	private static final long NOW = 5_000_000_000L;
	private static final long MILLI = 1_000_000L;

	// A new builtin is missing here until somebody thought about it.
	private static final Map<Change, Set<String>> TABLE = Map.of(
			Change.ALWAYS, Set.of("runtime",
					"frame", "frameRate",
					"cameraBack", "cameraFront", "cameraBackFrameCount",
					"cameraFrontFrameCount", "cameraOrientation",
					"cameraAddent", "micAmplitude", "soundPosition", "gravity", "linear",
					"gyroscope", "magnetic", "rotationVector",
					"rotationMatrix", "orientation", "inclinationMatrix",
					"inclination",
					// The seconds since then go on.
					"lastNotificationTime",
					// Its last component goes on with its fraction.
					"date"),
			// Of the clock, which stands at speed 0.
			Change.CLOCK, Set.of("time", "subsecond", "ftime", "timeDelta"),
			Change.PICTURE_SECOND, Set.of("second"),
			Change.CLOCK_SECOND, Set.of("daytime", "mediaVolume",
					"utcOffset"),
			Change.CLOCK_MINUTE, Set.of("location", "weatherAge",
					"weatherTemperature", "weatherRain", "weatherSnow",
					"weatherCloudCover", "weatherWind", "weatherVisibility",
					"weatherThunder"),
			Change.TOUCH, Set.of("touch", "touchStart", "mouse",
					"pointerCount", "pointers"),
			Change.OFFSET, Set.of("offset"),
			Change.SENSED, Set.of("light", "pressure", "proximity"),
			Change.TOLD, Set.of("nightMode", "notificationCount", "screenTurn", "battery",
					"powerConnected", "screenLocked", "coveredEdges",
					"windowOrigin", "windowMoved"),
			Change.BUILD, Set.of("resolution", "mipLevel", "soundRate",
					"startRandom", "pictureResolution", "wallpaperMode",
					// Its binding says that it is a past.
					"backbuffer"));

	@Test
	public void everyBuiltinSaysWhenItChanges() {
		var expected = new HashMap<String, Change>();
		TABLE.forEach((change, names) ->
				names.forEach(name -> expected.put(name, change)));
		var actual = new HashMap<String, Change>();
		for (var builtin : UniformTable.BUILTINS) {
			actual.put(builtin.getName(), builtin.change(builtin.getName()));
		}
		assertEquals(expected, actual);
	}

	@Test
	public void oneNobodyThoughtAboutAlwaysChanges() {
		assertEquals(Change.ALWAYS, new UniformDef("new", GlslType.FLOAT, 0,
				0, (in, out) -> out.setFloat(1)).change("new"));
	}

	// Anything that may read the fraction draws every frame.
	@Test
	public void dateStandsForASecondWhereOnlyTheDayIsRead() {
		String declared = "uniform vec4 date;\n";
		for (String day : new String[]{"date.y + 1.0", "date.xyz", "date . z",
				"update(w)", "date.rgb", "float w = date.x"}) {
			assertEquals(day, Change.CLOCK_SECOND, date(declared + day));
		}
		for (String all : new String[]{"date.w", "date.zw", "date.x + date.a",
				"f(date)", "date[3]", "#define now date", "date.W",
				"vec4 d = date", "fract(date\n.w)"}) {
			assertEquals(all, Change.ALWAYS, date(declared + all));
		}
	}

	@Test
	public void theNextFrameIsDueWithTheFirstThatChanges() {
		long never = Change.NEVER;
		assertNext(never);
		assertNext(never, Change.BUILD, Change.TOUCH, Change.OFFSET,
				Change.TOLD);
		// At time 7.25 and 400 ms into the second on the wall.
		assertNext(NOW + 750 * MILLI, Change.PICTURE_SECOND);
		assertNext(NOW + 600 * MILLI, Change.CLOCK_SECOND, Change.TOUCH);
		assertNext(NOW + 600 * MILLI, Change.CLOCK_SECOND,
				Change.PICTURE_SECOND);
		assertNext(NOW, Change.ALWAYS, Change.CLOCK_SECOND);
	}

	@Test
	public void aMinuteEndsWithTheWalls() {
		assertEquals(NOW + 1 * MILLI, Change.next(
				Set.of(Change.CLOCK_MINUTE), NOW, 0, 1_800_000_059_999L, 1));
		assertEquals(NOW + 60000 * MILLI, Change.next(
				Set.of(Change.CLOCK_MINUTE), NOW, 0, 1_800_000_060_000L, 1));
	}

	// Just turned, the next second is a whole one away, and it is never due
	// at once, also where a float has no fractions any more.
	@Test
	public void aWholeSecondIsAWholeSecondAway() {
		assertEquals(NOW + 1000 * MILLI, Change.next(
				Set.of(Change.PICTURE_SECOND), NOW, 7f, 0, 1));
		assertEquals(NOW + 1000 * MILLI, Change.next(
				Set.of(Change.PICTURE_SECOND), NOW, 2e7f, 0, 1));
		assertEquals(NOW + 1000 * MILLI, Change.next(
				Set.of(Change.CLOCK_SECOND), NOW, 0, 1_800_000_000_000L, 1));
		assertEquals(NOW + MILLI, Change.next(
				Set.of(Change.CLOCK_SECOND), NOW, 0, 1_800_000_000_999L, 1));
	}

	// At speed 2 the second comes in half the time, at 0 it never does.
	@Test
	public void theSecondOfTheClockGoesByItsSpeed() {
		var read = Set.of(Change.PICTURE_SECOND, Change.CLOCK);
		assertEquals(NOW + 375 * MILLI, Change.next(read, NOW, 7.25f, 0, 2));
		assertEquals(Change.NEVER, Change.next(read, NOW, 7.25f, 0, 0));
		assertEquals(NOW + 600 * MILLI, Change.next(Set.of(
				Change.PICTURE_SECOND, Change.CLOCK_SECOND), NOW, 7.25f,
				1_800_000_000_400L, 0));
		// So slow that a second is further than a long can count.
		assertEquals(NOW + (long) 1e18, Change.next(read, NOW, 7.25f, 0,
				1e-30f));
	}

	// A picture that reads only the clock rests when the clock stands.
	@Test
	public void aPictureOfTheClockRestsAtSpeedZero() {
		var clock = Set.of(Change.BUILD, Change.CLOCK, Change.PICTURE_SECOND);
		assertFalse(Change.rests(clock, 1));
		assertFalse(Change.rests(clock, .001f));
		assertTrue(Change.rests(clock, 0));
		// Anything that goes on by itself does not.
		assertFalse(Change.rests(Set.of(Change.CLOCK, Change.ALWAYS), 0));
		assertTrue(Change.rests(Set.of(Change.BUILD, Change.TOUCH), 1));
		assertFalse(Change.rests(Set.of(Change.ALWAYS), 1));
	}

	private static Change date(String code) {
		return UniformTable.get("date").change(code);
	}

	private static void assertNext(long expected, Change... read) {
		assertEquals(expected, Change.next(Set.of(read), NOW, 7.25f,
				1_800_000_000_400L, 1));
	}

	// Asked for as a list, a sensor counts as from a hand as its uniform.
	@Test
	public void anAskedSensorIsFromAHandAsItsUniformIs() {
		for (String word : new String[]{"lightReadings", "proximityReadings",
				"pressureReadings"}) {
			assertEquals(word, Change.SENSED, SensorList.change(word));
		}
		assertEquals(Change.TOLD, SensorList.change("gyroscopeReadings"));
		assertFalse(Change.TOLD.fromHand());
		assertTrue(Change.SENSED.fromHand());
		assertTrue(Change.TOUCH.fromHand());
	}
}
