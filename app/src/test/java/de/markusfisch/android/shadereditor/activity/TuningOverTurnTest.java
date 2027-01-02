package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.math.BigDecimal;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.tuning.TuningSession;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.TuningBar;

// A turn keeps the tuning bar and its step field (EDITOR 16).
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h923dp-port-420dpi")
public class TuningOverTurnTest {
	private static final String TEXT =
			"void main() {\n\tgl_FragColor = vec4(0.5, 0.0, 0.0, 1.0);\n}\n";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void tune() throws Exception {
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		tune(TEXT);
		assertEquals("0.5", value());
	}

	private void tune(String text) throws Exception {
		CodeView code = KeysStepAsideTest.shownCode(screen.get());
		InputConnection keyboard = code.onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(0, code.getDocument().text().length());
		keyboard.commitText(text, 1);
		int at = text.indexOf("0.5") + 1;
		keyboard.setSelection(at, at);
		idle();
		ReflectionHelpers.callInstanceMethod(library(), "tune");
		idle();
	}

	@Test
	public void theBarStandsAgainAtTheNumberWithItsStep() {
		step("0.01");
		turn();
		assertEquals(View.VISIBLE, bar().getVisibility());
		assertEquals("0.5", value());
		assertEquals("0.01", stepText());
		assertNull(dialog());
	}

	@Test
	public void theStepFieldStandsAgainWithWhatWasTyped() {
		ReflectionHelpers.callInstanceMethod(bar(), "typeStep");
		idle();
		field().setText("0.25");
		turn();
		turn();
		assertEquals(View.VISIBLE, bar().getVisibility());
		assertEquals("0.25", field().getText().toString());
		((AlertDialog) dialog().requireDialog())
				.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertEquals("0.25", stepText());
	}

	// Compare is off then, and still reaches the start.
	@Test
	public void compareIsOffAfterATurnAndStillCompares() {
		MaterialButton compare = compare();
		assertEquals(false, compare.isEnabled());
		bar().findViewById(R.id.tuning_increase).performClick();
		idle();
		String tried = value();
		assertEquals(true, compare.isEnabled());
		compare.performClick();
		idle();
		assertEquals("0.5", value());
		turn();
		assertEquals(tried, value());
		assertEquals(false, compare().isChecked());
		compare().performClick();
		idle();
		assertEquals("0.5", value());
	}

	private MaterialButton compare() {
		return bar().findViewById(R.id.tuning_before);
	}

