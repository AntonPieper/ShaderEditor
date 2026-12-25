package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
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
import java.util.concurrent.CountDownLatch;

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

	private final Document document = new Document(Text.of(TEXT));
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

	// Draws as the window does, until the pages are in: they are made on a
	// thread of their own, and come when the main thread runs.
	private void pages() {
		draw();
		while (view.docs().isWaiting()) {
			Thread.yield();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
		// And what is posted to be read after that.
		for (int i = 0; i < 3; ++i) {
			draw();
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
		assertTrue(view.hides(2));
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
}
