package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.project.Preparation;

// The gyroscope and the magnet before Android's guess, beside the calibrated
// ones (SPEC 3.2.1).
public class UncalibratedListsTest extends StateFixture {
	private static final long MS = 1000000L;
	private static final int MAGNET = Sensor.TYPE_MAGNETIC_FIELD;
	private static final int BARE = Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED;

	private static final class Phone extends FakeSensors {
		private final List<Integer> types = new ArrayList<>();

		Phone(int... types) {
			super(types);
			for (int type : types) {
				this.types.add(type);
			}
		}

		@Override
		public Found find(@NonNull String word) {
			int type = switch (word) {
				case "magneticReadings" -> MAGNET;
				case "magneticUncalibratedReadings" -> BARE;
				default -> 0;
			};
			return types.contains(type) ? new Found(type, MOTION, false)
					: null;
		}

		// What each sensor said last, which Android gives to who registers.
		private final Map<Integer, SensorEvent> last = new HashMap<>();

		@Override
		public boolean register(@NonNull SensorEventListener listener,
				int type, int period) {
			boolean there = super.register(listener, type, period);
			if (there && last.containsKey(type)) {
				listener.onSensorChanged(last.get(type));
			}
			return there;
		}

		void tell(int type, long at, float... values) {
			var event = SensorEvents.of(at, values);
			last.put(type, event);
			listeners.get(type).onSensorChanged(event);
		}
	}

	private Phone with(int... types) {
		var made = new Phone(types);
		phone = made;
		engine = engine();
		return made;
	}

	// main lists the calibrated magnet, bare.frag the other.
	private static Preparation both() {
		return prepare("main.frag", lines("#pragma se input \"bare.frag\"",
						"uniform sampler2D bare;", "uniform vec3 magnetic;",
						"uniform vec4 magneticReadings[8];",
						"uniform int magneticReadingCount;",
						"void main() { gl_FragColor = magneticReadings[0] + " +
								"texture2D(bare, vec2(0.0)) + vec4(magnetic, " +
								"float(magneticReadingCount)); }"),
				"bare.frag", lines("uniform vec4 magneticUncalibratedReadings[8];",
						"uniform int magneticUncalibratedReadingCount;",
						"void main() { gl_FragColor = " +
								"magneticUncalibratedReadings[0] + " +
								"float(magneticUncalibratedReadingCount); }"));
	}

	private float[] drawn(String name) {
		return device.draws.stream().filter(d -> d.uniforms()
						.containsKey(name))
				.reduce((a, b) -> b).orElseThrow().uniforms().get(name);
	}

	private float[] row(String list) {
		return Arrays.copyOf(drawn(list + "[0]"), 4);
	}

	private static long times(List<Integer> types, int type) {
		return types.stream().filter(t -> t == type).count();
	}

	@Test
	public void aPhoneWithoutThemCountsMinusOneAndSaysSoAtTheLine() {
		for (String name : new String[]{"gyroscopeUncalibrated",
				"magneticUncalibrated"}) {
			with();
			var one = prepare("main.frag", lines("uniform vec4 " + name +
							"Readings[4];",
					"uniform int " + name + "ReadingCount;",
					"void main() { gl_FragColor = " + name +
							"Readings[0] + float(" + name +
							"ReadingCount); }"));
			show(one, 1);
			assertEquals(-1, drawn(name + "ReadingCount")[0], 0);
			assertEquals(-1, row(name + "Readings")[3], 0);
			var fake = new FakeEngine(new FakeGlDevice(), one,
					TargetFormats.of(3, ""), List.of(), host());
			assertEquals(List.of("main.frag:1 No sensor " + name +
							"Readings here: " + name + "ReadingCount is -1"),
					fake.sources.withWarnings(List.of()).stream()
							.map(d -> d.file() + ":" + d.line() + " " +
									d.message()).toList());
		}
	}

