package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.SensorRegistry;

// The frame loop itself, with a host and a GL device that are not there.
public class ShaderEngineTest {
	private static final long SECOND = 1000000000L;
	private static final String TIME = lines(
			"uniform float time;",
			"void main() { gl_FragColor = vec4(time); }");
	private static final String TOUCH = lines(
			"uniform vec2 touch;",
			"void main() { gl_FragColor = touch.xyxy; }");
	private static final String DAYTIME = lines(
			"uniform vec3 daytime;",
			"void main() { gl_FragColor = daytime.xyzz; }");
	private static final String GRAVITY = lines(
			"uniform vec3 gravity;",
			"void main() { gl_FragColor = gravity.xyzz; }");

	// What the engine asked of the sensors, and when frames are due.
	private final List<String> sensors = new ArrayList<>();
	private final List<Long> due = new ArrayList<>();
	private final FakeGlDevice device = new FakeGlDevice();
	private final ShaderEngine engine = new ShaderEngine(new Host(), device);
	private long now = 5 * SECOND;
	private boolean rests;

	@Before
	public void show() {
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
				ShaderEngineTest.this.rests = rests;
			}

			@Override
			public void onFrameDue(long at) {
				due.add(at);
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	@Test
	public void timeIsTheHostsClock() {
		run(TIME);
		now += SECOND / 4;
		engine.drawFrame();
		assertEquals(.25f, last("time")[0], 0f);
		engine.restart();
		engine.drawFrame();
		assertEquals(0f, last("time")[0], 0f);
		assertEquals(false, rests);
	}

	@Test
	public void aPictureThatRestsIsDueWhenAFingerMoves() {
		run(TOUCH);
		engine.drawFrame();
		assertEquals(true, rests);
		// Once more to settle, then nothing is due.
		assertEquals(List.of(now, Change.NEVER), due);
		now += SECOND;
		engine.pointer(new Touch(Touch.DOWN, new float[]{2f, 1f, 1f}, 1));
		assertEquals(now, (long) due.get(2));
		engine.drawFrame();
		assertEquals(2f, last("touch")[0], 0f);
		assertEquals(3f, last("touch")[1], 0f);
		// It does not read the offset.
		int before = due.size();
		engine.offset(1f, 0f);
		assertEquals(before, due.size());
	}

	@Test
	public void aClockIsDueWhenTheSecondTurns() {
		run(DAYTIME);
		engine.drawFrame();
		assertEquals(now + SECOND * 3 / 4, (long) due.get(1));
	}

	@Test
	public void theSensorsRunWithWhatReadsThem() {
		run(TIME);
		assertEquals(List.of(), sensors);
		run(GRAVITY);
		assertEquals(List.of("on"), sensors);
		engine.drawFrame();
		assertEquals(List.of("on"), sensors);
		// Away and back.
		engine.onContextLost();
		assertEquals(List.of("on", "off"), sensors);
		engine.onContextCreated(3);
		engine.drawFrame();
		assertEquals(List.of("on", "off", "on"), sensors);
		run(TIME);
		assertEquals(List.of("on", "off", "on", "off"), sensors);
	}

	@Test
	public void theSensorsRestWhileThePictureStands() {
		run(GRAVITY);
		engine.setStands(true);
		engine.drawFrame();
		assertEquals(List.of("on", "off"), sensors);
		engine.drawFrame();
		assertEquals(List.of("on", "off"), sensors);
		engine.setStands(false);
		engine.drawFrame();
		assertEquals(List.of("on", "off", "on"), sensors);
	}

	private void run(@NonNull String text) {
		engine.setPlan(prepare("main.frag", text), 1f, "main.frag", null);
		engine.drawFrame();
	}

	@NonNull
	private float[] last(@NonNull String uniform) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var value = device.draws.get(i).uniforms().get(uniform);
			if (value != null) {
				return value;
			}
		}
		throw new AssertionError(uniform);
	}

	private final class Host implements EngineHost {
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

		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}

		@Override
		public long nanoTime() {
			return now;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return () -> 250;
		}

		// With a gravity sensor only.
		@NonNull
		@Override
		public SensorRegistry sensors() {
			return new SensorRegistry() {
				@Override
				public boolean register(@NonNull SensorEventListener listener,
						int sensorType, int period) {
					return sensorType == Sensor.TYPE_GRAVITY && sensors.add("on");
				}

				@Override
				public void unregister(@NonNull SensorEventListener listener) {
					sensors.add("off");
				}
			};
		}
	}
}
