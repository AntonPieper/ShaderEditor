package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// A jump in a file that was left scrolled sideways.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class JumpSidewaysTest {
	@Rule
	public final Screens screens = new Screens();

	private static final String TEXT = "float fbm(vec2 p) {\n" +
			"// " + "a long comment ".repeat(20) + "end\n";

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
}
