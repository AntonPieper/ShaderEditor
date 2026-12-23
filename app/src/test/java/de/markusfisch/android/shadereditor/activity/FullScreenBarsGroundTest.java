package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.FullScreen;
import de.markusfisch.android.shadereditor.activity.managers.UIManager;

// The grey behind Android's bars in Full screen, on Android 6.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, shadows = FullScreenBarsGroundTest.Android6Bars.class)
public class FullScreenBarsGroundTest {
	// As Android 6 does for a window laid out under its bars: the insets
	// stay as they are, only the window's flags say whether a bar is there,
	// and they are handed on again after the views are measured.
	@Implements(className = "android.view.ViewRootImpl",
			isInAndroidSdk = false)
	public static class Android6Bars {
		static final Rect bars = new Rect();

		@Implementation
		protected WindowInsets getWindowInsets(boolean force) {
			return ReflectionHelpers.callConstructor(WindowInsets.class,
					from(Rect.class, new Rect(bars)),
					from(Rect.class, new Rect()),
					from(Rect.class, new Rect(bars)),
					from(boolean.class, false));
		}
	}

	private ActivityController<MainActivity> screen;

	// One left alive takes the memory of the tests after it.
	@After
	public void end() {
		screen.pause().stop().destroy();
	}

	@Test
	public void aCornerSharedWithABarAtTheRightIsGreyOnce() {
		check(new Rect(0, 36, 84, 0));
	}

	@Test
	public void aCornerSharedWithABarAtTheLeftIsGreyOnce() {
		check(new Rect(84, 36, 0, 0));
	}

	@Test
	public void uprightTheStripsReachAcross() {
		check(new Rect(0, 36, 0, 72));
	}

	private void check(Rect bars) {
		Android6Bars.bars.set(bars);
		screen = Robolectric.buildActivity(MainActivity.class).setup();
		idle();
		UIManager ui = ReflectionHelpers.getField(screen.get(), "uiManager");
		FullScreen fullScreen = ui.fullScreen();
		fullScreen.start();
		idle();
		// The first entry shows the bar; a touch on the picture takes it
		// and Android's away.
		touchPicture();
		idle();
		// Back calls them again.
		for (int call = 0; call < 2; call++) {
			fullScreen.back(false);
			idle();
			assertStrips(bars);
			touchPicture();
			idle();
		}
	}

	private void touchPicture() {
		View picture = screen.get().findViewById(R.id.preview);
		for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN,
				android.view.MotionEvent.ACTION_UP}) {
			var event = android.view.MotionEvent.obtain(0, 0, action,
					picture.getWidth() / 2f, picture.getHeight() / 2f, 0);
			picture.dispatchTouchEvent(event);
			event.recycle();
		}
	}

	// Each strip that is there, where it is laid out.
	private void assertStrips(Rect bars) {
		ViewGroup ground = screen.get()
				.findViewById(R.id.full_screen_bars_ground);
		assertEquals(View.VISIBLE, ground.getVisibility());
		int width = ground.getWidth();
		int height = ground.getHeight();
		int strips = 0;
		for (int i = 0; i < ground.getChildCount(); i++) {
			View strip = ground.getChildAt(i);
			if (strip.getVisibility() != View.VISIBLE) {
				continue;
			}
			strips++;
			Rect at = new Rect(strip.getLeft(), strip.getTop(),
					strip.getRight(), strip.getBottom());
			int side = ((FrameLayout.LayoutParams) strip.getLayoutParams())
					.gravity;
			if (side == Gravity.TOP) {
				assertEquals(new Rect(bars.left, 0, width - bars.right,
						bars.top), at);
			} else if (side == Gravity.BOTTOM) {
				assertEquals(new Rect(0, height - bars.bottom, width,
						height), at);
			} else if (side == Gravity.LEFT) {
				assertEquals(new Rect(0, 0, bars.left, height), at);
			} else {
				assertEquals(new Rect(width - bars.right, 0, width, height),
						at);
			}
		}
		assertEquals(2, strips);
	}

	private static void idle() {
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
	}
}
