package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import java.util.concurrent.TimeUnit;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.shadows.ShadowLooper;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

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
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// A jump or a tap in a file that was left scrolled sideways.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class JumpSidewaysTest {
	@Rule
	public final Screens screens = new Screens();

	private static final String TEXT = "float fbm(vec2 p) {\n" +
			"// " + "a long comment ".repeat(20) + "end\n\n}\n";

	private final Document document = new Document(Text.of(TEXT));
	private CodeView view;

	@Before
	public void leftScrolledSideways() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		view = new CodeView(controller.create().get());
		view.setDocument(document,
				new LineStyles(document, GlslSyntax.INSTANCE, 5_000), null);
		view.measure(View.MeasureSpec.makeMeasureSpec(360,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(600,
						View.MeasureSpec.EXACTLY));
		view.layout(0, 0, 360, 600);
		view.scrollTo(400, 0);
		assertTrue(view.getScrollX() > 0);
	}

	private void jumpTo(String word) {
		int at = TEXT.indexOf(word);
		document.select(at, at);
		view.showFound();
	}

	@Test
	public void showsTheLineFromItsStartWhereTheNameFits() {
		jumpTo("fbm");
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void scrollsToANameFarInALongLine() {
		jumpTo("end");
		assertTrue(view.getScrollX() > 400);
	}

	// A tap on the line with this index, right of its end.
	private void tap(int line) {
		float y = view.getPaddingTop() + (line + .5f) * view.getLineHeight();
		long at = SystemClock.uptimeMillis();
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			MotionEvent event = MotionEvent.obtain(at, at, action, 300, y, 0);
			view.onTouchEvent(event);
			event.recycle();
		}
		assertEquals(line, document.text().lineOf(
				document.selection().head()));
	}

	@Test
	public void aTapOnAnEmptyLineShowsTheCaret() {
		tap(2);
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void aTapPastAShortLineShowsItFromItsStart() {
		tap(3);
		assertEquals(0, view.getScrollX());
	}

	@Test
	public void aTapOnTheLongLineLeavesThePan() {
		tap(1);
		assertEquals(400, view.getScrollX());
	}

	private void touch(int action, float x, float y, long at) {
		MotionEvent event = MotionEvent.obtain(at, at, action, x, y, 0);
		view.onTouchEvent(event);
		event.recycle();
	}

	private float middle(int line) {
		return view.getPaddingTop() + (line + .5f) * view.getLineHeight();
	}

	// The end of the selection is out of view to the side.
	@Test
	public void aTouchOnASelectionHandleLeavesThePan() throws Exception {
		long at = SystemClock.uptimeMillis();
		touch(MotionEvent.ACTION_DOWN, 200, middle(1), at);
		ShadowLooper.idleMainLooper(700, TimeUnit.MILLISECONDS);
		touch(MotionEvent.ACTION_UP, 200, middle(1), at + 700);
		int start = TEXT.indexOf("comment", 60);
		document.select(start, TEXT.indexOf("end"));
		ReflectionHelpers.setField(view, "touched", document.selection());
		float x = ReflectionHelpers.callInstanceMethod(view, "xOf",
				ReflectionHelpers.ClassParameter.from(int.class, start));
		view.scrollTo((int) x - 200, 0);
		int pan = view.getScrollX();
		view.requestFocus();
		view.draw(new Canvas(Bitmap.createBitmap(360, 600,
				Bitmap.Config.ARGB_8888)));
		SelectionHandles handles = ReflectionHelpers.getField(view,
				"handles");
		float handle = handles.x(SelectionHandles.START) - pan - 5;
		float y = middle(1) + view.getLineHeight() * .8f;
		touch(MotionEvent.ACTION_DOWN, handle, y, at + 5000);
		assertTrue((int) ReflectionHelpers.getField(view, "dragging") != 0);
		touch(MotionEvent.ACTION_UP, handle, y, at + 5050);
		assertEquals(pan, view.getScrollX());
	}

	// The first tap moves the view; the drag then goes by the finger.
	@Test
	public void aDragAfterADoubleTapFollowsTheFinger() throws Exception {
		long at = SystemClock.uptimeMillis();
		touch(MotionEvent.ACTION_DOWN, 300, middle(0), at);
		touch(MotionEvent.ACTION_UP, 300, middle(0), at + 20);
		assertEquals(0, view.getScrollX());
		ReflectionHelpers.callInstanceMethod(view, "dragWords",
				ReflectionHelpers.ClassParameter.from(float.class, 300f),
				ReflectionHelpers.ClassParameter.from(float.class, middle(0)),
				ReflectionHelpers.ClassParameter.from(boolean.class, false));
		touch(MotionEvent.ACTION_MOVE, 100, middle(1), at + 200);
		float head = ReflectionHelpers.callInstanceMethod(view, "xOf",
				ReflectionHelpers.ClassParameter.from(int.class,
						document.selection().head()));
		assertEquals(100, head - view.getScrollX(), 60);
	}

	// The first tap moves the view, so that another word is under the
	// finger than the one that was tapped.
	@Test
	public void aTremblingDoubleTapKeepsItsWordWhereTheViewMoved() {
		long at = SystemClock.uptimeMillis();
		touch(MotionEvent.ACTION_DOWN, 60, middle(0), at);
		touch(MotionEvent.ACTION_UP, 60, middle(0), at + 20);
		assertEquals(0, view.getScrollX());
		ReflectionHelpers.callInstanceMethod(view, "dragWords",
				ReflectionHelpers.ClassParameter.from(float.class, 60f),
				ReflectionHelpers.ClassParameter.from(float.class, middle(0)),
				ReflectionHelpers.ClassParameter.from(boolean.class, false));
		Document.Selection word = document.selection();
		touch(MotionEvent.ACTION_MOVE, 61, middle(0), at + 100);
		assertEquals(word, document.selection());
	}

	private void mouse(int action, float x, float y, long at) {
		MotionEvent event = MotionEvent.obtain(at, at, action, x, y, 0);
		event.setSource(InputDevice.SOURCE_MOUSE);
		view.onTouchEvent(event);
		event.recycle();
	}

	private void click(float x, float y, long at) {
		mouse(MotionEvent.ACTION_DOWN, x, y, at);
		mouse(MotionEvent.ACTION_UP, x, y, at + 20);
	}

	@Test
	public void aClickOnAnEmptyLineShowsTheCaret() {
		click(300, middle(2), SystemClock.uptimeMillis());
		assertEquals(0, view.getScrollX());
		assertEquals(2, document.text().lineOf(document.selection().head()));
	}

	// The view stays while the button is down.
	@Test
	public void aMouseDragFromAnEmptyLineSelectsUpToThePointer() {
		long at = SystemClock.uptimeMillis();
		mouse(MotionEvent.ACTION_DOWN, 300, middle(2), at);
		assertEquals(400, view.getScrollX());
		mouse(MotionEvent.ACTION_MOVE, 100, middle(1), at + 100);
		mouse(MotionEvent.ACTION_UP, 100, middle(1), at + 120);
		assertEquals(400, view.getScrollX());
		assertEquals(1, document.text().lineOf(document.selection().head()));
	}

	// The first click moves the view: the second is still on its place,
	// and a tremble keeps what it selected.
	@Test
	public void aDoubleClickKeepsItsPlaceWhereTheViewMoved() {
		long at = SystemClock.uptimeMillis();
		click(60, middle(0), at);
		assertEquals(0, view.getScrollX());
		mouse(MotionEvent.ACTION_DOWN, 60, middle(0), at + 100);
		Document.Selection word = document.selection();
		assertEquals(TEXT.indexOf('\n'), word.end());
		mouse(MotionEvent.ACTION_MOVE, 61, middle(0), at + 120);
		mouse(MotionEvent.ACTION_UP, 61, middle(0), at + 140);
		assertEquals(word, document.selection());
	}

	@Test
	public void aShiftClickOnAnEmptyLineShowsItsEnd() {
		long at = SystemClock.uptimeMillis();
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			MotionEvent event = MotionEvent.obtain(at, at, action, 300,
					middle(2), KeyEvent.META_SHIFT_ON);
			event.setSource(InputDevice.SOURCE_MOUSE);
			view.onTouchEvent(event);
			event.recycle();
		}
		assertEquals(2, document.text().lineOf(document.selection().head()));
		assertTrue(!document.selection().isEmpty());
		assertEquals(0, view.getScrollX());
	}
}