	@Test
	public void bothKindsListenApartAndEachListsItsOwn() {
		var sensors = with(MAGNET, BARE);
		show(both(), 1);
		assertEquals(1, times(sensors.registered, BARE));
		// The list and the plain magnetic each have their own.
		assertEquals(2, times(sensors.registered, MAGNET));
		sensors.tell(MAGNET, MS, 1, 2, 3);
		// The bias beside the reading has no name.
		sensors.tell(BARE, MS, 4, 5, 6, 7, 8, 9);
		sensors.tell(BARE, 6 * MS, 10, 11, 12, 7, 8, 9);
		frame();
		assertEquals(1, drawn("magneticReadingCount")[0], 0);
		assertArrayEquals(new float[]{1, 2, 3, 0}, row("magneticReadings"), 0);
		assertEquals(2, drawn("magneticUncalibratedReadingCount")[0], 0);
		assertArrayEquals(new float[]{4, 5, 6, 0, 10, 11, 12, .005f},
				Arrays.copyOf(drawn("magneticUncalibratedReadings[0]"), 8),
				1e-6f);
		frame();
		assertEquals(0, drawn("magneticReadingCount")[0], 0);
		assertEquals(0, drawn("magneticUncalibratedReadingCount")[0], 0);
	}

	@Test
	public void theCalibratedAndPlainNamesAreAsBefore() {
		var sensors = with(MAGNET, BARE, Sensor.TYPE_GYROSCOPE,
				Sensor.TYPE_GYROSCOPE_UNCALIBRATED);
		// A released shader.
		show(prepare("main.frag", lines("uniform vec3 magnetic;",
				"uniform vec3 gyroscope;",
				"void main() { gl_FragColor = vec4(magnetic + gyroscope, " +
						"1.0); }")), 1);
		assertEquals(0, times(sensors.registrations, BARE));
		assertEquals(0, times(sensors.registrations,
				Sensor.TYPE_GYROSCOPE_UNCALIBRATED));
		assertEquals(1, times(sensors.registered, MAGNET));
		assertEquals(1, times(sensors.registered, Sensor.TYPE_GYROSCOPE));
	}

	@Test
	public void outOfSightNothingListensAndAFileThatBeginsGetsTheNewest() {
		var sensors = with(MAGNET, BARE);
		show(both(), 1);
		sensors.tell(BARE, MS, 1, 2, 3);
		sensors.tell(MAGNET, MS, 1, 2, 3);
		frame();
		// As a wallpaper standing for a low battery.
		engine.setStands(true);
		frame();
		// The other list, this one and the plain magnetic.
		assertEquals(3, sensors.events.stream()
				.filter("off"::equals).count());
		engine.setStands(false);
		frame();
		assertEquals(2, times(sensors.registered, BARE));
		pause();
		resume();
		sensors.tell(BARE, 1000 * MS, 4, 5, 6);
		sensors.tell(MAGNET, 1000 * MS, 4, 5, 6);
		frame();
		var rows = row("magneticUncalibratedReadings");
		assertArrayEquals(new float[]{4, 5, 6}, Arrays.copyOf(rows, 3), 0);
		assertArrayEquals(row("magneticReadings"), rows, 0);
		// Another program begins with what is there, of both kinds alike.
		sensors.tell(MAGNET, 1001 * MS, 7, 8, 9);
		sensors.tell(BARE, 1001 * MS, 10, 11, 12);
		engine.setPlan(prepare("main.frag", lines(
				"uniform vec4 magneticReadings[8];",
				"uniform vec4 magneticUncalibratedReadings[8];",
				"void main() { gl_FragColor = magneticReadings[0] + " +
						"magneticUncalibratedReadings[0]; }")), 1f,
				"main.frag", null);
		frame();
		assertArrayEquals(new float[]{7, 8, 9},
				Arrays.copyOf(row("magneticReadings"), 3), 0);
		assertArrayEquals(new float[]{10, 11, 12},
				Arrays.copyOf(row("magneticUncalibratedReadings"), 3), 0);
	}
}
