package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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

// Doc comments rendered in the place of their lines, in a real CodeView.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class RenderedDocsTest {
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

	@Test
	public void theFirstFrameIsRenderedAlready() {
		open(INTRO + PART);
		layout(600, 800);
		frame();
		assertTrue(isHidden(0));
		assertTrue(isHidden(6));
		assertFalse(isHidden(11));
		float code = y(11);
		settle();
		frame();
		assertEquals("nothing moves after it", code, y(11), 0);
		assertEquals(0, view.getScrollY());
	}

	@Test
	public void aTextWithoutAnyHasNoBlocks() {
		show("// a\nfloat a;\n".repeat(50));
		assertFalse(isHidden(0));
		assertEquals(20 * view.getLineHeight(), view.lineTop(20) -
				view.lineTop(0), 0);
	}

	// No page is laid out in a frame, and no source shows that then folds.
	@Test
	public void theFirstFrameWaitsForItsPagesAndNoOtherDoes() {
		open(INTRO + PART);
		layout(600, 800);
		draw();
		assertTrue(view.docs().isWaiting());
		frame();
		assertTrue(isHidden(0));
		open("float a;\n".repeat(300) + PART);
		layout(600, 800);
		draw();
		assertFalse("none near", view.docs().isWaiting());
	}

	// Posted by the background, with nothing else on this thread meanwhile.
	private void background() {
		CountDownLatch done = new CountDownLatch(1);
		view.soon(done::countDown);
		try {
			done.await();
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	// As a start and a turn: the pages are there with the first size.
	@Test
	public void beforeTheFirstSizeThePagesAreMadeForTheWindow() {
		open("float a;\n".repeat(300) + INTRO + PART);
		view.restoreScroll(new int[]{0, 298 * view.getLineHeight(),
				view.getLineHeight() << 1});
		background();
		var window = activity.getResources().getDisplayMetrics();
		layout(window.widthPixels, window.heightPixels);
		draw();
		assertFalse(view.docs().isWaiting());
		assertTrue(isHidden(300));
	}

	@Test
	public void aWidthTheWindowDidNotTellLaysThemOutAgain() {
		open(INTRO + PART);
		view.bringCaretIntoView();
		background();
		layout(222, 800);
		frame();
		assertTrue(isHidden(0));
		assertEquals(view.pageWidth(document), RenderedDocs.page(
				view.docs().hiding(0)).width());
	}

	// The document before stays until those of the next are made, which then
	// shows in one frame.
	@Test
	public void theNextDocumentComesWithItsPages() {
		show("float a;\n".repeat(3));
		Document before = document;
		Document next = new Document(Text.of(
				"float a;\n".repeat(300) + INTRO + PART));
		next.select(next.text().lineStart(306), next.text().lineStart(306));
		boolean[] made = {false};
		CountDownLatch pages = block();
		view.prepare(next, GlslSyntax.INSTANCE, null, -1, () -> made[0] = true);
		assertFalse(made[0]);
		assertSame(before, view.getDocument());
		pages.countDown();
		background();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertTrue(made[0]);
		document = next;
		view.setDocument(next, new LineStyles(next, GlslSyntax.INSTANCE,
				LineStyles.BUDGET), null);
		view.bringCaretIntoView();
		draw();
		assertFalse(view.docs().isWaiting());
		assertTrue(isHidden(300));
	}

	// A key pressed meanwhile is for the text one sees.
	@Test
	public void theSameTextAskedForTwiceWaitsBothTimes() {
		show("float a;\n".repeat(3));
		view.requestFocus();
		Document before = document;
		Document next = new Document(Text.of(INTRO + PART));
		CountDownLatch pages = block();
		List<Integer> ran = new ArrayList<>();
		for (int ask = 0; ask < 2; ++ask) {
			int now = ask;
			view.prepare(next, GlslSyntax.INSTANCE, null, -1, () -> {
				ran.add(now);
				if (now == 1) {
					give(next);
				}
			});
		}
		assertEquals(List.of(), ran);
		assertSame(before, view.getDocument());
		key(KeyEvent.KEYCODE_A);
		assertEquals("a", before.text().toString().substring(0, 1));
		assertEquals(INTRO + PART, next.text().toString());
		pages.countDown();
		background();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertEquals(List.of(0, 1), ran);
		draw();
		assertTrue(isHidden(6));
	}

	// The text is given with pages that are right for it then.
	@Test
	public void whatChangesWhileItWaitsIsInItsPages() {
		show("float a;\n");
		Document next = new Document(Text.of(INTRO + PART));
		CountDownLatch pages = block();
		view.prepare(next, GlslSyntax.INSTANCE, null, -1, () -> {
			give(next);
			draw();
			assertFalse(view.docs().isWaiting());
		});
		next.replace(0, 0, Text.of("float b;\n"));
		next.select(0, 0);
		layout(400, 800);
		pages.countDown();
		for (int i = 0; i < 2; ++i) {
			background();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
		assertSame(next, view.getDocument());
		assertFalse(isHidden(0));
		assertTrue(isHidden(1));
	}

	@Test
	public void aJumpIntoAnotherTextComesWithThePagesThere() {
		show("float a;\n");
		Document next = new Document(Text.of(PART.repeat(100)));
		int[] left = {0, 0, view.getLineHeight() << 1};
		int line = 14 * 60 + 8;
		view.prepare(next, GlslSyntax.INSTANCE, left, line, () -> {
			document = next;
			view.setDocument(next, new LineStyles(next, GlslSyntax.INSTANCE,
					LineStyles.BUDGET), null);
			view.restoreScroll(left);
			next.select(start(line), start(line));
			view.showFound();
			draw();
			assertFalse(view.docs().isWaiting());
		});
		background();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertSame(next, view.getDocument());
		assertTrue(isHidden(14 * 60 + 2));
		float at = y(line);
		float below = y(line + 14);
		settle();
		frame();
		assertEquals(at, y(line), 0);
		assertEquals(below, y(line + 14), 0);
	}

	private void give(Document next) {
		document = next;
		view.setDocument(next, new LineStyles(next, GlslSyntax.INSTANCE,
				LineStyles.BUDGET), null);
		view.bringCaretIntoView();
	}

	// Keeps the thread that makes the first pages until it is counted down.
	private CountDownLatch block() {
		CountDownLatch free = new CountDownLatch(1);
		blocked.add(free);
		view.soon(() -> {
			try {
				free.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		return free;
	}

	// Its page ends in an empty row.
	@Test
	public void aTapOnAnyRowOfAFenceNeverClosedOpensIt() {
		String fence = "float a;\n/// Example:\n/// ```\n/// one();";
		for (String text : new String[]{fence, fence + "\nfloat b;\n",
				"float a;\n/** One\n * ```\n * one();\n */"}) {
			show(text);
			int rows = (int) (view.lineTop(view.docs().hiding(1).to() + 1) -
					view.lineTop(1));
			for (int row = 4; row < rows; row += 8) {
				show(text);
				tap(300, y(1) + row);
				assertFalse(text + " at " + row, isHidden(1));
				assertTrue(caretLine() > 0 && caretLine() < 5);
			}
		}
	}

	// Below the text there is room, which belongs to its last line.
	@Test
	@Config(sdk = {23, 35}, shadows = NoMagnifier.class)
	public void aTouchBelowACommentThatEndsTheTextOpensIt() {
		for (String text : new String[]{"float a;\n/** One\n * two\n */",
				"float a;\n/// One\n///\n/// two", "/// One\n/// two"}) {
			for (int way = 0; way < 4; ++way) {
				int scroll = 0;
				for (float below : new float[]{2, 50, 400}) {
					show(text);
					int last = document.text().lineCount() - 1;
					var page = view.docs().hiding(last);
					int first = page.from();
					float end = y(first) + page.height();
					float y = end + below;
					switch (way) {
						case 0 -> tap(300, y);
						case 1 -> {
							tap(300, y);
							tap(300, y);
						}
						case 2 -> {
							press(300, y);
							touch(MotionEvent.ACTION_MOVE, 200, y - 30);
							touch(MotionEvent.ACTION_UP, 200, y - 30);
						}
						default -> {
							mouse(MotionEvent.ACTION_DOWN, 300, y);
							mouse(MotionEvent.ACTION_MOVE, 200, y - 30);
							mouse(MotionEvent.ACTION_UP, 200, y - 30);
						}
					}
					assertFalse(text + " " + way, isHidden(last));
					int at = document.text().lineOf(
							document.selection().anchor());
					assertTrue(at >= first && at <= last);
					scroll = below == 2 ? view.getScrollY() : scroll;
					assertEquals("however far below", scroll,
							view.getScrollY());
				}
			}
		}
	}

	@Test
	public void anEditMeanwhileLaysThemOutAgain() {
		show("float a;\n");
		Document next = new Document(Text.of(INTRO + PART));
		view.prepare(next, GlslSyntax.INSTANCE, null, -1, () -> {
		});
		background();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		next.replace(0, 0, Text.of("float b;\n"));
		next.select(0, 0);
		document = next;
		view.setDocument(next, new LineStyles(next, GlslSyntax.INSTANCE,
				LineStyles.BUDGET), null);
		view.bringCaretIntoView();
		frame();
		assertFalse(isHidden(0));
		assertTrue(isHidden(1));
	}

	// The pages further down are taken in without another frame.
	@Test
	public void whatIsOutOfSightDrawsNothing() {
		open(PART.repeat(100));
		layout(600, 800);
		frame();
		assertTrue(isHidden(0));
		assertFalse(isHidden(1302));
		assertEquals("the first", 1, drawnAnew);
		settle();
		assertTrue("all are taken in", isHidden(1302));
		assertEquals(1, drawnAnew);
		caret(3);
		assertFalse(isHidden(3));
		assertEquals("one in sight opened", 2, drawnAnew);
	}

	@Test
	public void aTextWithoutAnyIsReadyAtOnce() {
		show(INTRO + PART);
		boolean[] made = {false};
		view.prepare(new Document(Text.of("float a;\n")),
				GlslSyntax.INSTANCE, null, -1, () -> made[0] = true);
		assertTrue(made[0]);
	}

	@Test
	public void aPlaceInOneOpensItUntilTheSelectionLeftAndRests() {
		show(INTRO + PART.repeat(3));
		caret(3);
		assertFalse(isHidden(3));
		assertTrue(isHidden(6));
		caret(12);
		assertFalse(isHidden(0));
		rest(500);
		caret(13);
		rest(500);
		assertFalse("the caret moved meanwhile", isHidden(0));
		view.scrollTo(0, (int) view.lineTop(9));
		float y = y(13);
		rest(200);
		assertTrue(isHidden(0));
		assertEquals(y, y(13), 1);
		// Coming back does not open it.
		for (int i = 0; i < 4; ++i) {
			key(KeyEvent.KEYCODE_DPAD_UP);
		}
		assertEquals(0, document.selection().head());
		assertTrue(isHidden(0));
	}

	@Test
	public void noneClosesUnderAFinger() {
		show(INTRO + PART.repeat(3));
		caret(3);
		touch(MotionEvent.ACTION_DOWN, 200, y(16));
		caret(13);
		rest(700);
		assertFalse(isHidden(0));
		touch(MotionEvent.ACTION_CANCEL, 200, y(16));
		rest(700);
		assertTrue(isHidden(0));
	}

	private void rest(long millis) {
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(millis));
	}

	// Where each line shown is in the text, not on screen.
	private float[] places() {
		float[] places = new float[document.text().lineCount()];
		for (int i = 0; i < places.length; ++i) {
			places[i] = view.lineTop(i);
		}
		return places;
	}

	private interface Step {
		void go(int step);
	}

	// Goes down through all comments of 20 parts and up again: nothing
	// moves but by scrolling, and no place of the caret is hidden.
	private void moveThrough(Step down, Step up) {
		caret(8);
		view.bringCaretIntoView();
		rest(700);
		float[] places = places();
		for (Step way : List.of(down, up)) {
			int from = way == down ? 8 : 14 * 20 - 3;
			int step = 0;
			while (way == down ? caretLine() < 14 * 20 - 3
					: caretLine() > 8) {
				int line = caretLine();
				way.go(step);
				assertFalse(isHidden(caretLine()));
				assertTrue(line + " to " + caretLine(), way == down
						? caretLine() >= line : caretLine() <= line);
				if (step % 7 == 0) {
					view.scrollBy(0, way == down ? 30 : -30);
				}
				if (step % 40 == 0) {
					frame();
					rest(700);
				}
				assertArrayEquals(places, places(), 0);
				assertTrue(from + " " + caretLine(), ++step < 9000);
			}
		}
	}

	@Test
	public void keysGoOverPagesAndMoveNothing() {
		show(PART.repeat(21));
		moveThrough(i -> key(KeyEvent.KEYCODE_DPAD_DOWN),
				i -> key(KeyEvent.KEYCODE_DPAD_UP));
		moveThrough(i -> key(KeyEvent.KEYCODE_DPAD_RIGHT),
				i -> key(KeyEvent.KEYCODE_DPAD_LEFT));
	}

	@Test
	public void upAndDownKeepTheirColumnOverAPage() {
		show(PART.repeat(3));
		document.select(start(13) + 5, start(13) + 5);
		key(KeyEvent.KEYCODE_DPAD_DOWN);
		assertEquals(start(20) + 5, document.selection().head());
		key(KeyEvent.KEYCODE_DPAD_UP);
		assertEquals(start(13) + 5, document.selection().head());
		key(KeyEvent.KEYCODE_MOVE_END);
		key(KeyEvent.KEYCODE_DPAD_RIGHT);
		assertEquals(start(20), document.selection().head());
		key(KeyEvent.KEYCODE_DPAD_LEFT);
		assertEquals(start(14) - 1, document.selection().head());
	}

	private int told;
	private int tellings;

	private InputConnection keyboard() {
		view.setKeyboardSession(new KeyboardSession() {
			@Override
			public void updateSelection(int connection, int selStart,
					int selEnd, int composingStart, int composingEnd) {
				told = selEnd;
				++tellings;
			}
		});
		told = document.selection().head();
		return view.onCreateInputConnection(new EditorInfo());
	}

	@Test
	public void aKeyboardMovesOverPagesAndHearsWhereItIs() {
		show(PART.repeat(21));
		InputConnection keyboard = keyboard();
		moveThrough(i -> {
			keyboard.setSelection(told + 1, told + 1);
			assertEquals(document.selection().head(), told);
		}, i -> {
			keyboard.setSelection(told - 1, told - 1);
			assertEquals(document.selection().head(), told);
		});
	}

	// Three calls on their way before it hears of the first.
	@Test
	public void aKeyboardAheadOfWhatItHearsGoesNotBack() {
		show(PART.repeat(3));
		caret(13);
		InputConnection keyboard = keyboard();
		int at = start(14) - 1;
		for (int i = 0; i < 4; ++i) {
			keyboard.setSelection(at + i, at + i);
		}
		assertEquals(start(20), document.selection().head());
		keyboard.setSelection(start(20) - 1, start(20) - 1);
		assertEquals(at, document.selection().head());
		// At the end of the text it stays, and hears so.
		document.replace(start(20) - 1, document.text().length(), Text.EMPTY);
		settle();
		rest(700);
		caret(13);
		rest(700);
		assertTrue(isHidden(14));
		int before = tellings;
		keyboard.setSelection(start(14) + 2, start(14) + 2);
		int end = document.text().length();
		assertEquals(end, document.selection().head());
		keyboard.setSelection(start(14) + 2, start(14) + 2);
		assertEquals(end, told);
		assertEquals(before + 2, tellings);
		assertTrue(isHidden(14));
	}

	// A swipe on the space bar that counts from where it began.
	@Test
	public void aSwipeStaysAtThePagesEdgeUntilItIsPast() {
		show(PART.repeat(3));
		caret(13);
		InputConnection keyboard = keyboard();
		int at = start(14) - 1;
		for (int to = at + 1; to < start(20) + 4; ++to) {
			keyboard.setSelection(to, to);
			assertEquals(Math.max(to, start(20)), told);
		}
		for (int to = start(20) + 2; to > at - 4; --to) {
			keyboard.setSelection(to, to);
			assertEquals(to < start(20) ? Math.min(to, at) : to, told);
		}
		assertTrue(isHidden(14));
	}

	@Test
	public void erasingAtAPagesEdgeOpensItAndTakesNothing() {
		show(PART.repeat(3));
		String text = document.text().toString();
		for (int way = 0; way < 6; ++way) {
			boolean below = way % 2 == 0;
			int at = below ? start(20) : start(14) - 1;
			document.select(at, at);
			rest(700);
			view.scrollTo(0, (int) view.lineTop(12));
			InputConnection keyboard = keyboard();
			assertTrue(isHidden(14));
			int before = tellings;
			float y = y(caretLine());
			switch (way) {
				case 0 -> key(KeyEvent.KEYCODE_DEL);
				case 1 -> key(KeyEvent.KEYCODE_FORWARD_DEL);
				case 2 -> keyboard.deleteSurroundingText(1, 0);
				case 3 -> keyboard.deleteSurroundingText(0, 1);
				case 4 -> ((CodeInputConnection) keyboard).deleteSurroundingTextInCodePoints(3, 0);
				default -> ((CodeInputConnection) keyboard)
						.deleteSurroundingTextInCodePoints(0, 3);
			}
			assertEquals(text, document.text().toString());
			assertFalse(isHidden(14));
			assertEquals(at, document.selection().head());
			assertEquals(y, y(caretLine()), 1);
			assertEquals(way < 2 ? 0 : 1, tellings - before);
		}
		// Now that it can be seen it goes.
		key(KeyEvent.KEYCODE_FORWARD_DEL);
		assertEquals(text.length() - 1, document.text().length());
	}

	@Test
	public void aSelectionTakesAPageWholeAndOpensNone() {
		show(PART.repeat(3));
		caret(13);
		view.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_DPAD_DOWN, 0, KeyEvent.META_SHIFT_ON));
		assertEquals(start(20), document.selection().head());
		assertTrue(isHidden(14));
		assertTrue(view.docs().selects(view.docs().hiding(14)));
		assertFalse(view.docs().selects(view.docs().hiding(0)));
		view.contextMenuAction(android.R.id.selectAll);
		assertTrue(view.docs().selects(view.docs().hiding(0)));
		assertEquals(document.text().length(), document.selection().end() -
				document.selection().start());
		rest(700);
		assertTrue(isHidden(0) && isHidden(14) && isHidden(28));
		// With both ends in pages, as a keyboard may ask for.
		caret(13);
		keyboard().setSelection(start(2), start(16));
		assertEquals(0, document.selection().start());
		assertEquals(start(20), document.selection().end());
		// At the start of the text its outer edge is all there is.
		keyboard().setSelection(start(2), start(2));
		assertTrue(isHidden(0));
		assertEquals(0, document.selection().end());
	}

	private interface Typing {
		void type(InputConnection keyboard);
	}

	// What is typed at the outer edge of a page a text starts or ends with
	// gets a line of its own; the page stays, and one Undo takes it back.
	@Test
	public void typingBeforeOrAfterAllOpensALineThere() {
		String text = "/// All\n/// of it";
		show(text);
		List<Typing> ways = List.of(
				keyboard -> key(KeyEvent.KEYCODE_A),
				keyboard -> keyboard.commitText("a", 1),
				keyboard -> {
					keyboard.setComposingText("b", 1);
					keyboard.setComposingText("a", 1);
					keyboard.finishComposingText();
				},
				keyboard -> view.paste("a"),
				keyboard -> keyboard.commitText("a\nb", 1),
				keyboard -> key(KeyEvent.KEYCODE_ENTER));
		String[] typed = {"a", "a", "a", "a", "a\nb", ""};
		for (int way = 0; way < typed.length; ++way) {
			for (boolean above : new boolean[]{true, false}) {
				key(above ? KeyEvent.KEYCODE_DPAD_UP
						: KeyEvent.KEYCODE_DPAD_DOWN);
				assertEquals(above ? 0 : text.length(),
						document.selection().head());
				frame();
				InputConnection keyboard = keyboard();
				ways.get(way).type(keyboard);
				String is = way + (above ? " above" : " below");
				assertEquals(is, above ? typed[way] + "\n" + text
						: text + "\n" + typed[way],
						document.text().toString());
				int caret = (above ? 0 : text.length() + 1) +
						typed[way].length();
				assertEquals(is, caret, document.selection().head());
				assertEquals(is, caret, told);
				settle();
				int line = above ? document.text().lineCount() - 2 : 0;
				assertTrue(is, isHidden(line));
				document.undo();
				assertEquals(is, text, document.text().toString());
				settle();
				assertTrue(is, isHidden(0));
			}
		}
	}

	@Test
	public void aTextOfOneCommentKeepsItsCaret() {
		show("/// All\n/// of it");
		key(KeyEvent.KEYCODE_DPAD_DOWN);
		key(KeyEvent.KEYCODE_FORWARD_DEL);
		assertTrue(isHidden(0));
		key(KeyEvent.KEYCODE_DEL);
		assertEquals("/// All\n/// of it", document.text().toString());
		assertFalse("erasing shows it", isHidden(0));
	}

	@Test
	public void theTappedLineIsUnderTheFingerAlsoAtTheTop() {
		// Away from the ends, where the view can follow.
		String above = "float q;\n".repeat(30);
		show(above + INTRO + PART + "float z;\n".repeat(40));
		int top = (int) view.lineTop(30);
		view.scrollTo(0, top);
		frame();
		for (float y = 20; y < y(41); y += 13) {
			boolean page = isHidden(view.lineAt(y + view.getScrollY()));
			tap(150, y);
			if (page) {
				assertFalse(isHidden(caretLine()));
				assertEquals(y, y(caretLine()) + view.getLineHeight() / 2f,
						1);
			}
			frame();
			caret(43);
			settle();
			view.scrollTo(0, top);
			frame();
		}
	}

	// The page opens for its error before the message has its row.
	@Test
	public void anErrorInAPageLeavesTheCaretsLine() {
		show(PART + PART + INTRO);
		caret(27);
		settle();
		view.scrollTo(0, Integer.MAX_VALUE / 2);
		frame();
		float y = y(27);
		assertTrue("in sight", y >= 0 && y < view.getHeight());
		marks.set(document.revision(), Collections.singletonList(
				new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
						"bad words", null, 29, "")));
		view.marksChanged();
		// Where it was, or as near as the text now goes.
		assertEquals(Math.min(view.lineTop(27) - y,
				view.computeVerticalScrollRange() - view.getHeight()),
				view.getScrollY(), 1);
	}

	// Also where the tapped line would stay under the finger there.
	@Test
	public void noTapLeavesRoomAboveTheFirstLineOrBelowTheLast() {
		for (String text : new String[]{INTRO + PART, PART + INTRO}) {
			show(text);
			for (int end : new int[]{0, Integer.MAX_VALUE / 2}) {
				for (float y = 20; y < 780; y += 13) {
					caret(8);
					settle();
					view.scrollTo(0, end);
					frame();
					tap(150, y);
					assertInTheText();
					frame();
					settle();
					assertInTheText();
				}
			}
		}
	}

	private void assertInTheText() {
		int last = view.computeVerticalScrollRange() - view.getHeight();
		int y = view.getScrollY();
		assertTrue("at " + y + " of " + last, y >= 0 && y <= last);
	}

	@Test
	public void aNewCommentIsRenderedOnceTheCaretLeftAndTheEditRested() {
		show("float a;\n".repeat(60));
		// Room above, so that line 8 can stay where it is.
		view.scrollTo(0, (int) view.lineTop(2));
		document.replace(start(3), start(3), Text.of("/// Words\n"));
		caret(3);
		settle();
		assertFalse(isHidden(3));
		caret(8);
		float y = y(8);
		settle();
		assertTrue(isHidden(3));
		assertEquals(y, y(8), 0);
		document.replace(start(5), start(5), Text.of("/// More\n"));
		caret(9);
		assertFalse("the edit has not rested", isHidden(5));
		settle();
		assertTrue(isHidden(5));
	}

	@Test
	public void anEditOutsideMovesARenderedCommentAndOneInsideOpensIt() {
		show(INTRO + "float z;\n" + PART.repeat(9));
		view.scrollTo(0, (int) view.lineTop(2));
		caret(13);
		document.replace(start(13), start(13), Text.of("\n\n"));
		document.replace(start(5), start(5), Text.of("float b;\n"));
		assertTrue(isHidden(7));
		assertFalse(isHidden(5));
		// The break behind a comment goes: its last line is edited.
		int end = start(5);
		float y = y(4);
		document.replace(end - 1, end, Text.EMPTY);
		assertFalse(isHidden(0));
		assertEquals(y, y(4), 1);
		document.undo();
		assertFalse(isHidden(caretLine()));
	}

	@Test
	public void aCommentWithAnErrorShowsItsSource() {
		show(INTRO + PART.repeat(9));
		caret(13);
		view.scrollTo(0, 6 * view.getLineHeight());
		float y = y(13);
		marks.set(document.revision(), List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "no", null, 7, "")));
		view.marksChanged();
		assertFalse(isHidden(6));
		assertTrue(isHidden(0));
		assertEquals(y, y(13), 1);
		marks.set(document.revision(), List.of());
		view.marksChanged();
		assertTrue(isHidden(6));
	}

	// The page stays until the warning's row is opened.
	@Test
	public void aCommentWithAnOpenWarningShowsItsSource() {
		show(INTRO + PART.repeat(9));
		caret(13);
		marks.set(document.revision(), List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING, "hm", null, 7, "")));
		view.marksChanged();
		assertTrue(isHidden(6));
		view.openRow(6);
		assertFalse(isHidden(6));
		assertTrue(isHidden(0));
		rest(700);
		settle();
		assertFalse("while it is open", isHidden(6));
		LineGeometry lines = ReflectionHelpers.getField(view, "lines");
		assertEquals(6, lines.rowLine());
		ReflectionHelpers.callInstanceMethod(CodeView.class, view,
				"toggleRow", ReflectionHelpers.ClassParameter.from(int.class,
						6));
		assertTrue(isHidden(6));
		assertEquals(-1, lines.rowLine());
		// Closed with the caret in it, that stays in sight.
		view.openRow(6);
		caret(7);
		marks.set(document.revision(), List.of());
		view.marksChanged();
		assertFalse(isHidden(6));
	}

	// Its marks and both of its sides, wherever a comment touches them.
	@Test
	public void aCommentInAnOpenConflictShowsItsSource() {
		show("/// One\nfloat a;\n<<<<<<< HEAD\n/// Two\nfloat b;\n" +
				"=======\n/// Three\nfloat c;\n>>>>>>> there\n/// Four\n" +
				PART);
		assertTrue(isHidden(3) && isHidden(6));
		view.setBands(new CodeView.Bands() {
			@Override
			public boolean covers(int line) {
				return false;
			}

			@Override
			public int next(int line) {
				Conflicts now = Conflicts.of(document.text());
				int next = now.next(line);
				return next == now.count() ? -1
						: Math.max(line, now.get(next).start());
			}

			@Override
			public void draw(Canvas canvas, int line, boolean band,
					float left, float top, float right, float height) {
			}

			@Override
			public String describe(int line) {
				return null;
			}

			@Override
			public int[] words(int line) {
				return null;
			}

			@Override
			public void drawWord(Canvas canvas, int line, float left,
					float right, float height) {
			}
		});
		assertFalse(isHidden(3) || isHidden(6));
		assertTrue(isHidden(0) && isHidden(9) && isHidden(10));
		// With an error elsewhere, and after what is read again.
		marks.set(document.revision(), List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "no", null, 12, "")));
		view.marksChanged();
		int end = document.text().length();
		document.replace(end, end, Text.of("float d;\n"));
		settle();
		assertFalse(isHidden(3) || isHidden(6) || isHidden(10));
		assertTrue(isHidden(0) && isHidden(9));
		view.setBands(null);
		assertTrue(isHidden(3) && isHidden(6));
		assertFalse(isHidden(10));
	}

	@Test
	public void aMatchInOneIsShownWhereItIs() {
		String text = PART.repeat(60);
		show(text);
		int at = text.indexOf("words", start(14 * 40));
		document.select(at, at + 5);
		view.showFound();
		float y = y(caretLine());
		assertFalse(isHidden(caretLine()));
		assertTrue(y >= 0 && y < 600);
		frame();
		settle();
		frame();
		assertEquals(y, y(caretLine()), 0);
	}

	@Test
	public void aTurnKeepsThePlaceInAPage() {
		show(PART.repeat(60));
		int line = 14 * 30;
		view.scrollTo(0, (int) view.lineTop(line));
		frame();
		view.scrollTo(0, (int) view.lineTop(line) + 40);
		frame();
		settle();
		int[] left = view.scroll();
		open(document);
		view.restoreScroll(left);
		layout(800, 600);
		frame();
		assertTrue(isHidden(line));
		assertEquals(line, view.lineAt(view.getScrollY() + 9));
		assertEquals(left[1], view.scroll()[1], 2);
		assertTrue(y(line) < 0);
	}

	@Test
	public void afterATurnACaretInACommentStillShowsItsSource() {
		show(INTRO + PART);
		caret(2);
		int[] left = view.scroll();
		open(document);
		view.restoreScroll(left);
		layout(800, 600);
		frame();
		assertFalse(isHidden(0));
		assertTrue(isHidden(6));
	}

	@Test
	public void scrollingUpMovesWhatIsOnScreenByTheWayOfTheFinger() {
		show(PART.repeat(120));
		view.scrollTo(0, (int) view.lineTop(14 * 90 + 8));
		frame();
		settle();
		for (int i = 0; i < 150; ++i) {
			int line = view.lineAt(view.getScrollY() + 700);
			while (isHidden(line)) {
				++line;
			}
			float before = y(line);
			view.scrollTo(0, view.getScrollY() - 40);
			frame();
			settle(i);
			assertEquals(before + 40, y(line), 1);
		}
	}

	private void settle(int frame) {
		if (frame % 5 == 0) {
			settle();
		}
	}

	private void press(float x, float y) {
		touch(MotionEvent.ACTION_DOWN, x, y);
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(ViewConfiguration.getLongPressTimeout() +
						ViewConfiguration.getTapTimeout() + 1));
	}

	// A selection dragged over a page and back. The shadow of the magnifier later has no surface.
	@Test
	@Config(sdk = 23)
	public void aDragOverPagesOpensNoneAndMovesNothing() {
		show(PART.repeat(12));
		view.scrollTo(0, (int) view.lineTop(14 * 5 + 8));
		frame();
		settle();
		int line = 14 * 5 + 13;
		press(200, y(line) + 5);
		assertEquals(line, caretLine());
		float from = y(line);
		int over = 0;
		float[] places = places();
		for (int step = 0; step < 60; ++step) {
			float y = from + 8 * (step < 30 ? step : 60 - step);
			boolean page = isHidden(view.lineAt(y + view.getScrollY()));
			touch(MotionEvent.ACTION_MOVE, 200, y);
			over += page ? 1 : 0;
			if (page) {
				assertTrue(isHidden(view.lineAt(y + view.getScrollY())));
			} else {
				assertTrue(y >= y(caretLine()) - 1 &&
						y <= y(caretLine()) + view.getLineHeight() + 1);
			}
			assertArrayEquals(places, places(), 0);
			frame();
		}
		assertTrue(over > 0);
		assertEquals(line, caretLine());
		touch(MotionEvent.ACTION_UP, 200, from);
	}

	@Test
	public void readOnlyTextIsRenderedToo() {
		open(Document.readOnly(Text.of(INTRO + PART)));
		layout(600, 800);
		frame();
		assertTrue(isHidden(0));
		tap(150, y(5) / 2);
		assertFalse(isHidden(0));
	}

	// The settings of the look come while the text is read.
	@Test
	public void anotherSizeOfTheTextFindsAllToo() {
		open(PART.repeat(60));
		layout(600, 800);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		view.setTextSize(TypedValue.COMPLEX_UNIT_PX, 41);
		frame();
		settle();
		assertTrue(isHidden(14 * 50));
	}

	@Test
	public void theSettingShowsAllSources() {
		show(INTRO + PART);
		view.setRendersDocs(false);
		assertFalse(isHidden(0));
		assertEquals(11 * view.getLineHeight(), view.lineTop(11) -
				view.lineTop(0), 0);
		view.setRendersDocs(true);
		frame();
		assertTrue(isHidden(0));
	}

	private AccessibilityNodeInfo node(int id) {
		return view.getAccessibilityNodeProvider()
				.createAccessibilityNodeInfo(id);
	}

	private List<Integer> pages() {
		List<Integer> ids = new ArrayList<>();
		for (int id = 0; id < 2 << 12; ++id) {
			if (id % (1 << 12) < 9 && node(id).getText().length() > 0) {
				ids.add(id);
			}
		}
		return ids;
	}

	@Test
	public void aScreenReaderMeetsEachBlockOfAPageAsItsWords() {
		show(INTRO + PART);
		StringBuilder said = new StringBuilder();
		for (int id : pages()) {
			AccessibilityNodeInfo node = node(id);
			said.append(AccessibilityNodeInfoCompat.wrap(node).isHeading()
					? "# " : "").append(node.getText()).append('\n');
		}
		assertEquals("# First steps\nTap a number to tune it.\n" +
				"1. Change 0.5\n2. Look at the picture\n# Part\n" +
				"Some code and words.\np: the place\n", said.toString());
		assertEquals(7, node(AccessibilityNodeProvider.HOST_VIEW_ID)
				.getChildCount());
	}

	private static final int FOCUS =
			AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS;

	// What a service can go to, in its order: it skips what is not in view.
	private List<Integer> offered() {
		CodeAccessibility code = ReflectionHelpers.getField(view,
				"accessibility");
		DocReader reader = ReflectionHelpers.getField(code, "pages");
		List<Integer> ids = new ArrayList<>();
		reader.getVisibleVirtualViews(ids);
		for (int id : ids) {
			assertTrue(said(id), node(id).isVisibleToUser());
		}
		return ids;
	}

	private void explore() {
		var service = Shadows.shadowOf(activity.getSystemService(
				AccessibilityManager.class));
		service.setEnabled(true);
		service.setTouchExplorationEnabled(true);
	}

	private String said(int id) {
		return node(id).getText().toString();
	}

	@Test
	public void theRowsButtonIsOneAScreenReaderTouches() {
		for (String text : new String[]{PART, "float a = 1.;\n".repeat(8)}) {
			show(text);
			AccessibilityManager manager = activity.getSystemService(
					AccessibilityManager.class);
			Shadows.shadowOf(manager).setEnabled(true);
			Shadows.shadowOf(manager).setTouchExplorationEnabled(true);
			boolean[] closed = {false};
			int line = document.text().lineCount() - 3;
			view.setSaid(line, List.of("a = 1"), "Close",
					() -> closed[0] = true);
			frame();
			Rect button = view.saidButton();
			assertNotNull(button);
			float x = button.exactCenterX() - view.getScrollX();
			float y = button.exactCenterY() - view.getScrollY();
			CodeAccessibility code = ReflectionHelpers.getField(view,
					"accessibility");
			assertTrue(code.hovers(hover(MotionEvent.ACTION_HOVER_ENTER,
					x, y)));

			int id = 1 << 30;
			AccessibilityNodeInfo node = node(id);
			assertEquals("Close", node.getText().toString());
			assertEquals("android.widget.Button",
					node.getClassName().toString());
			assertTrue(view.getAccessibilityNodeProvider().performAction(id,
					AccessibilityNodeInfo.ACTION_CLICK, null));
			assertTrue(closed[0]);
		}
	}

	// The frame is drawn where Android last read the focused node, also
	// while the box's values change. Android 6 takes the focus away here at
	// the next layout, as its window is not visible in this test.
	@Test
	@Config(sdk = 35)
	public void theRowsButtonKeepsItsFrameWhileWhatIsSaidChanges() {
		explore();
		show(PART);
		// Under the first line of code, in view however long it grows.
		int line = 7;
		view.setSaid(line, List.of("a = 1"), "Close", () -> {
		});
		frame();
		settle();
		view.getAccessibilityNodeProvider().performAction(1 << 30, FOCUS,
				null);
		assertFrame();
		for (List<String> lines : List.of(List.of("a = 2"),
				List.of("a = 3", "of 3", "at 1, 1"), List.of("a = 4"))) {
			view.setSaid(line, lines, "Close", () -> {
			});
			frame();
			settle();
			assertFrame();
		}
	}

	private void assertFrame() {
		Rect drawn = new Rect();
		assertTrue("no frame", ReflectionHelpers.callInstanceMethod(
				view.getRootView().getParent(),
				"getAccessibilityFocusedRect",
				ReflectionHelpers.ClassParameter.from(Rect.class, drawn)));
		Rect button = new Rect();
		node(1 << 30).getBoundsInScreen(button);
		assertEquals(button, drawn);
	}

	// Swipes on from id until nothing is left, and returns all it heard.
	private List<String> swipe(int id, int step) {
		List<String> heard = new ArrayList<>();
		while (true) {
			view.getAccessibilityNodeProvider().performAction(id, FOCUS,
					null);
			assertTrue(node(id).isAccessibilityFocused());
			heard.add(said(id));
			Rect at = new Rect();
			node(id).getBoundsInParent(at);
			assertTrue(said(id), at.bottom > view.getScrollY() &&
					at.top < view.getScrollY() + view.getHeight());
			assertTrue(said(id), at.height() > view.getHeight() ||
					at.top >= view.getScrollY() && at.bottom <=
							view.getScrollY() + view.getHeight());
			assertTrue("ends", heard.size() < 1000);
			List<Integer> ids = offered();
			int next = ids.indexOf(id) + step;
			if (next < 0 || next == ids.size()) {
				return heard;
			}
			id = ids.get(next);
		}
	}

	private static String notes(int parts) {
		StringBuilder text = new StringBuilder("/**\n * # Long notes\n");
		for (int i = 1; i <= parts; ++i) {
			text.append(" * ## Part ").append(i).append("\n * Line ")
					.append(i).append(".\n *\n");
		}
		return text.append(" */\n").toString();
	}

	@Test
	public void aScreenReaderSwipesThroughAPageLongerThanTheView() {
		explore();
		show(INTRO + "float z;\n" + notes(70) + "float a;\n".repeat(100) +
				PART);
		assertEquals("what is in view", "First steps",
				said(offered().get(0)));
		List<String> all = swipe(offered().get(0), 1);
		List<String> expected = new ArrayList<>(List.of("First steps",
				"Tap a number to tune it.", "1. Change 0.5",
				"2. Look at the picture", "Long notes"));
		for (int i = 1; i <= 70; ++i) {
			expected.add("Part " + i);
			expected.add("Line " + i + ".");
		}
		expected.addAll(List.of("Part", "Some code and words.",
				"p: the place"));
		assertEquals(expected, all);
		assertTrue(view.getScrollY() > view.getHeight());
		List<Integer> last = offered();
		all = swipe(last.get(last.size() - 1), -1);
		Collections.reverse(all);
		assertEquals(expected, all);
		assertEquals("no edit, no caret moved", 0,
				document.selection().head());
	}

	// At the top, in the middle and at the end of what goes beyond both
	// edges, what is in view is what one meets.
	@Test
	public void aScreenReaderMeetsOnlyWhatIsInViewOfALongPage() {
		show(notes(70));
		int end = Math.round(view.lineTop(document.text().lineCount()));
		for (int y : new int[]{0, end / 2, end}) {
			view.scrollTo(0, y);
			List<Integer> ids = offered();
			assertTrue(ids.size() > 5 && ids.size() < 141);
			Rect at = new Rect();
			for (int id : ids) {
				node(id).getBoundsInParent(at);
				assertTrue(at.bottom > view.getScrollY() && at.top <
						view.getScrollY() + view.getHeight());
			}
		}
	}

	@Test
	public void aParagraphHigherThanTheViewIsNoDeadEnd() {
		explore();
		show("/// Before\n///\n/// " + "many words ".repeat(300) +
				"\n///\n/// After\n" + PART);
		layout(600, 200);
		frame();
		List<String> heard = swipe(offered().get(0), 1);
		assertEquals("Before", heard.get(0));
		assertEquals("After", heard.get(2));
		assertEquals(6, heard.size());
		List<Integer> ids = offered();
		assertEquals(6, swipe(ids.get(ids.size() - 1), -1).size());
	}

	@Test
	public void nothingMovesUnderAFingerThatExplores() {
		explore();
		show(notes(70));
		List<Integer> ids = offered();
		int cut = ids.get(ids.size() - 1);
		CodeAccessibility code = ReflectionHelpers.getField(view,
				"accessibility");
		code.hovers(hover(MotionEvent.ACTION_HOVER_ENTER));
		view.getAccessibilityNodeProvider().performAction(cut, FOCUS, null);
		assertEquals(0, view.getScrollY());
		code.hovers(hover(MotionEvent.ACTION_HOVER_EXIT));
		int next = offered().get(ids.size());
		view.getAccessibilityNodeProvider().performAction(next, FOCUS, null);
		assertTrue(view.getScrollY() > 0);
	}

	// The edit menu takes the screen reader's focus, so the next touch goes
	// to the caret, which is in the selection.
	@Test
	@Config(sdk = 35, shadows = NoMagnifier.class)
	public void aLongPressUnderExplorationStartsNoDragOfTheSelection() {
		explore();
		show("float a; \nfloat b;\n");
		view.selectForAccessibility(8, 9, true);
		view.forgetExplored();
		press(400, 700);
		touch(MotionEvent.ACTION_UP, 400, 700);
		// As without a selection: past the end of a line, the caret.
		assertEquals(9, document.selection().start());
		assertEquals(9, document.selection().end());
	}

	// The handles hang over the line below the selection.
	@Test
	@Config(sdk = 35, shadows = NoMagnifier.class)
	public void aLongPressUnderExplorationByAHandleSelectsThatWord() {
		explore();
		show("float a;\nfloat b;\nfloat c;\n");
		view.requestFocus();
		longPressExplored(at(0, "a;"));
		assertEquals("a", selected());
		frame();
		longPressExplored(at(1, "b;"));
		assertEquals("b", selected());
	}

	private void longPressExplored(float[] at) {
		MotionEvent hover = MotionEvent.obtain(0, 0,
				MotionEvent.ACTION_HOVER_MOVE, at[0], at[1], 0);
		view.onHoverEvent(hover);
		hover.recycle();
		press(300, 400);
		touch(MotionEvent.ACTION_UP, 300, 400);
	}

	private static MotionEvent hover(int action) {
		return hover(action, 100, 790);
	}

	private static MotionEvent hover(int action, float x, float y) {
		return MotionEvent.obtain(0, 0, action, x, y, 0);
	}

	@Test
	public void aDoubleTapOnOneOpensItsSourceThere() {
		show(INTRO + PART);
		assertTrue(view.getAccessibilityNodeProvider().performAction(2,
				AccessibilityNodeInfo.ACTION_CLICK, null));
		assertEquals(3, caretLine());
		assertFalse(isHidden(3));
		assertTrue(view.isFocused());
		assertEquals("", node(0).getText().toString());
		document.replace(0, document.text().length(), Text.of("a"));
		settle();
		assertNull(view.getAccessibilityNodeProvider());
	}

	// The real one needs a surface, which a test has none of.
	@Implements(Magnifier.class)
	public static class NoMagnifier {
		@Implementation
		public void show(float x, float y, float toX, float toY) {
		}

		@Implementation
		public void dismiss() {
		}
	}

	private String selected() {
		return document.text().substring(document.selection().start(),
				document.selection().end());
	}

	// Of the first line of a page that shows word, its middle.
	private float[] at(int line, String word) {
		int want = document.text().toString().indexOf(word, start(line));
		for (float y = y(line) + 2; y < 780; y += 4) {
			for (float x = 0; x < 590; ++x) {
				if (view.offsetAt(x, y) == want + word.length() / 2) {
					return new float[]{x, y};
				}
			}
		}
		throw new AssertionError(word);
	}

	private static final String WORDS = "/// Some **bold** and `far` " +
			"[linked](https://a.b) *words* to select one of\n";

	// Text has no widths on Android 6 here.
	@Test
	@Config(sdk = 35)
	public void aDoubleTapOnAPageSelectsTheWordItShows() {
		show(WORDS + PART);
		for (String word : new String[]{"bold", "linked", "select"}) {
			float[] at = at(0, word);
			tap(at[0], at[1]);
			rest(60);
			tap(at[0], at[1]);
			assertEquals(word, selected());
			caret(12);
			rest(700);
			assertTrue(isHidden(0));
		}
	}

	@Test
	@Config(sdk = 35, shadows = NoMagnifier.class)
	public void aTremblingDoubleTapOnAPageKeepsItsWord() {
		show(WORDS + PART);
		for (String word : new String[]{"bold", "linked", "select"}) {
			float[] at = at(0, word);
			tap(at[0], at[1]);
			rest(60);
			touch(MotionEvent.ACTION_DOWN, at[0], at[1]);
			touch(MotionEvent.ACTION_MOVE, at[0] + 1, at[1]);
			assertEquals(word, selected());
			touch(MotionEvent.ACTION_UP, at[0] + 1, at[1]);
			caret(12);
			rest(700);
		}
	}

	@Test
	@Config(sdk = 35, shadows = NoMagnifier.class)
	public void aLongPressOnAPageStaysOnItsWordUntilTheFingerMoves() {
		show(WORDS + PART);
		float[] at = at(0, "select");
		press(at[0], at[1]);
		assertEquals("select", selected());
		touch(MotionEvent.ACTION_MOVE, at[0] + 1, at[1] + 1);
		assertEquals("select", selected());
		touch(MotionEvent.ACTION_MOVE, at[0] + 90, at[1]);
		assertTrue(selected(), selected().startsWith("select one"));
		touch(MotionEvent.ACTION_UP, at[0] + 90, at[1]);
	}

	@Test
	@Config(sdk = 35)
	public void aClickOnAPageStaysOnItsPlaceUntilTheMouseMoves() {
		show(WORDS + PART);
		float[] at = at(0, "select");
		mouse(MotionEvent.ACTION_DOWN, at[0], at[1]);
		int caret = document.selection().head();
		assertEquals("ect one", document.text().substring(caret, caret + 7));
		mouse(MotionEvent.ACTION_MOVE, at[0] + 1, at[1]);
		assertTrue(selected(), selected().length() < 2);
		mouse(MotionEvent.ACTION_UP, at[0] + 1, at[1]);
	}

	private void mouse(int action, float x, float y) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
		event.setSource(InputDevice.SOURCE_MOUSE);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	// They are recorded once for many frames.
	@Test
	@Config(sdk = 35)
	public void lineNumbersAreDrawnAnewWhenAPageMoves() {
		show(INTRO + "float z;\nfloat y;\n" + PART +
				"float x;\n".repeat(400));
		caret(5);
		char[] digits = ReflectionHelpers.getField(view, "digits");
		record();
		Arrays.fill(digits, '?');
		record();
		assertEquals('?', digits[digits.length - 1]);
		document.replace(start(5), start(5), Text.of("\n"));
		record();
		assertTrue(isHidden(8));
		assertTrue('?' != digits[digits.length - 1]);
	}

	private void record() {
		RenderNode node = new RenderNode("test");
		node.setPosition(0, 0, 600, 800);
		view.computeScroll();
		view.draw(node.beginRecording());
		node.endRecording();
	}

	@Test
	public void selectingAllAndLeavingLaysOutNothing() {
		show(PART.repeat(40));
		DocPage page = RenderedDocs.page(view.docs().hiding(14 * 30));
		float[] places = places();
		view.contextMenuAction(android.R.id.selectAll);
		frame();
		caret(13);
		frame();
		assertArrayEquals(places, places(), 0);
		assertSame(page, RenderedDocs.page(view.docs().hiding(14 * 30)));
	}

	@Test
	public void aTapPastTheEndOfCodeStaysInItsLine() {
		show("/**\n * Some words.\n *\n * ```\n * one();\n *\n *\n" +
				" * two();\n * ```\n */\n" + PART);
		List<Integer> tapped = new ArrayList<>();
		for (float y = 1; y < y(10); y += 3) {
			int line = document.text().lineOf(view.offsetAt(590, y));
			if (tapped.isEmpty() || tapped.get(tapped.size() - 1) != line) {
				tapped.add(line);
			}
		}
		assertEquals(List.of(1, 4, 5, 6, 7), tapped);
	}

	@Test
	public void anEditFromElsewhereOpensNoCommentAtTheStart() {
		show(INTRO + PART);
		int end = document.text().length();
		document.replace(end, end, Text.of("float b;\n"));
		document.select(0, 0);
		settle();
		assertTrue(isHidden(0));
	}

	@Test
	public void aCommentThatSaysNothingStaysSource() {
		show("/// @brief\nfloat a;\n/// ![](https://a.b/c.png)\nfloat b;\n" +
				"/*\n/// Not one\n*/\nfloat c;\n" +
				"/// " + "* ".repeat(1900) + "\nfloat d;\n/// One\n");
		assertFalse(isHidden(0) || isHidden(2) || isHidden(5) || isHidden(8));
		assertTrue(isHidden(10));
	}
}
