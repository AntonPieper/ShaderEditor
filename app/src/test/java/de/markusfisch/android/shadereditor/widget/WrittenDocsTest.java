package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.DocEdit;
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
	// What the key at the keyboard was told last.
	private String key = "";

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
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), new LineMarks(document));
		view.setOnComment((in, bare) -> key = !in ? "" : bare ? "lines" : "set");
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
	public void aBreakShowsTheLines() {
		write(SHORT);
		put("Am Finger");
		key(KeyEvent.KEYCODE_ENTER);
		assertFalse(isHidden(2));
		is(SHORT.replace("Finger und", "Finger\n/// und"));
		write(SHORT);
		put("Am Finger");
		keyboard().commitText("a\nb", 1);
		assertFalse(isHidden(2));
	}

	@Test
	public void erasingAMarkShowsTheLinesAndErasesNothing() {
		write(SHORT);
		put("/// ");
		assertTrue(isHidden(2));
		key(KeyEvent.KEYCODE_DEL);
		assertFalse(isHidden(2));
		is(SHORT);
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
		// What ends it early leaves code behind it.
		keyboard().commitText("*/", 1);
		assertFalse(isHidden(2));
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
		is("/// a\n///\n/// b\n///x\n");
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
				"wort ", " glide", "\u00fc", "\ud83d\ude00", "\u05d0", "\t"};
		for (int seed = 0; seed < 27; ++seed) {
			Random random = new Random(seed);
			write(comments[seed % comments.length]);
			String before = text();
			StringBuilder did = new StringBuilder("seed " + seed);
			document.select(HEAD.length() + 4, HEAD.length() + 4);
			InputConnection keyboard = keyboard();
			for (int i = 0; i < 40 && view.docs().isWriting(); ++i) {
				int what = random.nextInt(11);
				did.append(' ').append(what);
				if (what < 4) {
					keyboard.commitText(keys[random.nextInt(keys.length)], 1);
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
}
