package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.WindowInsetsCompat;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// Whatever comes between two letters, in any order, the view goes no further
// than the caret's line, with the row under it, needs to be seen.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class TypingStaysTest {
	private static final int HEIGHT = 800;
	private static final int KEYBOARD = 300;
	private static final int TOP = 40;

	private enum Step {
		TYPE, FAILS, WORKS, KEYBOARD_COMES, KEYBOARD_GOES, LOWER, HIGHER
	}

	@Rule
	public final Screens screens = new Screens();

	private FrameLayout content;
	private Document document;
	private LineMarks marks;
	private CodeView view;
	private InputConnection keyboard;
	private int height;

	@Test
	public void aTextThatFitsNeverMoves() {
		everyOrder(5, 2, true);
	}

	@Test
	public void aLongTextMovesOnlyAsFarAsTheCaretsLineNeeds() {
		everyOrder(200, 4, false);
	}

	private void everyOrder(int lines, int at, boolean fits) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		List<List<Step>> orders = new ArrayList<>();
		orders(new ArrayList<>(), orders);
		for (List<Step> order : orders) {
			open(activity, lines, at);
			for (Step step : order) {
				int before = view.getScrollY();
				go(step);
				String what = step + " of " + order;
				int now = view.getScrollY();
				float top = view.lineTop(at) - now;
				assertTrue(what + ": " + top, top >= TOP);
				if (fits || now == before) {
					assertEquals(what, before, now);
				} else {
					// Down until the line, or its row, stands at the edge.
					assertTrue(what, now > before);
					assertTrue(what + ": " + top,
							top > (height - KEYBOARD) / 2f);
				}
			}
		}
	}

	// Each step once, and a letter behind each.
	private static void orders(List<Step> order, List<List<Step>> all) {
		if (order.size() == 2 * (Step.values().length - 1)) {
			all.add(order);
			return;
		}
		for (Step step : Step.values()) {
			if (step != Step.TYPE && !order.contains(step)) {
				List<Step> next = new ArrayList<>(order);
				next.add(step);
				next.add(Step.TYPE);
				orders(next, all);
			}
		}
	}

	private void open(AppCompatActivity activity, int lines, int at) {
		content = new FrameLayout(activity);
		view = new CodeView(activity);
		content.addView(view);
		activity.setContentView(content);
		document = new Document(Text.of("float a;\n".repeat(lines)));
		marks = new LineMarks(document);
		view.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), marks);
		insets(0);
		layout(HEIGHT);
		view.requestFocus();
		int caret = document.text().lineStart(at);
		document.select(caret, caret);
		keyboard = view.onCreateInputConnection(new EditorInfo());
	}

	private void go(Step step) {
		switch (step) {
			case TYPE -> keyboard.commitText("b", 1);
			case FAILS -> tell(List.of(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR, "'b' : syntax error",
					null, document.text().lineOf(
					document.selection().head()) + 1)));
			case WORKS -> tell(List.of());
			case KEYBOARD_COMES -> insets(KEYBOARD);
			case KEYBOARD_GOES -> insets(0);
			case LOWER -> layout(HEIGHT - KEYBOARD / 2);
			case HIGHER -> layout(HEIGHT);
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private void tell(List<ProjectDiagnostic> found) {
		marks.set(document.revision(), found);
		view.marksChanged();
	}

	private void insets(int bottom) {
		view.onApplyWindowInsets(new WindowInsetsCompat.Builder()
				.setInsets(WindowInsetsCompat.Type.systemBars(),
						Insets.of(0, TOP, 0, 0))
				.setInsets(WindowInsetsCompat.Type.ime(),
						Insets.of(0, 0, 0, bottom))
				.build().toWindowInsets());
	}

	private void layout(int height) {
		this.height = height;
		content.measure(View.MeasureSpec.makeMeasureSpec(600,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.EXACTLY));
		content.layout(0, 0, 600, height);
	}
}
