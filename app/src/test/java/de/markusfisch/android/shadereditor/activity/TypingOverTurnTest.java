package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.inputmethod.InputMethodManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.PassesSheet;

// The passes sheet, opened while one types, stays over a turn; closing it
// goes back to typing, as without the turn.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h923dp-port-420dpi",
		shadows = {RoomBehindSheetTest.Keyboard.class,
				RoomBehindSheetTest.Input.class})
public class TypingOverTurnTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void open() throws Exception {
		RoomBehindSheetTest.Input.result = InputMethodManager.RESULT_SHOWN;
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		KeysStepAsideTest.shownCode(screen.get());
		idle();
		assertTrue(code().requestFocus());
	}

	@After
	public void end() {
		RoomBehindSheetTest.Keyboard.open = false;
	}

	@Test
	public void theKeyboardComesBackAfterATurn() {
		openSheetWithKeyboard(true);
		turn();
		assertCloses(1);
	}

	@Test
	public void theKeyboardComesBackAfterTwoTurns() {
		openSheetWithKeyboard(true);
		turn();
		turn();
		assertCloses(1);
	}

	@Test
	public void noKeyboardComesWhereNoneWas() {
		openSheetWithKeyboard(false);
		turn();
		assertCloses(0);
	}

	// Of the sheet before the turn nothing is left for the next one.
	@Test
	public void aSheetOpenedLaterWithoutAKeyboardBringsNone() {
		openSheetWithKeyboard(true);
		turn();
		assertCloses(1);
		openSheetWithKeyboard(false);
		turn();
		assertCloses(0);
	}

	private void openSheetWithKeyboard(boolean keyboard) {
		RoomBehindSheetTest.Keyboard.open = keyboard;
		passes().toggle();
		RoomBehindSheetTest.Keyboard.open = false;
		idle();
		assertTrue(passes().isOpen());
		assertFalse(code().isShown());
	}

	private void turn() {
		Bundle state = new Bundle();
		screen.windowFocusChanged(false);
		screen.pause().stop().saveInstanceState(state).destroy();
		screen = screens.build(MainActivity.class).create(state)
				.start().restoreInstanceState(state).postCreate(state)
				.resume().visible();
		RoomBehindSheetTest.Input.asked = 0;
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		idle();
		assertTrue(passes().isOpen());
		// None over the sheet.
		assertEquals(0, RoomBehindSheetTest.Input.asked);
	}

	private void assertCloses(int asked) {
		RoomBehindSheetTest.Input.asked = 0;
		passes().close();
		idle();
		assertTrue(code().isFocused());
		assertEquals(asked, RoomBehindSheetTest.Input.asked);
	}

	private CodeView code() {
		// Behind the sheet the fragment hands none out.
		Object fragment = ReflectionHelpers.getField(screen.get(),
				"editorFragment");
		return ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(fragment, "editor"), "view");
	}

	private PassesSheet passes() {
		return ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen.get(), "screen"),
				"passes");
	}

	private static void idle() {
		for (int i = 0; i < 6; ++i) {
			ShadowLooper.idleMainLooper();
		}
	}
}
