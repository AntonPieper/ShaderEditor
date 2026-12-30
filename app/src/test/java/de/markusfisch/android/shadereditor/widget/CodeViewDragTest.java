package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.app.Application;
import android.view.DragEvent;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Constructor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// A drag of text that ends without moving anything.
// The handles show while touched is the document's selection.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class CodeViewDragTest {
	@Rule
	public final Screens screens = new Screens();

	private Document document;
	private CodeView view;
	private Object localState;

	@Before
	public void screen() {
		ActivityController<AppCompatActivity> screen =
				screens.build(AppCompatActivity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		view = new CodeView(screen.setup().get());
		screen.get().setContentView(view);
		document = new Document(Text.of("float a;\nfloat b;\nfloat c;"));
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), null);
		view.measure(View.MeasureSpec.makeMeasureSpec(600,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(800,
						View.MeasureSpec.EXACTLY));
		view.layout(0, 0, 600, 800);
		document.select(0, 5);
		ReflectionHelpers.setField(view, "touched", document.selection());
	}

	@Test
	public void aDragLetGoOutsideLeavesTheSelection() {
		drag(DragEvent.ACTION_DRAG_ENTERED, 500, 300);
		drag(DragEvent.ACTION_DRAG_LOCATION, 500, 10);
		drag(DragEvent.ACTION_DRAG_EXITED, 0, 0);
		drag(DragEvent.ACTION_DRAG_ENTERED, 500, 300);
		drag(DragEvent.ACTION_DRAG_EXITED, 0, 0);
		drag(DragEvent.ACTION_DRAG_ENDED, 0, 0);

		assertSelected(0, 5);
	}

	@Test
	public void aDropWithNothingToInsertLeavesTheSelection() {
		drag(DragEvent.ACTION_DRAG_ENTERED, 500, 300);
		drag(DragEvent.ACTION_DRAG_LOCATION, 500, 10);
		drag(DragEvent.ACTION_DROP, 500, 10);
		drag(DragEvent.ACTION_DRAG_ENDED, 0, 0);

		assertSelected(0, 5);
	}

	@Test
	public void aDropOntoTheDraggedTextLeavesTheSelection() throws Exception {
		int length = document.text().length();
		document.select(0, length);
		ReflectionHelpers.setField(view, "touched", document.selection());
		Constructor<?> dragged = Class.forName(
				CodeView.class.getName() + "$TextDrag")
				.getDeclaredConstructor(Text.class, int.class, int.class);
		dragged.setAccessible(true);
		localState = dragged.newInstance(document.text(), 0, length);

		drag(DragEvent.ACTION_DRAG_ENTERED, 500, 10);
		drag(DragEvent.ACTION_DROP, 500, 10);
		drag(DragEvent.ACTION_DRAG_ENDED, 0, 0);

		assertSelected(0, length);
	}

	@Test
	public void aDragThatNeverEndedIsForgottenAtTheNext() {
		drag(DragEvent.ACTION_DRAG_ENTERED, 500, 300);
		drag(DragEvent.ACTION_DRAG_EXITED, 0, 0);
		document.select(9, 14);
		ReflectionHelpers.setField(view, "touched", document.selection());

		drag(DragEvent.ACTION_DRAG_STARTED, 0, 0);
		drag(DragEvent.ACTION_DRAG_ENTERED, 500, 300);
		drag(DragEvent.ACTION_DRAG_ENDED, 0, 0);

		assertSelected(9, 14);
	}

	private void assertSelected(int anchor, int head) {
		assertEquals(anchor, document.selection().anchor());
		assertEquals(head, document.selection().head());
		assertSame("handles", document.selection(),
				ReflectionHelpers.getField(view, "touched"));
	}

	private void drag(int action, float x, float y) {
		DragEvent event = Shadow.newInstanceOf(DragEvent.class);
		ReflectionHelpers.setField(event, "mAction", action);
		ReflectionHelpers.setField(event, "mX", x);
		ReflectionHelpers.setField(event, "mY", y);
		ReflectionHelpers.setField(event, "mLocalState", localState);
		view.onDragEvent(event);
	}
}
