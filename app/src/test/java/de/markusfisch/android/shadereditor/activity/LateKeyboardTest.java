package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.fragment.app.Fragment;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowInputMethodManager;
import org.robolectric.shadows.ShadowLooper;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;

// The keyboard asked for while another window has the focus, as a sheet or
// a page that is closing.
@RunWith(RobolectricTestRunner.class)
public class LateKeyboardTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void itIsAskedForOnceTheWindowHasTheFocus() {
		ActivityController<MainActivity> screen =
				screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		screen.windowFocusChanged(false);
		ShadowLooper.idleMainLooper();
		// A new user sees the picture alone: show the code.
		for (Object view = screen.get().findViewById(R.id.code_view);
				view instanceof View shown; view = shown.getParent()) {
			shown.setVisibility(View.VISIBLE);
		}
		InputMethodManager imm = (InputMethodManager)
				screen.get().getSystemService(Context.INPUT_METHOD_SERVICE);
		imm.hideSoftInputFromWindow(null, 0);
		ShadowInputMethodManager keyboard = shadowOf(imm);

		editor(screen.get()).showKeyboard();
		ShadowLooper.idleMainLooper();
		assertFalse(keyboard.isSoftInputVisible());

		screen.windowFocusChanged(true);
		ShadowLooper.idleMainLooper();
		assertTrue(keyboard.isSoftInputVisible());
	}

	private static EditorFragment editor(MainActivity activity) {
		for (Fragment fragment :
				activity.getSupportFragmentManager().getFragments()) {
			if (fragment instanceof EditorFragment editor) {
				return editor;
			}
		}
		throw new AssertionError("no editor");
	}
}
