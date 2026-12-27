package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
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
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Motion;
import de.markusfisch.android.shadereditor.editor.Search;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.PlainSyntax;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// Prose wraps in a real CodeView, with the platform's own text layout.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class WrappedLinesTest {
	private static final int WIDTH = 360;
	private static final int HEIGHT = 600;
	private static final String PROSE = "Three bodies on a table, a ray for " +
			"every point. Drag with one finger to walk around them, with " +
			"two to come closer to where the light falls on the wall.";
	private static final String README = ("# Still life\n\n" + PROSE +
			"\n\n## How to use\n\n- **Drag**: " + PROSE + "\n- Tap\n\n")
			.repeat(60);

	@Rule
	public final Screens screens = new Screens();

	private FrameLayout content;
	private Document document;
	private CodeView view;

	@Before
	public void screen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		// The caret shows in a window with the focus alone.
		controller.windowFocusChanged(true);
		content = new FrameLayout(activity);
		view = new CodeView(activity);
		content.addView(view);
		activity.setContentView(content);
	}

	private void show(String text) {
		show(text, MarkdownSyntax.INSTANCE);
	}

	private void show(String text, Syntax syntax) {
		document = new Document(Text.of(text));
		view.setDocument(document, new LineStyles(document, syntax,
				LineStyles.BUDGET), null);
		layout(WIDTH, HEIGHT);
		view.requestFocus();
	}

	private void layout(int width, int height) {
		content.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.EXACTLY));
		content.layout(0, 0, width, height);
	}

	private Bitmap draw() {
		Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(),
				Bitmap.Config.ARGB_8888);
		content.draw(new Canvas(bitmap));
		return bitmap;
	}

	private void key(int code, int meta) {
		long now = SystemClock.uptimeMillis();
		view.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN,
				code, 0, meta));
	}

	private void key(int code) {
		key(code, 0);
	}

	private int head() {
		return document.selection().head();
	}

	private void caret(int offset) {
		document.select(offset, offset);
	}

	// The start of a row of a line, as an offset of the text.
	private int row(int line, int row) {
		return document.text().lineStart(line) +
				view.layoutOf(line).rowStart(row);
	}

	private int rows(int line) {
		return view.layoutOf(line).rows();
	}

	// Of the middle of the row of offset, on screen.
	private float y(int offset) {
		int line = document.text().lineOf(offset);
		LineLayout layout = view.layoutOf(line);
		int row = layout.rowOf(offset - document.text().lineStart(line));
		return view.lineTop(line) - view.getScrollY() +
				(layout.rowTop(row) + layout.rowTop(row + 1)) / 2f;
	}

	private float x(int offset) {
		int line = document.text().lineOf(offset);
		return view.textLeft(document.text().lineCount()) -
				view.getScrollX() + view.layoutOf(line).xOf(
				offset - document.text().lineStart(line));
	}

	private boolean isSeen(int offset) {
		return y(offset) > 0 && y(offset) < view.getHeight();
	}

	// Each line drawn is as high as it was taken for, and those in view
	// follow each other.
	private void assertSettled() {
		for (int n = view.lineAt(view.getScrollY()),
				last = view.lineAt(view.getScrollY() + view.getHeight());
				n < last; ++n) {
			assertEquals("line " + n, view.layoutOf(n).height(),
					view.lineTop(n + 1) - view.lineTop(n), 0);
		}
	}

	private void assertNoSidewaysScroll() {
		draw();
		assertFalse(view.canScrollHorizontally(1));
	}

	@Test
	public void proseWrapsAndCodeDoesNot() {
		show(PROSE);
		assertTrue(rows(0) > 2);
		assertNoSidewaysScroll();
		show(PROSE, GlslSyntax.INSTANCE);
		assertEquals(1, rows(0));
		draw();
		assertTrue(view.canScrollHorizontally(1));
		assertNull(view.rows());
	}

	@Test
	public void aWordWiderThanTheViewBreaksInside() {
		show("w".repeat(300) + " a");
		assertTrue(rows(0) > 2);
		assertNoSidewaysScroll();
		assertSettled();
	}

	@Test
	public void blanksAtTheEndOfARowStayInTheView() {
		show("a" + " ".repeat(300));
		key(KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON);
		assertTrue(x(head()) <= WIDTH);
		assertNoSidewaysScroll();
	}

	@Test
	public void anEmptyFileTakesText() {
		show("");
		draw();
		assertEquals(0, view.offsetAt(100, 100));
		for (int key : new int[]{KeyEvent.KEYCODE_DPAD_UP,
				KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MOVE_HOME,
				KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_PAGE_DOWN}) {
			key(key);
			assertEquals(0, head());
		}
		document.replace(0, 0, Text.of(PROSE));
		assertSettled();
		assertTrue(rows(0) > 2);
	}

	@Test
	public void aHeadingIsLargerByItsLevelAndNotInAFence() {
		show("# a\n## a\n### a\n#### a\na\n```\n# a\n```");
		int[] heights = new int[8];
		for (int i = 0; i < 8; ++i) {
			heights[i] = view.layoutOf(i).height();
		}
		assertTrue(heights[0] > heights[1] && heights[1] > heights[2] &&
				heights[2] > heights[4]);
		assertEquals(heights[2], heights[3]);
		assertEquals(view.getLineHeight(), heights[4]);
		assertEquals(view.getLineHeight(), heights[6]);
	}

	@Test
	public void aFenceOpenedAboveMakesHeadingsCodeAtOnce() {
		show("a\n\n# b\n\n# c\n");
		float before = view.lineTop(4);
		document.replace(1, 1, Text.of("\n```"));
		assertSettled();
		assertTrue(view.lineTop(5) - view.lineTop(1) < before -
				view.lineTop(0));
	}

	@Test
	public void theRowsOfAnItemStandUnderItsWords() {
		show("- " + PROSE);
		LineLayout layout = view.layoutOf(0);
		assertEquals(layout.xOf(2), layout.xOf(layout.rowStart(1)), 1);
		assertEquals(0, layout.xOf(0), 0);
	}

	@Test
	public void aTapFindsEachCharacter() {
		show(PROSE + "\n# Heading\n" + PROSE);
		for (int i = 0; i < document.text().length(); ++i) {
			assertEquals("at " + i, i, view.offsetAt(x(i) + .5f, y(i)));
		}
	}

	@Test
	public void aTapBehindARowStaysInIt() {
		show(PROSE);
		for (int row = 0; row < rows(0) - 1; ++row) {
			int at = view.offsetAt(WIDTH - 1, y(row(0, row)));
			assertEquals(row, view.layoutOf(0).rowOf(at));
			assertEquals(row(0, row + 1) - 1, at);
		}
	}

	@Test
	public void upAndDownGoByRowsAndKeepTheirPlace() {
		show(PROSE + "\nab\n" + PROSE);
		caret(5);
		float x = x(5);
		int count = rows(0) + 1 + rows(2);
		for (int i = 1; i < count; ++i) {
			float y = y(head());
			key(KeyEvent.KEYCODE_DPAD_DOWN);
			assertTrue("row " + i, y(head()) > y);
		}
		assertEquals(x, x(head()), 8);
		assertEquals(rows(2) - 1, view.layoutOf(2).rowOf(head() -
				document.text().lineStart(2)));
		for (int i = 1; i < count; ++i) {
			key(KeyEvent.KEYCODE_DPAD_UP);
		}
		assertEquals(5, head());
		key(KeyEvent.KEYCODE_DPAD_UP);
		assertEquals(0, head());
		caret(document.text().length() - 1);
		key(KeyEvent.KEYCODE_DPAD_DOWN);
		assertEquals(document.text().length(), head());
	}

	@Test
	public void homeAndEndGoToTheEndsOfTheRow() {
		show(PROSE + "\nb");
		int inside = row(0, 1) + 3;
		caret(inside);
		key(KeyEvent.KEYCODE_MOVE_HOME);
		assertEquals(row(0, 1), head());
		key(KeyEvent.KEYCODE_MOVE_END);
		assertEquals(row(0, 2) - 1, head());
		key(KeyEvent.KEYCODE_MOVE_END);
		assertEquals("stays", row(0, 2) - 1, head());
		caret(row(0, rows(0) - 1));
		key(KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_SHIFT_ON);
		assertEquals(PROSE.length(), head());
		assertEquals(row(0, rows(0) - 1), document.selection().anchor());
		caret(document.text().length());
		key(KeyEvent.KEYCODE_MOVE_END);
		assertEquals(document.text().length(), head());
	}

	@Test
	public void aJumpShowsTheRowOfItsPlace() {
		show(README);
		int length = document.text().length();
		for (int at : new int[]{length / 2, length, length / 3, 0,
				length - 400, length / 7}) {
			caret(at);
			view.bringCaretIntoView();
			assertTrue("at " + at, isSeen(at));
			assertSettled();
			view.scrollTo(0, 0);
			view.showFound();
			assertTrue("found at " + at, isSeen(at));
			assertSettled();
		}
	}

	// From above and from below, over lines that were never laid out.
	@Test
	public void aJumpToSeveralLinesShowsThemAll() {
		show(README);
		int count = document.text().lineCount();
		for (int[] block : new int[][]{{200, 204}, {100, 105}, {0, 2},
				{count - 5, count - 1}, {300, 305}}) {
			jump(block[0], block[1]);
			assertSettled();
			assertTrue("from " + block[0], top(block[0]) >= 0);
			assertTrue("to " + block[1], bottom(block[1]) <= HEIGHT);
			// As the bar under the code comes with the jump.
			layout(WIDTH, HEIGHT - 100);
			assertTrue("from " + block[0], top(block[0]) >= 0);
			assertTrue("to " + block[1], bottom(block[1]) <= HEIGHT - 100);
			layout(WIDTH, HEIGHT);
		}
		// Higher than the view: from its first line on.
		jump(100, 180);
		assertSettled();
		assertEquals(0, top(100), 1);
	}

	@Test
	public void aKeyboardAfterATapAtTheCaretMovesNoLine() {
		show("float a;\n".repeat(200), PlainSyntax.INSTANCE);
		int fits = HEIGHT / view.getLineHeight() - 1;
		jump(100, 99 + fits);
		int before = view.getScrollY();
		long now = SystemClock.uptimeMillis();
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_CANCEL}) {
			MotionEvent event = MotionEvent.obtain(now, now, action, 60,
					top(100) + 3, 0);
			view.dispatchTouchEvent(event);
			event.recycle();
		}
		layout(WIDTH, HEIGHT / 2);
		assertEquals(before, view.getScrollY());
	}

	private void jump(int first, int last) {
		caret(document.text().lineStart(first + 1));
		view.jumped(first, last);
	}

	private float top(int line) {
		return view.lineTop(line) - view.getScrollY();
	}

	private float bottom(int line) {
		return top(line) + view.layoutOf(line).height();
	}

	@Test
	public void aRowOfALineHigherThanTheViewIsBroughtIntoView() {
		show(PROSE.concat(" ").repeat(50));
		assertTrue(view.layoutOf(0).height() > 3 * HEIGHT);
		for (int at : new int[]{document.text().length(), 2000, 0}) {
			caret(at);
			view.bringCaretIntoView();
			assertTrue("at " + at, isSeen(at));
		}
	}

	// From below, lines come into view that were never laid out.
	@Test
	public void scrollingUpMovesTheTextByWhatTheFingerDoes() {
		show(README);
		caret(document.text().length() * 2 / 3);
		view.bringCaretIntoView();
		for (int i = 0; i < 200 && view.getScrollY() > 0; ++i) {
			int line = view.lineAt(view.getScrollY()) + 1;
			float before = view.lineTop(line) - view.getScrollY();
			view.scrollTo(0, view.getScrollY() - 37);
			assertSettled();
			if (view.getScrollY() > 0) {
				assertEquals(before + 37, view.lineTop(line) -
						view.getScrollY(), 0);
			}
		}
	}

	@Test
	public void aFlingReachesBothEnds() {
		show(README);
		fling(200_000);
		assertEquals("at the end", view.lineAt(view.getScrollY() + HEIGHT),
				document.text().lineCount() - 1);
		assertFalse(view.canScrollVertically(1));
		caret(document.text().length() * 2 / 3);
		view.bringCaretIntoView();
		for (int i = 0; i < 20 && view.getScrollY() > 0; ++i) {
			fling(-20_000);
		}
		assertEquals(0, view.getScrollY());
		assertSettled();
	}

	private void fling(int velocity) {
		view.fling(0, velocity);
		for (int i = 0; i < 1000; ++i) {
			ShadowSystemClock.advanceBy(Duration.ofMillis(16));
			view.computeScroll();
			assertSettled();
		}
	}

	@Test
	public void typingLeavesWhatIsAboveWhereItIs() {
		show(README);
		int line = document.text().lineOf(document.text().length() / 2);
		while (rows(line) < 3) {
			++line;
		}
		caret(row(line, 2) + 4);
		view.showFound();
		float y = y(head());
		InputConnection keyboard = view.onCreateInputConnection(
				new EditorInfo());
		for (int i = 0; i < 100; ++i) {
			keyboard.commitText("a", 1);
			assertSettled();
			assertTrue(isSeen(head()));
		}
		assertTrue(y(head()) > y);
		assertEquals(y, y(row(line, 2)), 0);
		document.undo();
		assertSettled();
		assertEquals(README, document.text().toString());
	}

	@Test
	public void turningKeepsTheCaretInSight() {
		show(README);
		caret(document.text().length() / 2);
		view.bringCaretIntoView();
		layout(HEIGHT, WIDTH);
		assertTrue(isSeen(head()));
		assertSettled();
		assertNoSidewaysScroll();
		layout(WIDTH, HEIGHT);
		assertTrue(isSeen(head()));
		assertSettled();
	}

	@Test
	public void turningKeepsWhatOneReads() {
		show(README);
		view.scrollTo(0, 5000);
		int at = view.offsetAt(100, 1);
		layout(HEIGHT, WIDTH);
		assertTrue(Math.abs(y(at)) < 2 * view.getLineHeight());
		assertSettled();
	}

	@Test
	public void aPlaceLeftIsFoundInAViewOfAnotherWidth() {
		show(README);
		view.scrollTo(0, 5000);
		int line = view.lineAt(view.getScrollY());
		int[] scroll = view.scroll();
		show("# other");
		show(README);
		view.restoreScroll(scroll);
		assertEquals(line, view.lineAt(view.getScrollY()));
		layout(HEIGHT, WIDTH);
		view.restoreScroll(scroll);
		assertEquals(line, view.lineAt(view.getScrollY()));
		assertSettled();
	}

	@Test
	public void twiceTheTextSizeKeepsTheCaret() {
		show(README);
		caret(document.text().length() / 2);
		view.bringCaretIntoView();
		float y = y(head());
		int rows = rows(2);
		view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
		assertTrue(rows(2) > rows);
		assertEquals(y, y(head()), 2 * view.getLineHeight());
		assertSettled();
		assertNoSidewaysScroll();
	}

	@Test
	public void theHundredthLineWidensTheGutter() {
		show((PROSE + "\n").repeat(98));
		int width = Math.round(view.textLeft(99));
		document.replace(0, 0, Text.of("a\n"));
		assertTrue(view.textLeft(100) > width);
		assertSettled();
		assertNoSidewaysScroll();
		view.setShowLineNumbers(false);
		assertSettled();
		assertNoSidewaysScroll();
	}

	@Test
	public void emojiAndMarksAreNeverSplit() {
		String family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";
		show((family + "e\u0301 ").repeat(40));
		for (int row = 0; row < rows(0); ++row) {
			for (int x = 0; x < WIDTH; x += 3) {
				int at = view.offsetAt(x, y(row(0, row)));
				assertTrue("at " + at, at % (family.length() + 3) == 0 ||
						at % (family.length() + 3) >= family.length());
			}
		}
		assertSettled();
	}

	@Test
	public void rightToLeftStartsAtTheRight() {
		show("שלום עולם ".repeat(20).trim());
		LineLayout layout = view.layoutOf(0);
		assertTrue(layout.rows() > 1);
		assertTrue(layout.isRightToLeft(0));
		assertTrue(layout.xOf(0) > layout.xOf(3));
		for (int i = 1; i < document.text().length(); ++i) {
			int at = view.offsetAt(x(i) - .5f, y(i));
			assertEquals("at " + i, i, at, 1);
		}
		assertNoSidewaysScroll();
		document.select(0, document.text().length());
		draw();
	}

	@Test
	public void aServiceMovesByRowAndByLine() {
		show(PROSE + "\nnext");
		int[] line = {AccessibilityNodeInfo.MOVEMENT_GRANULARITY_LINE};
		for (int row = 1; row <= rows(0); ++row) {
			assertTrue(move(line[0], true));
			assertEquals(row < rows(0) ? row(0, row)
					: document.text().lineStart(1), head());
		}
		assertTrue(move(line[0], true));
		assertEquals(document.text().length(), head());
		assertFalse(move(line[0], true));
		assertTrue(move(line[0], false));
		assertEquals(document.text().lineStart(1), head());
		assertTrue(move(line[0], false));
		assertEquals(row(0, rows(0) - 1), head());
		caret(0);
		assertTrue(move(AccessibilityNodeInfo
				.MOVEMENT_GRANULARITY_PARAGRAPH, true));
		assertEquals(PROSE.length(), head());
	}

	private boolean move(int granularity, boolean forward) {
		android.os.Bundle arguments = new android.os.Bundle();
		arguments.putInt(AccessibilityNodeInfo
				.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT, granularity);
		return view.performAccessibilityAction(forward
				? AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY
				: AccessibilityNodeInfo
				.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY, arguments);
	}

	@Test
	public void aServiceFindsEachCharacterInItsRow() {
		show(PROSE);
		RectF[] bounds = new RectF[PROSE.length()];
		view.characterBounds(0, bounds);
		int[] at = new int[2];
		view.getLocationOnScreen(at);
		for (int i = 0; i < bounds.length; ++i) {
			assertNotNull(bounds[i]);
			assertEquals(y(i), bounds[i].centerY() - at[1], 1);
			assertEquals(x(i), bounds[i].left - at[0], 1);
			assertTrue(bounds[i].width() >= 0);
		}
	}

	@Test
	public void theCaretStandsInItsRow() {
		show(PROSE);
		int at = row(0, 2) + 5;
		caret(at);
		Bitmap with = draw();
		caret(0);
		Bitmap without = draw();
		int x = Math.round(x(at));
		int top = Integer.MAX_VALUE;
		int bottom = -1;
		for (int y = 0; y < HEIGHT; ++y) {
			for (int dx = -1; dx <= 1; ++dx) {
				if (with.getPixel(x + dx, y) != without.getPixel(x + dx, y)) {
					top = Math.min(top, y);
					bottom = Math.max(bottom, y);
				}
			}
		}
		assertEquals(y(at), (top + bottom) / 2f, 2);
		assertEquals(view.getLineHeight(), bottom - top + 1, 2);
	}

	@Test
	public void whatComposesIsUnderlinedInEachRow() {
		show(PROSE);
		caret(0);
		Bitmap before = draw();
		view.setComposingRegion(row(0, 1) + 2, row(0, 3) + 6);
		Bitmap after = draw();
		assertTrue(rows(0) > 3);
		for (int row = 0; row < rows(0); ++row) {
			LineLayout layout = view.layoutOf(0);
			int y = Math.round(view.lineTop(0) + layout.rowTop(row + 1)) - 1;
			int x = Math.round(x(row(0, row) + 4));
			assertEquals("row " + row, row >= 1 && row <= 3,
					before.getPixel(x, y) != after.getPixel(x, y));
		}
	}

	@Test
	public void aMatchIsMarkedWhereItStands() {
		show(PROSE);
		caret(0);
		Bitmap before = draw();
		int at = PROSE.indexOf("light");
		view.setFound(new Search.Query("light", true, false), null);
		Bitmap after = draw();
		assertTrue(view.layoutOf(0).rowOf(at) > 0);
		int x = Math.round((x(at) + x(at + 5)) / 2);
		int y = Math.round(y(at) - view.getLineHeight() / 2f) + 1;
		assertTrue(before.getPixel(x, y) != after.getPixel(x, y));
		assertEquals(before.getPixel(x, 2), after.getPixel(x, 2));
	}

	@Test
	public void aLongPressSelectsTheWordOfItsRow() {
		show(PROSE);
		// The window lays it out in its own size.
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		int at = PROSE.indexOf("walk") + 1;
		long now = SystemClock.uptimeMillis();
		MotionEvent down = MotionEvent.obtain(now, now,
				MotionEvent.ACTION_DOWN, x(at), y(at), 0);
		view.dispatchTouchEvent(down);
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(1));
		assertEquals("walk", document.text().substring(
				document.selection().start(), document.selection().end()));
		view.dispatchTouchEvent(MotionEvent.obtain(now, now + 1000,
				MotionEvent.ACTION_UP, x(at), y(at), 0));
		draw();
	}

	// Beyond that the platform's layout costs too much for a key.
	@Test
	public void aLineOfMoreThan10000CharactersStaysOneRow() {
		show("a".repeat(LineLayout.LONG + 1) + "\n" + PROSE);
		assertEquals(1, rows(0));
		assertTrue(rows(1) > 1);
		assertSettled();
		draw();
		assertTrue(view.canScrollHorizontally(1));
	}

	// Android 10 on draws a recording of the numbers again while the lines
	// in view are the same ones; here each had its height before.
	@Test
	public void theNumbersFollowALineTakenOut() {
		show("a\n\n" + PROSE + "\n" + "c\n".repeat(200));
		for (int y = 0; y < 2000; y += 300) {
			view.scrollTo(0, y);
		}
		view.scrollTo(0, 0);
		RenderNode frame = new RenderNode("frame");
		frame.setPosition(0, 0, WIDTH, HEIGHT);
		view.draw(frame.beginRecording());
		frame.endRecording();
		int recorded = ReflectionHelpers.getField(view, "gutterLast");
		assertTrue(recorded > 0);
		float before = view.lineTop(2);
		caret(2);
		key(KeyEvent.KEYCODE_DEL);
		assertTrue(view.lineTop(2) != before);
		assertEquals("recorded anew", -1,
				(int) ReflectionHelpers.getField(view, "gutterLast"));
	}

	@Test
	public void aViewWithoutASizeComesBack() {
		show(README);
		caret(PROSE.length());
		draw();
		layout(0, HEIGHT);
		layout(WIDTH, HEIGHT);
		assertSettled();
		assertTrue(isSeen(head()));
		layout(WIDTH, 0);
		layout(WIDTH, HEIGHT);
		assertSettled();
		assertTrue(isSeen(head()));
	}

	@Test
	public void insetsAtTheSidesWrapAnew() {
		show(README);
		int rows = rows(2);
		view.onApplyWindowInsets(new WindowInsets.Builder().setInsets(
				WindowInsets.Type.systemBars(), Insets.of(60, 0, 40, 0))
				.build());
		assertTrue(rows(2) > rows);
		assertSettled();
		assertNoSidewaysScroll();
	}

	// Android 6 has a tap behind a row that another follows in the row's last
	// character, here inside an emoji, whose end is the next row's start.
	@Test
	public void behindARowOfEmojiOnAndroid6() {
		show("\uD83D\uDE00".repeat(60));
		TouchSelection.Line row = view.layoutOf(0).row(0);
		int end = view.layoutOf(0).rowStart(1);
		int at = new TouchSelection(new Motion()).offsetAt(document.text(), 0,
				WIDTH, new TouchSelection.Line() {
					@Override
					public float xOf(int offset) {
						return row.xOf(offset);
					}

					@Override
					public int offsetAt(float x) {
						return end - 1;
					}
				});
		assertEquals(end - 2, at);
	}

	@Test
	public void typingBesideAVeryLongLineDoesNotScrollSideways() {
		show(PROSE + "\n" + "x".repeat(LineLayout.LONG + 50));
		caret(document.text().length());
		view.bringCaretIntoView();
		assertTrue(view.getScrollX() > 0);
		for (int i = 0; i < PROSE.length(); ++i) {
			caret(i);
			view.bringCaretIntoView();
			assertEquals("at " + i, 0, view.getScrollX());
		}
	}

	// Headings seen before are code now, and lower.
	@Test
	public void scrollingUpAfterAFenceDoesNotJump() {
		show("a\n" + "# Heading\ntext\n".repeat(100));
		for (int y = 0; y < 3000; y += 300) {
			view.scrollTo(0, y);
		}
		document.replace(1, 1, Text.of("\n```"));
		draw();
		while (view.getScrollY() > 20) {
			int line = view.lineAt(view.getScrollY()) + 1;
			float before = view.lineTop(line) - view.getScrollY();
			view.scrollTo(0, view.getScrollY() - 20);
			if (view.getScrollY() > 0) {
				assertEquals(before + 20, view.lineTop(line) -
						view.getScrollY(), 0);
			}
		}
	}

	// Colour alone tells a shader from plain text, its comments too, and
	// nothing stays of the prose that was in the view before.
	@Test
	public void codeIsDrawnAsPlainTextIs() {
		String code = "/// # Heading **bold** `c`\n/// - " + PROSE +
				"\nvoid main() {\n\tint a = 1; // שלום \uD83D\uDE00\n}\n";
		show(code.repeat(20), PlainSyntax.INSTANCE);
		boolean[] plain = ink(draw());
		show(README);
		view.scrollTo(0, 3000);
		draw();
		show(code.repeat(20), GlslSyntax.INSTANCE);
		assertArrayEquals(plain, ink(draw()));
		for (int n = 0; n < 100; ++n) {
			assertEquals(n * view.getLineHeight(), view.lineTop(n) -
					view.lineTop(0), 0);
		}
	}

	private static boolean[] ink(Bitmap bitmap) {
		int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
		bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0,
				bitmap.getWidth(), bitmap.getHeight());
		int ground = pixels[bitmap.getWidth() - 1];
		boolean[] ink = new boolean[pixels.length];
		for (int i = 0; i < pixels.length; ++i) {
			ink[i] = pixels[i] != ground;
		}
		return ink;
	}
}
