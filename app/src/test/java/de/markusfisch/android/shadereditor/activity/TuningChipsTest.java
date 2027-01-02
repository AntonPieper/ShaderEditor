package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.text.Layout;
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

// The chips of a vector's parts say their part and value whole.
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 35)
public class TuningChipsTest {
	@Rule
	public final Screens screens = new Screens();

	@Parameters(name = "{0} x{1} {2}")
	public static List<Object[]> cases() {
		List<Object[]> cases = new ArrayList<>();
		for (String size : new String[]{"w360dp-h640dp-port",
				"w320dp-h640dp-port", "w640dp-h360dp-land"}) {
			for (float font : new float[]{1, 1.3f, 2}) {
				for (String value : new String[]{"vec2(0.50, 0.25)",
						"vec3(0.50, 0.25, 0.75)",
						"vec4(0.50, 0.25, 0.75, 1.00)"}) {
					cases.add(new Object[]{size, font, value});
				}
			}
		}
		return cases;
	}

	private final String value;
	private final Object curves;

	public TuningChipsTest(String size, float font, String value) {
		this.value = value;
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
		ActivityController<MainActivity> screen =
				screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		CodeView code = KeysStepAsideTest.shownCode(screen.get());
		InputConnection keyboard = code.onCreateInputConnection(
				new EditorInfo());
		String text = "void main() {\n\tgl_FragColor = " + value + ".xyyx;\n}\n";
		keyboard.setSelection(0, code.getDocument().text().length());
		keyboard.commitText(text, 1);
		int at = text.indexOf("0.50") + 1;
		keyboard.setSelection(at, at);
		shadowOf(Looper.getMainLooper()).idle();
		ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(screen.get(), "screen"), "tune");
		shadowOf(Looper.getMainLooper()).idle();

		ViewGroup parts = screen.get().findViewById(R.id.tuning_parts);
		StringBuilder faults = new StringBuilder();
		for (int i = 0; i < parts.getChildCount(); ++i) {
			TextView chip = (TextView) parts.getChildAt(i);
			Layout layout = chip.getLayout();
			float room = chip.getWidth() - chip.getCompoundPaddingLeft() -
					chip.getCompoundPaddingRight();
			float needs = chip.getPaint().measureText(chip.getText().toString());
			if (layout.getLineCount() > 1 || needs > room) {
				faults.append("cut: ").append(chip.getText()).append('\n');
			}
		}
		assertEquals("", faults.toString());
	}
}
