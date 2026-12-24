package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;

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

// A CodeView to look at the text another one edits.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class CodeViewReadOnlyTest {
	@Rule
	public final Screens screens = new Screens();

	private static final String LINE = "float a = sin(1.); // b\n";

	private ActivityController<AppCompatActivity> screen;
	private AppCompatActivity activity;
	private FrameLayout content;

	@Before
	public void screen() {
		screen = screens.build(AppCompatActivity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		activity = screen.setup().get();
		content = new FrameLayout(activity);
		activity.setContentView(content);
	}

	private CodeView show(Document document) {
		CodeView view = new CodeView(activity);
		content.addView(view);
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), null);
		view.measure(View.MeasureSpec.makeMeasureSpec(600,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(800,
						View.MeasureSpec.EXACTLY));
		view.layout(0, 0, 600, 800);
		return view;
	}

	private static Bitmap draw(View view) {
		Bitmap bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(bitmap);
		canvas.translate(-view.getScrollX(), -view.getScrollY());
		view.draw(canvas);
		return bitmap;
	}

	// The green of the brightest pixel, without the line numbers.
	private int brightest(String line) {
		content.removeAllViews();
		Bitmap bitmap = draw(show(Document.readOnly(Text.of(line))));
		int most = 0;
		for (int y = 0; y < 60; ++y) {
			for (int x = 40; x < 600; ++x) {
				int pixel = bitmap.getPixel(x, y);
				most = Math.max(most, (pixel >> 8 & 0xff) *
						(pixel >>> 24) / 255);
			}
		}
		return most;
	}

	// Android 6 draws no pixels in a JVM.
	@Test
	@Config(sdk = 35)
	public void theWordsOfADocCommentAreBrighterThanAComment() {
		int comment = brightest("//  HHHH");
		assertTrue(comment > 0);
		assertTrue(brightest("/// HHHH") > comment + 40);
		assertEquals(comment, brightest("//// HHHH"), 8);
	}

	private static CodeView focused(CodeView view) {
		assertTrue(view.requestFocus());
		return view;
	}

	@Test
	public void noKeyEditsIt() {
		Text text = Text.of(LINE.repeat(3));
		Document document = Document.readOnly(text);
		CodeView view = focused(show(document));
		clip();
		for (int key : new int[]{KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_DEL,
				KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_ENTER,
				KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_V, KeyEvent.KEYCODE_X,
				KeyEvent.KEYCODE_Z}) {
			for (int meta : new int[]{0, KeyEvent.META_CTRL_ON |
					KeyEvent.META_CTRL_LEFT_ON}) {
				document.select(0, text.length());
				view.dispatchKeyEvent(new KeyEvent(0, 0,
						KeyEvent.ACTION_DOWN, key, 0, meta));
				assertSame(text, document.text());
			}
		}
		view.enter();
		view.tab();
		view.paste("x");
		for (int id : new int[]{android.R.id.cut, android.R.id.paste}) {
			view.contextMenuAction(id);
			view.toolbarAction(id);
		}
		assertSame(text, document.text());
	}

	private void clip() {
		((ClipboardManager) activity.getSystemService(
				Context.CLIPBOARD_SERVICE)).setPrimaryClip(
				ClipData.newPlainText(null, "pasted"));
	}

	@Test
	public void noKeyboardWritesIntoIt() {
		CodeView view = focused(show(Document.readOnly(Text.of(LINE))));
		assertFalse(view.onCheckIsTextEditor());
		assertNull(view.onCreateInputConnection(new EditorInfo()));
		CodeView edited = show(new Document(Text.of(LINE)));
		assertTrue(edited.onCheckIsTextEditor());
		assertNotNull(edited.onCreateInputConnection(new EditorInfo()));
	}

	@Test
	public void aServiceReadsItAndDoesNotSetIt() {
		Text text = Text.of(LINE);
		Document document = Document.readOnly(text);
		CodeView view = focused(show(document));
		clip();
		document.select(0, 5);
		AccessibilityNodeInfo node = view.createAccessibilityNodeInfo();
		assertFalse(node.isEditable());
		assertEquals("android.widget.TextView", node.getClassName());
		var actions = node.getActionList();
		assertTrue(actions.contains(
				AccessibilityNodeInfo.AccessibilityAction.ACTION_COPY));
		for (var edit : new AccessibilityNodeInfo.AccessibilityAction[]{
				AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT,
				AccessibilityNodeInfo.AccessibilityAction.ACTION_PASTE,
				AccessibilityNodeInfo.AccessibilityAction.ACTION_CUT}) {
			assertFalse(actions.contains(edit));
			Bundle arguments = new Bundle();
			arguments.putCharSequence(AccessibilityNodeInfo
					.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "x");
			view.performAccessibilityAction(edit.getId(), arguments);
			assertSame(text, document.text());
		}
	}

	// Each draws what it draws alone, whichever is drawn before it. Robolectric
	// draws and measures no text for Android 6.
	@Test
	@Config(sdk = 35)
	public void twoOverOneTextDrawAsEachAlone() {
		Text text = Text.of(LINE.repeat(200));
		Document edited = new Document(text);
		Document looked = Document.readOnly(text);
		CodeView first = show(edited);
		first.scrollTo(0, 900);
		Bitmap firstAlone = draw(first);
		CodeView second = show(looked);
		second.scrollTo(0, 2500);
		looked.select(LINE.length() * 80, LINE.length() * 82);
		Bitmap secondAlone = draw(second);
		assertFalse(firstAlone.sameAs(secondAlone));
		for (int i = 0; i < 3; ++i) {
			assertTrue(firstAlone.sameAs(draw(first)));
			assertTrue(secondAlone.sameAs(draw(second)));
		}
		edited.replace(0, 5, Text.of("vec2 "));
		assertTrue(secondAlone.sameAs(draw(second)));
		assertSame(text, looked.text());
	}

	@Test
	@Config(sdk = 35)
	public void aLineOfAMebibyteIsShownAtItsEnd() {
		String line = "a+".repeat(1 << 19);
		Document document = Document.readOnly(Text.of(line));
		CodeView view = show(document);
		Bitmap start = draw(view);
		document.select(line.length() - 3, line.length());
		view.bringCaretIntoView();
		assertTrue(view.getScrollX() > 0);
		assertFalse(start.sameAs(draw(view)));
	}
}
