package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.List;
import java.util.ArrayList;
import java.io.File;
import java.io.FileOutputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineTools;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.widget.CodeView;

// The tools for several lines, on the real screen: what stands in the row and
// what its keys and those of a keyboard do.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h760dp-port-xhdpi",
		shadows = TypingRowTest.Keyboard.class)
public class LineRowTest {
	private static final String TEXT = "void main() {\n\tfloat a = 1.0;\n" +
			"\tfloat b = 2.0;\n\tgl_FragColor = vec4(a, b, 0.0, 1.0);\n}\n";
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private CodeView code;

	@After
	public void end() {
		TypingRowTest.Keyboard.open = false;
	}

	@Test
	public void theToolsStandWholeWhileSeveralLinesAreSelected()
			throws Exception {
		start();
		assertFalse(view(R.id.comment_tools).isShown());
		select(TEXT.indexOf("float a"), TEXT.indexOf("float b") + 3);
		int width = view(R.id.extra_keys).getWidth();
		float density = code.getResources().getDisplayMetrics().density;
		for (LineTools.Act act : LineTools.Act.values()) {
			Rect place = new Rect();
			assertTrue(tool(act).getGlobalVisibleRect(place));
			assertTrue(place.width() >= 44 * density);
			assertEquals(place.width(), tool(act).getWidth());
			assertTrue(place.right <= width);
		}
		assertTrue(view(R.id.comment_lines).isShown());
		assertTrue(view(R.id.tool_undo).isShown());
		assertFalse(view(R.id.completions).isShown());
		picture("tools");

		tap(LineTools.Act.COMMENT);
		assertTrue(text().contains("\t//float a = 1.0;\n\t//float b"));
		assertTrue(tool(LineTools.Act.COMMENT).isActivated());
		picture("commented");
		tap(LineTools.Act.COMMENT);
		assertEquals(TEXT, text());
		tap(LineTools.Act.DOWN);
		tap(LineTools.Act.UP);
		assertEquals(TEXT, text());
		tap(LineTools.Act.UP);
		assertFalse(tool(LineTools.Act.UP).isEnabled());

		tap(R.id.comment_lines);
		assertFalse(view(R.id.comment_tools).isShown());
		assertTrue(view(R.id.completions).isShown());
		assertTrue(view(R.id.tool_more).isShown());
		picture("signs");
		tap(R.id.comment_lines);
		assertTrue(view(R.id.comment_tools).isShown());

		select(0, 0);
		assertFalse(view(R.id.comment_tools).isShown());
		assertFalse(view(R.id.comment_lines).isShown());
		assertTrue(view(R.id.tool_more).isShown());
	}

