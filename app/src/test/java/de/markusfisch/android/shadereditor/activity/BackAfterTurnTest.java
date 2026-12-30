package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.Shadows;

import java.time.Duration;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// After a turn, Back leaves the app where nothing seen lies over the code:
// at each step of the screen coming back.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h640dp-port")
public class BackAfterTurnTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws Exception {
		screen = screens.build(MainActivity.class).setup().visible();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		idle();
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
	}

	private void click(int id) {
		screen.get().findViewById(id).performClick();
		idle();
	}

	private void back() {
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		idle();
	}

	private boolean takesBack() {
		return screen.get().getOnBackPressedDispatcher().hasEnabledCallbacks();
	}

	private void turnLeaves(String after) throws Exception {
		assertFalse(after + ": before the turn", takesBack());
		for (int i = 0; i < 2; ++i) {
			Bundle state = new Bundle();
			screen.pause().stop().saveInstanceState(state).destroy();
			RuntimeEnvironment.setQualifiers(i == 0 ? "+land" : "+port");
			screen = screens.build(MainActivity.class).create(state);
			assertFalse(after + ": created", takesBack());
			screen.start();
			assertFalse(after + ": started", takesBack());
			screen.restoreInstanceState(state).postCreate(state).resume()
					.visible();
			assertFalse(after + ": resumed", takesBack());
			screen.windowFocusChanged(true);
			Screens.awaitFirstFile(screen);
			assertFalse(after + ": file read", takesBack());
			idle();
			assertFalse(after + ": settled", takesBack());
		}
	}

	@Test
	public void asStarted() throws Exception {
		turnLeaves("start");
	}

	@Test
	public void afterTheSheet() throws Exception {
		click(R.id.bar_names);
		assertTrue(takesBack());
		back();
		turnLeaves("sheet");
	}

	@Test
	public void afterTheList() throws Exception {
		click(R.id.bar_shaders);
		assertTrue(takesBack());
		back();
		if (takesBack()) {
			back();
		}
		turnLeaves("list");
	}

	@Test
	public void afterFullScreen() throws Exception {
		// Offered once the picture is there.
		Screens.until("Full screen is offered", () ->
				screen.get().findViewById(R.id.bar_code).isEnabled());
		click(R.id.bar_code);
		assertTrue(takesBack());
		back();
		if (takesBack()) {
			back();
		}
		turnLeaves("full screen");
	}

	@Test
	public void afterFind() throws Exception {
		screen.get().onKeyShortcut(KeyEvent.KEYCODE_F, new KeyEvent(0, 0,
				KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F, 0,
				KeyEvent.META_CTRL_ON));
		idle();
		assertTrue(takesBack());
		back();
		turnLeaves("find");
	}
}
