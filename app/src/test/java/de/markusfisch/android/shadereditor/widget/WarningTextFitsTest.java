package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Looper;
import android.text.Layout;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// The message of a warning has two lines: what to write is in them.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WarningTextFitsTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theFixOfAnUnsetGlobalIsReadInEveryLanguage() {
		for (String language : new String[]{"en", "de", "ru", "uk",
				"zh-rCN", "zh-rTW"}) {
			RuntimeEnvironment.setQualifiers("+" + language);
			var controller = screens.build(AppCompatActivity.class);
			controller.get().setTheme(R.style.Theme_ShaderEditor);
			AppCompatActivity activity = controller.setup().get();
			var root = new FrameLayout(activity);
			activity.setContentView(root);
			Snackbar bar = Snackbar.make(root,
							activity.getString(R.string.warning_message,
									"inlib/lib.glsl:3: " + activity.getString(
											R.string.unset_global, "sky",
											"vec3(0)")),
							Snackbar.LENGTH_INDEFINITE)
					.setAction(R.string.details, v -> {
					});
			bar.show();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			TextView view = bar.getView().findViewById(
					com.google.android.material.R.id.snackbar_text);
			Layout layout = view.getLayout();
			int last = layout.getLineCount() - 1;
			String text = layout.getText().toString();
			String read = layout.getEllipsisCount(last) > 0
					? text.substring(0, layout.getLineStart(last) +
							layout.getEllipsisStart(last))
					: text.substring(0, layout.getLineEnd(last));
			assertTrue(language + ": " + read, read.contains("= vec3(0)"));
			bar.dismiss();
		}
	}
}
