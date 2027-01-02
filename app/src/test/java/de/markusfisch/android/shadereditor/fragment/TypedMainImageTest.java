package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.widget.CodeView;

// mainImage() typed by hand: the editor converts it once its body has
// begun, and what is typed next goes on where the author was.
@RunWith(RobolectricTestRunner.class)
public class TypedMainImageTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void aTypedHeadConvertsWithItsBraceAndKeepsTheCaret() {
		var screen = screens.build(AppCompatActivity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		var activity = screen.setup().get();
		var view = new CodeView(activity);
		activity.setContentView(view);
		var editor = new CodeViewSourceEditor(view);
		editor.setText(new Document(Text.EMPTY));
		var document = view.getDocument();

		type(document, "// my toy");
		type(document, "\n");
		type(document, "void mainImage(out vec4 c, in vec2 p)");
		analysed(view, document);
		assertEquals("// my toy\nvoid mainImage(out vec4 c, in vec2 p)",
				document.text().toString());

		type(document, " {");
		ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
		Screens.until("converted", () -> document.text().toString()
				.contains("void main()"));
		type(document, " c.x = 1.0;");

		assertEquals(true, document.text().toString().contains(
				"void mainImage(out vec4 c, in vec2 p) { c.x = 1.0;"));
	}

	// The clock stands in a test: the pause that starts it is let pass.
	private static void analysed(CodeView view, Document document) {
		ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
		Screens.until("the text analysed", () -> view.getAnalysis()
				.revision() == document.revision());
	}

	private static void type(Document document, String text) {
		int at = document.selection().head();
		document.type(at, at, Text.of(text));
	}
}
