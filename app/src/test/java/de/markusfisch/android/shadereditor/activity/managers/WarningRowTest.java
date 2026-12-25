package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// A warning is read where an error is: in the row under its line.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WarningRowTest {
	private static final String UNSET = "float open_;\n" +
			"void main() { gl_FragColor = vec4(open_); }\n";

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void theBarsLineAndTheMarkOpenItsRow() throws IOException {
		start(UNSET);
		report();
		settle();
		assertEquals(-1, marks().open());
		world.activity().findViewById(R.id.bar_state).performClick();
		world.work();
		assertEquals(0, marks().open());
		assertTrue(rowText().contains("write = 0.0"));
		// The mark at its number closes and opens it.
		tapMark();
		assertEquals(-1, marks().open());
		tapMark();
		assertEquals(0, marks().open());
		// The next build tells it in two parts; the row stays.
		report();
		settle();
		assertEquals(0, marks().open());
		AccessibilityNodeInfo node = code().createAccessibilityNodeInfo();
		String said = AccessibilityNodeInfoCompat.wrap(node)
				.getStateDescription().toString();
		assertTrue(said, said.startsWith("Line 1 of 3, warning. "));
		assertTrue(said, said.contains("write = 0.0"));
	}

	@Test
	public void itsFixStandsInTheRow() throws IOException {
		start("uniform float tim;\nvoid main() { gl_FragColor = vec4(tim); }\n");
		screen().onInfoLog(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING,
				"Nothing provides tim, so it reads zero; did you mean time?",
				ProjectPath.of("Grey/main.frag"), 1)));
		world.work();
		world.activity().findViewById(R.id.bar_state).performClick();
		world.work();
		assertEquals(1, code().fixesOf(0).size());
		assertTrue(rowText(), !rowText().contains("did you mean"));
		code().applyFixOf(0, 0);
		assertTrue(code().getDocument().text().toString()
				.startsWith("uniform float time;"));
	}

	private void start(String main) throws IOException {
		world.write("Grey/main.frag", main);
		world.start("Grey/main.frag");
		ReflectionHelpers.setField(world.library(), "firstPicture", false);
	}

	private ShaderViewManager.Listener screen() {
		return StateWorld.field(manager(), "listener");
	}

	private ShaderViewManager manager() {
		return StateWorld.field(world.activity(), "shaderViewManager");
	}

	private void report() {
		screen().onInfoLog(List.of());
		ShadowLooper.idleMainLooper();
	}

	private void settle() {
		ShaderView view = StateWorld.field(manager(), "shaderView");
		ReflectionHelpers.setField(manager(), "settledRequest",
				view.getEngine().requested());
		screen().onShaderSettled(true);
		world.work();
	}

	private CodeView code() {
		return find(world.activity().getWindow().getDecorView());
	}

	private LineMarks marks() {
		return ReflectionHelpers.getField(code(), "marks");
	}

	private String rowText() {
		Object row = ReflectionHelpers.getField(code(), "row");
		return String.join(" ",
				(String[]) ReflectionHelpers.getField(row, "text"));
	}

	private void tapMark() {
		CodeView code = code();
		float y = code.getPaddingTop() + 10;
		long now = SystemClock.uptimeMillis();
		code.dispatchTouchEvent(MotionEvent.obtain(now, now,
				MotionEvent.ACTION_DOWN, 10, y, 0));
		code.dispatchTouchEvent(MotionEvent.obtain(now, now + 10,
				MotionEvent.ACTION_UP, 10, y, 0));
		ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS);
		world.work();
	}

	private static CodeView find(View view) {
		if (view instanceof CodeView code) {
			return code;
		}
		for (int i = 0; view instanceof ViewGroup g &&
				i < g.getChildCount(); ++i) {
			CodeView found = find(g.getChildAt(i));
			if (found != null) {
				return found;
			}
		}
		return null;
	}
}
