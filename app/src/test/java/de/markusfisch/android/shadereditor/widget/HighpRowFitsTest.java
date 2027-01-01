package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// The row under a line has three lines: the warning that a whole number may
// be cut is read in all of them.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35,
		qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HighpRowFitsTest {
	@Rule
	public final Screens screens = new Screens();

	private static final Said[] WARNINGS = {
			Said.of(Said.Kind.LONG_HIGHP, "soundPosition"),
			Said.of(Said.Kind.FRAME_HIGHP, 32, 17),
			Said.of(Said.Kind.WORLD_HIGHP, "windowOrigin", 65536),
	};

	@Test
	public void theWarningsFitInEveryLanguage() {
		for (String language : new String[]{"en", "de", "ru", "uk",
				"zh-rCN", "zh-rTW"}) {
			RuntimeEnvironment.setQualifiers("+" + language);
			var controller = screens.build(AppCompatActivity.class);
			controller.get().setTheme(R.style.Theme_ShaderEditor);
			AppCompatActivity activity = controller.setup().get();
			var content = new FrameLayout(activity);
			CodeView view = new CodeView(activity);
			content.addView(view);
			activity.setContentView(content);
			var document = new Document(Text.of("\n".repeat(9)));
			var marks = new LineMarks(document);
			view.setDocument(document, new LineStyles(document,
					GlslSyntax.INSTANCE, LineStyles.BUDGET), marks);
			content.measure(View.MeasureSpec.makeMeasureSpec(1080,
							View.MeasureSpec.EXACTLY),
					View.MeasureSpec.makeMeasureSpec(2400,
							View.MeasureSpec.EXACTLY));
			content.layout(0, 0, 1080, 2400);
			for (Said said : WARNINGS) {
				marks.set(document.revision(), List.of(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING, said, null, 4)));
				marks.open(3);
				view.marksChanged();

				Object row = ReflectionHelpers.getField(view, "row");
				int width = ReflectionHelpers.callInstanceMethod(row, "width");
				String[] lines = MessageRow.lines(
						List.of(SaidWords.of(activity, said)), width,
						ReflectionHelpers.getField(view, "rowStyle"), 99);
				assertTrue(language + " at " + width + ": " +
								String.join(" | ", lines),
						width > 0 && lines.length <= MessageRow.MAX_LINES);
			}
		}
	}
}
