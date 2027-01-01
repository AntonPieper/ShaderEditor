package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeProvider;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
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

// Functions folded to their first line, in a real CodeView.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class FunctionFoldsTest {
	// Line 1 to 5, 7 to 10 and 11 to 13.
	private static final String CODE = "uniform float time;\n" +
			"float f(float x) {\n\t/// **Words** of it\n\tx += 1.;\n" +
			"\treturn x;\n}\n\nvec2 g(vec2 p,\n\t\tfloat x)\n{\n" +
			"\treturn p * x;\n}\nvoid main() {\n" +
			"\tgl_FragColor = vec4(f(time));\n}";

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

	private void show(String text) {
		document = new Document(Text.of(text));
		FrameLayout content = new FrameLayout(activity);
		view = new CodeView(activity);
		content.addView(view);
		activity.setContentView(content);
		view.setRendersDocs(true);
		view.setWritesDocs(true);
		view.setFoldsFunctions(true);
		marks = new LineMarks(document);
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), marks);
		content.measure(View.MeasureSpec.makeMeasureSpec(600,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				800, View.MeasureSpec.EXACTLY));
		content.layout(0, 0, 600, 800);
		view.requestFocus();
		draw();
		// The first frame waits for its pages, on a thread of their own.
		while (view.docs().isWaiting()) {
			Thread.yield();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			draw();
		}
		settle();
	}

	private void draw() {
		view.computeScroll();
		view.draw(new Canvas(Bitmap.createBitmap(600, 800,
				Bitmap.Config.ARGB_8888)));
	}

	// Until the text was read and its comments are laid out.
	private void settle() {
		for (int i = 0; i < 3; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(400));
			for (int j = 0; j < 2; ++j) {
				CountDownLatch done = new CountDownLatch(1);
				Runnable count = done::countDown;
				if (j == 0) {
					view.onAnalysisThread(count);
				} else {
					view.soon(count);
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

	private void tap(float x, float y) {
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			long now = SystemClock.uptimeMillis();
			MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
			view.dispatchTouchEvent(event);
			event.recycle();
		}
		// Past the time of a double tap.
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(700));
	}

	private void tapNumber(int line) {
		tap(2, view.lineTop(line) - view.getScrollY() +
				view.getLineHeight() / 2f);
	}

	private void key(int code) {
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
	}

	private int end(int line) {
		return document.text().lineStart(line) +
				document.text().line(line).length();
	}

	private void caret(int offset) {
		document.select(offset, offset);
	}

	// The lines that show.
	private List<Integer> shown() {
		List<Integer> shown = new ArrayList<>();
		for (int i = 0; i < document.text().lineCount(); ++i) {
			if (!view.isFolded(i)) {
				shown.add(i);
			}
		}
		return shown;
	}

	@Test
	public void aTapOnTheNumberFoldsAndOpens() {
		show(CODE);
		float below = view.lineTop(6);
		tapNumber(1);
		assertEquals(List.of(0, 1, 6, 7, 8, 9, 10, 11, 12, 13, 14), shown());
		assertEquals(view.lineTop(1) + view.getLineHeight(),
				view.lineTop(6), 0);
		assertEquals(CODE, document.text().toString());
		assertFalse("no step", document.canUndo());
		draw();
		tapNumber(1);
		assertEquals(15, shown().size());
		assertEquals("the comment in it is back", below, view.lineTop(6), 0);
	}

	@Test
	public void aTapOnTheDotsOpens() {
		show(CODE);
		tapNumber(1);
		float y = view.lineTop(1) + view.getLineHeight() / 2f;
		tap(view.textLeft(15) + view.layoutOf(1).width() +
				view.getLineHeight(), y);
		assertEquals(15, shown().size());
	}

	@Test
	public void aTapInTheCodeSetsTheCaret() {
		show(CODE);
		tapNumber(1);
		tap(view.textLeft(15) + 1, view.lineTop(1) + view.getLineHeight() / 2f);
		assertEquals(document.text().lineStart(1),
				document.selection().head());
		assertTrue(view.isFolded(2));
	}

	@Test
	public void theCaretStepsOverItAndASelectionTakesItWhole() {
		show(CODE);
		tapNumber(1);
		caret(end(1));
		key(KeyEvent.KEYCODE_DPAD_RIGHT);
		assertEquals(document.text().lineStart(6),
				document.selection().head());
		key(KeyEvent.KEYCODE_DPAD_LEFT);
		assertEquals(end(1), document.selection().head());
		key(KeyEvent.KEYCODE_DPAD_DOWN);
		assertEquals(6, document.text().lineOf(document.selection().head()));
		key(KeyEvent.KEYCODE_DPAD_UP);
		assertEquals(1, document.text().lineOf(document.selection().head()));
		assertTrue(view.isFolded(2));
	}

	@Test
	public void aCaretInsideGoesToTheEndOfTheFirstLine() {
		show(CODE);
		caret(end(4));
		tapNumber(1);
		assertEquals(end(1), document.selection().head());
		assertTrue(view.isFolded(4));
	}

	@Test
	public void allFoldAndOpenWithTheCaretInSight() {
		show(CODE);
		caret(end(4));
		assertEquals(R.string.fold_all, view.foldsAll());
		view.toggleFolds();
		assertEquals(List.of(0, 1, 6, 7, 12), shown());
		assertEquals(end(1), document.selection().head());
		assertEquals(R.string.unfold_all, view.foldsAll());
		tapNumber(1);
		assertEquals(R.string.fold_all, view.foldsAll());
		view.toggleFolds();
		view.toggleFolds();
		assertEquals(15, shown().size());
		assertEquals(CODE, document.text().toString());
		show("float a;");
		assertEquals(0, view.foldsAll());
	}

	private void talkBack() {
		Shadows.shadowOf(activity.getSystemService(
				AccessibilityManager.class)).setEnabled(true);
	}

	@Test
	public void aServiceHearsAnEditAboveWhatIsFolded() {
		show(CODE);
		tapNumber(12);
		talkBack();
		caret(document.text().lineStart(1));
		key(KeyEvent.KEYCODE_DEL);
		assertEquals(14, document.text().lineCount());
		assertTrue(view.isFolded(12));
		show(CODE);
		tapNumber(1);
		talkBack();
		caret(end(0));
		node().getText();
		key(KeyEvent.KEYCODE_ENTER);
		String said = node().getText().toString();
		assertTrue(said, said.contains("float f(float x) {"));
		assertFalse(said, said.contains("return"));
	}

	@Test
	public void aWordStillBeingWrittenInItOpensIt() {
		show(CODE);
		InputConnection keyboard = view.onCreateInputConnection(
				new EditorInfo());
		caret(end(4));
		keyboard.setComposingText("ab", 1);
		settle();
		tapNumber(1);
		assertTrue(view.isFolded(4));
		keyboard.setComposingText("abc", 1);
		assertTrue(document.text().line(4).contains("abc"));
		assertFalse(view.isFolded(4));
	}

	@Test
	public void anEditInItThatMovesNoCaretOpensIt() {
		show(CODE);
		tapNumber(1);
		document.replace(end(3), end(3), Text.of(" "));
		assertFalse(view.isFolded(3));
	}

	@Test
	public void itsBraceErasedInTheFirstLineOpensIt() {
		show(CODE);
		tapNumber(1);
		caret(end(1));
		key(KeyEvent.KEYCODE_DEL);
		assertEquals("float f(float x) ", document.text().line(1));
		assertFalse(view.isFolded(2));
	}

	@Test
	public void itsFirstLineCommentedOutOpensItAndALineAboveDoesNot() {
		show(CODE);
		tapNumber(1);
		int at = document.text().lineStart(1);
		document.replace(at, at, Text.of("\n"));
		assertTrue(view.isFolded(3));
		at = document.text().lineStart(2);
		document.replace(at, at, Text.of("//"));
		assertFalse(view.isFolded(3));
	}

	@Test
	public void aFileThatIsGlslNoMoreHasNothingFolded() {
		show(CODE);
		tapNumber(1);
		view.setStyles(new LineStyles(document, MarkdownSyntax.INSTANCE,
				LineStyles.BUDGET));
		settle();
		assertFalse(view.isFolded(2));
		assertEquals(0, view.foldsAll());
	}

	@Test
	public void aTextChangedWhileTheViewWasAwayHasNothingFolded() {
		show(CODE);
		tapNumber(7);
		FrameLayout parent = (FrameLayout) view.getParent();
		parent.removeView(view);
		document.replace(0, 0, Text.of("float n;\nfloat m;\n"));
		parent.addView(view);
		assertEquals(17, shown().size());
		settle();
		assertEquals(17, shown().size());
	}

	@Test
	public void pageDownGoesAsManyRowsOverWhatIsFolded() {
		StringBuilder code = new StringBuilder("float a;");
		for (int i = 0; i < 60; ++i) {
			code.append("\nfloat f").append(i).append("() {")
					.append("\n\ta += 1.;".repeat(18)).append("\n}");
		}
		show(code.toString());
		caret(0);
		key(KeyEvent.KEYCODE_PAGE_DOWN);
		int rows = document.text().lineOf(document.selection().head());
		assertTrue(rows > 5);
		caret(0);
		view.toggleFolds();
		key(KeyEvent.KEYCODE_PAGE_DOWN);
		assertEquals(rows, shown().indexOf(document.text().lineOf(
				document.selection().head())));
		key(KeyEvent.KEYCODE_PAGE_UP);
		assertEquals(0, document.selection().head());
	}

	@Test
	public void anOpenConflictInItOpensItAndKeepsItOpen() {
		show(CODE);
		tapNumber(1);
		tapNumber(7);
		view.setBands(new CodeView.Bands() {
			@Override
			public boolean covers(int line) {
				return false;
			}

			@Override
			public int next(int line) {
				return line <= 4 ? 4 : -1;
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
		assertFalse(view.isFolded(4));
		assertTrue(view.isFolded(8));
		tapNumber(1);
		assertFalse(view.isFolded(4));
	}

	@Test
	public void anOpenMessageInItKeepsItOpen() {
		show(CODE);
		marks.set(document.revision(), List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING, "a", null, 4)));
		view.marksChanged();
		tapNumber(1);
		assertTrue("a warning alone may be hidden", view.isFolded(3));
		tapNumber(1);
		tapNumber(3);
		assertEquals(3, marks.open());
		tapNumber(1);
		assertFalse(view.isFolded(3));
		tapNumber(3);
		tapNumber(1);
		assertTrue(view.isFolded(3));
	}

	@Test
	public void oneWithCodeBehindItsEndCannotFold() {
		show("void a() {\n\tint c;\n} float b;\n");
		assertEquals(0, view.foldsAll());
		show("void a() {\n\tint c;\n} // a\n");
		assertEquals(R.string.fold_all, view.foldsAll());
	}

	@Test
	public void aCommentInItIsNoNodeOfAService() {
		show(CODE);
		assertEquals(1, view.getAccessibilityNodeProvider()
				.createAccessibilityNodeInfo(
						AccessibilityNodeProvider.HOST_VIEW_ID)
				.getChildCount());
		tapNumber(1);
		assertEquals(0, view.getAccessibilityNodeProvider()
				.createAccessibilityNodeInfo(
						AccessibilityNodeProvider.HOST_VIEW_ID)
				.getChildCount());
	}

	@Test
	public void foldingWhatIsAtTheTopLeavesWhatFollowsThere() {
		show("float a;\nvoid f() {" + "\n\ta;".repeat(60) + "\n}" +
				"\nfloat b;".repeat(100));
		view.scrollTo(0, (int) view.lineTop(40));
		view.toggleFolds();
		assertEquals(view.lineTop(63), view.getScrollY(), 1);
	}

	@Test
	public void oneHiddenLineIsSaidAsOne() {
		show("float a;\nvoid someFunction() {\n" +
				"\t/* some longer words of it */ }\nfloat b;");
		caret(document.text().lineStart(1));
		assertTrue(view.performAccessibilityAction(R.id.fold, null));
		assertTrue(node().getStateDescription().toString()
				.endsWith("folded, 1 line"));
	}

	@Test
	public void itStaysFoldedWhereTheFileWasLeft() {
		show(CODE);
		tapNumber(1);
		tapNumber(7);
		int[] left = view.scroll();
		show(CODE);
		view.restoreScroll(left);
		assertTrue(view.isFolded(2) && view.isFolded(8));
		assertArrayEquals("before it is read", left, view.scroll());
		settle();
		assertEquals(List.of(0, 1, 6, 7, 12, 13, 14), shown());
		// Changed elsewhere: what has the same text at the same lines.
		show(CODE.replace("p * x", "x * p"));
		view.restoreScroll(left);
		assertTrue(view.isFolded(2));
		assertFalse(view.isFolded(8));
		show("float a;");
		view.restoreScroll(left);
		assertFalse(view.isFolded(0));
		show(CODE);
		caret(end(4));
		view.restoreScroll(left);
		assertFalse("the caret is in it", view.isFolded(4));
		assertTrue(view.isFolded(8));
	}

	private AccessibilityNodeInfoCompat node() {
		return AccessibilityNodeInfoCompat.wrap(
				view.createAccessibilityNodeInfo());
	}

	private boolean byLine(int action) {
		Bundle line = new Bundle();
		line.putInt(AccessibilityNodeInfoCompat
						.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT,
				AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_LINE);
		return view.performAccessibilityAction(action, line);
	}

	@Test
	public void aServiceFoldsAndOpensAndHearsNothingOfWhatIsFolded() {
		String code = CODE.replace("x += 1.;", "x += 1. + 2. + 3.;");
		show(code);
		caret(document.text().lineStart(1));
		assertTrue(view.performAccessibilityAction(R.id.fold, null));
		assertTrue(view.isFolded(2));
		assertEquals("Line 2 of 15, folded, 4 lines",
				node().getStateDescription().toString());
		String said = node().getText().toString();
		assertTrue(said, said.startsWith("uniform float time;\n" +
				"float f(float x) { folded, 4 lines  "));
		assertTrue(said, said.endsWith("  \n"));
		assertEquals("as long as the text", end(6), said.length());
		assertTrue(view.performAccessibilityAction(R.id.fold, null));
		assertFalse(view.isFolded(2));
		caret(0);
		assertFalse(view.performAccessibilityAction(R.id.fold, null));
	}

	@Test
	public void aServiceMovesOverWhatIsFolded() {
		show(CODE);
		tapNumber(1);
		caret(document.text().lineStart(1));
		assertTrue(byLine(AccessibilityNodeInfoCompat
				.ACTION_NEXT_AT_MOVEMENT_GRANULARITY));
		assertEquals(document.text().lineStart(6),
				document.selection().head());
		assertTrue(byLine(AccessibilityNodeInfoCompat
				.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY));
		assertEquals(document.text().lineStart(1),
				document.selection().head());
		// As TalkBack sets a caret by the text of the node.
		Bundle in = new Bundle();
		for (String at : new String[]{"ACTION_ARGUMENT_SELECTION_START_INT",
				"ACTION_ARGUMENT_SELECTION_END_INT"}) {
			in.putInt(at, document.text().lineStart(3));
		}
		assertTrue(view.performAccessibilityAction(
				AccessibilityNodeInfoCompat.ACTION_SET_SELECTION, in));
		assertEquals(document.text().lineStart(6),
				document.selection().head());
		assertTrue(view.isFolded(3));
	}

	@Test
	public void aServiceThatSetsTheTextNeverWritesOverWhatIsFolded() {
		show(CODE);
		tapNumber(1);
		caret(document.text().lineStart(1));
		Bundle text = new Bundle();
		text.putCharSequence(AccessibilityNodeInfoCompat
				.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, node().getText());
		assertFalse(view.performAccessibilityAction(
				AccessibilityNodeInfoCompat.ACTION_SET_TEXT, text));
		assertEquals(CODE, document.text().toString());
		assertEquals(15, shown().size());
	}

	@Test
	public void backspaceAgainstItOpensAndErasesNothing() {
		show(CODE);
		tapNumber(1);
		caret(document.text().lineStart(6));
		key(KeyEvent.KEYCODE_DEL);
		assertEquals(CODE, document.text().toString());
		assertEquals(15, shown().size());
	}

	@Test
	public void enterAtTheEndOfItsLineOpensFirst() {
		show(CODE);
		tapNumber(1);
		caret(end(1));
		key(KeyEvent.KEYCODE_ENTER);
		assertEquals(16, shown().size());
		settle();
		tapNumber(1);
		assertEquals(List.of(0, 1, 7), shown().subList(0, 3));
	}

	@Test
	public void aJumpIntoItOpensAndItStaysOpen() {
		show(CODE);
		tapNumber(1);
		caret(end(4));
		assertFalse(view.isFolded(4));
		caret(0);
		settle();
		assertFalse(view.isFolded(4));
	}

	@Test
	public void undoInsideOpens() {
		show(CODE);
		document.replace(end(4), end(4), Text.of(" // a"));
		settle();
		tapNumber(1);
		document.undo();
		assertEquals(CODE, document.text().toString());
		assertFalse(view.isFolded(4));
	}

	@Test
	public void anErrorInsideOpensItAndKeepsItOpen() {
		show(CODE);
		tapNumber(1);
		marks.set(document.revision(), List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "a", null, 4)));
		view.marksChanged();
		assertFalse(view.isFolded(3));
		tapNumber(1);
		assertFalse(view.isFolded(3));
	}

	@Test
	public void codeThatIsBrokenElsewhereLeavesItFolded() {
		show(CODE);
		tapNumber(7);
		document.replace(end(0), end(0), Text.of("\nvec3 a = "));
		settle();
		assertTrue(view.isFolded(9));
		document.replace(end(5), end(5), Text.of("\n/* open"));
		settle();
		assertEquals(CODE.length() + 18, document.text().length());
	}

	@Test
	public void aBraceOfItGoneOpensIt() {
		show(CODE);
		tapNumber(1);
		document.replace(end(5) - 1, end(5), Text.EMPTY);
		assertFalse(view.isFolded(3));
	}

	@Test
	public void whatComesBehindItsEndOpensIt() {
		show(CODE);
		tapNumber(7);
		caret(end(12));
		document.replace(end(11), end(11) + 1, Text.EMPTY);
		assertFalse(view.isFolded(11));
	}

	@Test
	public void theKeyboardIsToldTheWholeText() {
		show(CODE);
		tapNumber(1);
		InputConnection keyboard = view.onCreateInputConnection(
				new EditorInfo());
		caret(document.text().lineStart(6));
		assertTrue(keyboard.getTextBeforeCursor(8, 0).toString()
				.endsWith("x;\n}\n"));
	}

	@Test
	public void aLineMovedBesideItOpensIt() {
		show(CODE);
		view.setOnLines(() -> {
		});
		tapNumber(1);
		caret(0);
		view.editLines(LineTools.Act.DOWN);
		assertEquals(15, shown().size());
	}

	// Against a plain text with the same edits, and plain sums of heights.
	@Test
	public void byChance() {
		for (int seed = 0; seed < 4; ++seed) {
			show(CODE + "\n" + CODE.replace("f(", "h(").replace("g(", "k(")
					.replace("main", "other"));
			if (seed % 2 > 0) {
				talkBack();
			}
			Random random = new Random(seed);
			int folded = 0;
			for (int step = 0; step < 1000; ++step) {
				String before = document.text().toString();
				int length = before.length();
				int head = document.selection().head();
				String at = seed + "/" + step;
				Set<String> hidden = hidden();
				switch (random.nextInt(9)) {
					case 0, 1, 2 -> {
						List<Integer> shown = shown();
						int line = shown.get(random.nextInt(shown.size()));
						view.scrollTo(0, 0);
						if (view.lineTop(line) < 750) {
							tapNumber(line);
						}
						assertEquals(at, before, document.text().toString());
					}
					case 3 -> caret(random.nextInt(length + 1));
					case 4 -> {
						int[] keys = {KeyEvent.KEYCODE_DPAD_LEFT,
								KeyEvent.KEYCODE_DPAD_RIGHT,
								KeyEvent.KEYCODE_DPAD_UP,
								KeyEvent.KEYCODE_DPAD_DOWN};
						for (int i = 0; i < 5; ++i) {
							key(keys[random.nextInt(4)]);
						}
						assertEquals(at, before, document.text().toString());
					}
					case 5 -> {
						// As a rename does, wherever it is.
						int from = random.nextInt(length + 1);
						int to = Math.min(length, from + random.nextInt(3));
						String put = new String[]{"a", " ", "1", "\n", "}",
								"{", "/// b\n", "float q() {\n\n}\n"}
								[random.nextInt(8)];
						document.replace(from, to, Text.of(put));
						assertTrue(at, document.text().toString().replaceAll(
								"[\\s*/]", "").contains(put.replaceAll(
								"[\\s*/]", "")));
					}
					case 6 -> {
						document.undo();
						document.redo();
						if (!document.canRedo() && document.canUndo()) {
							String now = document.text().toString();
							document.undo();
							document.redo();
							assertEquals(at, now, document.text().toString());
						}
					}
					case 7 -> {
						while (random.nextInt(3) > 0) {
							document.undo();
						}
					}
					default -> {
						int line = document.text().lineOf(head);
						boolean beside = head > 0 && view.isFolded(
								document.text().lineOf(head - 1));
						boolean page = view.docs().hiding(line) != null ||
								head > 0 && view.docs().hiding(document.text()
										.lineOf(head - 1)) != null;
						boolean caret = document.selection().isEmpty();
						key(KeyEvent.KEYCODE_DEL);
						if (beside) {
							assertEquals(at, before,
									document.text().toString());
						} else if (!page && caret && head > 0) {
							assertEquals(at, before.substring(0, head - 1) +
											before.substring(head),
									document.text().toString());
						}
					}
				}
				if (!document.text().toString().equals(before)) {
					assertTrue(at + " nothing folded changes unseen",
							hidden.containsAll(hidden()));
				}
				node().getText();
				check(at);
				if (random.nextInt(4) == 0) {
					settle();
					check(at + " read");
				}
				folded += document.text().lineCount() - shown().size();
				if (step % 50 == 0) {
					draw();
				}
			}
			assertTrue("something was folded", folded > 100);
		}
	}

	// What each folded function hides.
	private Set<String> hidden() {
		Set<String> hidden = new HashSet<>();
		for (int i = 1; i < document.text().lineCount(); ++i) {
			FunctionFolds.Fold fold = view.folds().hiding(i);
			if (fold != null) {
				hidden.add(document.text().substring(end(fold.from),
						end(fold.to)));
				i = fold.to;
			}
		}
		return hidden;
	}

	private void check(String at) {
		Text text = document.text();
		int line = text.lineOf(document.selection().head());
		assertTrue(at + " the caret shows", !view.isFolded(line) ||
				document.selection().head() == text.length());
		float top = view.textTop();
		for (int n = 0; n < text.lineCount(); ++n) {
			LineBlocks.Block page = view.docs().hiding(n);
			if (view.isFolded(n)) {
				assertEquals(at + " " + n, view.lineTop(n - 1),
						view.lineTop(n), .01f);
				continue;
			} else if (page != null && n > page.from()) {
				continue;
			}
			assertEquals(at + " top of " + n, top, view.lineTop(n), .6f);
			int height = page != null ? page.height() : view.getLineHeight();
			assertEquals(at + " line at " + n, n,
					view.lineAt(top + height / 2f));
			top += height;
		}
	}
}
