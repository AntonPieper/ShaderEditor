package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.view.inputmethod.InputMethodManager;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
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

	// The editor alone, and nothing that opens files: what a screen finds
	// out about its files meanwhile takes the keyboard away.
	@Test
	public void itIsAskedForOnceTheWindowHasTheFocus() {
		var screen = screens.build(AppCompatActivity.class);
		AppCompatActivity activity = screen.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		screen.setup();
		var editor = new EditorFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.replace(android.R.id.content, editor).commitNow();
		screen.windowFocusChanged(false);
		ShadowLooper.idleMainLooper();
		InputMethodManager imm = (InputMethodManager)
				activity.getSystemService(Context.INPUT_METHOD_SERVICE);
		imm.hideSoftInputFromWindow(null, 0);
		ShadowInputMethodManager keyboard = shadowOf(imm);

		editor.showKeyboard();
		ShadowLooper.idleMainLooper();
		assertFalse(keyboard.isSoftInputVisible());

		screen.windowFocusChanged(true);
		ShadowLooper.idleMainLooper();
		assertTrue(keyboard.isSoftInputVisible());
	}
}
