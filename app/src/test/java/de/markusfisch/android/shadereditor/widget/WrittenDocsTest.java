package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.Magnifier;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.KeyboardSession;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// Doc comments that are written in as they stand rendered, in a real CodeView.
@RunWith(RobolectricTestRunner.class)
// Laid out for real: what stands in for the layout of older ones is not.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35)
public class WrittenDocsTest {
	@Rule
	public final Screens screens = new Screens();

	private final List<CountDownLatch> blocked = new ArrayList<>();

	private static final String INTRO = "/// # First steps\n" +
			"/// Tap a number to tune it.\n///\n/// 1. Change **0.5**\n" +
			"/// 2. Look at the picture\n";
	private static final String PART = "/**\n * # Part\n * Some `code` and " +
			"words.\n *\n * @param p the place\n */\n" +
			"float a = 1.;\n".repeat(8);

	private AppCompatActivity activity;
	private FrameLayout content;
	private Document document;
	private LineMarks marks;
	private CodeView view;
	private int drawnAnew;

	@Before
	public void screen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
	}

	// Also of a test that failed: the first pages of all are made on one thread.
	@After
	public void goOn() {
		for (CountDownLatch free : blocked) {
			free.countDown();
		}
	}

	private void open(String text) {
		open(new Document(Text.of(text)));
	}

	private void open(Document document) {
		this.document = document;
		content = new FrameLayout(activity);
		view = new CodeView(activity) {
			// Android 6 leaves it gone here.
			@Override
			public int getWindowVisibility() {
				return View.VISIBLE;
			}

			@Override
			void drawAnew() {
				++drawnAnew;
				super.drawAnew();
			}
		};
		content.addView(view);
		activity.setContentView(content);
		view.setRendersDocs(true);
		view.setWritesDocs(true);
		marks = new LineMarks(document);
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), marks);
	}

	private void layout(int width, int height) {
		content.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.EXACTLY));
		content.layout(0, 0, width, height);
	}

	private void show(String text) {
		open(text);
		layout(600, 800);
		frame();
		settle();
	}

	// As the window draws one, with what computeScroll does before it.
	private void frame() {
		draw();
		// The first waits for its pages, on a thread of their own.
		while (view.docs().isWaiting()) {
			Thread.yield();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			if (!view.docs().isWaiting()) {
				draw();
			}
		}
	}

	private void draw() {
		content.draw(new Canvas(Bitmap.createBitmap(600, 800,
				Bitmap.Config.ARGB_8888)));
	}

	// Until the background has answered and an edit has rested.
	private void settle() {
		for (int i = 0; i < 3; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(400));
			CountDownLatch done = new CountDownLatch(1);
			view.onAnalysisThread(done::countDown);
			try {
				done.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
	}

	private boolean isHidden(int line) {
		return view.hides(line);
	}

	private int start(int line) {
		return document.text().lineStart(line);
	}

	private void caret(int line) {
		document.select(start(line), start(line));
	}

	private int caretLine() {
		return document.text().lineOf(document.selection().head());
	}

	// Of the top of line on screen.
	private float y(int line) {
		return view.lineTop(line) - view.getScrollY();
	}

	private void touch(int action, float x, float y) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	private void tap(float x, float y) {
		touch(MotionEvent.ACTION_DOWN, x, y);
		touch(MotionEvent.ACTION_UP, x, y);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private void key(int code) {
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
	}

	private static final String HEAD = "precision mediump float;\n\n";
	private static final String CODE = "float disc(vec2 p, vec2 center) {\n" +
			"\treturn 1.;\n}\n";
	private static final String SHORT = "/// **1 im Kreis**, 0 außerhalb. Der\n" +
			"/// Rand ist `soft` breit und weich.\n///\n" +
			"/// Am Finger und an der Uhr benutzt.\n";
	private static final String LIST = "/// Text\n///\n/// - eins\n/// - zwei\n";

	private void write(String comment) {
		show(HEAD + comment + CODE);
		view.requestFocus();
	}

	private String text() {
		return document.text().toString();
	}

	private void put(String before) {
		int at = text().indexOf(before) + before.length();
		document.select(at, at);
		frame();
	}

	private InputConnection keyboard() {
		return view.onCreateInputConnection(new EditorInfo());
	}

	// As a keyboard with corrections types: it composes each word.
	private void type(InputConnection keyboard, String words) {
		int from = 0;
		for (int i = 0; i < words.length(); ++i) {
			if (words.charAt(i) == ' ') {
				keyboard.commitText(words.substring(from, i), 1);
				keyboard.commitText(" ", 1);
				from = i + 1;
			} else {
				keyboard.setComposingText(words.substring(from, i + 1), 1);
			}
		}
		keyboard.finishComposingText();
	}

	private void is(String comment) {
		assertEquals(HEAD + comment + CODE, text());
	}

	// The caret is where | is.
	private void isAt(String comment) {
		int at = HEAD.length() + comment.indexOf('|');
		is(comment.replace("|", ""));
		assertEquals(at, document.selection().head());
		assertTrue(document.selection().isEmpty());
	}

	private float caretX() {
		return view.docs().writtenPage().xOf(0);
	}

	@Test
	public void aTapPutsTheCaretThereAndTheTextStaysSet() {
		write(SHORT);
		float top = y(2);
		float code = y(6);
		for (float x : new float[]{120, 160, 200, 280}) {
			tap(x, y(2) + view.getLineHeight() * .8f);
			frame();
			assertTrue(isHidden(2));
			assertEquals(top, y(2), 0);
			assertEquals(code, y(6), 0);
			assertEquals("under the finger", x, caretX() +
					view.textLeft(document.text().lineCount()), 14);
			document.select(text().length() - 1, text().length() - 1);
			frame();
		}
		is(SHORT);
	}

	@Test
	public void typingChangesTheWordsAloneAndUndoBringsThemBack() {
		write(SHORT);
		put("Am Finger");
		type(keyboard(), "n ab");
		is(SHORT.replace("Finger", "Fingern ab"));
		assertTrue(isHidden(3));
		while (document.canUndo()) {
			document.undo();
			frame();
			assertTrue("never bare", isHidden(3));
		}
		is(SHORT);
	}

	@Test
	public void enterAndBackspaceInParagraphs() {
		write("/// eins zwei\n");
		put("eins");
		key(KeyEvent.KEYCODE_ENTER);
		isAt("/// eins\n///\n/// |zwei\n");
		key(KeyEvent.KEYCODE_DEL);
		isAt("/// eins\n/// |zwei\n");
		key(KeyEvent.KEYCODE_DEL);
		isAt("/// eins|zwei\n");
		put("zwei");
		keyboard().commitText("\n", 1);
		isAt("/// einszwei\n///\n/// |\n");
		type(keyboard(), "Neu");
		isAt("/// einszwei\n///\n/// Neu|\n");
	}

	@Test
	public void enterOnAnEmptyLastParagraphGoesToTheCode() {
		write("/// eins\n");
		put("eins");
		key(KeyEvent.KEYCODE_ENTER);
		key(KeyEvent.KEYCODE_ENTER);
		isAt("/// eins\n|");
		assertNull(view.docs().writtenPage());
		key(KeyEvent.KEYCODE_DEL);
		isAt("/// eins|\n");
	}

	@Test
	public void enterInAListAndOutOfIt() {
		write(LIST);
		put("zwei");
		key(KeyEvent.KEYCODE_ENTER);
		isAt(LIST + "/// - |\n");
		type(keyboard(), "drei");
		isAt(LIST + "/// - drei|\n");
		key(KeyEvent.KEYCODE_ENTER);
		key(KeyEvent.KEYCODE_ENTER);
		isAt(LIST + "/// - drei\n///\n/// |\n".replace("///\n", "/// \n"));
		key(KeyEvent.KEYCODE_ENTER);
		isAt(LIST + "/// - drei\n|");
		put("- zwei\n/// - ");
		key(KeyEvent.KEYCODE_DEL);
		isAt(LIST + "/// |drei\n");
	}

	@Test
	public void anEmptyCommentGoes() {
		write("/// ab\n");
		put("ab");
		key(KeyEvent.KEYCODE_DEL);
		key(KeyEvent.KEYCODE_DEL);
		isAt("/// |\n");
		key(KeyEvent.KEYCODE_DEL);
		isAt("|");
	}

	@Test
	public void slashesAboveAFunctionBeginOne() {
		write("\n");
		document.select(HEAD.length(), HEAD.length());
		InputConnection keyboard = keyboard();
		for (int i = 0; i < 3; ++i) {
			keyboard.commitText("/", 1);
		}
		isAt("/// |\n");
		assertTrue(isHidden(2));
		frame();
		type(keyboard(), " Ein Kreis");
		isAt("/// Ein Kreis|\n");
		settle();
		assertTrue(isHidden(2));
	}

	@Test
	public void aFourthSlashIsNoComment() {
		write("\n");
		document.select(HEAD.length(), HEAD.length());
		for (int i = 0; i < 6; ++i) {
			keyboard().commitText("/", 1);
		}
		isAt("//////|\n");
		assertFalse(isHidden(2));
	}

	@Test
	public void aLongLineIsBrokenOnceAWordIsWhole() {
		write("/// Ein Kreis mit weichem\n/// Rand\n");
		put("weichem");
		InputConnection keyboard = keyboard();
		type(keyboard, " Saum und noch vielen Worten");
		String[] lines = text().split("\n");
		assertEquals("/// Ein Kreis mit weichem Saum und noch", lines[2]);
		assertEquals("/// vielen Worten", lines[3]);
		assertEquals("/// Rand", lines[4]);
		assertEquals(text().indexOf("Worten") + 6,
				document.selection().head());
	}

	@Test
	public void theLastWordOfALineLeavesNoGap() {
		write("/// eins\n/// z\n/// drei\n");
		put("/// z");
		key(KeyEvent.KEYCODE_DEL);
		isAt("/// eins |\n/// drei\n");
	}

	@Test
	public void arrowsGoThroughItAndOut() {
		write(SHORT);
		int below = text().indexOf(CODE);
		document.select(below, below);
		key(KeyEvent.KEYCODE_DPAD_UP);
		assertEquals(5, caretLine());
		int rows = 0;
		for (int was = document.selection().head(); caretLine() > 1;
				was = document.selection().head()) {
			key(KeyEvent.KEYCODE_DPAD_UP);
			assertTrue(document.selection().head() < was);
			++rows;
		}
		assertTrue(rows == 2 || rows == 3);
		int steps = 0;
		int last = -1;
		while (document.selection().head() < below) {
			key(KeyEvent.KEYCODE_DPAD_RIGHT);
			assertTrue(document.selection().head() > last);
			last = document.selection().head();
			frame();
			assertTrue(++steps < 200);
		}
		while (document.selection().head() > HEAD.length()) {
			key(KeyEvent.KEYCODE_DPAD_LEFT);
			assertTrue(document.selection().head() < last);
			last = document.selection().head();
		}
		is(SHORT);
	}

	@Test
	public void theKeyShowsTheLinesUntilTheCaretLeaves() {
		write(SHORT);
		put("Finger");
		view.toggleCommentLines();
		assertFalse(isHidden(2));
		type(keyboard(), "n");
		settle();
		assertFalse("still typing in its lines", isHidden(2));
		view.toggleCommentLines();
		assertTrue(isHidden(2));
		view.toggleCommentLines();
		document.select(text().length(), text().length());
		settle();
		settle();
		assertTrue(isHidden(2));
		is(SHORT.replace("Finger", "Fingern"));
	}

	@Test
	public void aSelectionInsideIsOfWordsAndCopiesThem() {
		write(SHORT);
		int from = text().indexOf("Der");
		int to = text().indexOf("Rand") + 4;
		document.select(from, to);
		frame();
		assertTrue(isHidden(2));
		assertEquals("Der\nRand", view.docs().copied(from, to));
		key(KeyEvent.KEYCODE_DEL);
		is(SHORT.replace("Der\n/// Rand", ""));
	}

	@Test
	public void linesPastedStayInTheComment() {
		write("/// eins\n");
		put("eins");
		keyboard().commitText("\nzwei\n/// drei */", 1);
		is("/// eins\n/// zwei\n/// drei */\n");
	}

	@Test
	public void theKeyboardIsAskedForProseInItAlone() {
		write(SHORT);
		put("Finger");
		EditorInfo info = new EditorInfo();
		view.onCreateInputConnection(info);
		assertTrue((info.inputType &
				android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT) != 0);
		put("return ");
		view.onCreateInputConnection(info);
		assertEquals(view.inputType(), info.inputType);
	}

	@Test
	public void theCaretStaysAboveTheKeyboard() {
		write("float a;\n".repeat(30) + "/// a\n");
		layout(600, 300);
		put("/// a");
		InputConnection keyboard = keyboard();
		for (int i = 0; i < 12; ++i) {
			type(keyboard, " noch ein ganzer Satz mit Worten");
			frame();
			assertTrue(view.caretBottom() <= 300);
		}
	}

	// Taps, keys and Undo anywhere: the code stays byte for byte, the comment
	// one comment, and Undo leads back to where all began.
	@Test
	public void nothingTypedReachesTheCode() {
		String[] comments = {SHORT, LIST, "/// # Titel\n/// a `b c` d\n",
				"/// Text\n/// @param p der Punkt\n/// @param center die\n" +
						"/// Mitte\n/// @return 1\n",
				"/**\n * Ein **Kreis**\n * weich\n *\n * - eins\n */\n",
				"/** kurz */\n", "/// ```\n/// int a;\n/// ```\n",
				"/// a\n///\n///\n///\n/// b\n", "/// x\\\n"};
		String[] keys = {"a", " ", "b", "*", "`", "-", "/", "\\", "@", "#",
				"1", ".", "wort ", " glide", "\n", "ü"};
		for (int seed = 0; seed < 27; ++seed) {
			var random = new java.util.Random(seed);
			String comment = comments[seed % comments.length];
			write(comment);
			String before = text();
			StringBuilder did = new StringBuilder("seed " + seed);
			int start = HEAD.length();
			document.select(start + 4, start + 4);
			InputConnection keyboard = keyboard();
			for (int i = 0; i < 40 && view.docs().writtenPage() != null; ++i) {
				int what = random.nextInt(12);
				did.append(' ').append(what);
				if (what < 5) {
					String key = keys[random.nextInt(keys.length)];
					did.append('"').append(key.replace("\n", "ret"))
							.append('"');
					keyboard.commitText(key, 1);
				} else if (what < 7) {
					keyboard.deleteSurroundingText(1 + random.nextInt(3), 0);
				} else if (what == 7) {
					key(KeyEvent.KEYCODE_FORWARD_DEL);
				} else if (what == 8) {
					key(random.nextBoolean() ? KeyEvent.KEYCODE_DPAD_LEFT
							: KeyEvent.KEYCODE_DPAD_RIGHT);
				} else if (what == 9) {
					tap(100 + random.nextInt(400), y(2) + random.nextInt(
							Math.max(1, view.docs().writtenPage().height())));
				} else if (what == 10) {
					document.undo();
				} else {
					key(random.nextBoolean() ? KeyEvent.KEYCODE_DPAD_UP
							: KeyEvent.KEYCODE_DPAD_DOWN);
				}
				Shadows.shadowOf(Looper.getMainLooper()).idle();
				String now = text();
				String said = did + "\n" + now;
				assertTrue(said, now.startsWith(HEAD));
				assertTrue(said, now.endsWith(CODE));
				String between = now.substring(HEAD.length(),
						now.length() - CODE.length());
				if (view.docs().writtenPage() != null) {
					assertTrue(said, between.endsWith("\n"));
					assertTrue(said, de.markusfisch.android.shadereditor
							.syntax.DocEdit.is(between.substring(0,
									between.length() - 1)));
				}
			}
			draw();
			while (document.canUndo()) {
				document.undo();
			}
			assertEquals(did.toString(), before, text());
		}
	}
}
