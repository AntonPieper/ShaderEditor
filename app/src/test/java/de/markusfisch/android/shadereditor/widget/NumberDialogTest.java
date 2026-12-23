package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.textfield.TextInputLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.Tuning;

// The one field a number of one's own is typed in.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class NumberDialogTest {
	private static final String KEY = "test";

	public static class Screen extends AppCompatActivity {
		final List<String> set = new ArrayList<>();

		@Override
		protected void onCreate(android.os.Bundle state) {
			setTheme(R.style.Theme_ShaderEditor);
			super.onCreate(state);
			getSupportFragmentManager().setFragmentResultListener(KEY, this,
					(key, result) -> set.add(
							result.getString(NumberDialog.VALUE)));
		}
	}

	private ActivityController<Screen> controller;

	private AlertDialog ask(NumberDialog.Rule rule, String text) {
		controller = Robolectric.buildActivity(Screen.class).setup();
		NumberDialog.show(controller.get().getSupportFragmentManager(), KEY,
				R.string.passes_limit_menu, R.string.passes_limit_field, text,
				InputType.TYPE_CLASS_NUMBER, rule);
		return dialog();
	}

	private AlertDialog dialog() {
		ShadowLooper.idleMainLooper();
		var fragment = (DialogFragment) controller.get()
				.getSupportFragmentManager().findFragmentByTag(KEY);
		assertNotNull(fragment);
		return (AlertDialog) fragment.requireDialog();
	}

	// As a keyboard does it, through the filters of the field.
	private static void type(AlertDialog dialog, String text) {
		var field = ((EditText) dialog.findViewById(R.id.number)).getText();
		field.clear();
		field.append(text);
	}

	private static Button set(AlertDialog dialog) {
		return dialog.getButton(AlertDialog.BUTTON_POSITIVE);
	}

	private static TextInputLayout layout(AlertDialog dialog) {
		return dialog.findViewById(R.id.number_layout);
	}

	@Test
	public void onlyAWholeNumberFrom1To240IsALimit() {
		var dialog = ask(new WholeNumberRule(1, 240, 60, "main.frag", 120), "");
		// Nothing typed: no error yet, and nothing to set.
		assertFalse(set(dialog).isEnabled());
		assertNull(layout(dialog).getError());
		assertEquals("1 to 240. main.frag says 60.",
				layout(dialog).getHelperText().toString());
		for (String wrong : new String[]{"0", "-5", "1e9", "241", "0,4",
				"2.5", "40 %", "2/5", "1e999999999", "abc", "  0  "}) {
			type(dialog, wrong);
			assertFalse(wrong, set(dialog).isEnabled());
			assertNotNull(wrong, layout(dialog).getError());
		}
		// More than the file says is the reader's to choose.
		for (String right : new String[]{"1", "90", " 45 ", "240"}) {
			type(dialog, right);
			assertTrue(right, set(dialog).isEnabled());
			assertNull(right, layout(dialog).getError());
		}
		set(dialog).performClick();
		ShadowLooper.idleMainLooper();
		assertEquals(List.of("240"), controller.get().set);
	}

	@Test
	public void moreThanTheScreenShowsIsSaidAndAllowed() {
		var dialog = ask(new WholeNumberRule(1, 240, 0, "", 60), "90");
		assertTrue(set(dialog).isEnabled());
		assertEquals("This screen shows at most 60",
				layout(dialog).getHelperText().toString());
	}

	@Test
	public void aTurnKeepsWhatWasTypedAndSetStillArrives() {
		type(ask(new WholeNumberRule(1, 240, 0, "", 60), "30"), "4");
		controller.recreate();
		var dialog = dialog();
		assertEquals("4", ((EditText) dialog.findViewById(R.id.number))
				.getText().toString());
		assertTrue(set(dialog).isEnabled());
		set(dialog).performClick();
		ShadowLooper.idleMainLooper();
		assertEquals(List.of("4"), controller.get().set);
	}

	// The keyboard of a phone in landscape neither takes the screen for
	// itself nor finds room for a title.
	@Test
	@Config(qualifiers = "w640dp-h360dp-land", fontScale = 2f)
	public void inLandscapeTheLabelIsTheTitleAndTheFieldScrolls() {
		var dialog = ask(new WholeNumberRule(1, 240, 60, "main.frag", 60),
				"90");
		assertTrue(set(dialog).isEnabled());
		EditText field = dialog.findViewById(R.id.number);
		assertTrue((field.getImeOptions() &
				EditorInfo.IME_FLAG_NO_EXTRACT_UI) != 0);
		assertEquals("Frame rate limit",
				layout(dialog).getHint().toString());
		assertTrue(dialog.findViewById(R.id.number_scroll)
				instanceof android.widget.ScrollView);
	}

	@Test
	public void doneSetsAValidNumberAndSaysWhyNotOtherwise() {
		var dialog = ask(new WholeNumberRule(1, 240, 0, "", 0), "");
		EditText field = dialog.findViewById(R.id.number);
		type(dialog, "900");
		field.onEditorAction(EditorInfo.IME_ACTION_DONE);
		ShadowLooper.idleMainLooper();
		assertTrue(dialog.isShowing());
		assertEquals("1 to 240", layout(dialog).getError().toString());
		assertEquals(List.of(), controller.get().set);
		type(dialog, "45");
		field.onEditorAction(EditorInfo.IME_ACTION_DONE);
		ShadowLooper.idleMainLooper();
		assertFalse(dialog.isShowing());
		assertEquals(List.of("45"), controller.get().set);
	}

	@Test
	public void aStepTakesACommaAndSaysWhatItCannotTake() {
		var dialog = ask(new StepRule(Tuning.Type.FLOAT), "");
		type(dialog, "0,4");
		assertEquals("0,4", ((EditText) dialog.findViewById(R.id.number))
				.getText().toString());
		for (String wrong : new String[]{"0", "-1", "1e999999999",
				"1e-999999999", "a"}) {
			type(dialog, wrong);
			assertFalse(wrong, set(dialog).isEnabled());
			assertEquals("A number above 0",
					layout(dialog).getError().toString());
		}
		type(dialog, "0,4");
		set(dialog).performClick();
		ShadowLooper.idleMainLooper();
		assertEquals(List.of("0.4"), controller.get().set);
	}

	// Full width, Arabic digits and marks, spaces of any kind.
	@Test
	public void aNumberIsReadHoweverItsKeyboardWritesIt() {
		var dialog = ask(new StepRule(Tuning.Type.FLOAT), "");
		for (String typed : new String[]{"0.4", " 0,4\u00a0", "0\u30024",
				"\uff10\uff0e\uff14", "\u0660\u066b\u0664",
				"\u200f\u06f0\u066b\u06f4"}) {
			type(dialog, typed);
			assertTrue(typed, set(dialog).isEnabled());
			set(dialog).performClick();
			ShadowLooper.idleMainLooper();
			assertEquals(typed, "0.4", controller.get().set.get(
					controller.get().set.size() - 1));
			NumberDialog.show(controller.get().getSupportFragmentManager(),
					KEY, R.string.tuning_step_title, R.string.tuning_step_title,
					"", InputType.TYPE_CLASS_NUMBER,
					new StepRule(Tuning.Type.FLOAT));
			dialog = dialog();
		}
	}
}
