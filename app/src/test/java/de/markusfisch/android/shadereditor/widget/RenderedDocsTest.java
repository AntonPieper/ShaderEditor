package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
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
		view = new CodeView(activity);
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

	@Test
	public void aCommentIsOpenWhileTheSelectionTouchesIt() {
		show(INTRO + PART);
		caret(3);
		assertFalse(isHidden(3));
		assertTrue(isHidden(6));
		document.select(start(2), start(7));
		assertFalse(isHidden(0));
		assertFalse(isHidden(6));
		caret(12);
		assertTrue(isHidden(0));
		assertTrue(isHidden(6));
	}

	@Test
	public void theTappedLineIsUnderTheFingerAlsoAtTheTop() {
		show(INTRO + PART);
		for (float y = 20; y < y(11); y += 13) {
			boolean page = isHidden(view.lineAt(y + view.getScrollY()));
			tap(150, y);
			if (page) {
				assertFalse(isHidden(caretLine()));
				assertEquals(y, y(caretLine()) + view.getLineHeight() / 2f,
						1);
			}
			frame();
			settle();
			caret(13);
			view.scrollTo(0, 0);
			frame();
		}
	}

	@Test
	public void restingAboveTheTopEndsWithTheNextScroll() {
		show(INTRO + PART.repeat(9));
		caret(13);
		tap(150, y(5) - 15);
		int resting = view.getScrollY();
		frame();
		settle();
		assertEquals(resting, view.getScrollY());
		view.scrollBy(0, 2000);
		view.scrollTo(0, -500);
		assertEquals(0, view.getScrollY());
		if (resting < 0) {
			assertTrue(view.scroll()[1] >= 0);
		}
	}

	@Test
	public void theCaretWalksThroughLineByLine() {
		show(PART.repeat(12));
		caret(14 * 6 + 10);
		view.bringCaretIntoView();
		frame();
		for (int i = 0; i < 24; ++i) {
			float before = y(caretLine());
			int line = caretLine();
			key(i < 12 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN);
			frame();
			assertEquals(line + (i < 12 ? -1 : 1), caretLine());
			assertFalse(isHidden(caretLine()));
			assertEquals((i < 12 ? -1 : 1) * view.getLineHeight(),
					y(caretLine()) - before, 1);
		}
	}

	@Test
	public void aNewCommentIsRenderedOnceTheCaretLeftAndTheEditRested() {
		show("float a;\n".repeat(20));
		document.replace(start(3), start(3), Text.of("/// Words\n"));
		caret(3);
		settle();
		assertFalse(isHidden(3));
		caret(8);
		float y = y(8);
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
		show(INTRO + "float z;\n" + PART);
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

	// A selection dragged over a page and back: what is under the finger is
	// what it selects up to. The shadow of the magnifier later has no surface.
	@Test
	@Config(sdk = 23)
	public void aDragOverCommentsKeepsTheLineUnderTheFinger() {
		show(PART.repeat(12));
		view.scrollTo(0, (int) view.lineTop(14 * 5 + 8));
		frame();
		settle();
		int line = 14 * 5 + 13;
		press(200, y(line) + 5);
		assertEquals(line, caretLine());
		float from = y(line);
		int opened = 0;
		for (int step = 0; step < 60; ++step) {
			float y = from + 8 * (step < 30 ? step : 60 - step);
			boolean page = isHidden(view.lineAt(y + view.getScrollY()));
			touch(MotionEvent.ACTION_MOVE, 200, y);
			opened += page ? 1 : 0;
			assertTrue(y >= y(caretLine()) - 1 &&
					y <= y(caretLine()) + view.getLineHeight() + 1);
			frame();
		}
		assertTrue(opened > 0);
		// Each page came to have its line under the finger.
		assertEquals(line, caretLine(), 1);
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
}
