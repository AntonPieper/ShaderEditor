package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowViewRootImpl;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;

// Which of Android's bars Full screen takes away, by the kind of navigation.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = FullScreenNavigationTest.Root.class)
public class FullScreenNavigationTest {
	@Implements(className = "android.view.ViewRootImpl",
			isInAndroidSdk = false)
	public static class Root extends ShadowViewRootImpl {
		static boolean buttons;
		// Buttons at the right side, as on a phone turned to its side.
		static boolean aside;

		// The status bar and the navigation bar; only buttons can be
		// tapped, the line of the gestures cannot.
		@Implementation
		protected WindowInsets getWindowInsets(boolean force) {
			Insets status = Insets.of(0, 36, 0, 0);
			Insets navigation = aside ? Insets.of(0, 0, 96, 0)
					: Insets.of(0, 0, 0, buttons ? 96 : 48);
			Insets tappable = aside ? Insets.of(0, 36, 96, 0)
					: Insets.of(0, 36, 0, buttons ? 96 : 0);
			// Where a stroke is Back; buttons count as such a place too.
			Insets gestures = aside ? Insets.of(0, 36, 96, 0) : buttons
					? Insets.of(0, 36, 0, 96) : Insets.of(40, 36, 40, 48);
			return new WindowInsets.Builder()
					.setInsets(WindowInsets.Type.systemGestures(), gestures)
					.setInsets(WindowInsets.Type.statusBars(), status)
					.setInsetsIgnoringVisibility(
							WindowInsets.Type.statusBars(), status)
					.setInsets(WindowInsets.Type.navigationBars(), navigation)
					.setInsetsIgnoringVisibility(
							WindowInsets.Type.navigationBars(), navigation)
					.setInsets(WindowInsets.Type.tappableElement(), tappable)
					.setInsetsIgnoringVisibility(
							WindowInsets.Type.tappableElement(), tappable)
					.build();
		}
	}

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private FullScreen fullScreen;

	@Test
	public void withGesturesTheNavigationLineStays() {
		start(false);
		assertShown(false, true);
		// Back calls the bar, and Android's with it.
		fullScreen.back(false);
		idle();
		assertShown(true, true);
		fullScreen.back(false);
		idle();
		assertShown(true, true);
	}

	@Test
	public void withButtonsAllOfAndroidsBarsGo() {
		start(true);
		assertShown(false, false);
	}

	@Test
	public void anotherKindOfNavigationIsFollowedAtOnce() {
		start(true);
		navigate(false);
		assertShown(false, true);
		navigate(true);
		assertShown(false, false);
	}

	@Test
	public void aTurnKeepsTheNavigationLine() {
		start(false);
		screen.recreate();
		idle();
		assertShown(false, true);
	}

	private void start(boolean buttons) {
		Root.buttons = buttons;
		Root.aside = false;
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		fullScreen = frame().fullScreen();
		// The first start may have it already, with the bar.
		fullScreen.end();
		fullScreen.start();
		ShaderEditorApp.preferences.setFullScreenBarCalled();
		fullScreen.end();
		fullScreen.start();
		idle();
	}

	private void navigate(boolean buttons) {
		Root.buttons = buttons;
		screen.get().getWindow().getDecorView().requestApplyInsets();
		idle();
	}

	private Frame frame() {
		return ReflectionHelpers.getField(screen.get(), "frame");
	}

	// Which bars are asked of Android.
	private void assertShown(boolean status, boolean navigation) {
		View decor = screen.get().getWindow().getDecorView();
		int types = ReflectionHelpers.callInstanceMethod(
				decor.getWindowInsetsController(), "getRequestedVisibleTypes");
		assertEquals("status bar", status,
				(types & WindowInsets.Type.statusBars()) != 0);
		assertEquals("navigation bar", navigation,
				(types & WindowInsets.Type.navigationBars()) != 0);
	}

	private static void idle() {
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
	}
}
