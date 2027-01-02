package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.TuningRuler;

// The chips of a vector's parts are whole: part and value, or where one of
// them cannot hold that, all their part alone. A drag changes nothing of it
// until the finger is off, and a screen reader hears both.
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 35)
public class TuningChipsTest {
	@Rule
	public final Screens screens = new Screens();

	@Parameters(name = "{0} x{1} {2}")
	public static List<Object[]> cases() {
		List<Object[]> cases = new ArrayList<>();
		for (String size : new String[]{"en-w360dp-h640dp-port",
				"en-w320dp-h640dp-port", "ru-w320dp-h640dp-port",
				"en-w640dp-h360dp-land"}) {
			for (float font : new float[]{1, 1.3f, 2}) {
				for (String number : new String[]{"0.50",
						"vec2(0.50, 0.25)", "vec3(0.50, 0.25, 0.75)",
						"vec4(0.50, 0.25, 0.75, 1.00)",
						"vec4(0.50, -10.25, 0.75, 1.00)",
						"vec4(1., 0., 0., 1.)"}) {
					cases.add(new Object[]{size, font, number});
				}
			}
		}
		return cases;
	}

	private final String number;
	private final Object curves;
	private ActivityController<MainActivity> screen;

	public TuningChipsTest(String size, float font, String number) {
		this.number = number;
		RuntimeEnvironment.setQualifiers(size + "-mdpi");
		curves = Screens.growTextLinearly();
		RuntimeEnvironment.setFontScale(font);
	}

	@After
	public void end() {
		Screens.growTextAsBefore(curves);
	}

	@Test
	public void theChipsAreWhole() throws Exception {
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		CodeView code = KeysStepAsideTest.shownCode(screen.get());
		InputConnection keyboard = code.onCreateInputConnection(
				new EditorInfo());
		String text = "void main() {\n\tfloat a = " + number +
				(number.startsWith("vec") ? ".x" : "") + ";\n}\n";
		keyboard.setSelection(0, code.getDocument().text().length());
		keyboard.commitText(text, 1);
		String[] values = number.startsWith("vec")
				? number.substring(5, number.length() - 1).split(", ")
				// A number alone has no chips.
				: new String[0];
		int at = text.indexOf(values.length > 0 ? values[0] : number) + 1;
		keyboard.setSelection(at, at);
		idle();
		ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(screen.get(), "screen"), "tune");
		idle();

		if (values.length == 0) {
			check(values);
			return;
		}
		// The tuned one is as the field has it.
		String first = value();
		values[0] = first;
		check(values);

		// A drag changes no chip's kind before the finger is off.
		TuningRuler.Listener ruler = ReflectionHelpers.getField(
				screen.get().findViewById(R.id.tuning_ruler), "listener");
		boolean letters = letters();
		ruler.onDragStart();
		ruler.onSteps(-2000);
		idle();
		assertEquals(letters, letters());
		ruler.onRest();
		idle();
		values[0] = value();
		check(values);

		// A grown value, its part left and picked again.
		((TextView) screen.get().findViewById(R.id.tuning_value))
				.setText("-10.25");
		ReflectionHelpers.callInstanceMethod(
				screen.get().findViewById(R.id.tuning_bar), "settle");
		idle();
		values[0] = "-10.25";
		check(values);
		pick(1);
		check(values);
		pick(0);
		check(values);

		// And back to a short one.
		((TextView) screen.get().findViewById(R.id.tuning_value))
				.setText(first);
		ReflectionHelpers.callInstanceMethod(
				screen.get().findViewById(R.id.tuning_bar), "settle");
		idle();
		values[0] = value();
		check(values);
	}

	private String value() {
		return ((TextView) screen.get().findViewById(R.id.tuning_value))
				.getText().toString();
	}

	private boolean letters() {
		ViewGroup parts = screen.get().findViewById(R.id.tuning_parts);
		return ((TextView) parts.getChildAt(0)).length() == 1;
	}

	private void pick(int part) {
		((ViewGroup) screen.get().findViewById(R.id.tuning_parts))
				.getChildAt(part).performClick();
		idle();
	}

	// The chips of these values: whole, all of one kind.
	private void check(String[] values) {
		ViewGroup parts = screen.get().findViewById(R.id.tuning_parts);
		assertEquals(values.length, parts.getChildCount());
		int letters = 0;
		boolean allFit = true;
		for (int i = 0; i < values.length; ++i) {
			TextView chip = (TextView) parts.getChildAt(i);
			String letter = "xyzw".substring(i, i + 1);
			String full = letter + " " + values[i];
			String shown = chip.getText().toString();
			float room = chip.getWidth() - chip.getCompoundPaddingLeft() -
					chip.getCompoundPaddingRight();
			assertEquals(full, String.valueOf(chip.getContentDescription()));
			assertTrue(shown + " in " + room, chip.getPaint()
					.measureText(shown) <= room);
			assertEquals(1, chip.getLayout().getLineCount());
			assertTrue("48 dp: " + chip.getHeight(), chip.getHeight() >= 48);
			allFit &= chip.getPaint().measureText(full) <= room;
			if (shown.equals(letter)) {
				++letters;
			} else {
				assertEquals(full, shown);
			}
		}
		assertEquals(allFit ? 0 : values.length, letters);
		View colour = screen.get().findViewById(R.id.tuning_colour);
		if (colour.isShown()) {
			assertTrue(colour.getRight() <= ((View) colour.getParent())
					.getWidth());
		}
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
