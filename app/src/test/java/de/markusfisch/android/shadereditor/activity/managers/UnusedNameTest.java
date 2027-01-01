package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// A name nothing uses, from the build to the message that takes it back.
@RunWith(RobolectricTestRunner.class)
public class UnusedNameTest {
	private static final String AMBER = "const vec3 AMBER = vec3(1.0);\n";
	private static final String TEXT = "precision mediump float;\n" + AMBER +
			"float a, b;\nvoid main() { gl_FragColor = vec4(a); }\n";

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void removeTakesItOutAndUndoBringsItBack() throws IOException {
		start();
		CodeView.Names names = names();
		caret(TEXT.indexOf("AMBER") + 2);
		assertTrue(names.unused());
		assertTrue(names.remove(true));
		assertEquals(TEXT.replace(AMBER, ""), text());
		TextView said = find(com.google.android.material.R.id.snackbar_text);
		assertEquals(world.activity().getString(R.string.unused_removed,
				"AMBER"), said.getText().toString());
		find(com.google.android.material.R.id.snackbar_action).performClick();
		assertEquals(TEXT, text());
		assertFalse(document().canUndo());
	}

	@Test
	public void oneThatSharesItsDeclarationStays() throws IOException {
		start();
		caret(TEXT.indexOf("b;"));
		assertTrue(names().unused());
		assertFalse(names().remove(true));
		assertEquals(TEXT, text());
	}

	@Test
	public void noneIsToldOfAFileAnotherIncludes() throws IOException {
		world.write("Grey/other.frag", "#include \"main.frag\"\n");
		start();
		caret(TEXT.indexOf("AMBER") + 2);
		assertFalse(names().unused());
	}

	@Test
	public void anInputOfAnotherMayBeTold() throws IOException {
		world.write("Grey/other.frag", "#pragma se input \"main.frag\"\n" +
				"uniform sampler2D main_;\nvoid main() {}\n");
		start();
		caret(TEXT.indexOf("AMBER") + 2);
		assertTrue(names().unused());
	}

	private void start() throws IOException {
		world.write("Grey/main.frag", TEXT);
		world.start("Grey/main.frag");
		ReflectionHelpers.setField(world.library(), "firstPicture", false);
		ShaderViewManager manager = StateWorld.field(world.activity(),
				"shaderViewManager");
		ShaderView view = StateWorld.field(manager, "shaderView");
		ReflectionHelpers.setField(manager, "settledRequest",
				view.getEngine().requested());
		StateWorld.<ShaderViewManager.Listener>field(manager, "listener")
				.onShaderSettled(true);
		world.work();
	}

	private void caret(int at) {
		document().select(at, at);
		world.until(() -> code().getAnalysis().revision() ==
				document().revision());
		world.work();
	}

	private CodeView code() {
		return StateWorld.<EditorFragment>field(world.library(),
				"editorFragment").findableCode();
	}

	private CodeView.Names names() {
		return StateWorld.field(code(), "names");
	}

	private Document document() {
		return world.file().getProject().document(world.file().getPath());
	}

	private String text() {
		return document().text().toString();
	}

	private <T extends android.view.View> T find(int id) {
		world.work();
		return world.activity().getWindow().getDecorView().findViewById(id);
	}
}
