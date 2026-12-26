package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.widget.CodeView;

// Android 6 turns an Escape nobody took into Back, which left the app.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class EscapeInCodeTest {
	@Rule
	public final Screens screens = new Screens();

	private MainActivity activity;
	private CodeView code;

	@Before
	public void start() {
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		activity = screen.get();
		code = activity.findViewById(R.id.code_view);
		assertTrue(code.requestFocus());
	}

	private boolean press(int key) {
		boolean down = activity.dispatchKeyEvent(
				new KeyEvent(KeyEvent.ACTION_DOWN, key));
		activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
		return down;
	}

	@Test
	public void theCodeTakesEscape() {
		assertTrue(press(KeyEvent.KEYCODE_ESCAPE));
		assertTrue(code.isFocused());
		assertFalse(activity.isFinishing());
	}

	// Android makes Menu of it where nobody takes it.
	@Test
	public void ctrlEscapeIsLeftToAndroid() {
		assertFalse(code.onKeyDown(KeyEvent.KEYCODE_ESCAPE,
				new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
						KeyEvent.KEYCODE_ESCAPE, 0, KeyEvent.META_CTRL_ON)));
	}

	@Test
	public void escapeThenTabStillLeavesTheCode() {
		String before = code.getDocument().text().toString();
		press(KeyEvent.KEYCODE_ESCAPE);
		press(KeyEvent.KEYCODE_TAB);
		assertEquals(before, code.getDocument().text().toString());
	}

	// A writing tool leaves its words selected, with no toolbar.
	@Test
	public void escapeLetsGoOfWhatAToolSelected() {
		Document document = code.getDocument();
		document.replace(0, document.text().length(), Text.of("words"));
		document.select(0, 5);
		MarkdownTool.BOLD.apply(document);
		assertFalse(document.selection().isEmpty());
		press(KeyEvent.KEYCODE_ESCAPE);
		press(KeyEvent.KEYCODE_X);
		assertEquals("**wordsx**", document.text().toString());
	}

	// The look at another file is in a dialog, which Back closes.
	@Test
	public void aViewToLookAtPassesEscapeOn() {
		CodeView look = new CodeView(activity);
		Document document = Document.readOnly(Text.of("float a;\n"));
		look.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), null);
		look.setTabIndents(false);
		KeyEvent escape = new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_ESCAPE);
		assertFalse(look.onKeyDown(escape.getKeyCode(), escape));
	}
}