	@Test
	public void keysOfAKeyboard() throws Exception {
		start();
		select(TEXT.indexOf("float a"), TEXT.indexOf("float b") + 3);
		key(KeyEvent.KEYCODE_SLASH, KeyEvent.META_CTRL_ON);
		assertTrue(text().contains("\t//float a"));
		key(KeyEvent.KEYCODE_SLASH, KeyEvent.META_CTRL_ON);
		assertEquals(TEXT, text());
		key(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_ALT_ON);
		assertTrue(text().startsWith("\tfloat a = 1.0;\n\tfloat b = 2.0;\n" +
				"void"));
		key(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_ALT_ON);
		assertEquals(TEXT, text());
		key(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
		assertTrue(text().contains("\nfloat a = 1.0;\nfloat b"));
	}

	// Without the row: the selection's own toolbar, on one line.
	@Test
	public void theToolbarCommentsOneLine() throws Exception {
		start();
		int a = TEXT.indexOf("float a");
		select(a, a + 5);
		assertFalse(view(R.id.comment_tools).isShown());
		assertTrue(offered(R.id.comment_out));
		assertTrue(ReflectionHelpers.callInstanceMethod(code,
				"toolbarAction", ClassParameter.from(int.class,
						R.id.comment_out)));
		idle();
		assertTrue(text().contains("\t//float a"));
		assertEquals("float", code.getDocument().text().substring(
				code.getDocument().selection().start(),
				code.getDocument().selection().end()));
		assertTrue(offered(R.id.comment_in));
		select(a, a);
		assertFalse(offered(R.id.comment_in));
		// As in the released app, which hears of no lines.
		code.setOnLines(null);
		select(a, a + 7);
		assertFalse(offered(R.id.comment_in));
		assertFalse(offered(R.id.comment_out));
		String before = text();
		code.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_SLASH, 0, KeyEvent.META_CTRL_ON));
		assertEquals(before, text());
	}

	// A comment shown as a page goes along with the lines as text.
	@Test
	public void aDocCommentInTheSelection() throws Exception {
		start();
		String text = "float x;\n/** Glow. */\nfloat glow() {\n\treturn 1.0;\n}\n";
		code.getDocument().replace(0, code.getDocument().text().length(),
				Text.of(text));
		idle();
		select(0, text.indexOf("return"));
		assertTrue(code.editLines(LineTools.Act.COMMENT));
		idle();
		assertTrue(text().startsWith("//float x;\n///** Glow. */\n//float"));
		assertTrue(code.editLines(LineTools.Act.COMMENT));
		idle();
		assertEquals(text, text());
		assertTrue(code.editLines(LineTools.Act.DOWN));
		idle();
		code.getDocument().undo();
		assertEquals(text, text());
	}

	@Test
	public void theRowChangesWhenTheFingerIsUp() throws Exception {
		start();
		ReflectionHelpers.setField(code, "dragging", 1);
		select(TEXT.indexOf("float a"), TEXT.indexOf("float b") + 3);
		assertFalse(view(R.id.comment_tools).isShown());
		ReflectionHelpers.callInstanceMethod(code, "drop");
		idle();
		assertTrue(view(R.id.comment_tools).isShown());
	}

	@Test
	public void noActsOnLinesInABlockCommentsPage() throws Exception {
		start();
		String text = "/**\n * One.\n * Two.\n */\nvoid main() {}\n";
		code.getDocument().replace(0, code.getDocument().text().length(),
				Text.of(text));
		idle();
		select(text.indexOf("Two"), text.indexOf("Two"));
		// Nobody takes the key there.
		code.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_SLASH, 0, KeyEvent.META_CTRL_ON));
		assertFalse(code.editLines(LineTools.Act.DOWN));
		assertEquals(text, text());
	}

	// The handles are drawn while what was touched is the selection.
	@Test
	public void anActThatChangesNothingKeepsTheHandles() throws Exception {
		start();
		code.getDocument().replace(0, code.getDocument().text().length(),
				Text.of("a\nb\n\n\nc"));
		idle();
		for (LineTools.Act act : new LineTools.Act[]{LineTools.Act.OUTDENT,
				LineTools.Act.UP, LineTools.Act.COMMENT,
				LineTools.Act.INDENT}) {
			// Comment and indent have nothing to do on blank lines.
			boolean blank = act == LineTools.Act.COMMENT ||
					act == LineTools.Act.INDENT;
			select(blank ? 4 : 0, blank ? 6 : 3);
			Document.Selection selected = code.getDocument().selection();
			ReflectionHelpers.setField(code, "touched", selected);
			assertFalse(act.name(), code.editLines(act));
			idle();
			assertSame(act.name(), selected, code.getDocument().selection());
			assertSame(act.name(), selected,
					ReflectionHelpers.getField(code, "touched"));
		}
	}

	@Test
	public void allOfTwentyThousandLines() throws Exception {
		start();
		String text = "\tfloat v = sin(time);\n".repeat(20_000);
		code.getDocument().replace(0, code.getDocument().text().length(),
				Text.of(text));
		select(0, text.length());
		// One change for all of them: one a line would take seconds, as
		// each is drawn and coloured anew. No time is measured here, which
		// a busy machine stretches.
		List<Document.Change> changes = new ArrayList<>();
		code.getDocument().addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text before) {
				changes.add(change);
			}
		});
		assertTrue(code.editLines(LineTools.Act.COMMENT));
		idle();
		assertEquals(1, changes.size());
		assertTrue(code.editLines(LineTools.Act.COMMENT));
		idle();
		assertEquals(2, changes.size());
		assertEquals(text, text());
	}

	private boolean offered(int id) {
		int[] ids = ReflectionHelpers.callInstanceMethod(code, "offered");
		for (int offered : ids) {
			if (offered == id) {
				return true;
			}
		}
		return false;
	}

	private void start() throws Exception {
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		TypingRowTest.Keyboard.open = true;
		code = (CodeView) view(R.id.code_view);
		Document document = code.getDocument();
		document.replace(0, document.text().length(), Text.of(TEXT));
		code.requestFocus();
		idle();
	}

	private void select(int anchor, int head) {
		code.getDocument().select(anchor, head);
		idle();
	}

	private String text() {
		return code.getDocument().text().toString();
	}

	private View tool(LineTools.Act act) {
		return view(R.id.comment_tools_row).findViewWithTag(act);
	}

	private void tap(LineTools.Act act) {
		assertTrue(tool(act).performClick());
		idle();
	}

	private void tap(int id) {
		assertTrue(view(id).performClick());
		idle();
	}

	private void key(int key, int meta) {
		assertTrue(code.dispatchKeyEvent(new KeyEvent(0, 0,
				KeyEvent.ACTION_DOWN, key, 0, meta)));
		idle();
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		View root = screen.get().getWindow().getDecorView();
		int width = root.getResources().getDisplayMetrics().widthPixels;
		int height = root.getResources().getDisplayMetrics().heightPixels;
		root.measure(View.MeasureSpec.makeMeasureSpec(width,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				height, View.MeasureSpec.EXACTLY));
		root.layout(0, 0, width, height);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private void picture(String name) throws Exception {
		String folder = System.getProperty("line.pictures",
				System.getenv("LINE_PICTURES"));
		if (folder == null) {
			return;
		}
		View root = screen.get().getWindow().getDecorView();
		Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(),
				Bitmap.Config.ARGB_8888);
		root.draw(new Canvas(bitmap));
		try (FileOutputStream out = new FileOutputStream(new File(folder,
				name + "-" + android.os.Build.VERSION.SDK_INT + ".png"))) {
			bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
	}
}
