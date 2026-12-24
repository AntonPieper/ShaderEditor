package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class LibrarySheetTest {
	@Rule
	public final Screens screens = new Screens();

	// The sheet that says the most: the file moves into a folder too.
	private BottomSheetDialog ask() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		BottomSheetDialog dialog = LibrarySheet.name(
				controller.setup().get(), new Naming(List.of()), "soft",
				"Sunset.frag", List.of("soft()", "warm()"),
				new LibraryAdding.Home(ProjectPath.of("Sunset/main.frag"),
						false), name -> {
				});
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		return dialog;
	}

	@Test
	public void theNameIsReadyToBeTypedOver() {
		BottomSheetDialog dialog = ask();
		EditText field = dialog.findViewById(R.id.library_new);
		assertTrue(field.isFocused());
		assertEquals(0, field.getSelectionStart());
		assertEquals("soft".length(), field.getSelectionEnd());
		assertEquals(WindowManager.LayoutParams
						.SOFT_INPUT_STATE_ALWAYS_VISIBLE |
						WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
				dialog.getWindow().getAttributes().softInputMode);
	}

	// A screen as low as what a keyboard leaves of a phone's.
	@Test
	@Config(qualifiers = "+de-h360dp")
	public void theButtonsNeedNoScrollingAboveAKeyboard() {
		BottomSheetDialog dialog = ask();
		for (int id : new int[]{R.id.library_add, R.id.library_cancel,
				R.id.library_new}) {
			View view = dialog.findViewById(id);
			Rect seen = new Rect();
			assertTrue(view.getGlobalVisibleRect(seen));
			// The field answers with its label's room too.
			assertTrue(seen.height() >= view.getHeight());
		}
	}
}
