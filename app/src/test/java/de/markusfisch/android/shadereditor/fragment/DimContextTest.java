package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.widget.CodeView;

// After an edit or a change of another file the editor asks for the lines
// that are off on the context it was told of.
@RunWith(RobolectricTestRunner.class)
public class DimContextTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theEditorAsksForTheContextItWasTold() {
		var screen = screens.build(AppCompatActivity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		var activity = screen.setup().get();
		var editor = new CodeViewSourceEditor(new CodeView(activity));
		var document = new Document(Text.of("#version 300 es\n#if 0\n" +
				"float a;\n#endif\nvoid main() {}\n"));
		var asked = new ArrayList<Integer>();
		editor.showDocument(document, GlslSyntax.INSTANCE,
				new Knowledge.Scope() {
					@Override
					public List<String> names() {
						return List.of();
					}

					@Override
					public List<Knowledge.Symbol> find(CharSequence word) {
						return List.of();
					}

					@Override
					public int line(Knowledge.Symbol symbol) {
						return -1;
					}

					@Override
					public boolean off(int language, Knowledge.Lines heard) {
						asked.add(language);
						return true;
					}
				}, null, false);
		editor.setBuilt(List.of(2), document.text(), 300, null);
		editor.forgetBuilt();
		assertEquals(List.of(300), asked);
	}
}
