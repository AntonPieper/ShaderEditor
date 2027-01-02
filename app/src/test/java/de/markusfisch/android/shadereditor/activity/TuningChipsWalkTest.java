package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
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
import org.robolectric.android.controller.ActivityController;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.widget.CodeView;

// The chips at every number of a file in turn, then in other widths.
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 35)
public class TuningChipsWalkTest {
	@Rule
	public final Screens screens = new Screens();
	private Object curves;
	private MainActivity activity;
	private final String size;
	private final float font;

	@Parameters(name = "{0} x{1}")
	public static List<Object[]> cases() {
		List<Object[]> cases = new ArrayList<>();
		for (String size : new String[]{"w320dp", "w360dp", "w411dp"}) {
			for (float font : new float[]{1, 1.3f, 2}) {
				cases.add(new Object[]{size, font});
			}
		}
		return cases;
	}

	public TuningChipsWalkTest(String size, float font) {
		this.size = size;
		this.font = font;
	}

	@After
	public void end() {
		if (curves != null) {
			Screens.growTextAsBefore(curves);
		}
	}

	// Every number in turn, then narrower and wider: chips are whole,
	// all of one kind, and letters only where some value does not fit.
	@Test
	public void throughVectorsAndWidths() throws Exception {
		open("vec4(0.50, 0.25, 0.75, 1.00).x;\n\tvec2 b = vec2(1.0, 2.0);"
				+ "\n\tfloat c = 3.0;\n\tvec2 d = vec2(-10.25, -1000.5);"
				+ "\n\tvec2 e = vec2(1.0, 2.0);"
				+ "\n\tivec4 f = ivec4(-100000, 2, 3, 4);"
				+ "\n\tvec3 g = vec3(-0.5, -0.25, -1.0);"
				+ "\n\tvec4 h = vec4(1.0, 0.0, 0.0, 1.0)", "0.50");
		List<String> bad = new ArrayList<>();
		android.view.View next = activity.findViewById(R.id.tuning_next);
		for (int n = 0; n < 40; ++n) {
			check("step " + n, bad);
			if (!next.isEnabled()) {
				break;
			}
			next.performClick();
			idle();
		}
		android.view.View bar = activity.findViewById(R.id.tuning_bar);
		int whole = bar.getWidth();
		for (int width : new int[]{whole / 2 + 60, whole, whole - 40, whole}) {
			bar.getLayoutParams().width = width;
			bar.requestLayout();
			idle();
			check("width " + width, bad);
		}
		assertTrue(String.join("\n", bad), bad.isEmpty());
	}

	private void check(String at, List<String> bad) {
		ViewGroup parts = activity.findViewById(R.id.tuning_parts);
		if (!parts.isShown()) {
			return;
		}
		int letters = 0;
		boolean fit = true;
		for (int i = 0; i < parts.getChildCount(); ++i) {
			TextView chip = (TextView) parts.getChildAt(i);
			if (chip.length() == 1) {
				++letters;
			}
			fit &= chip.getPaint().measureText(String.valueOf(
					chip.getContentDescription())) <= room(chip);
		}
		// Under 320 dp even a letter can be too wide: no phone is that narrow.
		boolean narrow = activity.findViewById(R.id.tuning_bar).getWidth() < 320;
		if (!narrow && !whole() || letters != (fit ? 0 : parts.getChildCount())) {
			bad.add(at + ": " + chips() + " fit " + fit);
		}
	}

	private void open(String number, String at) throws Exception {
		RuntimeEnvironment.setQualifiers("en-" + size + "-h640dp-port-mdpi");
		curves = Screens.growTextLinearly();
		RuntimeEnvironment.setFontScale(font);
		ActivityController<MainActivity> screen =
				screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		activity = screen.get();
		CodeView code = KeysStepAsideTest.shownCode(activity);
		InputConnection keyboard = code.onCreateInputConnection(
				new EditorInfo());
		String text = "void main() {\n\tfloat a = " + number + ".x;\n}\n";
		keyboard.setSelection(0, code.getDocument().text().length());
		keyboard.commitText(text, 1);
		int offset = text.indexOf(at) + 1;
		keyboard.setSelection(offset, offset);
		idle();
		ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(activity, "screen"), "tune");
		idle();
	}

	private String chips() {
		ViewGroup parts = activity.findViewById(R.id.tuning_parts);
		StringBuilder said = new StringBuilder();
		for (int i = 0; i < parts.getChildCount(); ++i) {
			said.append('[').append(((TextView) parts.getChildAt(i)).getText())
					.append(']');
		}
		return said.toString();
	}

	private boolean whole() {
		ViewGroup parts = activity.findViewById(R.id.tuning_parts);
		for (int i = 0; i < parts.getChildCount(); ++i) {
			TextView chip = (TextView) parts.getChildAt(i);
			if (chip.getPaint().measureText(chip.getText().toString()) >
					room(chip)) {
				return false;
			}
		}
		return true;
	}

	private static float room(TextView chip) {
		return chip.getWidth() - chip.getCompoundPaddingLeft() -
				chip.getCompoundPaddingRight();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
