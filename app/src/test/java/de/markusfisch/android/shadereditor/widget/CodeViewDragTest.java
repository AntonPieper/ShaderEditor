package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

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

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// A drag of text that passes over the view and is let go elsewhere.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class CodeViewDragTest {
	@Rule
	public final Screens screens = new Screens();

	private Document document;
	private CodeView view;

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
	}

	@Test
	public void aDragLetGoOutsideLeavesTheSelection() {
		drag(DragEvent.ACTION_DRAG_ENTERED, 500, 300);
		drag(DragEvent.ACTION_DRAG_LOCATION, 500, 10);
		drag(DragEvent.ACTION_DRAG_EXITED, 0, 0);
		drag(DragEvent.ACTION_DRAG_ENTERED, 500, 300);
		drag(DragEvent.ACTION_DRAG_EXITED, 0, 0);
		drag(DragEvent.ACTION_DRAG_ENDED, 0, 0);

		assertEquals(0, document.selection().anchor());
		assertEquals(5, document.selection().head());
	}

	private void drag(int action, float x, float y) {
		DragEvent event = Shadow.newInstanceOf(DragEvent.class);
		ReflectionHelpers.setField(event, "mAction", action);
		ReflectionHelpers.setField(event, "mX", x);
		ReflectionHelpers.setField(event, "mY", y);
		view.onDragEvent(event);
	}
}
