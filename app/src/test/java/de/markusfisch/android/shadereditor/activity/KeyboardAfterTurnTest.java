package de.markusfisch.android.shadereditor.activity;

import static android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE;
import static android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;

import de.markusfisch.android.shadereditor.activity.managers.UIManager;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

// Whether the screen a turn makes again has the keyboard.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, shadows = KeyboardAfterTurnTest.Keyboard.class,
		instrumentedPackages = "de.markusfisch.android.shadereditor.view")
public class KeyboardAfterTurnTest {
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
		screen = Robolectric.buildActivity(MainActivity.class).setup();
		screen.windowFocusChanged(true);
	}

	// One left alive takes the memory of the tests after it.
	@After
	public void end() {
		screen.pause().stop().destroy();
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
		screen = Robolectric.buildActivity(MainActivity.class).create(state)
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
		screen.get().dispatchTouchEvent(MotionEvent.obtain(0, 0,
				MotionEvent.ACTION_DOWN, 0, 0, 0));
		turn();
		assertFalse(comesBack());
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
	// there, and Back turns it back before anything posted runs.
	@Test
	public void fullScreenThatTurnsGivesTheCodeItsKeyboardBack()
			throws Exception {
		assertTrue(typesAfterFullScreen(true));
	}

	@Test
	public void fullScreenThatTurnsLeavesAClosedOneClosed()
			throws Exception {
		assertFalse(typesAfterFullScreen(false));
	}

	private boolean typesAfterFullScreen(boolean open) throws Exception {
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

		assertFalse(KeysStepAsideTest.shownCode(screen.get()).isFocused());
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		screen.recreate();
		assertTrue(KeysStepAsideTest.shownCode(screen.get()).isFocused());
		Bundle state = new Bundle();
		screen.saveInstanceState(state);
		return state.getBoolean("code_typing");
	}
}
