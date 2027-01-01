package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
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
import org.robolectric.annotation.Config;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.TextEvents;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// A text that comes in the place of all of another is told in words, not read
// out as if somebody had typed it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en")
public class WholeTextHeardTest {
	private static final String OLD = "float a;\nfloat b;\n";
	private static final String NEW = "float a;\nfloat c;\nfloat d;\n";

	@Rule
	public final Screens screens = new Screens();

	private Document document;
	private CodeView view;
	private TextEvents events;

	@Before
	public void screen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		document = new Document(Text.of(OLD));
		FrameLayout content = new FrameLayout(activity);
		view = new CodeView(activity);
		content.addView(view);
		activity.setContentView(content);
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET),
				new LineMarks(document));
		content.measure(View.MeasureSpec.makeMeasureSpec(600,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				800, View.MeasureSpec.EXACTLY));
		content.layout(0, 0, 600, 800);
		view.requestFocus();
		assertTrue(view.isFocused());
		events = TextEvents.of(view);
	}

	private void replaceAll(String text) {
		document.take(Text.of(text), false);
	}

	private void undoByKey() {
		view.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON |
				KeyEvent.META_CTRL_LEFT_ON));
	}

	@Test
	public void aReloadAndItsUndoAreToldInWords() {
		document.select(12, 12);
		events.passed = "";
		document.beginBatch();
		replaceAll(NEW);
		document.select(3, 3);
		document.endBatch();
		undoByKey();
		assertEquals(OLD, document.text().toString());
		assertEquals(List.of(), events.changes);
		assertEquals(List.of("4 lines replaces 3 lines",
				"Undone: 3 lines replaces 4 lines"), events.announced);
		assertEquals("", events.passed.trim());
	}

	@Test
	public void whatTheCallerTellsIsNotReadOutToo() {
		document.replace(0, 5, Text.of("vec2"));
		events.changes.clear();
		view.tell(R.string.a11y_undone, document::undo);
		assertEquals(List.of(), events.changes);
		assertEquals(List.of("Undone: float replaces vec2"),
				events.announced);
	}

	@Test
	public void anEditOfAPartIsHeardAsItIs() {
		document.replace(0, 5, Text.of("vec2"));
		assertEquals(List.of("float>vec2"), events.changes);
	}

	@Test
	public void whatOneTypesOverAllThatIsSelectedIsHeard() {
		document.select(0, OLD.length());
		view.onCreateInputConnection(new EditorInfo()).commitText("x", 1);
		assertEquals("x", document.text().toString());
		assertEquals(List.of(OLD + ">x"), events.changes);
	}

	// The service knows where the caret is without a word of what it passed.
	@Test
	public void theNextMoveAfterAnEditToldInWordsReadsItsPiece() {
		document.select(12, 12);
		document.beginBatch();
		document.take(Text.of("int i;\nint j;\n"), false);
		document.select(4, 4);
		document.endBatch();
		assertEquals("i", next(
				AccessibilityNodeInfo.MOVEMENT_GRANULARITY_CHARACTER));
		view.onCreateInputConnection(new EditorInfo()).commitText("xyz", 1);
		events.passed = "";
		view.tell(R.string.a11y_undone, document::undo);
		assertEquals("", events.passed.trim());
		assertEquals(";", next(
				AccessibilityNodeInfo.MOVEMENT_GRANULARITY_CHARACTER));
		replaceAll("a;\n<<<<<<< 1,1\nmine;\n=======\n>>>>>>> 1,1\nb;\nc;\n");
		document.select(25, 25);
		events.passed = "";
		view.hear(() -> document.replace(3, document.text().length() - 6,
				Text.of("mine;\n")));
		assertEquals("", events.passed.trim());
		assertEquals("b;\n", next(
				AccessibilityNodeInfo.MOVEMENT_GRANULARITY_LINE));
	}

	private String next(int unit) {
		events.passed = "";
		Bundle by = new Bundle();
		by.putInt(AccessibilityNodeInfo
				.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT, unit);
		assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo
				.ACTION_NEXT_AT_MOVEMENT_GRANULARITY, by));
		return events.passed;
	}

	@Test
	public void whatTheKeyboardWritesOverAllInABatchIsHeard() {
		InputConnection keyboard = view.onCreateInputConnection(
				new EditorInfo());
		keyboard.beginBatchEdit();
		keyboard.setSelection(0, OLD.length());
		keyboard.commitText("x", 1);
		keyboard.endBatchEdit();
		assertEquals(List.of(OLD + ">x"), events.changes);
	}

	@Test
	public void aReloadWhileAllIsSelectedIsToldInWords() {
		document.select(0, OLD.length());
		replaceAll(NEW);
		assertEquals(List.of(), events.changes);
		assertEquals(List.of("4 lines replaces 3 lines"), events.announced);
	}

	@Test
	public void aReloadThatItsBarSaysIsNotSaidTwice() {
		document.take(Text.of(NEW), true);
		assertEquals(List.of(), events.changes);
		assertEquals(List.of(), events.announced);
	}

	@Test
	public void theOnlyWordOfATextIsHeard() {
		replace(OLD.length(), "vec");
		events.changes.clear();
		replace(3, "vec2");
		assertEquals(List.of("vec>vec2"), events.changes);
	}

	private void replace(int to, String text) {
		document.replace(0, to, Text.of(text));
	}
}