	// This number alone goes back, with what its value needed round it.
	@Test
	public void backToTheStartIsOneUndoAlsoOverATurn() throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		String text = TEXT.replace("0.5", "1.0 -0.5");
		tune(text);
		type("-0.25");
		ReflectionHelpers.callInstanceMethod(bar(), "step",
				ReflectionHelpers.ClassParameter.from(boolean.class, true));
		type("0.75");
		ReflectionHelpers.callInstanceMethod(bar(), "step",
				ReflectionHelpers.ClassParameter.from(boolean.class, false));
		turn();
		String tried = text();
		assertEquals(text.replace("0.5, 0.0", "(-0.25), 0.75"), tried);
		TuningMenu.choose(screen.get(), R.string.tuning_back, "0.5");
		assertEquals("0.5", value());
		assertEquals(text.replace("0.5, 0.0", "0.5, 0.75"), text());
		((TuningBar) bar()).undo();
		idle();
		assertEquals("-0.25", value());
		assertEquals(tried, text());
		// Written again as its place needs it.
		type("-0.125");
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		idle();
		assertEquals(tried.replace("-0.25", "-0.125"), text());
	}

	// What was tried is written once, one step of Undo.
	@Test
	public void theValueTriedOverATurnIsOneStepOfUndo() {
		bar().findViewById(R.id.tuning_increase).performClick();
		idle();
		String tried = value();
		turn();
		assertEquals(tried, value());
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		idle();
		var document = code().getDocument();
		assertEquals(TEXT.replace("0.5", tried), document.text().toString());
		document.undo();
		assertEquals(TEXT, document.text().toString());
	}

	// Written in another length, with a sign.
	@Test
	public void aNegativeValueIsFoundAgain() {
		((TextView) bar().findViewById(R.id.tuning_value)).setText("-0.25");
		ReflectionHelpers.callInstanceMethod(bar(), "settle");
		idle();
		turn();
		assertEquals(View.VISIBLE, bar().getVisibility());
		assertEquals("-0.25", value());
	}

	// After a minus it is written in parentheses.
	@Test
	public void aValueInParenthesesIsFoundAgain() throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		String text = TEXT.replace("0.5", "1.0 - 0.5");
		tune(text);
		((TextView) bar().findViewById(R.id.tuning_value)).setText("-0.25");
		turn();
		assertEquals(text.replace("0.5", "(-0.25)"),
				code().getDocument().text().toString());
		assertEquals(View.VISIBLE, bar().getVisibility());
		assertEquals("-0.25", value());
		turn();
		assertEquals("-0.25", value());
	}

	// Both change their length; one only looked at writes nothing.
	@Test
	public void theNumbersBeforeItOnItsLineMoveIt() {
		((TextView) bar().findViewById(R.id.tuning_value)).setText("0.12345");
		ReflectionHelpers.callInstanceMethod(bar(), "step",
				ReflectionHelpers.ClassParameter.from(boolean.class, true));
		((TextView) bar().findViewById(R.id.tuning_value)).setText("-7.25");
		turn();
		assertEquals("-7.25", value());
		turn();
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		idle();
		assertEquals(true, ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(screen.get(), "editorFragment"),
				"isCodeVisible"));
		var document = code().getDocument();
		assertEquals(TEXT.replace("0.5, 0.0", "0.12345, -7.25"),
				document.text().toString());
		document.undo();
		document.undo();
		assertEquals(TEXT, document.text().toString());
	}

	// Over a turn too, they reach the values from when the bar opened, also
	// of a number tuned before it; a negative one byte for byte.
	@Test
	public void beforeAndRevertReachTheStartsOverTurns() throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		String text = TEXT.replace("0.5", "1.0 - 0.5");
		tune(text);
		type("-0.25");
		ReflectionHelpers.callInstanceMethod(bar(), "step",
				ReflectionHelpers.ClassParameter.from(boolean.class, true));
		type("0.75");
		turn();
		turn();
		String tried = text.replace("0.5, 0.0", "(-0.25), 0.75");
		assertEquals(tried, code().getDocument().text().toString());
		TuningSession session = ReflectionHelpers.getField(library(),
				"tuning");
		assertEquals("0.0", session.tuned().start());
		ReflectionHelpers.callInstanceMethod(bar(), "revert");
		idle();
		assertEquals(text, code().getDocument().text().toString());
	}

	// Written after a word, a positive value gets a space: not left behind.
	@Test
	public void revertTakesTheSpaceAfterAWordWithIt() throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		String text = "float f() {\n\treturn-0.5;\n}\n" +
				TEXT.replace("0.5", "f()");
		tune(text);
		type("0.25");
		turn();
		assertEquals(text.replace("return-0.5", "return 0.25"), text());
		ReflectionHelpers.callInstanceMethod(bar(), "revert");
		idle();
		assertEquals(text, text());
	}

	private String text() {
		return code().getDocument().text().toString();
	}

	private void type(String typed) {
		((TextView) bar().findViewById(R.id.tuning_value)).setText(typed);
		ReflectionHelpers.callInstanceMethod(bar(), "settle");
		idle();
	}

	// The first screen goes before its bar stood again.
	@Test
	public void twoTurnsAtOnceKeepTheBarAndTheStepField() {
		ReflectionHelpers.callInstanceMethod(bar(), "typeStep");
		idle();
		field().setText("0.25");
		screen.recreate();
		screen.recreate();
		turn();
		assertEquals(View.VISIBLE, bar().getVisibility());
		assertEquals("0.25", field().getText().toString());
	}

	// The next number is not shown with the colour sliders of the last,
	// whose fourth would reach past its end.
	@Test
	public void aColourDoneLeavesNoSlidersForTheNextNumber() throws Exception {
		colour("vec4(0.5, 0.0, 0.0, 1.0)");
		assertEquals(4, sliders());
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("vec4(0.5, 0.0, 0.0, 1.0)",
				"vec4(vec3(0.5, 0.0, 0.0), 1.0)"));
		assertNumbersShown();
		bar().findViewById(R.id.tuning_colour).performClick();
		idle();
		assertEquals(3, sliders());
	}

	@Test
	public void aColourDoneLeavesNoneAfterAFloatOrATurn() throws Exception {
		colour("vec4(0.5, 0.0, 0.0, 1.0)");
		turn();
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("vec4(0.5, 0.0, 0.0, 1.0)", "vec4(0.5)"));
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		colour("vec4(0.5, 0.0, 0.0, 1.0)");
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("vec4(0.5, 0.0, 0.0, 1.0)", "vec4(0.5)"));
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("vec4(0.5, 0.0, 0.0, 1.0)",
				"vec4(vec3(0.5, 0.0, 0.0), 1.0)"));
		assertNumbersShown();
	}

	// A vec2 is no colour, and has no swatch.
	@Test
	public void theNextNumberNoColourIsShownAsNumber() throws Exception {
		colour("vec4(vec3(0.5, 0.0, 0.0), vec2(0.1, 0.2).x)");
		for (int i = 0; i < 3; ++i) {
			ReflectionHelpers.callInstanceMethod(bar(), "step",
					ReflectionHelpers.ClassParameter.from(boolean.class, true));
		}
		idle();
		assertEquals("0.1", value());
		assertNumbersShown();
	}

	// Its slider selects it under the finger.
	@Test
	public void aPartWrittenAsAnIntKeepsColourMode() throws Exception {
		colour("vec4(0.5, 0, 0.0, 1.0)");
		ReflectionHelpers.callInstanceMethod(bar(), "setColour",
				ReflectionHelpers.ClassParameter.from(int.class, 1),
				ReflectionHelpers.ClassParameter.from(float.class, 0.73f));
		idle();
		assertEquals(View.VISIBLE, bar().findViewById(R.id.tuning_colours)
				.getVisibility());
		// The swatch is the way back.
		assertEquals(View.VISIBLE, bar().findViewById(R.id.tuning_colour)
				.getVisibility());
		// The slider writes what it shows.
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		idle();
		assertEquals(TEXT.replace("0.5, 0.0,", "0.5, 0.73,"),
				text());
	}

	// Opened on it, it steps as when its slider, Next or a turn leads there.
	@Test
	public void aWholePartOfAColourStepsTheSameHoweverReached()
			throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		String text = TEXT.replace("0.5, 0.0,", "0.5, 0,");
		tune(text);
		ReflectionHelpers.callInstanceMethod(bar(), "selectPart",
				ReflectionHelpers.ClassParameter.from(int.class, 1));
		idle();
		assertEquals("0.1", stepText());
	}

	// Its step menu is built round the step of its start, not of what the
	// text says now.
	@Test
	public void aTunedWholePartReachedAgainKeepsItsFirstStep()
			throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("0.5, 0.0,", "0.5, 0,"));
		for (int i : new int[]{1, -1, 0, 1}) {
			if (i < 0) {
				type("0.73");
				continue;
			}
			ReflectionHelpers.callInstanceMethod(bar(), "selectPart",
					ReflectionHelpers.ClassParameter.from(int.class, i));
			idle();
		}
		assertEquals("0.73", value());
		assertEquals(new BigDecimal("0.1"),
				((TuningBar) bar()).tuned().firstStep());
	}

	private void colour(String vector) throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("vec4(0.5, 0.0, 0.0, 1.0)", vector));
		bar().findViewById(R.id.tuning_colour).performClick();
		idle();
	}

	private int sliders() {
		return ((ViewGroup) bar().findViewById(R.id.tuning_colours))
				.getChildCount();
	}

	private void assertNumbersShown() {
		assertEquals(View.GONE, bar().findViewById(R.id.tuning_colours)
				.getVisibility());
		assertEquals(View.VISIBLE, bar().findViewById(R.id.tuning_numbers)
				.getVisibility());
		assertEquals(View.VISIBLE, bar().findViewById(R.id.tuning_step)
				.getVisibility());
	}

	private void turn() {
		screen.recreate();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		idle();
	}

	private void step(String step) {
		ReflectionHelpers.callInstanceMethod(bar(), "setStep",
				ReflectionHelpers.ClassParameter.from(BigDecimal.class,
						new BigDecimal(step)));
	}

	private String value() {
		return ((TextView) bar().findViewById(R.id.tuning_value)).getText()
				.toString();
	}

	private String stepText() {
		Object tuned = ReflectionHelpers.getField(bar(), "tuned");
		return ((BigDecimal) ReflectionHelpers.callInstanceMethod(tuned,
				"step")).toPlainString();
	}

	private DialogFragment dialog() {
		Fragment found = screen.get().getSupportFragmentManager()
				.findFragmentByTag("tuning_step");
		return (DialogFragment) found;
	}

	private EditText field() {
		assertNotNull(dialog());
		return dialog().requireDialog().findViewById(R.id.number);
	}

	private View bar() {
		return screen.get().findViewById(R.id.tuning_bar);
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private CodeView code() {
		Object fragment = ReflectionHelpers.getField(screen.get(),
				"editorFragment");
		return ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(fragment, "editor"), "view");
	}

	private static void idle() {
		ShadowLooper.idleMainLooper(500,
				java.util.concurrent.TimeUnit.MILLISECONDS);
	}
}
