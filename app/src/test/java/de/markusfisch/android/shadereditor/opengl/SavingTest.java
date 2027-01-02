package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// How many pictures a wallpaper draws to save power, and else: a view and its
// engine on a fake GPU that takes cost ms for a picture, and a screen whose
// clock the test turns.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class SavingTest {
	private final FakeGlDevice gpu = new FakeGlDevice();
	private ShaderView view;
	private ShaderEngine engine;
	private boolean asked;
	private int cost;
	private long busyUntil;
	// Of a frame of the screen, whole ms, so 60 Hz are 62.5 here.
	private int frame;
	// Between two pictures, in ms.
	private long longest;
	private long last;

	@Before
	public void start() {
		ShadowChoreographer.setPaused(true);
		screen(60);
		view = new ShaderView(RuntimeEnvironment.getApplication()) {
			@Override
			public void requestRender() {
				asked = true;
			}

			@Override
			protected long now() {
				return clock();
			}
		};
		Object host = ReflectionHelpers.getField(view, "host");
		engine = new ShaderEngine((EngineHost) Proxy.newProxyInstance(
				EngineHost.class.getClassLoader(),
				new Class<?>[]{EngineHost.class}, (proxy, method, args) -> {
			if (method.getName().equals("nanoTime")) {
				return clock();
			}
			try {
				method.setAccessible(true);
				return method.invoke(host, args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
		}), gpu);
		ReflectionHelpers.setField(view, "engine", engine);
		ReflectionHelpers.callInstanceMethod(view, "connect");
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	@After
	public void end() {
		view.onPause();
		Screens.shadersArePrepared();
	}

	@Test
	public void picturesInAMinute() {
		// The screen's Hz, the file's fps=, what a picture costs in ms; the
		// pictures of a minute in full, and those to save power.
		int[][] table = {
				{60, 0, 0, 3750, 1200}, {120, 0, 0, 7500, 2400},
				{90, 0, 0, 5454, 1800},
				// For their cost: 30, 15, 7, 5 and 1 a second.
				{60, 0, 32, 1875, 600}, {60, 0, 64, 937, 300},
				{60, 0, 144, 416, 300}, {60, 0, 208, 288, 288},
				{60, 0, 1008, 59, 59},
				// For their own limit.
				{60, 30, 0, 1800, 600}, {60, 15, 0, 900, 300},
				{60, 7, 0, 420, 300}, {60, 5, 0, 300, 300},
				{60, 1, 0, 60, 60}, {120, 30, 0, 1800, 600}};
		for (int[] row : table) {
			String name = row[0] + " Hz, fps=" + row[1] + ", " + row[2] +
					" ms";
			screen(row[0]);
			cost = row[2];
			show(row[1], 0);
			in(3);
			assertEquals(name, row[3], in(60), row[3] * .01 + 1);
			save(true);
			in(3);
			assertEquals(name + " saving", row[4], in(60),
					row[4] * .01 + 1);
			save(false);
			assertEquals(name + " again", row[3] / 6., in(10),
					row[3] * .01 + 1);
		}
	}

	// It costs nothing while it rests, and follows each step of a swipe.
	@Test
	public void whatRestsIsDrawnAsEver() {
		view.setPlan(prepare("main.frag", lines("uniform vec2 touch;",
				"void main() { gl_FragColor = touch.xyxy; }")), 1f,
				ShaderView.ONE_PICTURE, 0L);
		view.setReached(60);
		save(true);
		in(1);
		assertEquals(0, in(60));
		int drawn = 0;
		for (int i = 0; i < 60; ++i) {
			engine.pointer(new Touch(i == 0 ? Touch.DOWN : 0,
					new float[]{2f, 1f, 1f}, 1));
			drawn += frame();
		}
		assertEquals(60, drawn, 1);
	}

	// The third is of what the screen shows, until it misses that.
	@Test
	public void unknownItSavesFromTheFirstPicture() {
		save(true);
		show(0, 0);
		assertEquals(40, in(2), 2);
		cost = 64;
		in(12);
		assertEquals(50, in(10), 1);
		// Known, it does not have to miss first.
		show(0, 15);
		in(1);
		assertEquals(50, in(10), 1);
	}

	// A start, or the picker that closes over it.
	@Test
	public void aSlowStartIsNotWhatItReaches() {
		save(true);
		cost = 64;
		show(0, 0);
		in(3);
		cost = 0;
		for (int i = 0; i < 3; ++i) {
			view.onPause();
			view.onResume();
			in(1);
			assertEquals(200, in(10), 2);
			save(false);
			in(5);
			save(true);
		}
	}

	@Test
	public void quickerThanItRanBeforeItCountsAsThat() {
		show(0, 15);
		in(10);
		save(true);
		in(1);
		assertEquals(200, in(10), 2);
		save(false);
		cost = 64;
		in(10);
		cost = 0;
		save(true);
		in(1);
		assertEquals(200, in(10), 2);
	}

	@Test
	public void theRateOfTheOneBeforeIsNotTheNewOnes() {
		show(0, 15);
		in(1);
		int before = engine.requested();
		ShaderEngine.Pacer pacer = ReflectionHelpers.getField(engine,
				"pacer");
		// On its way as another is set, and while that is made.
		pacer.onSteady(60, 0, before);
		show(0, 15);
		pacer.onSteady(60, 0, before);
		// They arrive, too soon for a rate of its own.
		in(1);
		save(true);
		in(1);
		assertEquals(50, in(10), 1);
		// Nor what a file ran is that of a shader of the database.
		view.setShader("void main() {}", 1f);
		assertEquals(20, ReflectionHelpers.<Integer>callInstanceMethod(
				ShaderView.class, view, "limit").intValue());
	}

	// Whatever it misses while it saves: known, a third stays a third.
	@Test
	public void aKnownRateIsNotLoweredWhileItSaves() {
		save(true);
		show(0, 60);
		in(3);
		for (int i = 0; i < 3; ++i) {
			stall(300);
			assertEquals(200, in(10), 2);
			in(120);
		}
		// 9 a second are all it can do for a while.
		cost = 112;
		assertEquals(89, in(10), 2);
		in(60);
		cost = 10;
		in(1);
		assertEquals(200, in(10), 2);
	}

	@Test
	public void stallsDoNotLowerAnUnknownRate() {
		save(true);
		show(0, 0);
		// Before its first rate, as a slow compile.
		in(1);
		stall(3000);
		assertEquals(200, in(10), 2);
		for (int i = 0; i < 6; ++i) {
			stall(300);
			assertEquals(200, in(10), 2);
			in(120);
		}
		// Some in a row, as a screen recording starts.
		for (int i = 0; i < 4; ++i) {
			stall(500);
			in(2);
		}
		in(1);
		assertEquals(200, in(10), 2);
	}

	// Once, by what it came to at 20, and not again by what that led to.
	@Test
	public void aLastingMissLowersAnUnknownRateOnce() {
		screen(120);
		save(true);
		show(0, 0);
		// 30 a second of the 40 asked for.
		cost = 32;
		in(13);
		assertEquals(100, in(10), 4);
		for (int i = 0; i < 20; ++i) {
			stall(600);
			in(1);
		}
		assertEquals(100, in(10), 4);
		// 12 a second end at 5.
		screen(60);
		cost = 80;
		show(0, 0);
		in(13);
		assertEquals(50, in(10), 1);
		in(60);
		assertEquals(50, in(10), 1);
		// A short time at the charger, too short to tell a rate.
		cost = 10;
		save(false);
		save(true);
		in(1);
		assertEquals(200, in(10), 2);
	}

	@Test
	public void theTimeOutOfSightIsInNoRate() {
		// Before its rate is known, and while it saves.
		show(0, 0);
		in(1);
		away();
		frame();
		frame();
		save(true);
		in(1);
		assertEquals(200, in(10), 2);
		show(0, 0);
		for (int i = 0; i < 8; ++i) {
			in(1);
			away();
		}
		in(1);
		assertEquals(200, in(10), 2);
	}

	// As the home screen comes up again.
	@Test
	public void aStallAsItComesBackIntoSightDoesNotSlowItDown() {
		save(true);
		for (int known = 0; known <= 60; known += 60) {
			show(0, known);
			in(3);
			away();
			in(1);
			stall(300);
			in(2);
			assertEquals(200, in(10), 2);
		}
	}

	// Measured to save power, told after the charger came.
	@Test
	public void aRateOfAnotherLimitIsNotItsOwn() {
		save(true);
		show(0, 0);
		in(1);
		ShaderEngine.Pacer pacer = ReflectionHelpers.getField(engine,
				"pacer");
		pacer.onSteady(20, 20, engine.requested());
		save(false);
		in(1);
		save(true);
		in(1);
		assertEquals(200, in(10), 2);
	}

	// As one goes from 120 to 60 Hz while nobody touches it.
	@Test
	public void itFollowsTheScreensOwnRate() {
		screen(120);
		save(true);
		show(0, 120);
		in(1);
		assertEquals(400, in(10), 4);
		for (int i = 0; i < 5; ++i) {
			screen(60);
			in(1);
			assertEquals(60, in(3), 2);
			screen(120);
			in(1);
			assertEquals(120, in(3), 3);
		}
		// Lower only as so little is drawn: no miss.
		screen(30);
		in(5);
		assertEquals(45, in(3), 2);
		screen(120);
		in(1);
		assertEquals(120, in(3), 3);
	}

	@Test
	public void itNeitherJumpsNorIsBuiltAnewAsTheChargerComesAndGoes() {
		show(0, 60);
		in(3);
		int programs = gpu.programs.size();
		assertTrue(programs > 0);
		float time = last("time");
		long from = clock();
		for (int i = 0; i < 3; ++i) {
			longest = 0;
			save(true);
			assertEquals(60, in(3), 2);
			assertEquals(.05f, last("timeDelta"), .017f);
			save(false);
			assertEquals(187, in(3), 2);
			assertTrue("stood for " + longest, longest <= 64);
		}
		assertEquals((clock() - from) / 1e9f, last("time") - time, .02f);
		assertEquals(programs, gpu.programs.size());
	}

	private void show(int fps, float before) {
		view.setReached(before);
		view.setPlan(prepare("main.frag", lines(
				fps > 0 ? "#pragma se pass fps=" + fps : "",
				"uniform float time;", "uniform float timeDelta;",
				"void main() { gl_FragColor = vec4(time * timeDelta); }",
				// Another text, else it goes on.
				"// " + clock())), 1f, ShaderView.ONE_PICTURE, 0L);
	}

	// The process stands still, or a picture takes that long.
	private void stall(int millis) {
		busyUntil = SystemClock.uptimeMillis() + millis;
		while (SystemClock.uptimeMillis() < busyUntil) {
			frame();
		}
	}

	private void away() {
		view.onPause();
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1));
		view.onResume();
	}

	private void save(boolean saves) {
		view.setSaves(saves);
	}

	private void screen(int hertz) {
		frame = 1000 / hertz;
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(frame));
		// As Robolectric's setSupportedModes(), which leaves the one that runs.
		Object displays = ReflectionHelpers.callStaticMethod(
				ReflectionHelpers.loadClass(getClass().getClassLoader(),
						"android.hardware.display.DisplayManagerGlobal"),
				"getInstance");
		Object info = ReflectionHelpers.callInstanceMethod(displays,
				"getDisplayInfo", ClassParameter.from(int.class, 0));
		ReflectionHelpers.setField(info, "supportedModes",
				new Display.Mode[]{ReflectionHelpers.callConstructor(
						Display.Mode.class, ClassParameter.from(int.class, 0),
						ClassParameter.from(int.class, 1080),
						ClassParameter.from(int.class, 2340),
						ClassParameter.from(float.class, hertz))});
		ReflectionHelpers.callInstanceMethod(Shadow.extract(displays),
				"changeDisplay", ClassParameter.from(int.class, 0),
				ClassParameter.from(info.getClass(), info));
		shadowOf(Looper.getMainLooper()).idle();
	}

	private float last(String uniform) {
		return gpu.draws.get(gpu.draws.size() - 1).uniforms()
				.get(uniform)[0];
	}

	private static long clock() {
		return SystemClock.uptimeMillis() * 1000000;
	}

	private int in(int seconds) {
		int drawn = 0;
		for (long end = clock() + seconds * 1000000000L; clock() < end; ) {
			drawn += frame();
		}
		return drawn;
	}

	// A frame of the screen: 1 where a picture was drawn in it.
	private int frame() {
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(frame));
		long now = SystemClock.uptimeMillis();
		boolean runs = view.getRenderMode() ==
				ShaderView.RENDERMODE_CONTINUOUSLY;
		if (!asked && !runs || now < busyUntil) {
			return 0;
		}
		asked = false;
		busyUntil = now + cost;
		longest = Math.max(longest, last > 0 ? now - last : 0);
		last = now;
		// Only the last is looked at.
		while (gpu.draws.size() > 100) {
			gpu.draws.remove(0);
		}
		engine.drawFrame();
		return 1;
	}
}
