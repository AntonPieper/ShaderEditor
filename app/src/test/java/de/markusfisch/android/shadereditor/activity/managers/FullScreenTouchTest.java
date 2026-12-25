package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.MotionEvent;
import android.view.View;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;

// Which touches in Full screen are the person's hand in the shader.
@RunWith(RobolectricTestRunner.class)
public class FullScreenTouchTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private int touched;

	// Looking through saved states would else put each of them aside.
	@Test
	public void aTapThatTakesTheBarAwayDoesNotCount() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		FullScreen fullScreen = ReflectionHelpers.<Frame>getField(
				screen.get(), "frame").fullScreen();
		// The first start may have it already.
		fullScreen.end();
		fullScreen.start();
		// The preview has no size until what it shows is there.
		View picture = screen.get().findViewById(R.id.preview);
		Screens.until("the picture has its size",
				() -> picture.getWidth() > 0);
		fullScreen.setOnTouched(() -> {
		}, () -> ++touched);
		bar(fullScreen);
		tap();
		assertEquals(0, touched);
		tap();
		assertTrue(touched > 0);
		touched = 0;
		bar(fullScreen);
		// A stroke that goes on is meant for the shader.
		touch(MotionEvent.ACTION_DOWN, 0);
		assertEquals(0, touched);
		touch(MotionEvent.ACTION_MOVE, 1000);
		assertTrue(touched > 0);
	}

	private void bar(FullScreen fullScreen) {
		if (!screen.get().findViewById(R.id.shader_bar).isShown()) {
			fullScreen.back(false);
		}
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		assertTrue(screen.get().findViewById(R.id.shader_bar).isShown());
	}

	private void tap() {
		touch(MotionEvent.ACTION_DOWN, 0);
		touch(MotionEvent.ACTION_UP, 0);
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
	}

	private void touch(int action, long time) {
		View picture = screen.get().findViewById(R.id.preview);
		var event = MotionEvent.obtain(0, time, action,
				picture.getWidth() / 2f, picture.getHeight() / 2f, 0);
		picture.dispatchTouchEvent(event);
		event.recycle();
	}
}
