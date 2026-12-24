package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.util.TypedValue;
import android.view.View;
import android.widget.FrameLayout;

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

// The keyboard takes room from the code's foot, also after a turn, which
// puts the place into another view.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class KeyboardRoomTest {
	@Rule
	public final Screens screens = new Screens();

	private static final String LINE = "float a;\n";

	private final Document document = new Document(Text.of(LINE.repeat(400)));
	private AppCompatActivity activity;
	private CodeView view;

	@Before
	public void inPortrait() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		show();
		layout(600, 800);
	}

	private void show() {
		view = new CodeView(activity);
		view.setFocusableInTouchMode(true);
		FrameLayout content = new FrameLayout(activity);
		content.addView(view);
		activity.setContentView(content);
		view.setDocument(document,
				new LineStyles(document, GlslSyntax.INSTANCE, 5_000), null);
		assertTrue(view.requestFocus());
	}

	private void layout(int width, int height) {
		view.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.EXACTLY));
		view.layout(0, 0, width, height);
	}

	private void turn(int width, int height) {
		int[] left = view.scroll();
		show();
		view.restoreScroll(left);
		layout(width, height);
	}

	private void caretAtTheFoot() {
		int line = 800 / view.getLineHeight() - 2;
		document.select(line * LINE.length(), line * LINE.length());
		assertEquals(0, view.getScrollY());
	}

	private void assertCaretInSight() {
		int scrollY = view.getScrollY();
		view.bringCaretIntoView();
		assertEquals(view.getScrollY(), scrollY);
	}

	@Test
	public void aCaretInSightStaysInSight() {
		caretAtTheFoot();
		layout(600, 400);
		assertCaretInSight();
	}

	@Test
	public void aPlaceAwayFromTheCaretStays() {
		view.scrollTo(0, 3000);
		layout(600, 400);
		assertEquals(3000, view.getScrollY());
	}

	@Test
	public void afterATurnTheCaretSeenBeforeIsInSightAgain() {
		caretAtTheFoot();
		turn(1200, 500);
		turn(1200, 500);
		assertEquals("without the keyboard the place stays",
				0, view.getScrollY());
		layout(1200, 200);
		assertCaretInSight();
	}

	// As a change of the font scale does.
	@Test
	public void aPlaceStaysAtItsLineInALargerText() {
		view.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f);
		layout(600, 400);
		view.scrollTo(0, 100 * view.getLineHeight());
		int[] left = view.scroll();
		show();
		view.setTextSize(TypedValue.COMPLEX_UNIT_PX, 60f);
		view.restoreScroll(left);
		layout(600, 400);
		assertEquals(100 * view.getLineHeight(), view.getScrollY());
	}

	@Test
	public void afterATurnAPlaceAwayFromTheCaretStays() {
		view.scrollTo(0, 3000);
		turn(1200, 500);
		layout(1200, 200);
		assertEquals(3000, view.getScrollY());
	}
}
