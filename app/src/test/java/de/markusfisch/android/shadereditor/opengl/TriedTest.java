package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// Another hour and a locked phone, read in place of what is so.
@RunWith(RobolectricTestRunner.class)
public class TriedTest {
	private static final long HOUR = 3600000;
	// 2027-10-31, the day summer time ends in Berlin, 01:59:50 before it.
	private static final long BEFORE = 1824940790000L;

	private final TimeZone zone = TimeZone.getDefault();
	private final FakeGlDevice device = new FakeGlDevice();
	private final ShaderEngine engine = new ShaderEngine(new Host(), device);
	private final List<Long> due = new ArrayList<>();
	private Set<String> reads = Set.of();
	private int requests;
	private long nanos = 5_000_000_000L;
	private long millis = BEFORE;

	@Before
	public void show() {
		TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"));
		device.samples = 0;
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
			}

			@Override
			public void onFrameDue(long at) {
				if (at != Change.NEVER) {
					due.add(at);
				}
			}
		});
		engine.setRenderRequester(() -> ++requests);
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(@NonNull List<ProjectDiagnostic> all) {
			}

			@Override
			public void onTriable(@NonNull Set<String> names) {
				reads = names;
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	@After
	public void restoreTheZone() {
		TimeZone.setDefault(zone);
	}

	private void run(String... uniforms) {
		engine.setPlan(prepare("main.frag", "#version 300 es\n" +
				lines(uniforms) + "\nout highp vec4 color;\nvoid main() {}"),
				1f, "main.frag", null);
		frame(0);
		// It comes to rest.
		frame(0);
		frame(0);
	}

	private void frame(long later) {
		millis += later;
		nanos += later * 1000000L;
		due.clear();
		engine.drawFrame();
	}

	// What the shader read last; the screen's own draws read none of it.
	private float[] uniform(String name) {
		var all = of(name);
		return all.get(all.size() - 1);
	}

	private List<float[]> of(String name) {
		var all = new ArrayList<float[]>();
		for (var draw : device.draws) {
			if (draw.uniforms().containsKey(name)) {
				all.add(draw.uniforms().get(name));
			}
		}
		return all;
	}

	private static Tried hours(long hours) {
		return Tried.of(null, hours * HOUR, false);
	}

	@Test
	public void aPictureOfTheDaytimeAloneIsDrawnAtOnceAndRestsAgain() {
		run("uniform highp vec3 daytime;");
		assertEquals(1f, uniform("daytime")[0], 0f);
		int draws = device.draws.size();
		due.clear();
		engine.tryOut(hours(-1));
		assertEquals("asked for at once", nanos, (long) due.get(0));
		frame(0);
		assertEquals(draws + 1, device.draws.size());
		assertEquals(0f, uniform("daytime")[0], 0f);
		assertEquals(59f, uniform("daytime")[1], 0f);
		frame(0);
		assertEquals("only when the second turns",
				List.of(nanos + 1_000_000_000L), due);
		// It runs on from there.
		frame(10000);
		assertEquals(1f, uniform("daytime")[0], 0f);
		assertEquals(0f, uniform("daytime")[2], 0f);
		engine.tryOut(Tried.NONE);
		frame(0);
		assertEquals(2f, uniform("daytime")[0], 0f);
	}

	// The same answer twice, as with each build, draws nothing.
	@Test
	public void whatIsTriedAlreadyAsksForNoFrame() {
		run("uniform highp vec3 daytime;");
		engine.tryOut(hours(3));
		frame(0);
		frame(0);
		due.clear();
		engine.tryOut(hours(3));
		assertTrue(due.isEmpty());
	}

	@Test
	public void dateAndOffsetAreOfOneMomentAlsoOverTheEndOfSummerTime() {
		run("uniform highp vec4 date;", "uniform int utcOffset;");
		assertEquals(7200f, uniform("utcOffset")[0], 0f);
		engine.tryOut(hours(11));
		frame(0);
		assertEquals(3600f, uniform("utcOffset")[0], 0f);
		assertEquals(11 * 3600 + 59 * 60 + 50, uniform("date")[3], .1f);
		assertEquals(31f, uniform("date")[2], 0f);
		engine.tryOut(hours(-2));
		frame(0);
		assertEquals("over midnight", 30f, uniform("date")[2], 0f);
	}

	@Test
	public void theClockOfThePictureStays() {
		run("uniform highp float time;", "uniform highp vec3 daytime;");
		float before = uniform("time")[0];
		engine.tryOut(hours(5));
		frame(1000);
		assertEquals(before + 1, uniform("time")[0], 1e-3f);
	}

	@Test
	public void lockedIsReadUntilItEnds() {
		run("uniform int screenLocked;");
		assertEquals(0f, uniform("screenLocked")[0], 0f);
		engine.tryOut(Tried.of(null, 0, true));
		frame(0);
		assertEquals(1f, uniform("screenLocked")[0], 0f);
		engine.tryOut(Tried.NONE);
		frame(0);
		assertEquals(0f, uniform("screenLocked")[0], 0f);
	}

	@Test
	public void aPausedPictureShowsItAndStaysPaused() {
		run("uniform highp float time;", "uniform highp vec3 daytime;");
		engine.setPaused(true);
		frame(0);
		float time = uniform("time")[0];
		requests = 0;
		engine.tryOut(hours(5));
		assertTrue(requests > 0);
		frame(1000);
		// Five hours on, one of them twice.
		assertEquals(5f, uniform("daytime")[0], 0f);
		assertEquals(time, uniform("time")[0], 0f);
		int draws = of("daytime").size();
		frame(1000);
		assertEquals("once", draws, of("daytime").size());
	}

	// The wallpaper, the screensaver and the list's pictures each have an
	// engine of their own.
	@Test
	public void anotherEngineHearsNothingOfIt() {
		engine.tryOut(Tried.of(null, 5 * HOUR, true));
		var sources = new UniformSources(new Host());
		var clock = sources.start(SystemSources.Clock.KEY);
		var lock = sources.start(SystemSources.LockScreen.KEY);
		sources.update(0);
		assertEquals(1f, clock.hour, 0f);
		assertFalse(lock.locked());
		sources.stop();
	}

	@Test
	public void whatCanBeTriedIsToldByName() {
		run("uniform highp vec3 daytime;", "uniform int screenLocked;",
				"uniform highp float time;", "uniform float battery;");
		assertEquals(Set.of("daytime", "screenLocked"), reads);
		run("uniform highp float time;");
		assertEquals(Set.of(), reads);
	}

	private final class Host implements EngineHost {
		@NonNull
		@Override
		public Context context() {
			return RuntimeEnvironment.getApplication();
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
			return nanos;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return () -> millis;
		}
	}
}
