package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.hardware.Sensor;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorEvents;
import de.markusfisch.android.shadereditor.project.Preparation;

// Touches and sensors as lists (SPEC 3.2.1). The surface is 8x4, a frame is
// a quarter of a second.
public class ListsTest extends StateFixture {
	private static final long MS = 1000000L;

	private static final class Phone extends FakeSensors {
		boolean continuous = true;

		Phone() {
			super(Sensor.TYPE_GYROSCOPE);
		}

		@Override
		public Found find(@NonNull String type) {
			return type.equals("android.sensor.gyroscope")
					? new Found(Sensor.TYPE_GYROSCOPE, continuous ? MOTION
					: SLOW, !continuous)
					: null;
		}

		void tell(long at, float... values) {
			SensorEventListener listener =
					listeners.get(Sensor.TYPE_GYROSCOPE);
			assertNotNull(listener);
			listener.onSensorChanged(SensorEvents.of(at, values));
		}
	}

	private static Preparation touches(String options) {
		return prepare("main.frag", lines("#pragma se input touches" + options,
				"uniform vec4 fingers[4];", "uniform int fingersCount;",
				"void main() { gl_FragColor = fingers[0] + " +
						"float(fingersCount); }"));
	}

	private static Preparation sensor(String type, String shape) {
		return prepare("main.frag", lines("#pragma se input " + type,
				"uniform vec4 " + shape + ";", "uniform int spinCount;",
				"void main() { gl_FragColor = spin" +
						(shape.endsWith("]") ? "[0]" : "") +
						" + float(spinCount); }"));
	}

	private float[] drawn(String name) {
		return device.draws.stream().filter(d -> d.uniforms()
						.containsKey(name))
				.reduce((a, b) -> b).orElseThrow().uniforms().get(name);
	}

	private void assertRows(float... expected) {
		int count = (int) drawn("fingersCount")[0];
		assertEquals(expected.length / 4, count);
		if (count > 0) {
			assertArrayEquals(expected, java.util.Arrays.copyOf(
					drawn("fingers[0]"), count * 4), 1e-4f);
		}
	}

	// x and y are from the top left, as a surface reports them.
	private void hear(int action, int finger, int what, long at, float x,
			float y) {
		engine.pointer(new Touch(action, new float[]{x, y, 1},
				what == Touch.GOES || what == Touch.GONE ? 0 : 1, null,
				List.of(place(finger, what, at, x, y))));
	}

	private static Touch.Place place(int finger, int what, long at, float x,
			float y) {
		var values = new float[Touch.AXES.size()];
		values[0] = x;
		values[1] = y;
		values[Touch.AXES.indexOf("pressure")] = x / 8;
		values[Touch.AXES.indexOf("tilt")] = y / 4;
		return new Touch.Place(finger, what, at, values);
	}

	@Test
	public void aTapBetweenTwoFramesIsListedWithItsTimes() {
		show(touches(""), 1);
		assertRows();
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		hear(Touch.UP, 0, Touch.GOES, 100 * MS, 3, 1);
		frame();
		assertRows(2, 3, 1, 0, 3, 3, 3, .1f);
		frame();
		assertRows();
	}

	@Test
	public void theMovesGoFirstAndTheNewestStay() {
		show(touches(""), 1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 0, 0);
		for (int i = 1; i <= 4; ++i) {
			hear(2, 0, Touch.THERE, i * MS, i, 0);
		}
		hear(Touch.UP, 0, Touch.GOES, 5 * MS, 4, 0);
		frame();
		var rows = drawn("fingers[0]");
		assertEquals(4, (int) drawn("fingersCount")[0]);
		// comes, the two newest moves, goes: the times add up to 5 ms
		assertEquals(1, rows[2], 0);
		assertEquals(3, rows[14], 0);
		assertEquals(.005f, rows[3] + rows[7] + rows[11] + rows[15], 1e-6f);
	}

