package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// A touch from where a stroke is Back reaches the shader and takes the bar
// only once it is clear that it is not Back.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = FullScreenNavigationTest.Root.class)
public class FullScreenEdgeTouchTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private FullScreen fullScreen;
	private ShaderView picture;
	// The finger's place from the left and from the middle.
	private float x = 5;
	private int touched;

	@Test
	public void aBackStrokeLeavesNoTouchAndTheBar() {
		start(false);
		int before = touches();
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		touch(MotionEvent.ACTION_MOVE, 100, 0, 30);
		touch(MotionEvent.ACTION_CANCEL, 200, 0, 40);
		idle();
		assertEquals(before, touches());
		assertTrue(barShown());
	}

	@Test
	public void aTapReachesTheShaderAndTakesTheBar() {
		start(false);
		int before = touches();
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		assertEquals(before, touches());
		assertTrue(barShown());
		touch(MotionEvent.ACTION_UP, 50, 0, 0);
		assertEquals(before + 1, touches());
		assertFalse(barShown());
	}

	@Test
	public void aVerticalSliderGoesOnAtOnce() {
		start(false);
		int before = touches();
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		touch(MotionEvent.ACTION_MOVE, 16, 40, 0);
		assertEquals(before + 1, touches());
		assertFalse(barShown());
	}

	@Test
	public void aFingerThatRestsGoesOnAfterAndroidsTime() {
		start(false);
		int before = touches();
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
		assertEquals(before + 1, touches());
		assertFalse(barShown());
	}

	// Android may still send Back after such a stroke, when it is busy.
	@Test
	public void backAfterASidewaysStrokeEndsFullScreen() {
		start(false);
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		touch(MotionEvent.ACTION_UP, 100, 0, 60);
		assertTrue(barShown());
		fullScreen.back(false);
		assertFalse(fullScreen.isActive());
	}

	@Test
	public void withButtonsNothingIsHeld() {
		start(true);
		int before = touches();
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		assertEquals(before + 1, touches());
	}

	@Test
	public void outsideFullScreenNothingIsHeld() {
		start(false);
		fullScreen.end();
		idle();
		int before = touches();
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		assertEquals(before + 1, touches());
	}

	@Test
	public void buttonsAtTheSideHoldNothing() {
		start(true, true);
		int before = touches();
		x = picture.getWidth() - 5;
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		assertEquals(before + 1, touches());
	}

	@Test
	public void atTheBottomNothingIsHeld() {
		start(false);
		int before = touches();
		touch(MotionEvent.ACTION_DOWN, 0, picture.getHeight() / 2f - 5, 0);
		assertEquals(before + 1, touches());
	}

	// The finger rests, goes sideways just in time, and Android's CANCEL
	// comes some milliseconds after its time.
	@Test
	public void aSlowBackStrokeLeavesNoTouch() {
		start(false);
		int before = touches();
		long down = SystemClock.uptimeMillis();
		send(MotionEvent.ACTION_DOWN, down, down, 0, 0);
		ShadowLooper.idleMainLooper(240, TimeUnit.MILLISECONDS);
		send(MotionEvent.ACTION_MOVE, down, down + 240, 0, 55);
		ShadowLooper.idleMainLooper(15, TimeUnit.MILLISECONDS);
		send(MotionEvent.ACTION_CANCEL, down, down + 255, 0, 55);
		assertEquals(before, touches());
	}

	@Test
	public void aTapThatOnlyTakesTheBarIsNotTouched() {
		start(false);
		fullScreen.setOnTouched(() -> {
		}, () -> ++touched);
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		touch(MotionEvent.ACTION_UP, 50, 0, 0);
		assertFalse(barShown());
		assertEquals(0, touched);
		// With the bar gone the next one is the person's hand.
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		touch(MotionEvent.ACTION_UP, 50, 0, 0);
		assertTrue(touched > 0);
	}

	// A Back that a busy phone sends late.
	@Test
	public void aSidewaysStrokeIsNotTouched() {
		start(false);
		fullScreen.setOnTouched(() -> {
		}, () -> ++touched);
		touch(MotionEvent.ACTION_DOWN, 0, 0, 0);
		touch(MotionEvent.ACTION_UP, 100, 0, 60);
		assertEquals(0, touched);
	}

	private void start(boolean buttons) {
		start(buttons, false);
	}

	private void start(boolean buttons, boolean aside) {
		FullScreenNavigationTest.Root.buttons = buttons;
		FullScreenNavigationTest.Root.aside = aside;
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		fullScreen = ReflectionHelpers.<Frame>getField(
				screen.get(), "frame").fullScreen();
		ShaderEditorApp.preferences.setFullScreenBarCalled();
		fullScreen.end();
		fullScreen.start();
		idle();
		fullScreen.back(false);
		idle();
		assertTrue(barShown());
		picture = screen.get().findViewById(R.id.preview);
		// The strips are at its sides.
		Screens.until("the picture has its size",
				() -> picture.getWidth() > 0);
	}

	private boolean barShown() {
		return screen.get().findViewById(R.id.shader_bar).isShown();
	}

	// How many touches the shader has seen begin.
	private int touches() {
		Object inputs = ReflectionHelpers.getField(
				picture.getEngine(), "inputs");
		return ReflectionHelpers.getField(inputs, "touches");
	}

	// dy and dx from where it went down.
	private void touch(int action, long time, float dy, float dx) {
		send(action, 0, time, dy, dx);
	}

	private void send(int action, long down, long time, float dy, float dx) {
		View view = picture;
		var event = MotionEvent.obtain(down, time, action,
				x + dx, view.getHeight() / 2f + dy, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	private static void idle() {
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
	}
}
