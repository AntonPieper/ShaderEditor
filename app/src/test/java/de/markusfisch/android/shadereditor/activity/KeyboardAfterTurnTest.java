package de.markusfisch.android.shadereditor.activity;

import static android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE;
import static android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemClock;

import java.lang.reflect.Field;
import java.time.Duration;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.UIManager;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

// Whether the screen a turn makes again has the keyboard.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, shadows = KeyboardAfterTurnTest.Keyboard.class)
public class KeyboardAfterTurnTest {
	@Rule
	public final Screens screens = new Screens();

	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	private ActivityController<MainActivity> screen;

	@Before
	public void start() {
		Keyboard.open = false;
		// Used with fingers: with keys Android gives the focus by itself.
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
	}

	private void keyboard(boolean open) {
		Keyboard.open = open;
		decor().getViewTreeObserver().dispatchOnGlobalLayout();
	}

	// The keyboard goes with the window; the one made again has no focus yet.
	private void turn() {
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		Keyboard.open = false;
		screen = screens.build(MainActivity.class).create(state)
				.start().restoreInstanceState(state).postCreate(state)
				.resume().visible();
	}

	private View decor() {
		return screen.get().getWindow().getDecorView();
	}

	private int softInput() {
		return screen.get().getWindow().getAttributes().softInputMode;
	}

	private boolean comesBack() {
		boolean keptClosed = (softInput() & SOFT_INPUT_MASK_STATE) ==
				SOFT_INPUT_STATE_ALWAYS_HIDDEN;
		assertEquals(!keptClosed, SoftKeyboard.isOpenOrReturning(decor()));
		return !keptClosed;
	}

	@Test
	public void aClosedOneStaysClosedAsTheWindowGetsTheFocus() {
		int usual = softInput();
		turn();
		assertFalse(comesBack());
		screen.windowFocusChanged(true);
		ShadowLooper.idleMainLooper();
		assertEquals(usual, softInput());
	}

	@Test
	public void anOpenOneComesBackAlsoOverTwoQuickTurns() {
		keyboard(true);
		turn();
		assertTrue(comesBack());
		turn();
		assertTrue(comesBack());
	}

	@Test
	public void onceItIsBackItCanBeClosed() {
		keyboard(true);
		turn();
		screen.windowFocusChanged(true);
		keyboard(true);
		keyboard(false);
		turn();
		assertFalse(comesBack());
	}

	@Test
	public void theUserGoingOnEndsTheWaitForIt() {
		keyboard(true);
		turn();
		later();
		long now = SystemClock.uptimeMillis();
		screen.get().dispatchTouchEvent(MotionEvent.obtain(now, now,
				MotionEvent.ACTION_DOWN, 0, 0, 0));
		turn();
		assertFalse(comesBack());
	}

	@Test
	public void aKeyPressedSinceEndsTheWaitForIt() {
		keyboard(true);
		turn();
		later();
		key(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN,
				SystemClock.uptimeMillis());
		turn();
		assertFalse(comesBack());
	}

	// Only the clock: nothing posted runs.
	private static void later() {
		ShadowSystemClock.advanceBy(Duration.ofMillis(10));
	}

	private void key(int code, int action, long downTime) {
		screen.get().dispatchKeyEvent(new KeyEvent(downTime,
				SystemClock.uptimeMillis(), action, code, 0));
	}

	// As with a hardware keyboard.
	@Test
	public void oneAskedForThatNeverCameIsNotAskedForAgain() {
		View view = screen.get().findViewById(android.R.id.content);
		view.setFocusableInTouchMode(true);
		SoftKeyboard.show(screen.get(), view);
		turn();
		assertFalse(comesBack());
	}

	// Full screen of a shader that says which way up it is turns the screen
	// there, and Back turns it back: before anything posted runs, or after
	// Android has handed on the release of Back, which went by the keyboard's
	// app first.
	@Test
	public void fullScreenThatTurnsGivesTheCodeItsKeyboardBack()
			throws Exception {
		assertTrue(typesAfterFullScreen(true, () -> {
		}));
	}

	@Test
	public void theReleaseOfTheBackThatEndedItIsNotTheUserGoingOn()
			throws Exception {
		long pressed = SystemClock.uptimeMillis();
		later();
		assertTrue(typesAfterFullScreen(true, () -> {
			later();
			key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP, pressed);
		}));
	}

	@Test
	public void norIsThePressOfItThatTheKeyboardsAppHeldUp()
			throws Exception {
		long pressed = SystemClock.uptimeMillis();
		later();
		assertTrue(typesAfterFullScreen(true, () -> {
			later();
			key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, pressed);
		}));
	}

	// No file is open here, so its cover may stay for both turns.
	@Test
	public void backBeforeTheFileIsOpenAgainKeepsItToo() throws Exception {
		covered = true;
		assertTrue(typesAfterFullScreen(true, () -> {
		}));
	}

	@Test
	public void fullScreenThatTurnsLeavesAClosedOneClosed()
			throws Exception {
		assertFalse(typesAfterFullScreen(false, () -> {
		}));
	}

	private boolean covered;

	private boolean typesAfterFullScreen(boolean open,
			@NonNull Runnable beforeTheTurn) throws Exception {
		KeysStepAsideTest.shownCode(screen.get()).requestFocus();
		keyboard(open);
		Field field = MainActivity.class.getDeclaredField("uiManager");
		field.setAccessible(true);
		((UIManager) field.get(screen.get())).fullScreen().start();
		keyboard(false);
		// Unlike turn(), it keeps the view models, as Android does.
		screen.recreate();
		assertTrue(((UIManager) field.get(screen.get()))
				.fullScreen().isActive());

		if (!covered) {
			assertFalse(KeysStepAsideTest.shownCode(screen.get())
					.isFocused());
		}
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		beforeTheTurn.run();
		InputMethodManager imm = (InputMethodManager)
				screen.get().getSystemService(Context.INPUT_METHOD_SERVICE);
		imm.hideSoftInputFromWindow(null, 0);
		screen.recreate();
		// Its file is open again.
		assertTrue(KeysStepAsideTest.shownCode(screen.get()).isFocused());
		screen.windowFocusChanged(true);
		ShadowLooper.idleMainLooper();
		return shadowOf(imm).isSoftInputVisible();
	}
}
