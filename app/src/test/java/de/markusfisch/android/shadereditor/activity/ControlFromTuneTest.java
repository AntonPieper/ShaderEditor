package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;


import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.widget.CodeView;

// A turn keeps the tuning bar and its step field (EDITOR 16).
// One tap in Tune: the number is a control, its slider stands in Adjust,
// and one step of Undo takes it back.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h923dp-port-420dpi")
public class ControlFromTuneTest {
	private static final String TEXT = "precision highp float;\n\n" +
			"void main() {\n\tfloat glow = 0.5;\n" +
			"\tgl_FragColor = vec4(glow, 0.1, 0.2, 1.0);\n}\n";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void open() throws Exception {
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		tune(TEXT, "0.5");
	}

	private void tune(String text, String number) throws Exception {
		CodeView code = KeysStepAsideTest.shownCode(screen.get());
		InputConnection keyboard = code.onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(0, code.getDocument().text().length());
		keyboard.commitText(text, 1);
		int at = text.indexOf(number) + 1;
		keyboard.setSelection(at, at);
		idle();
		ReflectionHelpers.callInstanceMethod(library(), "tune");
		idle();
	}

	@Test
	public void theNumberTunedStandsInAdjust() throws Exception {
		type("-0.7");
		tap();
		awaitPanel();
		assertEquals(View.GONE, bar().getVisibility());
		assertEquals(TEXT.replace("void", "#pragma se control min=-2 max=2\n" +
				"const float GLOW = -0.70;\n\nvoid").replace("0.5", "GLOW"),
				text());
		// The value tuned is a step of its own.
		code().getDocument().undo();
		assertEquals(TEXT.replace("0.5", "-0.70"), text());
		code().getDocument().undo();
		assertEquals(TEXT, text());
	}

	@Test
	public void aColourIsOneControl() throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("glow,", "0.4,"), "0.4");
		bar().findViewById(R.id.tuning_colour).performClick();
		idle();
		tap();
		awaitPanel();
		assertTrue(text(), text().contains("#pragma se control\n" +
				"const vec3 COLOR = vec3(0.4, 0.1, 0.2);\n"));
		assertTrue(text(), text().contains("vec4(COLOR, 1.0)"));
	}

	// A control already: nothing is written.
	@Test
	public void aControlsNumberLeadsToItsSlider() throws Exception {
		tap();
		awaitPanel();
		String made = text();
		ReflectionHelpers.callInstanceMethod(library(), "closeAdjust");
		idle();
		tune(made, "0.5");
		tap();
		awaitPanel();
		assertEquals(made, text());
	}

	@Test
	public void whereNoneCanBeTheButtonIsOff() throws Exception {
		assertTrue(bar().findViewById(R.id.tuning_control).isEnabled());
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("0.5;", "0.5;\n\tfloat a[3];"), "3");
		assertFalse(bar().findViewById(R.id.tuning_control).isEnabled());
	}

	private void tap() {
		bar().findViewById(R.id.tuning_control).performClick();
		idle();
	}

	private void awaitPanel() {
		Screens.until("the panel", () -> screen.get().findViewById(
				R.id.control_panel).getVisibility() == View.VISIBLE);
	}

	private String text() {
		return code().getDocument().text().toString();
	}

	private void type(String typed) {
		((TextView) bar().findViewById(R.id.tuning_value)).setText(typed);
		ReflectionHelpers.callInstanceMethod(bar(), "settle");
		idle();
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
