package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// Enter in a doc comment, in each way a keyboard sends it.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class CodeViewEnterTest {
	@Rule
	public final Screens screens = new Screens();

	private Document document;
	private CodeView view;
	private InputConnection keyboard;

	@Before
	public void screen() {
		ActivityController<AppCompatActivity> screen =
				screens.build(AppCompatActivity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		view = new CodeView(screen.setup().get());
		screen.get().setContentView(view);
		document = new Document(Text.of("/// a"));
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), null);
		view.measure(View.MeasureSpec.makeMeasureSpec(600,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(800,
						View.MeasureSpec.EXACTLY));
		view.layout(0, 0, 600, 800);
		view.requestFocus();
		document.select(5, 5);
		keyboard = view.onCreateInputConnection(new EditorInfo());
	}

	@Test
	public void asAKey() {
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_ENTER));
		assertText("/// a\n/// ");
	}

	@Test
	public void asText() {
		keyboard.commitText("\n", 1);
		assertText("/// a\n/// ");
		keyboard.commitText("\n", 1);
		assertText("/// a\n");
	}

	@Test
	public void behindTheWordThatComposes() {
		keyboard.setComposingText("bc", 1);
		keyboard.commitText("bc\n", 1);
		assertText("/// abc\n/// ");
		document.undo();
		assertText("/// abc");
	}

	@Test
	public void aPasteAddsNothing() {
		keyboard.commitText("b\n/// c\n", 1);
		assertText("/// ab\n/// c\n");
		document.undo();
		((ClipboardManager) view.getContext().getSystemService(
				Context.CLIPBOARD_SERVICE)).setPrimaryClip(
				ClipData.newPlainText("", "b\nc\n"));
		keyboard.performContextMenuAction(android.R.id.paste);
		assertText("/// ab\nc\n");
	}

	private void assertText(String expected) {
		assertEquals(expected, document.text().toString());
	}
}
