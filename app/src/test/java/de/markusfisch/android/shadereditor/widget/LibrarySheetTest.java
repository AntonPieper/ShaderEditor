package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.textfield.TextInputLayout;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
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

	// Why it can be no library.
	private String refused;
	// Why no file can be made.
	private String noFile;
	private String named;

	// The sheet that says the most: the file moves into a folder too.
	private BottomSheetDialog ask() {
		BottomSheetDialog dialog = askForFile();
		choose(dialog, R.id.library_kind_library);
		return dialog;
	}

	private static void choose(BottomSheetDialog dialog, int kind) {
		dialog.findViewById(kind).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static boolean shows(BottomSheetDialog dialog, int id) {
		return dialog.findViewById(id).isShown();
	}

	private static String text(BottomSheetDialog dialog, int id) {
		return ((TextView) dialog.findViewById(id)).getText().toString();
	}

	@Test
	public void aFileIsAskedForFirst() {
		BottomSheetDialog dialog = askForFile();
		EditText field = dialog.findViewById(R.id.library_new);
		assertEquals("soft.glsl", field.getText().toString());
		assertEquals(0, field.getSelectionStart());
		assertEquals("soft".length(), field.getSelectionEnd());
		assertEquals("A\nsoft()\nwarm()", ((TextView) ((ViewGroup)
				dialog.findViewById(R.id.library_files)).getChildAt(0))
				.getText().toString());
		assertFalse(shows(dialog, R.id.library_move));
		assertFalse(shows(dialog, R.id.library_needed));
		dialog.findViewById(R.id.library_add).performClick();
		assertEquals("soft.glsl false", named);
	}

	@Test
	public void aFileGetsItsEndingAndNoNameThatIsTakenInAnyCase() {
		BottomSheetDialog dialog = askForFile();
		EditText field = dialog.findViewById(R.id.library_new);
		View move = dialog.findViewById(R.id.library_add);
		TextInputLayout layout = dialog.findViewById(R.id.library_new_layout);
		for (String taken : List.of("warm", "WARM.GLSL", "warm. ")) {
			field.setText(taken);
			assertFalse(taken, move.isEnabled());
			assertNotNull(taken, layout.getError());
		}
		field.setText("boats.frag");
		move.performClick();
		assertEquals("boats.frag.glsl false", named);
	}

	@Test
	public void whatIsTypedStaysOverTheOtherKind() {
		BottomSheetDialog dialog = askForFile();
		EditText field = dialog.findViewById(R.id.library_new);
		choose(dialog, R.id.library_kind_library);
		assertEquals("soft", field.getText().toString());
		choose(dialog, R.id.library_kind_file);
		assertEquals("soft.glsl", field.getText().toString());
		field.setText("boats.glsl");
		choose(dialog, R.id.library_kind_library);
		assertEquals("boats", field.getText().toString());
		dialog.findViewById(R.id.library_add).performClick();
		assertEquals("boats true", named);
	}

	@Test
	public void whyItCanBeNoLibraryStandsInTheSheet() {
		refused = "It needs time.";
		BottomSheetDialog dialog = ask();
		assertEquals(refused, text(dialog, R.id.library_needed));
		assertTrue(shows(dialog, R.id.library_needed));
		assertFalse(shows(dialog, R.id.library_files_heading));
		assertFalse(shows(dialog, R.id.library_move));
		assertFalse(dialog.findViewById(R.id.library_add).isEnabled());
		((EditText) dialog.findViewById(R.id.library_new)).setText("boats");
		assertEquals(refused, text(dialog, R.id.library_needed));
		assertFalse(dialog.findViewById(R.id.library_add).isEnabled());
		choose(dialog, R.id.library_kind_file);
		assertFalse(shows(dialog, R.id.library_needed));
		assertTrue(shows(dialog, R.id.library_files_heading));
		assertTrue(dialog.findViewById(R.id.library_add).isEnabled());
	}

	@Test
	public void whereNoFileCanBeMadeALibraryIsChosen() {
		noFile = "It is read-only.";
		BottomSheetDialog dialog = askForFile();
		assertEquals("soft", text(dialog, R.id.library_new));
		assertTrue(dialog.findViewById(R.id.library_add).isEnabled());
		choose(dialog, R.id.library_kind_file);
		assertEquals(noFile, text(dialog, R.id.library_needed));
		assertTrue(shows(dialog, R.id.library_needed));
		assertFalse(dialog.findViewById(R.id.library_add).isEnabled());
		choose(dialog, R.id.library_kind_library);
		dialog.findViewById(R.id.library_add).performClick();
		assertEquals("soft true", named);
	}

	private BottomSheetDialog askForFile() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		BottomSheetDialog dialog = LibrarySheet.name(
				controller.setup().get(), new LibrarySheet.Into(
						new Naming(List.of("Warm.glsl")), "soft.glsl",
						List.of("A", "soft()", "warm()"), noFile),
				new LibrarySheet.Into(new Naming(List.of("glow")), "soft",
						List.of("soft()", "warm()"), refused),
				"Sunset.frag", new LibraryAdding.Home(
						ProjectPath.of("Sunset/main.frag"), false),
				(name, library) -> named = name + " " + library);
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

	// Sideways, at the largest text, what a keyboard leaves is lower than
	// the field and the buttons: they scroll with the rest.
	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xhdpi")
	public void theNameShowsSidewaysAboveAKeyboard() {
		RuntimeEnvironment.setFontScale(2);
		BottomSheetDialog dialog = ask();
		View field = (View) dialog.findViewById(R.id.library_new_layout);
		View sheet = dialog.findViewById(
				com.google.android.material.R.id.design_bottom_sheet);
		View content = ((ViewGroup) sheet).getChildAt(0);
		int height = 170;
		content.measure(View.MeasureSpec.makeMeasureSpec(1280,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.AT_MOST));
		content.layout(0, 0, 1280, content.getMeasuredHeight());
		Rect at = new Rect(0, 0, field.getWidth(), field.getHeight());
		((ViewGroup) content).offsetDescendantRectToMyCoords(field, at);
		assertTrue(field.getHeight() > 0);
		assertTrue("the field is cut: " + at, at.top >= 0 &&
				at.bottom <= content.getHeight());
	}

	// The sheet fits its title and name above the buttons: nothing scrolls
	// them away.
	@Test
	@Config(qualifiers = "+de-h360dp")
	public void theTitleStaysInSight() {
		BottomSheetDialog dialog = ask();
		View title = dialog.findViewById(R.id.library_name);
		Rect seen = new Rect();
		assertTrue(title.getGlobalVisibleRect(seen));
		assertEquals(title.getHeight(), seen.height());
	}

	// The keyboard covers the navigation bar: no room is left for that. One
	// that floats, or whose window has no height, does not.
	@Test
	@Config(sdk = 35)
	public void noRoomForTheNavigationBarAboveAKeyboard() {
		BottomSheetDialog dialog = ask();
		View buttons = dialog.findViewById(R.id.library_buttons);
		int without = buttons.getPaddingBottom();
		for (int keyboard : new int[]{-1, 0, 300}) {
			ViewCompat.dispatchApplyWindowInsets(buttons,
					new WindowInsetsCompat.Builder()
							.setInsets(WindowInsetsCompat.Type.ime(),
									Insets.of(0, 0, 0, Math.max(0, keyboard)))
							.setVisible(WindowInsetsCompat.Type.ime(),
									keyboard >= 0)
							.setInsets(WindowInsetsCompat.Type
											.navigationBars(),
									Insets.of(0, 0, 0, 48))
							.build());
			assertEquals(keyboard > 0 ? without : without + 48,
					buttons.getPaddingBottom());
		}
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
