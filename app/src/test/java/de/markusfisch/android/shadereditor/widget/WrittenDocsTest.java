package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.EditCommands;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.syntax.DocEdit;
import de.markusfisch.android.shadereditor.syntax.FunctionDoc;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// Doc comments that are written in as they stand rendered, in a real CodeView.
@RunWith(RobolectricTestRunner.class)
// Laid out for real: what stands in for the layout of older ones is not.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35)
public class WrittenDocsTest {
	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;
	private FrameLayout content;
	private Document document;
	private CodeView view;
	private LineMarks marks;
	// What the key at the keyboard was told last.
	private String key = "";
	private CodeView.Comment told;

	@Before
	public void screen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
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
		};
		content.addView(view);
		activity.setContentView(content);
		view.setRendersDocs(true);
		view.setWritesDocs(true);
		marks = new LineMarks(document);
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), marks);
		view.setOnComment((from, comment) -> {
			told = comment;
			key = comment == null ? "" : comment.bare() ? "lines" : "set";
		});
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

	// Of the page of the first comment, which is at line 2.
	private DocPage page() {
		return RenderedDocs.page(view.docs().hiding(2));
	}

	private float caretX() {
		return page().xOf(document.selection().head() - start(2));
	}

	@Test
	public void aTapPutsTheCaretThereAndTheTextStaysSet() {
		write(SHORT);
		float code = y(6);
		for (float x : new float[]{120, 160, 200, 280}) {
			tap(x, y(2) + view.getLineHeight() * .8f);
			frame();
			assertTrue(isHidden(2));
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
			assertTrue("never its lines", isHidden(3));
		}
		is(SHORT);
	}

	private int undoSteps(String comment, String before) {
		write(comment);
		put(before);
		type(keyboard(), " eins zwei drei vier");
		int steps = 0;
		for (; document.canUndo(); ++steps) {
			document.undo();
		}
		return steps;
	}

	@Test
	public void undoGoesInTheStepsItHasInCode() {
		assertEquals(undoSteps(SHORT, "return 1.;"),
				undoSteps(SHORT, "Am Finger"));
	}

	@Test
	public void aBlockChangedByUndoFromElsewhereStaysSet() {
		write("/**\n * Ein Kreis\n * weich\n */\n");
		put("Ein Kreis");
		type(keyboard(), "e");
		put("return 1.;");
		settle();
		document.undo();
		assertTrue(isHidden(3));
		frame();
		isAt("/**\n * Ein Kreis|\n * weich\n */\n");
	}

	@Test
	public void onlyTheParagraphTouchedIsLaidOut() {
		write("/// eins\n///\n/// zwei\n///\n/// - drei\n/// - vier\n");
		List<DocParagraph> before = page().paragraphs();
		put("zwei");
		type(keyboard(), "x");
		List<DocParagraph> after = page().paragraphs();
		assertEquals(4, after.size());
		for (int i = 0; i < 4; ++i) {
			assertEquals("paragraph " + i, i != 1,
					before.get(i) == after.get(i));
		}
		key(KeyEvent.KEYCODE_DPAD_LEFT);
		assertEquals("a caret that moves in words", after,
				page().paragraphs());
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
		assertFalse(view.docs().isWriting());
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
		isAt(LIST + "/// - drei\n///\n/// |\n");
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
	public void aBlockJustTypedShowsItsLinesUntilTheCaretHasLeft() {
		write("\n");
		document.select(HEAD.length(), HEAD.length());
		type(keyboard(), "/** eins *");
		keyboard().commitText("/", 1);
		settle();
		isAt("/** eins */|\n");
		assertFalse(isHidden(2));
		assertEquals("lines", key);
		put("return ");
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
		assertEquals("/// vielen Worten Rand", lines[3]);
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
	public void aSelectionInsideIsOfWordsAndCopiesThem() {
		write(SHORT);
		int from = text().indexOf("Der");
		int to = text().indexOf("Rand") + 4;
		document.select(from, to);
		frame();
		assertTrue(isHidden(2));
		assertEquals("Der Rand", view.docs().copied(from, to));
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

	// As a file that an update makes of the text in the editor: what the
	// caret is in is known at once, and no keyboard begins anew.
	@Test
	public void theKeyboardGoesOnInADocumentWithTheSameText() {
		String code = "// plain words\n" + CODE;
		for (String at : List.of("Rand ist", "// plain", "float di")) {
			show(HEAD + SHORT + code);
			view.requestFocus();
			put(at);
			settle();
			InputConnection keyboard = keyboard();
			keyboard.setComposingText("a", 1);
			boolean prose = view.docs().isWriting();
			assertEquals(at, at.equals("Rand ist"), prose);
			boolean asked = ReflectionHelpers.getField(view, "heardAsProse");
			assertEquals(at, prose, asked);
			Document.Selection caret = document.selection();
			String typed = text();

			document = new Document(Text.of("x"));
			document.replace(0, 1, Text.of(typed));
			document.select(caret.anchor(), caret.head());
			view.setDocument(document, new LineStyles(document,
					GlslSyntax.INSTANCE, LineStyles.BUDGET),
					new LineMarks(document));
			assertEquals(at, prose, view.docs().isWriting());
			view.tellComment();
			assertEquals(at, prose, ReflectionHelpers.<Boolean>getField(view,
					"heardAsProse"));
			keyboard.setComposingText("ab", 1);
			frame();
			settle();
			keyboard.commitText("abc", 1);
			assertEquals(at, typed.replace(at + "a", at + "abc"), text());
			assertEquals(at, prose, view.docs().isWriting());
		}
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
	public void backspaceBelowStepsIntoIt() {
		write(SHORT);
		int below = text().indexOf(CODE);
		document.select(below, below);
		key(KeyEvent.KEYCODE_DEL);
		assertTrue(isHidden(2));
		isAt(SHORT.trim() + "|\n");
	}

	@Test
	public void aPlaceInTheMarksIsBeforeTheWords() {
		write(SHORT);
		document.select(start(3), start(3));
		isAt(SHORT.replace("/// Rand", "/// |Rand"));
		keyboard().commitText("a", 1);
		is(SHORT.replace("Rand", "aRand"));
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
		int last = -1;
		for (int steps = 0; document.selection().head() < below; ++steps) {
			key(KeyEvent.KEYCODE_DPAD_RIGHT);
			assertTrue(document.selection().head() > last);
			last = document.selection().head();
			frame();
			assertTrue(steps < 200);
		}
		while (document.selection().head() > HEAD.length()) {
			key(KeyEvent.KEYCODE_DPAD_LEFT);
			assertTrue(document.selection().head() < last);
			last = document.selection().head();
		}
		is(SHORT);
	}

	@Test
	public void homeAndEndGoByTheRowsOfThePage() {
		write("/// eins\n/// zwei\n");
		put("ei");
		key(KeyEvent.KEYCODE_MOVE_END);
		isAt("/// eins\n/// zwei|\n");
		key(KeyEvent.KEYCODE_MOVE_HOME);
		isAt("/// |eins\n/// zwei\n");
	}

	@Test
	public void theKeyShowsTheLinesUntilTheCaretLeaves() {
		write(SHORT);
		assertEquals("", key);
		put("Finger");
		assertEquals("set", key);
		view.toggleCommentLines();
		assertFalse(isHidden(2));
		assertEquals("lines", key);
		type(keyboard(), "n");
		settle();
		assertFalse("still typing in its lines", isHidden(2));
		view.toggleCommentLines();
		assertTrue(isHidden(2));
		assertEquals("set", key);
		view.toggleCommentLines();
		document.select(text().length(), text().length());
		assertEquals("", key);
		settle();
		settle();
		assertTrue(isHidden(2));
		is(SHORT.replace("Finger", "Fingern"));
	}

	@Test
	public void aTurnKeepsTheCaretInThePageAndTheKey() {
		write(SHORT);
		put("Finger");
		key = "";
		open(document);
		layout(600, 800);
		frame();
		assertTrue(isHidden(2));
		assertTrue(view.docs().isWriting());
		assertEquals("set", key);
	}

	@Test
	public void aSelectionInsideKeepsItSet() {
		write(SHORT);
		int from = text().indexOf("Der");
		int to = text().indexOf("Rand") + 4;
		document.select(from, to);
		frame();
		assertTrue(isHidden(2));
		key(KeyEvent.KEYCODE_DEL);
		is(SHORT.replace("Der\n/// Rand", ""));
		assertTrue(isHidden(2));
	}

	@Test
	public void findMarksAMatchThatCanBeReadAndShowsTheLinesOfOneInMarks() {
		write(SHORT);
		find("Uhr");
		assertTrue(isHidden(2));
		assertTrue(view.docs().isWriting());
		find("Der\n");
		find("**1");
		assertFalse(isHidden(2));
	}

	private void find(String what) {
		int at = text().indexOf(what);
		document.select(at, at + what.length());
		view.showFound();
		frame();
	}

	@Test
	public void aReadOnlyTextShowsItsLinesAtATap() {
		open(Document.readOnly(Text.of(HEAD + SHORT + CODE)));
		layout(600, 800);
		frame();
		settle();
		tap(160, y(2) + view.getLineHeight() * .8f);
		assertFalse(isHidden(2));
		assertEquals("", key);
	}

	@Test
	public void anUnclosedOneIsNoPage() {
		show("float a;\n/** Text\n * mehr\n");
		assertFalse(isHidden(1));
		document.select(12, 12);
		keyboard().commitText("a", 1);
		assertEquals("", key);
		write("/** Text */\n");
		put("Text");
		// Its end is not written in it.
		keyboard().commitText("*/", 1);
		is("/** Text* / */\n");
		assertTrue(isHidden(2));
	}

	@Test
	public void theFirstAndTheLastLineAreWrittenIn() {
		show("/// eins\nfloat a;\n/// zwei");
		view.requestFocus();
		document.select(5, 5);
		keyboard().commitText("a", 1);
		int end = text().length();
		document.select(end - 1, end - 1);
		type(keyboard(), "b");
		assertEquals("/// eains\nfloat a;\n/// zwebi", text());
		assertTrue(isHidden(0));
		assertTrue(isHidden(2));
		key(KeyEvent.KEYCODE_DPAD_RIGHT);
		key(KeyEvent.KEYCODE_DPAD_RIGHT);
		assertEquals(text().length(), document.selection().head());
		key(KeyEvent.KEYCODE_DPAD_DOWN);
		assertEquals(text().length(), document.selection().head());
	}

	@Test
	public void aTapOnWhatIsOnlyShownIsAtAPlaceOfTheText() {
		String link = "/// Von [Iq](https://iquilezles.org/x)\n";
		write(link);
		tap(590, y(2) + view.getLineHeight() / 2f);
		keyboard().commitText("Z", 1);
		is(link.replace(")", ")Z"));
		for (String two : new String[]{"/// > eins\n/// > zwei\n",
				"/**\n  eins\n  zwei\n*/\n", "///eins\n///zwei\n",
				"/// - eins\n///   zwei\n"}) {
			write(two);
			int at = two.indexOf("zwei");
			assertEquals(two, at, page().caretIn(0, page().xOf(at)));
		}
	}

	@Test
	public void aLongPressSelectsNoMarkOfALine() {
		String comment = "/// a\n///\n/// b\n///\n";
		write(comment);
		put("/// b");
		int last = start(5);
		document.select(last, last + 3);
		keyboard().commitText("x", 1);
		// No line of its own for one word.
		is("/// a\n///\n/// b x\n");
	}

	@Test
	public void aPageLeftByItsLinesIsAPlainOneAgain() {
		write(SHORT);
		settle();
		int plain = pixels();
		put("**1 im");
		frame();
		view.toggleCommentLines();
		int code = text().length() - 1;
		document.select(code, code);
		settle();
		assertTrue(isHidden(2));
		assertEquals(plain, pixels());
	}

	// Of the page of the first comment.
	private int pixels() {
		Bitmap bitmap = Bitmap.createBitmap(600, 800,
				Bitmap.Config.ARGB_8888);
		content.draw(new Canvas(bitmap));
		int[] all = new int[560 * page().height()];
		bitmap.getPixels(all, 0, 560, 30, Math.round(y(2)), 560,
				page().height());
		return java.util.Arrays.hashCode(all);
	}

	@Test
	public void atTheStartOfTheTextTheCaretIsAboveAPage() {
		show("/// eins\nfloat a;\n");
		view.requestFocus();
		document.select(0, 0);
		assertEquals("", key);
		key(KeyEvent.KEYCODE_MOVE_HOME);
		assertEquals(0, document.selection().head());
		document.select(5, 5);
		assertEquals("set", key);
		view.setRendersDocs(false);
		assertEquals("", key);
	}

	@Test
	public void rowsOfAPageAreNoneInAReadOnlyText() {
		String text = "float abcdefgh;\n/// eins\nfloat ijklmnop;\n";
		open(Document.readOnly(Text.of(text)));
		layout(600, 800);
		frame();
		settle();
		view.requestFocus();
		document.move(10, 10, true);
		key(KeyEvent.KEYCODE_DPAD_DOWN);
		assertEquals(text.indexOf("mnop"), document.selection().head());
		key(KeyEvent.KEYCODE_DPAD_UP);
		assertEquals(10, document.selection().head());
	}

	@Test
	public void whatUndoBringsBackIsSetAtOnce() {
		for (String comment : new String[]{"/** kurz */\n", "/// eins\n",
				"/**\n * eins\n *\n * zwei\n */\n"}) {
			write(comment);
			document.select(HEAD.length(), text().indexOf(CODE));
			key(KeyEvent.KEYCODE_DEL);
			if (document.text().length() > HEAD.length() + CODE.length()) {
				// The first asked for all of it.
				key(KeyEvent.KEYCODE_DEL);
			}
			is("");
			settle();
			document.undo();
			assertTrue(comment, isHidden(2));
			is(comment);
			document.redo();
			assertFalse(comment, isHidden(2));
			is("");
			document.undo();
			assertTrue(comment, isHidden(2));
		}
	}

	@Test
	public void aCommentPastedIntoCodeIsSetAtOnce() {
		write("");
		document.select(HEAD.length(), HEAD.length());
		keyboard().commitText(SHORT, 1);
		is(SHORT);
		assertTrue(isHidden(2));
		assertFalse(view.docs().isWriting());
		document.undo();
		is("");
		document.redo();
		assertTrue(isHidden(2));
	}

	@Test
	public void aCopyThatReachesIntoTheCodeIsTheTextOfTheFile() {
		write(SHORT);
		int from = text().indexOf("Finger");
		assertEquals(null, view.docs().copied(from, text().indexOf("vec2")));
		assertEquals(null, view.docs().copied(HEAD.length() - 2, from));
	}

	@Test
	public void undoTakesABreakItMadeBackWithTheWords() {
		String comment = "/// Ein Kreis mit weichem\n/// Rand\n";
		write(comment);
		put("weichem");
		type(keyboard(), " Saum und noch vielen Worten");
		String after = text();
		document.undo();
		isAt(comment.replace("weichem", "weichem|"));
		assertFalse(document.canUndo());
		document.redo();
		assertEquals(after, text());
		assertTrue(isHidden(2));
	}

	@Test
	public void aLineBreaksOnlyBehindAComposedWord() {
		write("/// Ein Kreis mit weichem Saum um ihn\n");
		put("um ihn");
		InputConnection keyboard = keyboard();
		keyboard.commitText(" ", 1);
		for (String word : new String[]{"her", "herumge", "herumgelegt"}) {
			keyboard.setComposingText(word, 1);
			is("/// Ein Kreis mit weichem Saum um ihn " + word + "\n");
		}
		keyboard.commitText("herumgelegt", 1);
		keyboard.commitText(" ", 1);
		isAt("/// Ein Kreis mit weichem Saum um\n/// ihn herumgelegt |\n");
	}

	@Test
	public void sentencesBeginWithCapitalsAndCodeDoesNot() {
		write("/// Eins. zwei\n/// - c\n");
		int sentences = android.text.TextUtils.CAP_MODE_SENTENCES;
		put("Eins. ");
		assertEquals(sentences, keyboard().getCursorCapsMode(sentences));
		put("zwei");
		assertEquals(0, keyboard().getCursorCapsMode(sentences));
		put("/// - ");
		assertTrue(keyboard().getCursorCapsMode(sentences) != 0);
		put("return ");
		assertEquals(0, keyboard().getCursorCapsMode(sentences));
	}

	@Test
	public void oneThatGrowsTooLongShowsItsLines() {
		String line = "/// " + "wort ".repeat(14).trim() + "\n";
		write(line.repeat(DocEdit.LONGEST / line.length()));
		put("/// wort");
		assertTrue(view.docs().isWriting());
		keyboard().commitText(" noch eins".repeat(10), 1);
		assertFalse(isHidden(2));
		document.undo();
		assertTrue(isHidden(2));
	}

	@Test
	public void slashesInAnotherCommentBeginNone() {
		write("/* a\n\n*/\n");
		int at = text().indexOf("\n\n*/") + 1;
		document.select(at, at);
		for (int i = 0; i < 3; ++i) {
			keyboard().commitText("/", 1);
		}
		is("/* a\n///\n*/\n");
		assertFalse(isHidden(3));
	}

	@Test
	public void enterInAParametersTextGoesOnWithIt() {
		String params = "/// Text\n/// @param p der Punkt\n" +
				"/// @param center die Mitte\n";
		write(params);
		put("die");
		key(KeyEvent.KEYCODE_ENTER);
		assertTrue(isHidden(2));
		is(params.replace("die ", "die\n///\n/// "));
	}

	@Test
	public void whatIsNotBroughtAmongItsWordsStaysAsItIs() {
		// From a page into the code, and the whole page.
		String pasted = "/// neu\nfloat a;\nfloat b;\nfloat ";
		write("/// eins\n");
		document.select(HEAD.length() + 6, text().indexOf("return"));
		document.select(HEAD.length(), text().indexOf("return"));
		keyboard().commitText(pasted, 1);
		assertEquals(HEAD + pasted + CODE.substring(CODE.indexOf("return")),
				text());
		write("/// eins\n");
		document.select(HEAD.length(), HEAD.length() + 8);
		keyboard().commitText("float a;\nfloat b;", 1);
		is("float a;\nfloat b;\n");
		// Tools write what they write.
		write("\t/// eins\n\t/// zwei\n");
		put("zw");
		new EditCommands(document).unindent();
		is("\t/// eins\n/// zwei\n");
		put("zw");
		document.select(HEAD.length() + 6, document.selection().head());
		new EditCommands(document).indent();
		is("\t\t/// eins\n\t/// zwei\n");
		write("/// eins\n");
		put("ei");
		document.replace(HEAD.length(), HEAD.length(),
				Text.of("uniform float time;\n"));
		is("uniform float time;\n/// eins\n");
	}

	@Test
	public void aBlockOnlyBegunTakesNoCodeIn() {
		show(HEAD + "\nfloat a;\n\n/** eins */\n" + CODE);
		view.requestFocus();
		document.select(HEAD.length(), HEAD.length());
		type(keyboard(), "/**");
		key(KeyEvent.KEYCODE_ENTER);
		assertFalse(isHidden(2));
		assertFalse(isHidden(3));
		type(keyboard(), "neu *");
		keyboard().commitText("/", 1);
		assertTrue(text(), text().contains("neu */\nfloat a;"));
	}

	@Test
	public void aSignThatIsComposedIsLookedAtOnceItIsWhole() {
		for (String[] row : new String[][]{
				{"/** Text*| */\n", "/", "/** Text* / */\n"},
				{"/// Text|\n", "\\", "/// Text\\ \n"}}) {
			write(row[0].replace("|", ""));
			put("Text" + (row[1].equals("/") ? "*" : ""));
			InputConnection keyboard = keyboard();
			keyboard.setComposingText(row[1], 1);
			keyboard.finishComposingText();
			is(row[2]);
			document.undo();
			is(row[0].replace("|", ""));
		}
		write("/// Text \n");
		put("Text ");
		InputConnection keyboard = keyboard();
		for (String s : new String[]{"a", "a\\", "a\\b", "a\\bc"}) {
			keyboard.setComposingText(s, 1);
			is("/// Text " + s + "\n");
		}
		write("/** Text */\n");
		put("Text");
		keyboard = keyboard();
		keyboard.setComposingText("*", 1);
		keyboard.setComposingText("*/", 1);
		keyboard.commitText("*/", 1);
		is("/** Text* / */\n");
	}

	@Test
	public void deleteAboveAPageAtTheStartStepsIn() {
		show("/// eins\nfloat a;\n");
		view.requestFocus();
		document.select(0, 0);
		key(KeyEvent.KEYCODE_FORWARD_DEL);
		assertEquals("/// eins\nfloat a;\n", text());
		assertEquals(4, document.selection().head());
		assertTrue(view.docs().isWriting());
	}

	@Test
	public void aSignStillComposedIsLookedAtWhereTheCaretGoesOrTheViewCloses() {
		for (String[] row : new String[][]{
				{"/** Text| */\n", "*/", "/** Text* / */\n"},
				{"/// Text|\n", "\\", "/// Text\\ \n"}}) {
			for (int how = 0; how < 12; ++how) {
				write(row[0].replace("|", ""));
				put("Text");
				InputConnection keyboard = keyboard();
				keyboard.setComposingText(row[1], 1);
				Document edited = document;
				if (how > 6) {
					// The pages are read once more meanwhile.
					layout(500, 800);
					settle();
				}
				if (how % 7 == 0) {
					put("return ");
				} else if (how % 7 == 1) {
					put("Te");
				} else if (how % 7 == 2) {
					content.removeView(view);
				} else if (how % 7 == 3) {
					view.toggleCommentLines();
				} else if (how % 7 == 4) {
					document.select(HEAD.length() + 5,
							text().indexOf("return"));
				} else if (how % 7 == 5) {
					// Of a build, while the keyboard still composes.
					marks.set(document.revision(), List.of(
							new ProjectDiagnostic(ProjectDiagnostic.Severity
									.ERROR, "no", null, 3, "")));
					view.marksChanged();
				} else {
					Document next = new Document(Text.of("float x;"));
					view.setDocument(next, new LineStyles(next,
							GlslSyntax.INSTANCE, LineStyles.BUDGET), null);
				}
				keyboard.finishComposingText();
				assertEquals("how " + how, HEAD + row[2] + CODE,
						edited.text().toString());
				edited.undo();
				assertEquals("how " + how, HEAD + row[0].replace("|", "") +
						CODE, edited.text().toString());
			}
		}
	}

	// Left less than the wait before another document with the same text is
	// shown, whose pages stay.
	@Test
	public void aCommentLeftJustBeforeTheSameTextIsShownStillCloses() {
		write(SHORT);
		// Pages stay for a keyboard that goes on.
		keyboard();
		view.docs().open(2, 2);
		assertFalse(isHidden(2));
		int after = text().indexOf("return");
		document.move(after, after, true);
		Document next = new Document(document.text());
		next.select(after, after);
		view.setDocument(next, new LineStyles(next, GlslSyntax.INSTANCE,
				LineStyles.BUDGET), null);
		document = next;
		frame();
		settle();
		assertTrue(isHidden(2));
	}

	@Test
	public void theOtherPagesFitANewWidthWhileASignIsComposed() {
		write("/** Text */\n" + CODE + "/// zwei\n");
		int other = text().indexOf("/// zwei");
		int line = document.text().lineOf(other);
		put("Text");
		keyboard().setComposingText("*/", 1);
		int before = RenderedDocs.page(view.docs().hiding(line)).width();
		layout(500, 800);
		settle();
		assertTrue(view.pageWidth(document) != before);
		assertEquals(view.pageWidth(document),
				RenderedDocs.page(view.docs().hiding(line)).width());
	}

	@Test
	public void aCommentThatIsGoneWhenABatchEndsIsLeftAlone() {
		write("/** Text */\n");
		put("Text");
		InputConnection keyboard = keyboard();
		keyboard.setComposingText("*/", 1);
		keyboard.beginBatchEdit();
		view.toggleCommentLines();
		document.replace(0, text().length(), Text.of("float a;"));
		keyboard.endBatchEdit();
		assertEquals("float a;", text());
	}

	@Test
	public void wordsDraggedInACommentTakeNoMarksAlong() {
		String comment = "/**\n * eins zwei\n * drei vier\n *\n" +
				" * Ende hier\n */\n";
		write(comment);
		int from = text().indexOf("zwei");
		int to = text().indexOf(" vier");
		view.drop(from, to, text().indexOf(" hier"));
		is("/**\n * eins  vier\n *\n * Endezwei drei hier\n */\n");
		assertTrue(isHidden(2));
		document.undo();
		is(comment);
	}

	// A caret shown at any place is found there again by its x and row, and
	// marks are drawn on what they are of.
	@Test
	public void eachPlaceIsWhereItShows() {
		for (String comment : new String[]{SHORT, LIST,
				"/// \u05e9\u05dc\u05d5\u05dd a \ud83d\ude00 b\tc\n",
				"/// @param p der **Punkt**\n/// @return\n///\n/// ---\n",
				"/// ```\n/// int  a;\n///\n/// b\n///\n/// ```\n",
				"/// > eins\n/// > zwei\n", "/**\n  eins\n  zwei\n*/\n",
				"///Der\n///ist\n",
				"/// > eins\n/// > **zwei** drei\n",
				"/// Von [Iq](https://iquilezles.org/x)\n",
				"/// a\n///\n///\n///\n/// b\n///\n"}) {
			write(comment);
			int end = HEAD.length() + comment.length() - 1;
			document.select(HEAD.length() + 4, HEAD.length() + 4);
			for (int at = -1; document.selection().head() < end; ) {
				assertTrue(at < document.selection().head());
				at = document.selection().head();
				DocPage page = page();
				int own = at - HEAD.length();
				assertTrue(page.xOf(own) >= 0 && page.xOf(own) <= 600);
				assertTrue(page.rowTop(own) < page.rowBottom(own));
				if (!comment.contains("\u05e9")) {
					assertEquals(comment + own, own, page.caretIn(
							page.rowOf(own), page.xOf(own)));
				}
				document.select(at, Math.min(end, at + 1));
				frame();
				document.select(at, at);
				key(KeyEvent.KEYCODE_DPAD_RIGHT);
			}
			is(comment);
		}
	}

	@Test
	public void aLinkWithAMarkBesideTheCaretShowsAllOfIt() {
		for (String link : new String[]{"[picture]()", "![picture](a.png)",
				"[**pic**](https://a.b/c)"}) {
			// In the link's end, behind its "[" and before its "]".
			for (int at : new int[]{link.length() - 1, link.indexOf('[') + 1,
					link.lastIndexOf(']')}) {
				for (String lead : new String[]{"/// Das ", "/// - "}) {
					write(lead + link + " hier\n");
					int caret = HEAD.length() + lead.length() + at;
					document.select(caret, caret);
					frame();
					String shown = shown();
					// Inside the bold of the last nothing is beside it.
					if (link.contains("**") && at < link.length() - 1) {
						continue;
					}
					assertTrue(lead + link + " at " + at + ": " + shown,
							shown.contains(link + " hier"));
				}
			}
		}
	}

	@Test
	public void theWholeLinkLeavesTheGapsAndTheLinksBesideIt() {
		for (String[] row : new String[][]{
				// The comment, where the caret stands, what is drawn.
				{"/// eins zwei\n/// [pic](a.png) hier\n", "[pic",
						"eins zwei [pic](a.png) hier"},
				{"/// - eins\n///   [pic](a.png)\n", "[pic",
						"eins [pic](a.png)"},
				{"/// Das [a](x)[b](y) hier\n", "[a](x)", "[a](x)[b](y) hier"},
				{"/// Das ![a](x)![b](y)\n", "![a](x)", "![a](x)![b](y)"},
				{"/// Text\n/// @param p [pic](a.png) hier\n", "p ",
						"p\t [pic](a.png) hier"}}) {
			write(row[0]);
			int caret = HEAD.length() + row[0].indexOf(row[1]) +
					row[1].length();
			document.select(caret, caret);
			frame();
			assertTrue(row[0] + ": " + shown(), shown().contains(row[2]));
		}
	}

	// Over two lines, as typed there by hand or by a refill, everything shows
	// at every place of the caret what it shows in one line.
	@Test
	public void marksShowTheSameOverTwoLinesAsInOne() {
		StringBuilder wrong = new StringBuilder();
		for (String text : new String[]{
				"Read [the guide](https://example.org/a) today.",
				"[the guide](https://example.org/a) is at the start",
				"at the end is [the guide](https://example.org/a)",
				"see [the guide](a.png \"its title\")",
				"![a small picture](a.png) and text",
				"[one two](a.png) and [three four](b.png)",
				"a [link with a title](a.png \"its title\") here",
				"some `inline code here` and more",
				"some **bold words here** and more",
				"some *italic words here* and more",
				"brackets [that are] no link (at all) here",
				"one [ that is never closed here"}) {
			for (String[] mark : new String[][]{{"/// ", "/// "},
					{"/**\n * ", " * "}, {"/// - ", "///   "},
					{"/// > ", "/// > "}}) {
				String end = mark[0].startsWith("/**") ? "\n */\n" : "\n";
				String[] one = shownEverywhere(mark[0] + text + end,
						mark[0].length(), text.length(), -1, 0);
				for (int i = text.indexOf(' '); i > -1;
						i = text.indexOf(' ', i + 1)) {
					String broken = text.substring(0, i) + "\n" + mark[1] +
							text.substring(i + 1);
					String[] two = shownEverywhere(mark[0] + broken + end,
							mark[0].length(), text.length(), i,
							mark[1].length());
					for (int at = 0; at <= text.length(); ++at) {
						if (!one[at].equals(two[at])) {
							wrong.append(mark[0]).append(broken)
									.append(" | at ").append(at).append(": ")
									.append(two[at]).append(" for ")
									.append(one[at]).append('\n');
						}
					}
				}
			}
		}
		assertEquals("", wrong.toString());
	}

	// What the page shows with the caret at each place of the length
	// characters from lead on, which are broken at broke by a mark of skip.
	private String[] shownEverywhere(String comment, int lead, int length,
			int broke, int skip) {
		write(comment);
		String[] shown = new String[length + 1];
		for (int at = 0; at <= length; ++at) {
			int caret = HEAD.length() + lead + at +
					(broke > -1 && at > broke ? skip : 0);
			document.select(caret, caret);
			frame();
			// The indent of an item and the mark of a quote may show on the
			// second line; the first has none there.
			shown[at] = shown().replace('\n', ' ').replace(" > ", " ")
					.replaceAll(" +", " ");
		}
		return shown;
	}

	// pc-walk-10: a refill took a link apart, and then one mark showed alone.
	@Test
	public void aLinkARefillBreaksStillShowsAllItsMarks() {
		String link = "[the guide](https://example.org/a)";
		String line = "/// Read " + link + " today.\n";
		write(line);
		put("example.org/a)");
		keyboard().commitText("X", 1);
		settle();
		String broken = "/// Read [the\n/// guide](https://example.org/a)X " +
				"today.\n";
		is(broken);
		for (String at : new String[]{"Read ", "[", "guide]", "org/a"}) {
			put(at);
			assertTrue(at + ": " + shown(), shown().contains(link));
		}
		for (int i = 0; i < 9 && !text().equals(HEAD + line + CODE); ++i) {
			document.undo();
			frame();
		}
		is(line);
	}

	// The text of the first page's paragraphs, as it is drawn.
	private String shown() {
		StringBuilder shown = new StringBuilder();
		for (Object part : (List<?>) ReflectionHelpers.getField(page(),
				"parts")) {
			DocParagraph paragraph = ReflectionHelpers.getField(part,
					"paragraph");
			shown.append(paragraph.text());
		}
		return shown.toString();
	}

	@Test
	public void aScreenReaderIsToldWhereTheCharactersShow() {
		write(SHORT);
		put("Am ");
		RectF[] bounds = new RectF[6];
		view.characterBounds(document.selection().head(), bounds);
		int[] location = new int[2];
		view.getLocationOnScreen(location);
		float left = location[0] + view.textLeft(document.text().lineCount());
		for (int i = 0; i < 6; ++i) {
			int at = document.selection().head() - start(2) + i;
			assertEquals(left + page().xOf(at), bounds[i].left, .01f);
			assertEquals(page().rowTop(at) + y(2) + location[1],
					bounds[i].top, .01f);
			assertTrue(bounds[i].width() > 0);
		}
	}

	// Taps, keys and Undo anywhere: the code stays byte for byte, a page is
	// of one comment, and Undo leads back to where all began.
	private static final String[] PASTED = {"b\nc", "\n", "*/ b\n*/ c",
			"/// b\n///\n/// c\n", "- b\n- c", "b \\\nc\\",
			"```\nb\n```", "wort ".repeat(20) + "\n\nc"};

	private static String letters(String s) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < s.length(); ++i) {
			if (Character.isLetter(s.charAt(i))) {
				sb.append(s.charAt(i));
			}
		}
		return sb.toString();
	}

	@Test
	public void aBlankBeforeTheEndMarkStaysInTheComment() {
		for (String comment : new String[]{"/** Eins|*/\n",
				"/**\n * Eins|*/\n", "/**\n * a\n * - Eins|*/\n"}) {
			int at = HEAD.length() + comment.indexOf('|');
			write(comment.replace("|", ""));
			document.select(at, at);
			frame();
			InputConnection keyboard = keyboard();
			keyboard.commitText("neu", 1);
			keyboard.commitText(" ", 1);
			isAt(comment.replace("|", "neu | "));
			type(keyboard, "ein wort");
			isAt(comment.replace("|", "neu ein wort| "));
			// By a key it still leads out.
			key(KeyEvent.KEYCODE_DPAD_RIGHT);
			assertEquals(text().indexOf(CODE), document.selection().head());
		}
	}

	// Does edit in comment, where | is the caret or a selection between two,
	// and types a word: the comment is after then, and Undo exact.
	private void staysIn(String comment, String after,
			androidx.core.util.Consumer<InputConnection> edit) {
		int from = HEAD.length() + comment.indexOf('|');
		int to = HEAD.length() + comment.lastIndexOf('|');
		write(comment.replace("|", ""));
		String before = text();
		document.select(from, to > from ? to - 1 : from);
		frame();
		edit.accept(keyboard());
		type(keyboard(), "neu");
		isAt(after);
		for (int i = 0; i < 20 && !text().equals(before); ++i) {
			document.undo();
			assertTrue(text(), text().endsWith("*/\n" + CODE));
		}
		assertEquals(before, text());
	}

	private void erased(String comment, String after) {
		String word = "wort";
		staysIn(comment, after, keyboard -> {
			int at = document.selection().head();
			keyboard.setComposingRegion(at - 4, at);
			for (int i = 3; i >= 0; --i) {
				keyboard.setComposingText(word.substring(0, i), 1);
			}
			keyboard.finishComposingText();
		});
		staysIn(comment, after, keyboard -> {
			for (int i = 0; i < 4; ++i) {
				keyboard.deleteSurroundingText(1, 0);
			}
		});
		staysIn(comment, after, keyboard -> {
			for (int i = 0; i < 4; ++i) {
				key(KeyEvent.KEYCODE_DEL);
			}
		});
		String selected = comment.replace("wort|", "|wort|");
		staysIn(selected, after, keyboard -> keyboard.commitText("", 1));
		staysIn(selected, after, keyboard -> key(KeyEvent.KEYCODE_DEL));
		staysIn(selected, after, keyboard ->
				key(KeyEvent.KEYCODE_FORWARD_DEL));
		staysIn(selected, after, keyboard ->
				keyboard.performContextMenuAction(android.R.id.cut));
	}

	@Test
	public void aWordErasedBeforeTheEndMarkLeavesTheCaretInTheComment() {
		for (String mark : new String[]{"*/\n", "**/\n", " */\n"}) {
			String behind = "neu| " + mark.trim() + "\n";
			erased("/** Eins wort|" + mark, "/** Eins " + behind);
			erased("/**\n * Eins\n * zwei drei wort|" + mark,
					"/**\n * Eins\n * zwei drei " + behind);
			erased("/**\n * Eins\n * wort|" + mark,
					"/**\n * Eins " + behind);
			erased("/**\n * Eins\n *\n * - a\n * - b wort|" + mark,
					"/**\n * Eins\n *\n * - a\n * - b " + behind);
		}
	}

	@Test
	public void aStarCommittedBeforeTheEndMarkIsOfTheWords() {
		for (String typed : new String[]{"*", "**", "***", " *", " * ",
				"**fett**", "a "}) {
			for (String mark : new String[]{"*/\n", "**/\n"}) {
				for (String words : new String[]{"/** Eins",
						"/**\n * Eins", "/**\n * a\n *\n * - Eins"}) {
					staysIn(words + "|" + mark, words + typed + "neu| " +
							mark, keyboard -> keyboard.commitText(typed, 1));
				}
			}
		}
	}

	@Test
	public void whatAnEditBeforeTheEndMarkAddsIsOfItsStep() {
		for (String comment : new String[]{"/** Eins wort*/\n",
				"/**\n * Eins\n * wort*/\n", "/** Eins wort**/\n"}) {
			for (String put : new String[]{"", "**"}) {
				write(comment);
				String before = text();
				int at = before.indexOf("wort");
				document.select(at, at + 4);
				frame();
				keyboard().commitText(put, 1);
				assertFalse(text().equals(before));
				document.undo();
				assertEquals(before, text());
			}
		}
	}

	@Test
	public void nothingTypedReachesTheCode() {
		String[] comments = {SHORT, LIST, "/// # Titel\n/// a `b c` d\n",
				"/// Text\n/// @param p der Punkt\n/// @param center die\n" +
						"/// Mitte\n/// @return 1\n",
				"/**\n * Ein **Kreis**\n * weich\n *\n * - eins\n */\n",
				"/** kurz */\n", "/// ```\n/// int a;\n/// ```\n",
				"/// a\n///\n///\n///\n/// b\n",
				"/// \u05e9\u05dc\u05d5\u05dd \ud83d\ude00\tb\n"};
		String[] keys = {"a", " ", "b", "*", "`", "-", "@", "#", "1", ".",
				"wort ", " glide", "\u00fc", "\ud83d\ude00", "\u05d0", "\t",
				"/", "\\"};
		for (int seed = 0; seed < 27; ++seed) {
			Random random = new Random(seed);
			write(comments[seed % comments.length]);
			String before = text();
			StringBuilder did = new StringBuilder("seed " + seed);
			document.select(HEAD.length() + 4, HEAD.length() + 4);
			InputConnection keyboard = keyboard();
			for (int i = 0; i < 40 && view.docs().isWriting(); ++i) {
				int what = random.nextInt(14);
				did.append(' ').append(what);
				String was = letters(text());
				if (what < 4) {
					String typed = keys[random.nextInt(keys.length)];
					if (random.nextBoolean()) {
						keyboard.setComposingText(typed, 1);
						keyboard.finishComposingText();
					} else {
						keyboard.commitText(typed, 1);
					}
					assertEquals(did + "\n" + text(),
							was.length() + letters(typed).length(),
							letters(text()).length());
				} else if (what < 6) {
					keyboard.deleteSurroundingText(1 + random.nextInt(3), 0);
				} else if (what == 6) {
					key(KeyEvent.KEYCODE_FORWARD_DEL);
				} else if (what == 7) {
					key(KeyEvent.KEYCODE_DPAD_LEFT + random.nextInt(2));
				} else if (what == 8) {
					tap(100 + random.nextInt(400), y(2) + random.nextInt(
							page().height()));
				} else if (what == 9) {
					document.undo();
				} else if (what == 10) {
					document.redo();
				} else if (what == 11) {
					key(KeyEvent.KEYCODE_ENTER);
					assertEquals(did.toString(), was, letters(text()));
				} else if (what == 12) {
					String pasted = PASTED[random.nextInt(PASTED.length)];
					keyboard.commitText(pasted, 1);
					assertEquals(did + "\n" + text(),
							was.length() + letters(pasted).length(),
							letters(text()).length());
				} else {
					key(KeyEvent.KEYCODE_DPAD_UP + random.nextInt(2));
				}
				Shadows.shadowOf(Looper.getMainLooper()).idle();
				String now = text();
				did.append('\n').append(now);
				assertTrue(did.toString(), now.startsWith(HEAD) &&
						now.endsWith(CODE));
				if (view.docs().isWriting()) {
					assertTrue(did.toString(), DocEdit.is(now.substring(
							HEAD.length(), now.length() - CODE.length() - 1)));
				}
			}
			draw();
			while (document.canUndo()) {
				document.undo();
			}
			assertEquals(did.toString(), before, text());
		}
	}

	private void use(MarkdownTool tool, String words) {
		int at = text().indexOf(words);
		document.select(at, at + words.length());
		view.useTool(tool);
	}

	@Test
	public void anEmptyOneAboveAFunctionStandsSetAndAsksWhatItDoes() {
		write("");
		assertNull(view.docs().hint());
		FunctionDoc.of(GlslKnowledge.of(text()).symbols(), document.text(),
				HEAD.length() + 8, HEAD.length() + 8, true).apply(document);
		is("/// \n");
		assertTrue(isHidden(2));
		assertEquals("set", key);
		assertEquals("What does disc do?", view.docs().hint());
		assertTrue(AccessibilityNodeInfoCompat.wrap(
				view.createAccessibilityNodeInfo()).getStateDescription()
				.toString().endsWith(", What does disc do?"));
		draw();
		type(keyboard(), "Ein Kreis");
		is("/// Ein Kreis\n");
		assertNull(view.docs().hint());
	}

	@Test
	public void aNameTheFunctionLacksIsMarkedAndTheRightOneOffered() {
		write("/// Ein Kreis\n///\n/// @param centre die Mitte\n");
		draw();
		LineBlocks.Block doc = view.docs().hiding(2);
		assertEquals(1, view.docs().wrong(doc).size());
		put("cent");
		assertTrue(told.ofFunction() && told.hasMore());
		assertEquals(List.of("center", "p"), told.words());
		view.putWord("center");
		isAt("/// Ein Kreis\n///\n/// @param center |die Mitte\n");
		assertEquals(List.of(), told.words());
		frame();
		assertEquals(0, view.docs().wrong(view.docs().hiding(2)).size());
		// The function changes, not the comment.
		int name = text().indexOf("center)");
		document.replace(name, name + 6, Text.of("mid"));
		assertEquals(1, view.docs().wrong(view.docs().hiding(2)).size());
	}

	@Test
	public void theKeyForAParameterOffersThoseLeft() {
		write("/// Ein Kreis\n");
		put("Ein");
		assertEquals(List.of(), told.words());
		view.askTag();
		assertEquals(List.of("p", "center", "return"), told.words());
		assertTrue(told.hasMore());
		int kreis = text().indexOf("Kreis");
		document.select(kreis, kreis + 5);
		assertFalse("none goes in the place of words", told.hasMore());
		// Whatever comes next, the tools are back.
		put("Ein Kr");
		assertEquals(List.of(), told.words());
		view.askTag();
		view.putWord("p");
		isAt("/// Ein Kreis\n///\n/// @param p |\n");
		type(keyboard(), "der Punkt");
		view.askTag();
		view.putWord("return");
		isAt("/// Ein Kreis\n///\n/// @param p der Punkt\n/// @return |\n");
		type(keyboard(), "wie nah");
		view.askTag();
		view.putWord("center");
		isAt("/// Ein Kreis\n///\n/// @param p der Punkt\n" +
				"/// @param center |\n/// @return wie nah\n");
		assertFalse(told.hasMore());
		document.undo();
		is("/// Ein Kreis\n///\n/// @param p der Punkt\n" +
				"/// @return wie nah\n");
	}

	@Test
	public void theToolsMarkTheWordsOfAComment() {
		write(SHORT);
		String before = text();
		// Over the end of a line of the file, which is none of the text.
		use(MarkdownTool.CODE, "Der\n/// Rand");
		is(SHORT.replace("Der\n/// Rand", "`Der\n/// Rand`"));
		assertEquals(Set.of(MarkdownTool.CODE), told.on());
		assertEquals("Der\n/// Rand", text().substring(
				document.selection().start(), document.selection().end()));
		view.useTool(MarkdownTool.CODE);
		assertEquals(before, text());
		assertEquals(Set.of(), told.on());
		// At a caret: the word, and the whole paragraph as an item.
		put("Fin");
		view.useTool(MarkdownTool.BOLD);
		view.useTool(MarkdownTool.LIST);
		is(SHORT.replace("Am Finger", "- Am **Finger**"));
		assertEquals(Set.of(MarkdownTool.BOLD, MarkdownTool.LIST), told.on());
		document.undo();
		document.undo();
		assertEquals(before, text());
		put("eich");
		view.useTool(MarkdownTool.LIST);
		is("/// - " + SHORT.substring(4));
		assertEquals("set", key);
	}

	@Test
	public void theToolsKeepABlocksStarsAndWhatIsAroundIt() {
		for (String[] pair : new String[][]{
				{"/**\n * Ein Kreis.\n */\n", "/**\n * Ein **Kreis**.\n */\n"},
				{"/** Ein Kreis. */\n", "/** Ein **Kreis**. */\n"},
				{"/**\n\tEin Kreis\n*/\n", "/**\n\tEin **Kreis**\n*/\n"},
				{"///\tEin Kreis\n", "///\tEin **Kreis**\n"},
				{"//! Ein Kreis\n", "//! Ein **Kreis**\n"}}) {
			write(pair[0]);
			use(MarkdownTool.BOLD, "Kreis");
			is(pair[1]);
			view.useTool(MarkdownTool.BOLD);
			is(pair[0]);
		}
	}

	// What a tool makes of a comment and, used again, of that.
	private void uses(MarkdownTool tool, String at, String before,
			String after, String again) {
		write(before);
		String text = text();
		put(at);
		view.useTool(tool);
		is(after);
		view.useTool(tool);
		is(again);
		document.undo();
		is(after);
		document.undo();
		assertEquals(text, text());
	}

	@Test
	public void anItemOrHeadingTakenOffRunsIntoNothing() {
		uses(MarkdownTool.LIST, "zw", "/// - eins\n/// - zwei\n/// - drei\n",
				"/// - eins\n///\n/// zwei\n///\n/// - drei\n",
				"/// - eins\n///\n/// - zwei\n///\n/// - drei\n");
		uses(MarkdownTool.LIST, "zw", "/**\n * - eins\n * - zwei\n */\n",
				"/**\n * - eins\n *\n * zwei\n */\n",
				"/**\n * - eins\n *\n * - zwei\n */\n");
	}

	@Test
	public void aHeadingIsOfAWholeParagraph() {
		// In a comment that is the file's alone.
		write("");
		document.replace(0, document.text().length(), Text.of(
				"/// Ein Kreis, der sehr\n/// weich ist\n\nfloat a;\n"));
		put("we");
		view.useTool(MarkdownTool.HEADING);
		assertEquals("/// ## Ein Kreis, der sehr weich ist\n\nfloat a;\n",
				text());
		assertEquals("we", text().substring(document.selection().head() - 2,
				document.selection().head()));
		document.replace(0, document.text().length(), Text.of(
				"/// ## Titel\n/// Text\n\nfloat a;\n"));
		put("Ti");
		view.useTool(MarkdownTool.HEADING);
		assertEquals("/// Titel\n///\n/// Text\n\nfloat a;\n", text());
	}

	@Test
	public void aToolLeavesTheStarOfAnEmptyLine() {
		for (Object[] pair : new Object[][]{{MarkdownTool.LIST, "- "},
				{MarkdownTool.LINK, "[]()"}, {MarkdownTool.CODE, "``"},
				{MarkdownTool.BOLD, "****"}}) {
			write("/**\n *\n * Eins\n */\n");
			int at = text().indexOf(" *\n") + 2;
			document.select(at, at);
			view.useTool((MarkdownTool) pair[0]);
			is("/**\n * " + pair[1] + "\n * Eins\n */\n");
			document.undo();
			is("/**\n *\n * Eins\n */\n");
		}
	}

	@Test
	public void noMarkEndsABlock() {
		write("/** Breite/Höhe */\n");
		use(MarkdownTool.BOLD, "Breite");
		is("/** **Breite** /Höhe */\n");
	}

	@Test
	public void aLinkAsksForWhatItLeadsTo() {
		write(SHORT);
		view.setTargets(() -> List.of("the eye.frag", MarkdownTool.ADDRESS));
		use(MarkdownTool.LINK, "Finger");
		is(SHORT.replace("Finger", "[Finger]()"));
		assertEquals(List.of("the eye.frag", MarkdownTool.ADDRESS),
				told.words());
		view.putWord("the eye.frag");
		// The line is too long then, as after a word that is typed.
		isAt(SHORT.replace("Finger", "[Finger](the%20eye.frag)|")
				.replace("der Uhr", "der\n/// Uhr"));
		assertEquals(List.of(), told.words());
	}

	@Test
	public void aToolThatCanDoNothingThereIsNotOffered() {
		write("/// Ein Kreis\n///\n/// ```\n/// a = b\n/// ```\n///\n" +
				"/// @param p der Punkt,\n///   um den es geht\n");
		Set<MarkdownTool> spans = Set.of(MarkdownTool.BOLD,
				MarkdownTool.LINK, MarkdownTool.CODE);
		put("Ein Kr");
		assertEquals(EnumSet.allOf(MarkdownTool.class), told.usable());
		put("a =");
		assertEquals(Set.of(), told.usable());
		put("@par");
		assertEquals(Set.of(), told.usable());
		put("der Pu");
		assertEquals(spans, told.usable());
		put("um d");
		assertEquals(spans, told.usable());
		document.select(text().indexOf("Kreis"), text().indexOf("Punkt"));
		assertEquals(Set.of(), told.usable());
		String before = text();
		view.useTool(MarkdownTool.BOLD);
		assertEquals(before, text());
	}

	@Test
	public void noToolReachesTheCodeOrTakesALetter() {
		String[] comments = {SHORT, LIST, "/** Ein Kreis, weich. */\n",
				"/**\n * Ein Kreis,\n * der weich ist.\n *\n * - eins\n" +
						" *   zwei\n * @param p der **Punkt**\n */\n",
				"/// > Ein Zitat\n/// > geht weiter\n///\n/// 1. eins\n",
				"///\tmit Tab\n///ohne\n/// `a\n/// b` c\n"};
		MarkdownTool[] tools = MarkdownTool.values();
		for (int seed = 0; seed < 300; ++seed) {
			Random random = new Random(seed);
			String comment = comments[seed % comments.length];
			if (seed < comments.length) {
				write(comment);
			} else {
				document.select(0, 0);
				document.replace(0, document.text().length(),
						Text.of(HEAD + comment + CODE));
				frame();
			}
			String before = text();
			int from = HEAD.length() + 3 + random.nextInt(
					comment.length() - 3);
			int to = random.nextBoolean() ? from : HEAD.length() + 3 +
					random.nextInt(comment.length() - 3);
			document.select(from, to);
			if (!view.docs().isWriting()) {
				continue;
			}
			MarkdownTool tool = tools[random.nextInt(tools.length)];
			String did = seed + " " + tool + " " + from + " " + to;
			view.useTool(tool);
			String now = text();
			assertTrue(did + "\n" + now, now.startsWith(HEAD) &&
					now.endsWith(CODE));
			String is = now.substring(HEAD.length(), now.length() -
					CODE.length());
			assertTrue(did + "\n" + is, DocEdit.is(is.trim()));
			assertEquals(did, letters(comment), letters(is));
			if (!now.equals(before)) {
				document.undo();
			}
			assertEquals(did, before, text());
		}
	}
}
