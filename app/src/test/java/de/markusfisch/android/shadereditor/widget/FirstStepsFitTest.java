package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Paint;
import android.util.TypedValue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FirstSteps;

// The editor does not wrap: at font size 2.0 on a 360 dp screen the
// comment lines of the first steps still end on it, in every language.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h640dp-xhdpi")
public class FirstStepsFitTest {
	@Test
	public void theWordsEndOnTheScreen() throws IOException {
		RuntimeEnvironment.setFontScale(2f);
		for (String language : new String[]{"en", "de", "ru", "uk",
				"zh-rCN", "zh-rTW"}) {
			RuntimeEnvironment.setQualifiers("+" + language);
			try (ActivityController<Activity> screen =
					Robolectric.buildActivity(Activity.class).setup()) {
				check(screen.get(), language);
			}
		}
	}

	private static void check(Activity activity, String language)
			throws IOException {
		activity.setTheme(R.style.Theme_ShaderEditor);
		CodeView view = new CodeView(activity, null);
		int padding = activity.getResources().getDimensionPixelSize(
				R.dimen.editor_padding);
		view.setPadding(padding, padding, padding, padding);
		view.setShowLineNumbers(true);
		view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
		String text = FirstSteps.text(activity);
		String[] lines = text.split("\n", -1);
		float room = 360 * activity.getResources().getDisplayMetrics()
				.density - padding - view.textLeft(lines.length);
		Paint paint = ReflectionHelpers.getField(
				ReflectionHelpers.getField(view, "appearance"), "paint");
		for (String line : lines) {
			if (line.startsWith("//")) {
				// The marks that close bold say nothing and may be cut.
				float width = paint.measureText(
						line.replaceFirst("\\*\\*$", ""));
				assertTrue(language + ": " + line + " is " + width +
						" wide of " + room, width <= room);
			}
		}
	}
}