	@Test
	public void aMoveThatChangesNothingAskedIsLeftOut() {
		show(touches(" axes=x,y"), 1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		frame();
		hear(2, 0, Touch.THERE, MS, 2, 1);
		frame();
		assertRows();
	}

	@Test
	public void axesArePutInXAndY() {
		show(touches(" axes=pressure,tilt"), 1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 4, 2);
		frame();
		assertRows(.5f, .5f, 1, 0);
	}

	@Test
	public void aCancelTakesTheFingersAway() {
		show(touches(""), 1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		engine.pointer(new Touch(Touch.CANCEL, new float[0], 0, null,
				List.of()));
		frame();
		var rows = drawn("fingers[0]");
		assertEquals(2, (int) drawn("fingersCount")[0]);
		assertEquals(0, rows[6] % 4, 0);
	}

	@Test
	public void aPauseWithoutATouchSaysNothing() {
		show(touches(""), 1);
		hear(Touch.DOWN, 1, Touch.COMES, 0, 2, 1);
		frame();
		engine.setPaused(true);
		frame();
		engine.setPaused(false);
		frame();
		assertRows();
	}

	@Test
	public void afterATouchInAPauseTheFingersAreSaidAnew() {
		show(touches(""), 1);
		hear(Touch.DOWN, 1, Touch.COMES, 0, 2, 1);
		frame();
		engine.setPaused(true);
		hear(Touch.UP, 1, Touch.GOES, MS, 2, 1);
		engine.setPaused(false);
		frame();
		// The ten are gone, and the newest four of them fit.
		var rows = drawn("fingers[0]");
		assertEquals(4, (int) drawn("fingersCount")[0]);
		assertEquals(4 * 9, rows[14], 0);
		assertEquals(0, rows[12], 0);
	}

	@Test
	public void aTouchHeardBeforeTheFirstFrameIsAFingerThatIsThere() {
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		show(touches(""), 1);
		assertRows(2, 3, 2, 0);
	}

	@Test
	public void aSensorListsWhatCameSince() {
		phone = new Phone();
		engine = engine();
		show(sensor("android.sensor.gyroscope", "spin[4]"), 1);
		assertEquals(0, drawn("spinCount")[0], 0);
		var gyroscope = (Phone) phone;
		gyroscope.tell(1000 * MS, 1, 2, 3);
		gyroscope.tell(1005 * MS, 4, 5);
		frame();
		assertEquals(2, drawn("spinCount")[0], 0);
		assertArrayEquals(new float[]{1, 2, 3, 0, 4, 5, 0, .005f},
				java.util.Arrays.copyOf(drawn("spin[0]"), 8), 1e-6f);
		gyroscope.tell(1010 * MS, 6, 6, 6);
		frame();
		assertArrayEquals(new float[]{6, 6, 6, .005f},
				java.util.Arrays.copyOf(drawn("spin[0]"), 4), 1e-6f);
	}

	@Test
	public void theNewestOfASensorStays() {
		phone = new Phone();
		engine = engine();
		show(sensor("android.sensor.gyroscope", "spin"), 1);
		((Phone) phone).tell(MS, 1, 2, 3);
		frames(2);
		assertEquals(1, drawn("spinCount")[0], 0);
		assertArrayEquals(new float[]{1, 2, 3, 0}, drawn("spin"), 0);
	}

	@Test
	public void aSensorTheDeviceLacksCountsMinusOne() {
		phone = new Phone();
		engine = engine();
		show(sensor("android.sensor.hinge_angle", "spin[4]"), 1);
		assertEquals(-1, drawn("spinCount")[0], 0);
		var fake = new FakeEngine(new FakeGlDevice(),
				sensor("android.sensor.hinge_angle", "spin[4]"),
				TargetFormats.of(3, ""), List.of(), host());
		assertEquals(List.of("main.frag:1 No sensor " +
				"android.sensor.hinge_angle here: spinCount is -1"),
				fake.sources.withWarnings(List.of()).stream()
						.map(d -> d.file() + ":" + d.line() + " " +
								d.message()).toList());
	}
}
