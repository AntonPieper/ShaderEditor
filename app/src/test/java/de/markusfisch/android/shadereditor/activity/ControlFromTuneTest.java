package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.slider.Slider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.TuningBar;

// Chosen in the menu of Tune: the number is a control, its slider stands in Adjust,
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
	public void whereNoneCanBeTheEntryIsOff() throws Exception {
		assertTrue(offered());
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("0.5;", "0.5;\n\tfloat a[3];"), "3");
		assertFalse(offered());
	}

	// Nothing changed, nothing to take back; then the number, or all.
	@Test
	public void theMenuTakesBackOneNumberOrAll() {
		assertFalse(TuningMenu.offers(screen.get(), R.string.tuning_back,
				"0.5"));
		assertFalse(TuningMenu.offers(screen.get(), R.string.tuning_revert));
		type("0.70");
		ReflectionHelpers.callInstanceMethod(bar(), "step",
				ReflectionHelpers.ClassParameter.from(boolean.class, true));
		type("0.30");
		TuningMenu.choose(screen.get(), R.string.tuning_back, "0.1");
		assertEquals(View.VISIBLE, bar().getVisibility());
		assertEquals(TEXT.replace("0.5", "0.70"), text());
		assertFalse(TuningMenu.offers(screen.get(), R.string.tuning_back,
				"0.1"));
		((TuningBar) bar()).undo();
		idle();
		assertEquals(TEXT.replace("0.5", "0.70").replace("0.1", "0.30"),
				text());
		TuningMenu.choose(screen.get(), R.string.tuning_revert);
		assertEquals(View.GONE, bar().getVisibility());
		assertEquals(TEXT, text());
	}

	// Of a colour the part its slider moved last.
	@Test
	public void aPartOfAColourGoesBackAlone() throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		String text = TEXT.replace("glow,", "0.4,");
		tune(text, "0.4");
		bar().findViewById(R.id.tuning_colour).performClick();
		idle();
		for (int i = 0; i < 2; ++i) {
			ReflectionHelpers.callInstanceMethod(bar(), "setColour",
					ReflectionHelpers.ClassParameter.from(int.class, i),
					ReflectionHelpers.ClassParameter.from(float.class, 0.9f));
		}
		idle();
		TuningMenu.choose(screen.get(), R.string.tuning_back, "0.1");
		assertEquals(View.VISIBLE, bar().findViewById(R.id.tuning_colours)
				.getVisibility());
		assertEquals(text.replace("0.4", "0.90"), text());
		((TuningBar) bar()).undo();
		idle();
		assertEquals(text.replace("0.4, 0.1", "0.90, 0.90"), text());
	}

	private boolean offered() {
		return TuningMenu.offers(screen.get(), R.string.tuning_control);
	}

	// Long enough to see what it did and decide, also while its slider is
	// moved.
	@Test
	public void renameStaysTenSeconds() {
		tap();
		awaitPanel();
		Screens.until("the message", () -> rename() != null);
		ShadowLooper.idleMainLooper(4, TimeUnit.SECONDS);
		assertNotNull(rename());
		for (int i = 0; i < 3; ++i) {
			Slider slider = slider(screen.get().findViewById(
					R.id.control_panel));
			float before = slider.getValue();
			long now = SystemClock.uptimeMillis();
			for (int action : new int[]{MotionEvent.ACTION_DOWN,
					MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP}) {
				int[] at = new int[2];
				slider.getLocationInWindow(at);
				MotionEvent event = MotionEvent.obtain(now,
						SystemClock.uptimeMillis(), action,
						at[0] + slider.getWidth() * (0.4f + i * 0.1f),
						at[1] + slider.getHeight() / 2f, 0);
				screen.get().dispatchTouchEvent(event);
				event.recycle();
				idle();
			}
			assertNotEquals(before, slider.getValue(), 0);
		}
		assertNotNull(rename());
		ShadowLooper.idleMainLooper(8, TimeUnit.SECONDS);
		assertNull(rename());
	}

	// Made anew it is another number's, whatever the name was before.
	@Test
	public void aNewControlStartsWithItsOwnNumber() throws Exception {
		tuneTwo();
		rename("Warmth");
		next();
		assertArrayEquals(new double[]{0.5}, value("VALUE"), 0);
		assertArrayEquals(new double[]{0.9}, value("WARMTH"), 1e-6);
	}

	@Test
	public void norAfterUndo() throws Exception {
		tuneTwo();
		ReflectionHelpers.callInstanceMethod(library(), "closeAdjust");
		code().getDocument().undo();
		Screens.settle(screen.get());
		next();
		assertArrayEquals(new double[]{0.5}, value("VALUE"), 0);
	}

	// Nor after its line was deleted by hand.
	@Test
	public void norAfterItsLineWasDeleted() throws Exception {
		tuneTwo();
		ReflectionHelpers.callInstanceMethod(library(), "closeAdjust");
		write(text().replaceAll("#pragma se control.*\n", ""));
		Screens.settle(screen.get());
		again("0.5;");
		tap();
		awaitPanel();
		Screens.settle(screen.get());
		assertArrayEquals(new double[]{0.5}, value("VALUE"), 0);
	}

	// What is judged is the colour shown, also before it is written.
	@Test
	public void aColourIsJudgedByWhatIsShown() throws Exception {
		colour("0.4", "1.5");
		assertFalse(offered());
		colour("1.5", "0.4");
		assertTrue(offered());
	}

	private void colour(String written, String shown) throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune(TEXT.replace("glow,", written + ","), written);
		type(shown);
		bar().findViewById(R.id.tuning_colour).performClick();
		idle();
		ReflectionHelpers.callInstanceMethod(bar(), "rest");
		idle();
	}

	// As the run a while after typing.
	@Test
	public void anotherRunBeforeItsBuildLosesNothing() {
		ReflectionHelpers.callInstanceMethod(library(), "controlFromTune",
				ReflectionHelpers.ClassParameter.from(boolean.class, false));
		Object files = ReflectionHelpers.getField(library(), "files");
		// Task by task, so that the build does not end before it.
		while (ReflectionHelpers.getField(files, "controlMade") == null) {
			ShadowLooper.runMainLooperOneTask();
		}
		ReflectionHelpers.callInstanceMethod(files, "runEdit");
		awaitPanel();
	}

	// Two of no name; the first is a control, at 0.9.
	private void tuneTwo() throws Exception {
		ReflectionHelpers.callInstanceMethod(bar(), "done");
		tune("precision highp float;\n\nvoid main() {\n\tfloat w = 0.5;\n" +
				"\tfloat c = 0.50;\n\tgl_FragColor = vec4(w, c, 0.2, 1.0);" +
				"\n}\n", "0.5;");
		tap();
		awaitPanel();
		Screens.settle(screen.get());
		Adjusting adjusting = adjusting();
		adjusting.choose(adjusting.controls().get(0), new double[]{0.9});
		Screens.settle(screen.get());
		assertArrayEquals(new double[]{0.9}, value("VALUE"), 1e-6);
	}

	private void next() throws Exception {
		ReflectionHelpers.callInstanceMethod(library(), "closeAdjust");
		idle();
		again("0.50");
		tap();
		awaitPanel();
		Screens.settle(screen.get());
	}

	private void again(String number) {
		int at = text().indexOf(number) + 1;
		code().getDocument().select(at, at);
		idle();
		ReflectionHelpers.callInstanceMethod(library(), "tune");
		idle();
	}

	private void write(String text) {
		CodeView code = code();
		InputConnection keyboard = code.onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(0, code.getDocument().text().length());
		keyboard.commitText(text, 1);
		idle();
	}

	private void rename(String to) {
		Screens.until("the message", () -> rename() != null);
		rename().performClick();
		idle();
		var dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		((TextView) dialog.findViewById(R.id.name)).setText(to);
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		Screens.settle(screen.get());
	}

	private Adjusting adjusting() {
		return ReflectionHelpers.getField(library(), "adjusting");
	}

	private double[] value(String constant) {
		for (Control control : adjusting().controls()) {
			if (control.constant().equals(constant)) {
				return adjusting().value(control);
			}
		}
		throw new AssertionError(constant + " in " + text());
	}

	private View rename() {
		View action = screen.get().findViewById(
				com.google.android.material.R.id.snackbar_action);
		return action != null && action.isShown() ? action : null;
	}

	private static Slider slider(View view) {
		if (view instanceof Slider slider && view.isShown()) {
			return slider;
		}
		for (int i = 0; view instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			Slider found = slider(group.getChildAt(i));
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private void tap() {
		TuningMenu.choose(screen.get(), R.string.tuning_control);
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
		ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
	}
}
