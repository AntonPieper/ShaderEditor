package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.opengl.GLSurfaceView;
import android.os.Looper;
import android.os.SystemClock;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.time.Duration;

import de.markusfisch.android.shadereditor.receiver.LowPower;

// How many pictures a wallpaper asks for to save power, and else, on a
// screen with a frame each 16 ms whose clock the test turns.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ShaderViewSavingTest {
	private static final Duration FRAME = Duration.ofMillis(16);

	private int asked;
	private ShaderView view;

	@Before
	public void start() {
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(FRAME);
		view = new ShaderView(RuntimeEnvironment.getApplication()) {
			@Override
			public void requestRender() {
				++asked;
			}

			@Override
			long now() {
				return SystemClock.uptimeMillis() * 1000000;
			}
		};
	}

	@After
	public void end() {
		view.onPause();
	}

	@Test
	public void picturesInAMinute() {
		// The file's fps=, those of a minute, and those to save power.
		int[][] table = {{30, 1800, 1200}, {24, 1440, 1200},
				{12, 720, 720}};
		for (int[] row : table) {
			file(row[0], false);
			assertEquals(row[0] + " a second", row[1], in(60), 3);
			save(true);
			assertEquals(row[0] + " saving", row[2], in(60), 3);
			save(false);
			assertEquals(row[0] + " again", row[1] / 6, in(10), 3);
		}
	}

	@Test
	public void withoutALimitTheScreenAsksAgainAfterwards() {
		assertEquals(GLSurfaceView.RENDERMODE_CONTINUOUSLY,
				view.getRenderMode());
		save(true);
		assertEquals(GLSurfaceView.RENDERMODE_WHEN_DIRTY,
				view.getRenderMode());
		assertEquals(1200, in(60), 3);
		save(false);
		assertEquals(GLSurfaceView.RENDERMODE_CONTINUOUSLY,
				view.getRenderMode());
		assertEquals(0, in(1));
	}

	// It costs nothing while it rests, and follows each step of a swipe.
	@Test
	public void whatRestsIsDrawnAsEver() {
		save(true);
		file(0, true);
		in(1);
		assertEquals(0, in(60));
		for (int i = 0; i < 60; ++i) {
			ReflectionHelpers.callInstanceMethod(ShaderView.class, view,
					"drawOnChange");
			shadowOf(Looper.getMainLooper()).idleFor(FRAME);
		}
		assertEquals(60, asked);
	}

	private void file(int fps, boolean rests) {
		ReflectionHelpers.callInstanceMethod(ShaderView.class, view,
				"setPace", ClassParameter.from(int.class, 0),
				ClassParameter.from(int.class, fps),
				ClassParameter.from(boolean.class, rests));
	}

	private void save(boolean saves) {
		view.setMostFrames(LowPower.mostFrames(saves, 0));
	}

	private int in(int seconds) {
		asked = 0;
		for (int i = 0; i < seconds * 1000 / 16; ++i) {
			shadowOf(Looper.getMainLooper()).idleFor(FRAME);
		}
		int drawn = asked;
		asked = 0;
		return drawn;
	}
}
