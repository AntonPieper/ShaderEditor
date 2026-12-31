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
import de.markusfisch.android.shadereditor.project.ListWords;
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
			return type.equals("gyroscopeReadings")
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
		return prepare("main.frag", lines("#pragma se input touchEvents" +
						(options.isEmpty() ? " axes=x,y" : options),
				"uniform vec4 fingers[4];", "uniform int fingersCount;",
				"void main() { gl_FragColor = fingers[0] + " +
						"float(fingersCount); }"));
	}

	private static Preparation sensor(String name, String shape) {
		String count = ListWords.countOf(name);
		return prepare("main.frag", lines("uniform vec4 " + name + shape + ";",
				"uniform int " + count + ";",
				"void main() { gl_FragColor = " + name + "[0] + float(" +
						count + "); }"));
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
	public void tapsReadLongAgoTakeNoRoomFromTheMoves() {
		show(touches(""), 1);
		for (int i = 0; i < 200; ++i) {
			hear(Touch.DOWN, 0, Touch.COMES, i * MS, 2, 1);
			hear(Touch.UP, 0, Touch.GOES, i * MS, 2, 1);
			frame();
		}
		hear(Touch.DOWN, 0, Touch.COMES, 300 * MS, 0, 0);
		for (int i = 1; i <= 3; ++i) {
			hear(2, 0, Touch.THERE, (300 + i) * MS, i, 0);
		}
		frame();
		assertEquals(4, (int) drawn("fingersCount")[0]);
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
		show(sensor("gyroscopeReadings", "[4]"), 1);
		assertEquals(0, drawn("gyroscopeReadingCount")[0], 0);
		var gyroscope = (Phone) phone;
		gyroscope.tell(1000 * MS, 1, 2, 3);
		gyroscope.tell(1005 * MS, 4, 5);
		frame();
		assertEquals(2, drawn("gyroscopeReadingCount")[0], 0);
		assertArrayEquals(new float[]{1, 2, 3, 0, 4, 5, 0, .005f},
				java.util.Arrays.copyOf(drawn("gyroscopeReadings[0]"), 8), 1e-6f);
		gyroscope.tell(1010 * MS, 6, 6, 6);
		frame();
		assertArrayEquals(new float[]{6, 6, 6, .005f},
				java.util.Arrays.copyOf(drawn("gyroscopeReadings[0]"), 4), 1e-6f);
	}

	private static Preparation byName(String shape) {
		return prepare("main.frag", lines("uniform vec4 touchEvents" + shape +
						";", "uniform int touchEventCount;", "uniform vec3 gyroscope;",
				"void main() { gl_FragColor = touchEvents[0] + " +
						"float(touchEventCount) + vec4(gyroscope, 0.0); }"));
	}

	private float[] listed(int rows) {
		return java.util.Arrays.copyOf(drawn("touchEvents[0]"), rows * 4);
	}

	@Test
	public void theRowAfterTheLastEndsTheList() {
		show(byName("[4]"), 1);
		assertEquals(0, drawn("touchEventCount")[0], 0);
		assertEquals(-1, listed(1)[3], 0);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		frame();
		assertEquals(1, drawn("touchEventCount")[0], 0);
		assertArrayEquals(new float[]{2, 3, 1, 0, 0, 0, 0, -1}, listed(2),
				1e-4f);
		// None came since, though the rows before it are still there.
		frame();
		assertEquals(-1, listed(1)[3], 0);
	}

	@Test
	public void aFullListHasNoRowForItsEnd() {
		show(byName("[1]"), 1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		frame();
		assertEquals(1, drawn("touchEventCount")[0], 0);
		assertEquals(0, listed(1)[3], 0);
	}

	@Test
	public void aSensorTheDeviceLacksCountsMinusOne() {
		phone = new Phone();
		engine = engine();
		show(sensor("lightReadings", "[4]"), 1);
		assertEquals(-1, drawn("lightReadingCount")[0], 0);
		assertEquals(-1, drawn("lightReadings[0]")[3], 0);
		var fake = new FakeEngine(new FakeGlDevice(),
				sensor("lightReadings", "[4]"),
				TargetFormats.of(3, ""), List.of(), host());
		assertEquals(List.of("main.frag:1 No sensor " +
				"lightReadings here: lightReadingCount is -1"),
				fake.sources.withWarnings(List.of()).stream()
						.map(d -> d.file() + ":" + d.line() + " " +
								d.message()).toList());
	}

	// A file of its own that lists the touches, shown by main.
	private static Preparation two(String options) {
		return prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "#pragma se input touchEvents axes=x,y",
						"uniform vec4 fingers[32];",
						"uniform int fingersCount;",
						"void main() { gl_FragColor = fingers[0] + " +
								"texture2D(sim, vec2(0.0)) " +
								"+ float(fingersCount); }"),
				"sim.frag", lines("#pragma se pass " + options,
						"#pragma se input touchEvents axes=x,y", "uniform vec4 others[32];",
						"uniform int othersCount;",
						"void main() { gl_FragColor = others[0] + " +
								"float(othersCount); }"));
	}

	private List<Integer> counts(String name, int from) {
		return device.draws.subList(from, device.draws.size()).stream()
				.filter(d -> d.uniforms().containsKey(name))
				.map(d -> (int) d.uniforms().get(name)[0]).toList();
	}

	@Test
	public void eachFileListsWhatCameSinceItWasDrawn() {
		show(two("fps=1"), 1);
		int from = device.draws.size();
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		frames(2);
		hear(Touch.UP, 0, Touch.GOES, MS, 2, 1);
		frames(2);
		assertEquals(List.of(1, 0, 1, 0), counts("fingersCount", from));
		assertEquals(List.of(2), counts("othersCount", from));
	}

	@Test
	public void onlyTheFirstRunOfStepsGetsTheRows() {
		show(two("steps=3"), 1);
		int from = device.draws.size();
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		frame();
		assertEquals(List.of(1, 0, 0), counts("othersCount", from));
	}

	@Test
	public void afterComingBackEveryFingerIsSaidAnew() {
		// sim.frag reads its own last frame, so it may remember a finger
		var past = prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;",
						"void main() { gl_FragColor = texture2D(sim, vec2(0.0)); }"),
				"sim.frag", lines("#pragma se input self frame=previous",
						"uniform sampler2D self;", "#pragma se input touchEvents axes=x,y",
						"uniform vec4 others[32];", "uniform int othersCount;",
						"void main() { gl_FragColor = others[0] + " +
								"texture2D(self, vec2(0.0)) + " +
								"float(othersCount); }"));
		show(past, 1);
		hear(Touch.DOWN, 3, Touch.COMES, 0, 2, 1);
		frame();
		pause();
		int from = device.draws.size();
		resume();
		var rows = drawn("others[0]");
		// ten gone but for the one that is down, and then that one
		int count = counts("othersCount", from).get(0);
		assertEquals(10, count);
		assertEquals(4 * 3 + 2, rows[(count - 1) * 4 + 2], 0);
		for (int i = 0; i < count - 1; ++i) {
			assertEquals(0, rows[i * 4 + 2] % 4, 0);
		}
	}

	@Test
	public void anEleventhFingerIsNotListed() {
		show(touches(""), 1);
		hear(Touch.DOWN, 10, Touch.COMES, 0, 2, 1);
		frame();
		assertRows();
	}

	// The numbers of the fingers and what they do, of the last draw.
	private List<Integer> tags(String list) {
		int count = (int) drawn(ListWords.countOf(list))[0];
		var tags = new java.util.ArrayList<Integer>();
		for (int i = 0; i < count; ++i) {
			tags.add((int) drawn(list + "[0]")[i * 4 + 2]);
		}
		return tags;
	}

	@Test
	public void aSlowFileLosesNoTapAfterAPause() {
		show(two("fps=1"), 1);
		frames(4);
		engine.setPaused(true);
		frame();
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		hear(Touch.UP, 0, Touch.GOES, MS, 2, 1);
		engine.setPaused(false);
		int from = device.draws.size();
		frame();
		hear(Touch.DOWN, 0, Touch.COMES, 2 * MS, 2, 1);
		hear(Touch.UP, 0, Touch.GOES, 3 * MS, 2, 1);
		frames(4);
		assertEquals(List.of(12), counts("othersCount", from));
		assertEquals(List.of(1, 3), tags("others").subList(10, 12));
	}

	@Test
	public void twoListsOfTheTouchesHaveTheSameRows() {
		show(prepare("main.frag", lines("#pragma se input touchEvents axes=x,y",
				"uniform vec4 fingers[8];", "uniform int fingersCount;",
				"#pragma se input touchEvents axes=pressure,tilt",
				"uniform vec4 pen[8];", "uniform int penCount;",
				"void main() { gl_FragColor = fingers[0] + pen[0] + " +
						"float(fingersCount + penCount); }")), 1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		// Harder at the same place.
		var harder = place(0, Touch.THERE, MS, 2, 1);
		harder.values()[Touch.AXES.indexOf("pressure")] = 1;
		engine.pointer(new Touch(2, new float[]{2, 1, 1}, 1, null,
				List.of(harder)));
		frame();
		assertEquals(List.of(1, 2), tags("fingers"));
		assertEquals(List.of(1, 2), tags("pen"));
		assertEquals(1f, drawn("pen[0]")[4], 0);
	}

	@Test
	public void aCountAloneIsTheWholeCount() {
		show(prepare("main.frag", lines("#pragma se input touchEvents axes=x,y",
				"uniform vec4 fingers[8];", "uniform int fingersCount;",
				"void main() { gl_FragColor = vec4(float(fingersCount)); }")),
				1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		hear(Touch.UP, 0, Touch.GOES, MS, 2, 1);
		frame();
		assertEquals(2, drawn("fingersCount")[0], 0);
	}

	@Test
	public void aCountOfAnotherTypeIsSaid() {
		var fake = new FakeEngine(new FakeGlDevice(), prepare("main.frag",
				lines("#pragma se input touchEvents axes=x,y", "uniform vec4 fingers[8];",
						"uniform float fingersCount;",
						"void main() { gl_FragColor = fingers[0] * " +
								"fingersCount; }")),
				TargetFormats.of(3, ""), List.of(), host());
		assertEquals(3, fake.runtime.passes().get(0).warnings.get(0).line());
	}

	@Test
	public void levelsGetTheRowsOnceAlsoInTheFirstFrame() {
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		show(two("levels=2"), 1);
		assertEquals(List.of(1, 0), counts("othersCount", 0));
	}

	@Test
	public void aPausedPictureDrawnAgainHasTheRowsOfEachRun() {
		show(two("steps=2"), 1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		frame();
		engine.setPaused(true);
		frame();
		int from = device.draws.size();
		engine.applyTuning();
		frame();
		assertEquals(List.of(1, 0), counts("othersCount", from));
	}

	// What came since is looked at in every frame, to know whether the file
	// rests, and taken by none in which it is not drawn.
	@Test
	public void aSlowFileDrawnAgainInAPauseHasTheRowsItWasDrawnWith() {
		device.samples = 0;
		show(prepare("main.frag", lines("#version 300 es",
						"#pragma se input \"sim.frag\"",
						"uniform highp sampler2D sim;", "out highp vec4 color;",
						"void main() {}"),
				"sim.frag", lines("#version 300 es", "#pragma se pass fps=1",
						"#pragma se input self frame=previous",
						"uniform highp sampler2D own;",
						"#pragma se input touchEvents axes=x,y",
						"uniform highp vec4 others[8];",
						"uniform highp int othersCount;",
						"out highp vec4 color;", "void main() {}")), 1);
		hear(Touch.DOWN, 0, Touch.COMES, 0, 2, 1);
		frames(4);
		assertEquals(1, drawn("othersCount")[0], 0);
		hear(Touch.UP, 0, Touch.GOES, MS, 3, 1);
		hear(Touch.DOWN, 0, Touch.COMES, 2 * MS, 3, 1);
		frame();
		engine.setPaused(true);
		frame();
		int from = device.draws.size();
		engine.applyTuning();
		frame();
		assertEquals(List.of(1), counts("othersCount", from));
		engine.setPaused(false);
		from = device.draws.size();
		frames(4);
		assertEquals("none is lost", List.of(2), counts("othersCount", from));
	}

	@Test
	public void whatChangedInAPauseIsSaidAfterIt() {
		phone = new Phone();
		((Phone) phone).continuous = false;
		engine = engine();
		show(sensor("gyroscopeReadings", "[4]"), 1);
		((Phone) phone).tell(MS, 1);
		frame();
		engine.setPaused(true);
		frame();
		((Phone) phone).tell(2 * MS, 2);
		((Phone) phone).tell(3 * MS, 3);
		engine.setPaused(false);
		frame();
		assertEquals(1, drawn("gyroscopeReadingCount")[0], 0);
		assertArrayEquals(new float[]{3, 0, 0, 0},
				java.util.Arrays.copyOf(drawn("gyroscopeReadings[0]"), 4), 0);
	}

	@Test
	public void aSensorThatNeverStopsBeginsAfterAPause() {
		phone = new Phone();
		engine = engine();
		show(sensor("gyroscopeReadings", "[4]"), 1);
		var gyroscope = (Phone) phone;
		gyroscope.tell(MS, 1);
		frame();
		engine.setPaused(true);
		frame();
		gyroscope.tell(1000 * MS, 2);
		engine.setPaused(false);
		frame();
		assertEquals(0, drawn("gyroscopeReadingCount")[0], 0);
		gyroscope.tell(2000 * MS, 3);
		gyroscope.tell(2005 * MS, 4);
		frame();
		assertArrayEquals(new float[]{3, 0, 0, 0, 4, 0, 0, .005f},
				java.util.Arrays.copyOf(drawn("gyroscopeReadings[0]"), 8), 1e-6f);
	}

	@Test
	public void aTurnIsSaidByTheHalfWithAScalarThatIsNotNegative() {
		var heard = new java.util.ArrayList<float[]>();
		var listener = new de.markusfisch.android.shadereditor.hardware
				.AnySensorListener(new FakeSensors(),
				Sensor.TYPE_ROTATION_VECTOR, (v, nanos) -> heard.add(v));
		listener.onSensorChanged(SensorEvents.of(1, .6f, 0, 0, -.8f));
		listener.onSensorChanged(SensorEvents.of(2, .6f, 0, 0, .8f));
		assertEquals(-.6f, heard.get(0)[0], 0);
		assertEquals(.6f, heard.get(1)[0], 0);
	}
}
