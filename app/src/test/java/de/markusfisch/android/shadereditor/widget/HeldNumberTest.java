package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.LineTools;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// A number held selects its line, and a drag after it more lines.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class HeldNumberTest {
	private static final String FOLDS = "float a;\nvoid f() {\n\ta;\n}\n" +
			"void g() {\n\ta;\n}";

	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;
	private Document document;
	private LineMarks marks;
	private CodeView view;

	@Before
	public void screen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
	}

	// As in the released app: nothing folds and no comment is a page.
	private void show(String text) {
		show(text, GlslSyntax.INSTANCE, false);
	}

	private void show(String text, Syntax syntax, boolean project) {
		document = new Document(Text.of(text));
		marks = new LineMarks(document);
		FrameLayout content = new FrameLayout(activity);
		view = new CodeView(activity);
		content.addView(view);
		activity.setContentView(content);
		view.setRendersDocs(project);
		view.setWritesDocs(project);
		view.setFoldsFunctions(project);
		view.setDocument(document, new LineStyles(document, syntax,
				LineStyles.BUDGET), marks);
		content.measure(View.MeasureSpec.makeMeasureSpec(600,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				800, View.MeasureSpec.EXACTLY));
		content.layout(0, 0, 600, 800);
		view.requestFocus();
		if (project) {
			settle();
		}
	}

	private void settle() {
		for (int i = 0; i < 3; ++i) {
			view.computeScroll();
			view.draw(new Canvas(Bitmap.createBitmap(600, 800,
					Bitmap.Config.ARGB_8888)));
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(400));
			for (int j = 0; j < 2; ++j) {
				CountDownLatch done = new CountDownLatch(1);
				if (j == 0) {
					view.onAnalysisThread(done::countDown);
				} else {
					view.soon(done::countDown);
				}
				try {
					done.await();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
	}

	private void touch(int action, float x, float y) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	private float y(int line) {
		return view.lineTop(line) - view.getScrollY() +
				view.getLineHeight() / 2f;
	}

	private void press(float x, float y) {
		touch(MotionEvent.ACTION_DOWN, x, y);
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(1));
	}

	private void drag(int line) {
		// Past the slop, which here is more than a line.
		touch(MotionEvent.ACTION_MOVE, 30, y(line));
		touch(MotionEvent.ACTION_MOVE, 2, y(line));
	}

	private void up() {
		touch(MotionEvent.ACTION_UP, 2, 2);
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(1));
	}

	private void hold(int line) {
		press(2, y(line));
		up();
	}

	private void tap(int line) {
		touch(MotionEvent.ACTION_DOWN, 2, y(line));
		touch(MotionEvent.ACTION_UP, 2, y(line));
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(1));
	}

	private String selected() {
		return document.text().substring(document.selection().start(),
				document.selection().end());
	}

	// What is left once line is held and erased.
	private String without(String text, int line) {
		show(text);
		hold(line);
		erase();
		return document.text().toString();
	}

	private void erase() {
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_DEL));
	}

	@Test
	public void theWholeLineWithItsEndAsAWordIsHeld() {
		show("float a;\n\tfloat b;\nfloat c;");
		press(2, y(1));
		assertEquals("\tfloat b;\n", selected());
		assertEquals(HapticFeedbackConstants.LONG_PRESS,
				Shadows.shadowOf(view).lastHapticFeedbackPerformed());
		up();
		assertEquals("\tfloat b;\n", selected());
		assertSame("handles", document.selection(),
				ReflectionHelpers.getField(view, "touched"));
		assertTrue(isToolbarShown());
		// Held again it is no drag of its text.
		press(2, y(1));
		drag(0);
		assertEquals("float a;\n\tfloat b;\n", selected());
	}

	private boolean isToolbarShown() {
		Object toolbar = ReflectionHelpers.getField(view, "toolbar");
		return ReflectionHelpers.callInstanceMethod(toolbar, "isShown");
	}

	@Test
	public void aDragTakesWholeLinesAndTheFirstStays() {
		show("a;\n\nb;\nc;\n\nd;");
		press(2, y(2));
		drag(4);
		assertEquals("b;\nc;\n\n", selected());
		drag(2);
		assertEquals("b;\n", selected());
		drag(1);
		assertEquals("\nb;\n", selected());
		drag(0);
		assertEquals("a;\n\nb;\n", selected());
		drag(3);
		assertEquals("b;\nc;\n", selected());
		drag(5);
		assertEquals("\nb;\nc;\n\nd;", selected());
		drag(2);
		assertEquals("b;\n", selected());
	}

	@Test
	public void aTrembleTakesNoSecondLine() {
		show("a;\nb;\nc;");
		float border = view.lineTop(1) - view.getScrollY();
		press(2, border - 1);
		touch(MotionEvent.ACTION_MOVE, 2, border + 1);
		assertEquals("a;\n", selected());
	}

	@Test
	public void erasedItLeavesNoEmptyLine() {
		assertEquals("b\nc", without("a\nb\nc", 0));
		assertEquals("a\nc", without("a\nb\nc", 1));
		assertEquals("a\nb", without("a\nb\nc", 2));
		assertEquals("a\nc", without("a\n\nc", 1));
		assertEquals("a", without("a\n", 1));
		assertEquals("", without("a\n", 0));
		assertEquals("", without("a", 0));
		assertEquals("a\n", without("a\n\n", 2));
		show("a\n\n");
		press(2, y(2));
		drag(1);
		up();
		erase();
		assertEquals("a", document.text().toString());
		show("a\n\nb");
		press(2, y(2));
		drag(1);
		up();
		erase();
		assertEquals("a", document.text().toString());
	}

	@Test
	public void anEmptyFileStaysAsItIs() {
		show("");
		hold(0);
		assertTrue(document.selection().isEmpty());
		press(2, y(0));
		touch(MotionEvent.ACTION_MOVE, 2, 700);
		up();
		assertTrue(document.selection().isEmpty());
		assertFalse(document.canUndo());
	}

	@Test
	public void belowTheLastLineIsNoNumber() {
		show("a;\nb;");
		press(2, y(1) + 5 * view.getLineHeight());
		up();
		assertTrue(document.selection().isEmpty());
	}

	// Android 6 measures no text here.
	@Test
	@Config(sdk = 35)
	public void aWrappedLineIsOne() {
		String prose = "many words ".repeat(40) + "here";
		show(prose + "\nb\nc", MarkdownSyntax.INSTANCE, false);
		assertTrue(view.lineTop(1) > 3 * view.getLineHeight());
		press(2, view.lineTop(1) - view.getLineHeight() / 2f);
		assertEquals(prose + "\n", selected());
		drag(1);
		assertEquals(prose + "\nb\n", selected());
	}

	@Test
	public void aLineFromTheRightIsHeldToo() {
		show("a\n\u05d0\u05d1\u05d2 \u05d3\u05d4\nb",
				MarkdownSyntax.INSTANCE, false);
		press(2, y(1));
		assertEquals("\u05d0\u05d1\u05d2 \u05d3\u05d4\n", selected());
		drag(0);
		assertEquals("a\n\u05d0\u05d1\u05d2 \u05d3\u05d4\n", selected());
	}

	// Android 6 measures no text here.
	@Test
	@Config(sdk = 35)
	public void withoutNumbersAWordIsHeld() {
		show("float a;\nfloat b;");
		view.setShowLineNumbers(false);
		press(view.textLeft(2) + 1, y(1));
		assertEquals("float", selected());
	}

	// Android 6 measures no text here.
	@Test
	@Config(sdk = 35)
	public void inTheCodeAWordIsHeld() {
		show("float a;\nfloat b;");
		press(view.textLeft(2) + 1, y(1));
		assertEquals("float", selected());
	}

	@Test
	public void aMarkedNumberOpensNoMessage() {
		show("float a;\nfloat b;\nfloat c;");
		marks.set(document.revision(), List.of(
				new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR, "a",
						null, 2),
				new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING, "b",
						null, 3)));
		view.marksChanged();
		marks.open(-1);
		for (int line = 1; line < 3; ++line) {
			hold(line);
			assertEquals(line == 1 ? "float b;\n" : "\nfloat c;", selected());
			assertEquals(-1, marks.open());
		}
	}

	// Android 6 measures no text here.
	@Test
	@Config(sdk = 35)
	public void aDragPastTheEdgeScrollsDownAndNotAside() {
		show(("float a; // " + "b".repeat(200) + "\n").repeat(200));
		view.scrollTo(300, 0);
		press(2, y(3));
		touch(MotionEvent.ACTION_MOVE, 2, 799);
		while (view.canScrollVertically(1)) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
		}
		assertEquals(300, view.getScrollX());
		assertEquals("\n" + document.text().substring(
				document.text().lineStart(3), document.text().length()),
				selected());
	}

	@Test
	public void aFoldedFunctionIsTakenWholeAndStaysFolded() {
		show(FOLDS, GlslSyntax.INSTANCE, true);
		hold(1);
		assertEquals("open, its first line", "void f() {\n", selected());
		assertNull(view.folds().closedAt(1));
		tap(1);
		hold(1);
		assertEquals("void f() {\n\ta;\n}\n", selected());
		assertTrue(view.folds().closedAt(1) != null);
		press(2, y(0));
		drag(1);
		assertEquals("float a;\nvoid f() {\n\ta;\n}\n", selected());
		up();
		press(2, y(4));
		drag(1);
		assertEquals("void f() {\n\ta;\n}\nvoid g() {\n", selected());
		assertTrue(view.folds().closedAt(1) != null);
		up();
		// The last, below one that is folded too.
		tap(4);
		hold(4);
		assertEquals("void g() {\n\ta;\n}", selected());
		assertTrue(view.folds().closedAt(1) != null);
		assertTrue(view.folds().closedAt(4) != null);
		erase();
		assertEquals("float a;\nvoid f() {\n\ta;\n}\n",
				document.text().toString());
	}

	@Test
	public void aRenderedCommentIsTakenWholeAndStaysOne() {
		String code = "float a;\n\n/// **Some** words\n/// more\nfloat b;";
		show(code, GlslSyntax.INSTANCE, true);
		assertTrue(view.hides(2));
		hold(1);
		assertEquals("\n", selected());
		assertTrue(view.hides(2));
		press(2, y(1));
		drag(2);
		assertEquals("\n/// **Some** words\n/// more\n", selected());
		drag(4);
		assertEquals("\n\n/// **Some** words\n/// more\nfloat b;",
				selected());
		up();
		press(2, y(4));
		assertEquals("float b;", selected());
		drag(2);
		assertEquals("\n/// **Some** words\n/// more\nfloat b;", selected());
		assertTrue(view.hides(2));
		up();
		hold(1);
		erase();
		assertEquals(code.replace("\n\n", "\n"), document.text().toString());
	}

	@Test
	public void theToolsForLinesTakeTheLastLineAlone() {
		show("a;\nb;\nc;");
		view.setOnLines(() -> {
		});
		hold(2);
		assertNull(view.lineState());
		assertTrue(view.editLines(LineTools.Act.COMMENT));
		assertEquals("a;\nb;\n//c;", document.text().toString());
		assertTrue(view.editLines(LineTools.Act.UP));
		assertEquals("a;\n//c;\nb;", document.text().toString());
		assertEquals("//c;", selected());
	}

	@Test
	public void aScreenReaderHearsTheLine() {
		show("float a;\nfloat b;\nfloat c;");
		Shadows.shadowOf(activity.getSystemService(
				AccessibilityManager.class)).setTouchExplorationEnabled(true);
		MotionEvent hover = MotionEvent.obtain(0, 0,
				MotionEvent.ACTION_HOVER_MOVE, 2, y(1), 0);
		view.onHoverEvent(hover);
		hover.recycle();
		press(300, 400);
		touch(MotionEvent.ACTION_UP, 300, 400);
		assertEquals("float b;\n", selected());
	}
}
