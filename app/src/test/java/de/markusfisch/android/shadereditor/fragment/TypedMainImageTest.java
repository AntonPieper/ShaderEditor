package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.List;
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

	// The button's conversion, taken back and brought back: what Undo or
	// Redo brings is never converted by itself.
	@Test
	public void oneUndoTakesTheButtonsConversionBack() {
		var screen = screens.build(AppCompatActivity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		var activity = screen.setup().get();
		var view = new CodeView(activity);
		activity.setContentView(view);
		var editor = new CodeViewSourceEditor(view);
		editor.setText(new Document(Text.EMPTY));
		var document = view.getDocument();
		String toy = "// my toy\nvoid mainImage(out vec4 c, in vec2 p) {\n" +
				"c = vec4(0.5);\n}";
		// Key by key: no edit brings the head in one piece.
		for (int i = 0; i < toy.length(); ++i) {
			type(document, toy.substring(i, i + 1));
		}
		String typed = document.text().toString();
		analysed(view, document);

		WholeFileFixes.write(document, List.of(), null);
		analysed(view, document);
		String converted = document.text().toString();
		document.undo();
		analysed(view, document);
		assertEquals(typed, document.text().toString());

		document.redo();
		analysed(view, document);
		assertEquals(converted, document.text().toString());
		document.undo();
		analysed(view, document);
		assertEquals(typed, document.text().toString());
	}

	// The screen turned after the conversion was taken back.
	@Test
	public void aRestoredTextIsNotConverted() {
		var screen = screens.build(AppCompatActivity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		var activity = screen.setup().get();
		var view = new CodeView(activity);
		activity.setContentView(view);
		var editor = new CodeViewSourceEditor(view);
		String toy = "void mainImage(out vec4 c, in vec2 p) {}\n";

		editor.restoreText(toy, null, null);
		analysed(view, view.getDocument());

		assertEquals(toy, view.getDocument().text().toString());
	}

	// The clock stands in a test: the pause that starts it is let pass.
	private static void analysed(CodeView view, Document document) {
		ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
		// What the analysis edits is newer than what it read.
		int revision = document.revision();
		Screens.until("the text analysed", () -> view.getAnalysis()
				.revision() >= revision);
	}

	private static void type(Document document, String text) {
		int at = document.selection().head();
		document.type(at, at, Text.of(text));
	}
}
