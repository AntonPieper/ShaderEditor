package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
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

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// The sideways scroll that showed the caret in a long "///" line, once that
// line is a set comment. The pages come when the test lets the main thread
// run, so what happens before them is in its hands.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35)
public class SetCommentSidewaysTest {
	@Rule
	public final Screens screens = new Screens();

	private static final String COMMENT = "/// " +
			"Draws a soft ring around the middle. ".repeat(5);
	private static final String HEAD = "precision mediump float;\n\n";
	private static final String TEXT = HEAD + COMMENT + "\nfloat a;\n// " +
			"a long line of code ".repeat(20) + "\n";
	private static final int END = HEAD.length() + COMMENT.length();

	private Document document = new Document(Text.of(TEXT));
	private FrameLayout content;
	private CodeView view;

	@Before
	public void screen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		content = new FrameLayout(activity);
		view = new CodeView(activity);
		content.addView(view);
		activity.setContentView(content);
		view.setRendersDocs(true);
		view.setWritesDocs(true);
		document.select(END, END);
	}

	private void open() {
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), null);
	}

	private void layout(int height) {
		content.measure(View.MeasureSpec.makeMeasureSpec(600,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.EXACTLY));
		content.layout(0, 0, 600, height);
	}

	// Draws as the window does until the comment is set: its page is made on
	// a thread of its own and comes when the main thread runs.
	private void pages() {
		while (!view.hides(2)) {
			draw();
			Thread.yield();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
	}

	private void draw() {
		content.draw(new Canvas(Bitmap.createBitmap(600, 800,
				Bitmap.Config.ARGB_8888)));
	}

	@Test
	public void openedWithNoPlaceKept() {
		open();
		view.bringCaretIntoView();
		layout(800);
		pages();
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void theKeyboardComesBeforeThePages() {
		layout(800);
		open();
		view.restoreScroll(new int[]{0, 0, 1});
		view.setCover(400);
		pages();
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void theLinesAreShownAndSetAgain() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		assertTrue(view.getScrollX() > 0);
		view.toggleCommentLines();
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void aSwipeStaysUnderTheKeyboard() {
		layout(800);
		open();
		view.restoreScroll(new int[]{300, 0, 0});
		pages();
		assertEquals(300, view.getScrollX());
		view.toggleCommentLines();
		view.toggleCommentLines();
		assertEquals(300, view.getScrollX());
	}

	@Test
	public void aSwipeAfterTheCaretWasShownStays() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		view.scrollTo(200, 0);
		view.toggleCommentLines();
		assertEquals(200, view.getScrollX());
	}

	@Test
	public void leftWhileTheLinesShowAndOpenedAgain() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		int[] left = view.scroll();
		open();
		view.restoreScroll(left);
		pages();
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void theCaretWentBackToTheStartAfterASwipe() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		drag(1000);
		// To a line's start, and to the comment's end again.
		caret(HEAD.length() + COMMENT.length() + 1);
		assertEquals(0, view.getScrollX());
		caret(END);
		view.toggleCommentLines();
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void aMouseWheelAfterTheCaretWasShownStays() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		int shown = view.getScrollX();
		MotionEvent.PointerProperties mouse =
				new MotionEvent.PointerProperties();
		MotionEvent.PointerCoords at = new MotionEvent.PointerCoords();
		at.setAxisValue(MotionEvent.AXIS_HSCROLL, -1);
		MotionEvent wheel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_SCROLL,
				1, new MotionEvent.PointerProperties[]{mouse},
				new MotionEvent.PointerCoords[]{at}, 0, 0, 1, 1, 0, 0,
				InputDevice.SOURCE_MOUSE, 0);
		view.onGenericMotionEvent(wheel);
		wheel.recycle();
		int wheeled = view.getScrollX();
		assertTrue(wheeled > 0 && wheeled < shown);
		view.toggleCommentLines();
		assertEquals(wheeled, view.getScrollX());
	}

	@Test
	public void aReadOnlyFileKeepsThePlaceThatShowsTheCaret() {
		document = Document.readOnly(Text.of(TEXT));
		layout(800);
		open();
		// A caret selected in a comment opens it.
		document.select(END, END);
		view.bringCaretIntoView();
		while (view.docs().isEmpty()) {
			draw();
			Thread.yield();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
		view.bringCaretIntoView();
		int shown = view.getScrollX();
		assertTrue(shown > 0);
		assertEquals(shown, view.scroll()[0]);
	}

	// A finger taps beyond the end of the line below the comment.
	private void tapBelow() {
		tap(view.getWidth() - 5, 3);
	}

	private void tap(float x, int line) {
		long now = SystemClock.uptimeMillis();
		float y = view.lineTop(line) - view.getScrollY() + 5;
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
			view.dispatchTouchEvent(event);
			event.recycle();
		}
		assertEquals(line, caretLine());
	}

	private void caret(int at) {
		document.select(at, at);
		view.bringCaretIntoView();
	}

	// A finger drags the code to the side.
	private void drag(int by) {
		long now = SystemClock.uptimeMillis();
		float x = view.getWidth() - 1;
		for (int[] step : new int[][]{{MotionEvent.ACTION_DOWN, 0},
				{MotionEvent.ACTION_MOVE, 100}, {MotionEvent.ACTION_MOVE, by},
				{MotionEvent.ACTION_CANCEL, by}}) {
			MotionEvent event = MotionEvent.obtain(now, now, step[0],
					x - step[1], 300, 0);
			view.dispatchTouchEvent(event);
			event.recycle();
		}
	}

	@Test
	public void aCaretSeenFarInALongLineStaysWhenTheCommentIsSet() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		tapBelow();
		caret(TEXT.length() - 1);
		int x = view.getScrollX();
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(1));
		assertTrue(view.hides(2));
		assertEquals(x, view.getScrollX());
	}

	@Test
	public void theWayBackFollowsALineThatComesInAbove() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		document.replace(0, 0, Text.of("uniform float t;\n"));
		view.toggleCommentLines();
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void tapInTheMiddleOfAnotherLongLineAndType() {
		int x = typedFar();
		tap(250, 2);
		assertEquals(x, view.getScrollX());
		type();
		assertEquals(x, view.getScrollX());
	}

	@Test
	public void leftTwentyThenDown() {
		int x = typedFar();
		for (int i = 0; i < 20; ++i) {
			key(KeyEvent.KEYCODE_DPAD_LEFT);
		}
		assertEquals(x, view.getScrollX());
		key(KeyEvent.KEYCODE_DPAD_DOWN);
		assertEquals(2, caretLine());
		assertEquals(x, view.getScrollX());
	}

	@Test
	public void aLineComesInAboveThenType() {
		int x = typedFar();
		tap(250, 1);
		type();
		assertEquals(x, view.getScrollX());
		document.replace(0, 0, Text.of("uniform float t;\n"));
		type();
		assertEquals(x, view.getScrollX());
	}

	@Test
	public void findsTheNextInSight() {
		int x = typedFar();
		tap(250, 2);
		int at = document.selection().head();
		document.select(at, at + 3);
		view.showFound();
		assertEquals(x, view.getScrollX());
	}

	@Test
	public void theFileGetsShorterWhileTheViewIsAway() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		content.removeView(view);
		document.replace(0, document.text().length(), Text.of("x"));
		content.addView(view);
		view.scroll();
	}

	@Test
	public void theCaretIsShownWhileTheViewIsAway() {
		layout(800);
		open();
		view.bringCaretIntoView();
		pages();
		view.toggleCommentLines();
		view.scrollTo(0, 0);
		content.removeView(view);
		view.bringCaretIntoView();
		document.replace(0, document.text().length(), Text.of("x"));
		content.addView(view);
		view.scroll();
	}

	// Code only, typed in at the end of a long line: how far the view is
	// to the side then.
	private int typedFar() {
		String line = "float a = " + "alpha + ".repeat(25) + "1.0;";
		document = new Document(Text.of("float z;\n" + line + "\n" + line +
				"\nfloat b;\n"));
		layout(800);
		open();
		view.requestFocus();
		int end = "float z;\n".length() + line.length();
		document.select(end, end);
		type();
		assertTrue(view.getScrollX() > 300);
		return view.getScrollX();
	}

	private void type() {
		view.onCreateInputConnection(new EditorInfo()).commitText("x", 1);
	}

	private void key(int code) {
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
	}

	private int caretLine() {
		return document.text().lineOf(document.selection().head());
	}
}
