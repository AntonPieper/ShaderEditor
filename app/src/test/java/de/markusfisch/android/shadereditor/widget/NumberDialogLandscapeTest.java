package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.text.InputType;
import android.view.View;
import android.view.View.MeasureSpec;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.textfield.TextInputLayout;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.Tuning;

// What a keyboard in landscape leaves: 205dp from the top, the status bar
// of 24dp with them. Field, line and both buttons are whole in it, without a
// scroll; text is measured as it is drawn.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35)
public class NumberDialogLandscapeTest {
	@Rule
	public final Screens screens = new Screens();

	private static final int HEIGHT = 205 - 24;
	private static final String KEY = "test";

	public static class Screen extends AppCompatActivity {
		@Override
		protected void onCreate(android.os.Bundle state) {
			setTheme(R.style.Theme_ShaderEditor);
			super.onCreate(state);
		}
	}

	private ActivityController<Screen> controller;

	private AlertDialog dialog() {
		ShadowLooper.idleMainLooper();
		return (AlertDialog) ((DialogFragment) controller.get()
				.getSupportFragmentManager().findFragmentByTag(KEY))
				.requireDialog();
	}

	// The longest titles and lines.
	private void everyFieldFits() {
		fits(R.string.passes_size_title, "abc",
				new ShareRules.PassSize("a.frag", 1, 4096));
		fits(R.string.passes_size_title, "99999x99999",
				new ShareRules.PassSize("a.frag", 1, 4096));
		fits(R.string.passes_quality_label, "9",
				new ShareRules.Quality(4096));
		fits(R.string.tuning_step_title, "-1",
				new StepRule(Tuning.Type.INT));
		fits(R.string.passes_limit_menu, "900",
				new WholeNumberRule(1, 240, 60, "main.frag", 60));
	}

	private void fits(int title, String text, NumberDialog.Rule rule) {
		controller = screens.build(Screen.class).setup();
		NumberDialog.show(controller.get().getSupportFragmentManager(), KEY,
				title, title, text, InputType.TYPE_CLASS_TEXT, rule);
		check(dialog(), text);
		// Turned away and back, text and reason are there again.
		var line = line(dialog());
		controller.recreate();
		assertEquals(text, ((EditText) dialog().findViewById(R.id.number))
				.getText().toString());
		assertEquals(line, line(dialog()));
		check(dialog(), text);
	}

	private static String line(AlertDialog dialog) {
		return ((TextView) dialog.findViewById(R.id.number_line)).getText()
				.toString();
	}

	private void check(AlertDialog dialog, String text) {
		var metrics = controller.get().getResources().getDisplayMetrics();
		View window = dialog.getWindow().getDecorView();
		window.measure(MeasureSpec.makeMeasureSpec(metrics.widthPixels,
				MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(
				Math.round(HEIGHT * metrics.density), MeasureSpec.AT_MOST));
		window.layout(0, 0, window.getMeasuredWidth(),
				window.getMeasuredHeight());
		ViewGroup scroll = dialog.findViewById(R.id.number_scroll);
		View content = scroll.getChildAt(0);
		String what = text + ": " + content.getHeight() + " in " +
				scroll.getHeight();
		assertTrue(what, content.getHeight() <= scroll.getHeight());
		assertEquals(0, scroll.getScrollY());
		assertNull(dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null &&
				dialog.getButton(AlertDialog.BUTTON_POSITIVE).isShown()
				? "a button bar too" : null);
		for (int id : new int[]{R.id.number_layout, R.id.number_line,
				R.id.number_cancel, R.id.number_set}) {
			View view = dialog.findViewById(id);
			var seen = new Rect();
			assertNotNull(view);
			assertTrue(what, view.getGlobalVisibleRect(seen));
			assertEquals(what, view.getHeight(), seen.height());
			assertEquals(what, view.getWidth(), seen.width());
		}
		TextView line = dialog.findViewById(R.id.number_line);
		assertTrue(line.getText().toString(), line.getLineCount() <= 2);
		int least = Math.round(48 * metrics.density);
		for (int id : new int[]{R.id.number_cancel, R.id.number_set}) {
			View button = dialog.findViewById(id);
			assertTrue(what, button.getWidth() >= least &&
					button.getHeight() >= least);
		}
		View field = dialog.findViewById(R.id.number);
		assertTrue(what, field.getWidth() >= 3 * least);
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-night-xhdpi")
	public void wideEnglish() {
		everyFieldFits();
	}

	@Test
	@Config(qualifiers = "w592dp-h360dp-land-night-xhdpi", fontScale = 2f)
	public void narrowEnglishLarge() {
		everyFieldFits();
	}

	@Test
	@Config(qualifiers = "ru-w640dp-h360dp-land-night-xhdpi", fontScale = 2f)
	public void wideRussianLarge() {
		everyFieldFits();
	}

	@Test
	@Config(qualifiers = "ru-w592dp-h360dp-land-night-xhdpi", fontScale = 2f)
	public void narrowRussianLarge() {
		everyFieldFits();
	}

	@Test
	@Config(qualifiers = "ru-w592dp-h360dp-land-night-xhdpi")
	public void narrowRussian() {
		everyFieldFits();
	}

	@Test
	@Config(qualifiers = "w360dp-h640dp-night-xhdpi")
	public void aTurnBetweenTheTwoLayoutsKeepsTextAndReason() {
		controller = screens.build(Screen.class).setup();
		NumberDialog.show(controller.get().getSupportFragmentManager(), KEY,
				R.string.passes_limit_menu, R.string.passes_limit_field, "",
				InputType.TYPE_CLASS_NUMBER,
				new WholeNumberRule(1, 240, 0, "", 0));
		((EditText) dialog().findViewById(R.id.number)).getText()
				.append("900");
		for (String turned : new String[]{"+w640dp-h360dp-land",
				"+w360dp-h640dp-port", "+w640dp-h360dp-land"}) {
			RuntimeEnvironment.setQualifiers(turned);
			controller.configurationChange();
			var dialog = dialog();
			assertEquals(turned, "900", ((EditText) dialog.findViewById(
					R.id.number)).getText().toString());
			boolean land = turned.endsWith("land");
			assertEquals(turned, "1 to 240", land
					? line(dialog)
					: ((TextInputLayout) dialog.findViewById(
					R.id.number_layout)).getError().toString());
		}
	}

	@Test
	@Config(qualifiers = "w592dp-h360dp-land-night-xhdpi")
	public void doneOnAWrongValueKeepsTheReasonInSight() {
		controller = screens.build(Screen.class).setup();
		NumberDialog.show(controller.get().getSupportFragmentManager(), KEY,
				R.string.passes_limit_menu, R.string.passes_limit_field,
				"900", InputType.TYPE_CLASS_NUMBER,
				new WholeNumberRule(1, 240, 0, "", 0));
		var dialog = dialog();
		((EditText) dialog.findViewById(R.id.number))
				.onEditorAction(EditorInfo.IME_ACTION_DONE);
		ShadowLooper.idleMainLooper();
		assertTrue(dialog.isShowing());
		check(dialog, "900");
	}
}
