package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.ResultReceiver;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowInputMethodManager;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.ExtraKeysManager;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.PassesSheet;

// Look up sends the keyboard away and brings it back: the screen behind its
// sheet stays as it was, there and back.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h923dp-port-420dpi",
		shadows = {RoomBehindSheetTest.Keyboard.class,
				RoomBehindSheetTest.Input.class})
public class RoomBehindSheetTest {
	@Rule
	public final Screens screens = new Screens();

	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		public static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	@Implements(InputMethodManager.class)
	public static class Input extends ShadowInputMethodManager {
		// What it answers when the keyboard is asked for.
		public static int result;
		public static int asked;

		@Implementation
		protected boolean showSoftInput(View view, int flags,
				ResultReceiver receiver) {
			++asked;
			if (receiver != null) {
				receiver.send(result, null);
			}
			return true;
		}
	}

	private static final String LINE = "float a = time;\n";
	private static final int NAME = LINE.indexOf("time") + 1;

	private ActivityController<MainActivity> screen;
	private CodeView code;
	private final List<Integer> heights = new ArrayList<>();

	@Before
	public void typing() throws Exception {
		Input.result = InputMethodManager.RESULT_SHOWN;
		Input.asked = 0;
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		startIsOver();
		var editor = (EditorFragment) field("editorFragment");
		editor.setCovered(false);
		var keys = (ExtraKeysManager) field("extraKeysManager");
		keys.setCovered(false);
		keys.setHasText(true);
		if (!editor.isCodeVisible()) {
			editor.toggleCode();
		}
		code = editor.findableCode();
		code.getDocument().replace(0, 0, Text.of(LINE.repeat(400)));
		code.requestFocus();
		keyboard(0);
		int alone = code.getHeight();
		keyboard(883);
		assertTrue(code.getHeight() < alone);
		code.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) ->
				heights.add(bottom - top));
		assertTrue(code.getHeight() > 5 * code.getLineHeight());
	}

	@After
	public void end() {
		Keyboard.open = false;
	}

	// The start looks for a file to open on a thread of its own, and covers
	// the code when it found none.
	private void startIsOver() {
		TextView cover = screen.get().findViewById(R.id.no_file);
		String none = screen.get().getString(R.string.no_file_open);
		ShadowPausedLooper main = Shadow.extract(Looper.getMainLooper());
		while (!none.contentEquals(cover.getText())) {
			// Until a message is there.
			main.poll(1000);
			main.idle();
		}
	}

	private Object field(String name) throws Exception {
		Field field = MainActivity.class.getDeclaredField(name);
		field.setAccessible(true);
		return field.get(screen.get());
	}

	private void keyboard(int height) {
		Keyboard.open = height > 0;
		screen.get().findViewById(R.id.main_layout)
				.dispatchApplyWindowInsets(insets(height));
		frame();
	}

	public static WindowInsets insets(int keyboard) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
			// As Android 6 sends them, the keyboard in the system's. Those a
			// builder makes there count as consumed, and no child sees them.
			return ReflectionHelpers.callConstructor(WindowInsets.class,
					ClassParameter.from(Rect.class,
							new Rect(0, 142, 0, keyboard)),
					ClassParameter.from(Rect.class, null),
					ClassParameter.from(Rect.class, new Rect(0, 142, 0, 0)),
					ClassParameter.from(boolean.class, false));
		}
		return new WindowInsets.Builder()
				.setInsets(WindowInsets.Type.statusBars(),
						Insets.of(0, 142, 0, 0))
				.setInsets(WindowInsets.Type.navigationBars(),
						Insets.of(0, 0, 0, 63))
				.setInsets(WindowInsets.Type.ime(),
						Insets.of(0, 0, 0, keyboard))
				.setVisible(WindowInsets.Type.ime(), keyboard > 0)
				.build();
	}

	private void frame() {
		View root = screen.get().getWindow().getDecorView();
		var metrics = root.getResources().getDisplayMetrics();
		root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,
						View.MeasureSpec.EXACTLY));
		root.layout(0, 0, metrics.widthPixels, metrics.heightPixels);
	}

	private Dialog lookUp() throws Exception {
		ShadowDialog.reset();
		((EditorFragment) field("editorFragment")).lookUp("time");
		ShadowLooper.idleMainLooper();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		assertTrue(sheet.isShowing());
		screen.windowFocusChanged(false);
		keyboard(0);
		return sheet;
	}

	private void close(Dialog sheet) {
		sheet.dismiss();
		screen.windowFocusChanged(true);
		ShadowLooper.idleMainLooper();
	}

	private void caretAt(int line) {
		int at = line * LINE.length() + NAME;
		code.getDocument().select(at, at);
	}

	private int lines() {
		return code.getHeight() / code.getLineHeight();
	}

	// The sheet of the picture is no window of its own, and hides the code.
	private void assertStaysUnderThePicture() throws Exception {
		frame();
		heights.clear();
		int height = code.getHeight();
		int y = code.getScrollY();
		var caret = code.getDocument().selection();
		var sheet = (PassesSheet) ReflectionHelpers.getField(field("screen"),
				"passes");
		screen.get().findViewById(R.id.tool_picture).performClick();
		assertTrue(sheet.isOpen());
		ShadowLooper.idleMainLooper();
		keyboard(0);
		assertFalse(code.isShown());
		assertEquals(y, code.getScrollY());
		sheet.close();
		ShadowLooper.idleMainLooper();
		assertEquals(1, Input.asked);
		assertTrue(code.isFocused());
		keyboard(0);
		assertEquals(y, code.getScrollY());
		keyboard(883);
		assertEquals(y, code.getScrollY());
		assertEquals(caret, code.getDocument().selection());
		assertTrue(screen.get().findViewById(R.id.extra_keys).isShown());
		for (int was : heights) {
			assertEquals(height, was);
		}
		keyboard(0);
		assertTrue(code.getHeight() > height);
	}

	@Test
	public void underThePictureTheCaretLow() throws Exception {
		caretAt(lines() - 1);
		assertStaysUnderThePicture();
	}

	@Test
	public void underThePictureTheEnd() throws Exception {
		caretAt(402 - lines());
		code.scrollTo(0, Integer.MAX_VALUE);
		assertStaysUnderThePicture();
	}

	@Test
	public void underThePictureAPlaceAwayFromTheCaret() throws Exception {
		caretAt(0);
		code.scrollTo(0, 5000);
		assertStaysUnderThePicture();
	}

	// As at a hardware keyboard: the next key types into the code.
	@Test
	public void underThePictureWithoutAKeyboardTheFocusComesBack()
			throws Exception {
		keyboard(0);
		caretAt(1);
		var sheet = (PassesSheet) ReflectionHelpers.getField(field("screen"),
				"passes");
		sheet.toggle();
		ShadowLooper.idleMainLooper();
		assertFalse(code.isFocused());
		sheet.close();
		ShadowLooper.idleMainLooper();
		assertTrue(code.isFocused());
		assertEquals(0, Input.asked);
		assertFalse(SoftKeyboard.takesRoom(code));
	}

	// Nothing behind the sheet moves, there and back.
	private void assertStays() throws Exception {
		frame();
		heights.clear();
		int height = code.getHeight();
		int y = code.getScrollY();
		int keys = screen.get().findViewById(R.id.extra_keys).getHeight();
		assertTrue(keys > 0);
		Dialog sheet = lookUp();
		assertEquals(y, code.getScrollY());
		close(sheet);
		assertEquals(1, Input.asked);
		// Before the keyboard is there again.
		keyboard(0);
		assertEquals(y, code.getScrollY());
		keyboard(883);
		assertEquals(y, code.getScrollY());
		assertEquals(keys, screen.get().findViewById(R.id.extra_keys)
				.getHeight());
		for (int was : heights) {
			assertEquals(height, was);
		}
		// The room is the keyboard's again.
		keyboard(0);
		assertTrue(code.getHeight() > height);
	}

	@Test
	public void theCaretLow() throws Exception {
		caretAt(lines() - 1);
		assertStays();
	}

	@Test
	public void theCaretsLineCutByTheLowerEdge() throws Exception {
		caretAt(lines());
		assertStays();
	}

	@Test
	public void theEndWithTheCaretThere() throws Exception {
		caretAt(399);
		code.bringCaretIntoView();
		code.scrollTo(0, Integer.MAX_VALUE);
		assertStays();
	}

	@Test
	public void theEndWithTheCaretHigher() throws Exception {
		caretAt(402 - lines());
		code.scrollTo(0, Integer.MAX_VALUE);
		assertStays();
	}

	@Test
	public void aPlaceAwayFromTheCaret() throws Exception {
		caretAt(0);
		code.scrollTo(0, 5000);
		assertStays();
	}

	@Test
	public void theRowOfAnErrorUnderTheCaretsLine() throws Exception {
		int line = lines() - 3;
		caretAt(line);
		var editor = (EditorFragment) field("editorFragment");
		editor.setErrors(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "a message", null,
				line + 1)));
		editor.highlightErrors();
		code.openRow(line);
		assertStays();
	}

	// As with a hardware keyboard: the code grows once.
	@Test
	public void aKeyboardThatDoesNotComeGivesItsRoom() throws Exception {
		int height = code.getHeight();
		caretAt(1);
		Dialog sheet = lookUp();
		Input.result = InputMethodManager.RESULT_UNCHANGED_HIDDEN;
		close(sheet);
		assertFalse(SoftKeyboard.takesRoom(code));
		keyboard(0);
		assertTrue(code.getHeight() > height);
	}

	// Closed by hand before, it stays closed and holds no room.
	@Test
	public void withoutAKeyboardNothingIsHeld() throws Exception {
		keyboard(0);
		caretAt(1);
		close(lookUp());
		assertEquals(0, Input.asked);
		assertFalse(SoftKeyboard.takesRoom(code));
	}

	// As with "Add to shader": the sheet of the picture closes and another
	// screen comes over this one before the keyboard is back, and Back
	// from there brings none.
	@Test
	public void aScreenThatComesOverGivesTheRoom() throws Exception {
		int height = code.getHeight();
		caretAt(1);
		var sheet = (PassesSheet) ReflectionHelpers.getField(field("screen"),
				"passes");
		screen.get().findViewById(R.id.tool_picture).performClick();
		ShadowLooper.idleMainLooper();
		keyboard(0);
		sheet.close();
		ShadowLooper.idleMainLooper();
		assertEquals(1, Input.asked);
		screen.windowFocusChanged(false);
		screen.pause().stop();
		screen.restart().start().resume();
		screen.windowFocusChanged(true);
		keyboard(0);
		assertFalse(SoftKeyboard.takesRoom(code));
		assertTrue(code.getHeight() > height);
	}

	// The sheet goes with the turn, and the screen made again has no room
	// for a keyboard that is not there.
	@Test
	public void aTurnHoldsNoRoom() throws Exception {
		caretAt(1);
		Dialog sheet = lookUp();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		assertFalse(sheet.isShowing());
		screen = screens.build(MainActivity.class).create(state)
				.start().restoreInstanceState(state).postCreate(state)
				.resume().visible();
		assertFalse(SoftKeyboard.takesRoom(
				screen.get().getWindow().getDecorView()));
	}
}
