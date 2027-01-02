package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.view.accessibility.AccessibilityManager;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.TextEvents;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// A warning is read where an error is: in the row under its line.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WarningRowTest {
	private static final String UNSET = "float open_;\n" +
			"void main() { gl_FragColor = vec4(open_); }\n";
	// As the engine says it, whose button takes the end of the message.
	private static final Said TIM =
			Said.of(Said.Kind.MEANT_ZERO, "tim", "time");

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void theBarsLineAndTheMarkOpenItsRow() throws IOException {
		start(UNSET);
		report();
		settle();
		assertEquals(-1, marks().open());
		enableAccessibility();
		bar();
		assertEquals(0, marks().open());
		assertTrue(rowText().contains("write = 0.0"));
		// Where the jump landed, TalkBack says the warning too.
		String landed = said();
		assertTrue(landed, landed.startsWith("Line 1:"));
		assertTrue(landed, landed.contains("write = 0.0"));
		// The mark at its number closes and opens it.
		tapMark();
		assertEquals(-1, marks().open());
		tapMark();
		assertEquals(0, marks().open());
		// Elsewhere in the text, the state says it.
		code().getDocument().select(1, 1);
		String said = said();
		assertTrue(said, said.startsWith("Line 1 of 3, warning. "));
		assertTrue(said, said.contains("write = 0.0"));
	}

	// The report comes before what is read after the picture.
	@Test
	public void theRowStandsStillOverTheEarlyReport() throws IOException {
		start(UNSET);
		report();
		settle();
		bar();
		float below = secondLine();
		screen().onInfoLog(List.of());
		assertEquals(0, marks().open());
		assertEquals(below, secondLine(), 0);
		settle();
		assertEquals(0, marks().open());
		assertEquals(below, secondLine(), 0);
	}

	// Held over from its message alone, it would be English again.
	@Test
	public void aHeldOverWarningStaysGerman() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start("uniform float tim;\nvoid main() { gl_FragColor=vec4(tim); }\n");
		report(warns(TIM, 1));
		settle();
		code().openRow(0);
		String german = rowText();
		assertTrue(german, german.startsWith("Nichts liefert tim"));
		// The early report, which leaves the late warnings out.
		screen().onInfoLog(List.of());
		assertEquals(0, marks().open());
		assertEquals(german, rowText());
	}

	@Test
	public void theListSaysAWarningWithAFixInGerman() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start("uniform float tim;\nvoid main() { gl_FragColor=vec4(tim); }\n");
		report(warns(TIM, 1));
		settle();
		editor().showErrors();
		ShadowLooper.idleMainLooper();
		TextView message = ShadowDialog.getLatestDialog()
				.findViewById(R.id.error_message);
		assertEquals("Nichts liefert tim, deshalb ist es 0",
				message.getText().toString());
	}

	@Test
	public void theRowSaysAMissingSemicolonInGerman() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start("float a = 1.0\nfloat b;\nvoid main() { }\n");
		report(error("syntax error", 2), ProjectDiagnostic.missingSemicolon(
				ProjectPath.of("Grey/main.frag"), 1, "1.0"));
		assertTrue(rowText(), rowText().contains("fehlt ein ';'"));
	}

	@Test
	public void aCuredWarningDoesNotOpenByItselfWhenItIsBack()
			throws IOException {
		start("uniform float tim;\nvoid main() { gl_FragColor=vec4(tim); }\n");
		report(warns(TIM, 1));
		settle();
		bar();
		assertEquals(0, marks().open());
		code().applyFixOf(0, 0);
		// As the pause after the edit builds it.
		world.library().onEditPaused(code().getDocument().text().toString());
		world.work();
		for (int i = 0; i < 3; ++i) {
			report();
			settle();
			assertEquals(-1, marks().open());
		}
		report(warns(TIM, 1));
		settle();
		assertEquals(-1, marks().open());
	}

	@Test
	public void anErrorOffScreenForAMomentLeavesItOpen() throws IOException {
		start("uniform float tim;\n" + "\n".repeat(200) +
				"void main() { gl_FragColor=vec4(tim); }\n");
		report(warns(TIM, 1));
		settle();
		bar();
		report(error("syntax error", 200), warns(TIM, 1));
		report(warns(TIM, 1));
		settle();
		assertEquals(0, marks().open());
	}

	// The unset global's is read late, which a failed build does not.
	@Test
	public void aLateOneStaysOpenOverAFailedBuild() throws IOException {
		start("float open_;\n" + "\n".repeat(200) +
				"void main() { gl_FragColor=vec4(open_); }\n");
		report();
		settle();
		bar();
		report(error("syntax error", 200));
		screen().onShaderSettled(false);
		world.work();
		assertEquals(0, marks().open());
		report();
		assertEquals(0, marks().open());
		settle();
		assertEquals(0, marks().open());
	}

	@Test
	public void theMarkOfAMissingSemicolonOpensTheErrorsRow()
			throws IOException {
		start("float a = 1.0\nfloat b;\nvoid main() { }\n");
		report(error("syntax error", 2), ProjectDiagnostic.missingSemicolon(
				ProjectPath.of("Grey/main.frag"), 1, "1.0"));
		assertEquals(1, marks().open());
		code().openRow(0);
		assertEquals(1, marks().open());
		tapMark();
		assertEquals(-1, marks().open());
		tapMark();
		assertEquals(1, marks().open());
	}

	// By the button that says the line, the landing says the hint too.
	@Test
	public void theLandingOnAnErrorSaysItsHint() throws IOException {
		start("float a = 3 * 1.0;\nvoid main() { }\n");
		report(error("'*' : wrong operand types", 1),
				ProjectDiagnostic.wholeNumbers(ProjectPath.of("Grey/main.frag"),
						1, List.of("3"), List.of(11)));
		code().getDocument().select(0, 0);
		TextEvents.of(code());
		code().jumped();
		String landed = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(code(), "accessibility"),
				"landed");
		assertTrue(landed, landed.endsWith(
				"3 is a whole number here, write 3.0"));
	}

	@Test
	public void wholeNumbersAreWrittenAsFloatsInOneStep() throws IOException {
		String text = "/*\uD83D\uDE42*/ float a = 1.5 * 2 + 30 - 2;\nfloat b;\n" +
				"void main() { }\n";
		start(text);
		// The words of Android 16's driver, which fill the row alone.
		report(error("'*' : wrong operand types - no operation '*' exists that " +
				"takes a left-hand operand of type 'highp float' and a right " +
				"operand of type 'const int' (or there is no acceptable " +
				"conversion)", 1),
				ProjectDiagnostic.wholeNumbers(ProjectPath.of("Grey/main.frag"),
						1, List.of("2", "30", "2"), List.of(22, 26, 31)));
		assertEquals(0, marks().open());
		assertTrue(rowText(), rowText().startsWith("'*' : wrong operand"));
		assertTrue(rowText(), rowText().endsWith(
				"2, 30 are whole numbers here, write 2.0, 30.0"));
		// As the trees of the build place them.
		assertTrue(code().fixesOf(0).isEmpty());
		marks().placeHint(23);
		assertEquals("Write 2.0, 30.0",
				code().fixesOf(0).get(0).labels().get(0));
		code().applyFixOf(0, 0);
		assertEquals(text.replace("2 + 30 - 2", "2.0 + 30.0 - 2.0"),
				code().getDocument().text().toString());
		code().getDocument().undo();
		assertEquals(text, code().getDocument().text().toString());
	}

	@Test
	@Config(qualifiers = "de-w360dp-h640dp-xhdpi", fontScale = 2f)
	public void theButtonForManyNumbersIsWholeInLargeGerman()
			throws IOException {
		theButtonForManyNumbersIsWhole(".0 ergänzen");
	}

	@Test
	@Config(qualifiers = "ru-w360dp-h640dp-xhdpi", fontScale = 2f)
	public void theButtonForManyNumbersIsWholeInLargeRussian()
			throws IOException {
		theButtonForManyNumbersIsWhole("Добавить .0");
	}

	private void theButtonForManyNumbersIsWhole(String label)
			throws IOException {
		start("float a = max(iTime, 0) * 2 + 7 - 12;\nvoid main() { }\n");
		assertEquals(2f, code().getResources().getConfiguration().fontScale, 0);
		report(error("'max' : no matching overloaded function found", 1),
				ProjectDiagnostic.wholeNumbers(ProjectPath.of("Grey/main.frag"),
						1, List.of("0", "2", "7", "12"),
						List.of(21, 26, 30, 34)));
		marks().placeHint(21);
		// Laid out again, as with the trees of the build there.
		tapMark();
		tapMark();
		Object row = ReflectionHelpers.getField(code(), "row");
		List<?> fixes = ReflectionHelpers.getField(row, "fixes");
		assertEquals(1, fixes.size());
		assertEquals(label, ReflectionHelpers.getField(fixes.get(0), "label"));
		float start = ReflectionHelpers.getField(fixes.get(0), "start");
		assertTrue("starts at " + start, start >= 0);
		// TalkBack names the numbers.
		String spoken = code().fixesOf(0).get(0).spoken();
		assertTrue(spoken, spoken.contains("0.0, 2.0, 7.0, 12.0"));
	}

	// It may stand far above the error, and has no button there.
	@Test
	public void anOpenBraceHasItsOwnRow() throws IOException {
		start("void main() {\n\tfor (;;) {\n\t\tdiscard;\n}\n");
		report(error("syntax error", 4), ProjectDiagnostic.openBrace(
				ProjectPath.of("Grey/main.frag"), 2));
		assertEquals(3, marks().open());
		assertTrue(rowText(), rowText().contains("'{' is never closed"));
		assertTrue(code().fixesOf(3).isEmpty());
		code().openRow(1);
		assertEquals(1, marks().open());
		assertEquals("'{' is never closed", rowText());
	}

	// One who cannot see is told how to mend it, too.
	@Test
	public void theStateSaysTheHintBelowAnError() throws IOException {
		start("float a = 1.0\nfloat b;\nvoid main() { }\n");
		enableAccessibility();
		ProjectDiagnostic missing = ProjectDiagnostic.missingSemicolon(
				ProjectPath.of("Grey/main.frag"), 1, "1.0");
		report(error("syntax error", 2), missing, error("more", 2));
		caretAt(1);
		assertEquals("Line 2 of 4, error. syntax error\nmore\n" +
				"Line 1: ';' is missing after '1.0'", said());
		// Its own line says it once, as its warning.
		caretAt(0);
		assertEquals("Line 1 of 4, warning. ';' is missing after '1.0'",
				said());
		// Gone with the next build.
		report(error("syntax error", 2));
		caretAt(1);
		assertEquals("Line 2 of 4, error. syntax error", said());
	}

	@Test
	public void theStateSaysTheHintOfTheErrorsOwnLine() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start("float a = time * 3;\nvoid main() { }\n");
		enableAccessibility();
		report(error("wrong operand types", 1),
				ProjectDiagnostic.wholeNumbers(ProjectPath.of("Grey/main.frag"),
						1, List.of("3"), List.of(17)));
		caretAt(0);
		assertTrue(said(), said().endsWith("wrong operand types\n" +
				"3 ist hier eine ganze Zahl, schreibe 3.0"));
	}

	@Test
	public void theStateSaysAnOpenBraceAtBothLines() throws IOException {
		start("void main() {\n\tfor (;;) {\n\t\tdiscard;\n}\n");
		enableAccessibility();
		report(error("syntax error", 4), ProjectDiagnostic.openBrace(
				ProjectPath.of("Grey/main.frag"), 2));
		caretAt(3);
		assertEquals("Line 4 of 5, error. syntax error\n" +
				"Line 2: '{' is never closed", said());
		caretAt(1);
		assertEquals("Line 2 of 5, warning. '{' is never closed", said());
	}

	private void caretAt(int line) {
		int at = code().getDocument().text().lineStart(line);
		code().getDocument().select(at, at);
	}

	@Test
	public void theSecondWarningOfALineKeepsItsAdvice() throws IOException {
		start("uniform float tim, dat;\nvoid main() { }\n");
		report(warns(Said.of(Said.Kind.MEANT_ZERO, "dat", "date"), 1), warns(TIM, 1));
		code().openRow(0);
		assertTrue(rowText(), rowText().contains("did you mean time?"));
		assertEquals("Use date", code().fixesOf(0).get(0).labels().get(0));
	}

	// Without line numbers there is no mark to close it.
	@Test
	public void theBarsLineClosesItWhereNoMarkDoes() throws IOException {
		start(UNSET);
		code().setShowLineNumbers(false);
		report();
		settle();
		bar();
		bar();
		assertEquals(-1, marks().open());
		bar();
		assertEquals(0, marks().open());
		// From elsewhere it goes to the line first.
		int away = code().getDocument().text().lineStart(1);
		code().getDocument().select(away, away);
		bar();
		assertEquals(0, marks().open());
		assertEquals(0, code().getDocument().selection().head());
		// The list only opens.
		editor().onErrorChosen(ProjectPath.of("Grey/main.frag"), 1);
		assertEquals(0, marks().open());
	}

	@Test
	public void theBarsLineLeavesItOpenWhereAMarkCloses() throws IOException {
		start(UNSET);
		report();
		settle();
		bar();
		bar();
		assertEquals(0, marks().open());
	}

	private EditorFragment editor() {
		return StateWorld.field(world.activity(), "editorFragment");
	}

	@Test
	public void itsFixStandsInTheRow() throws IOException {
		start("uniform float tim;\nvoid main() { gl_FragColor = vec4(tim); }\n");
		report(warns(TIM, 1));
		bar();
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

	private static ProjectDiagnostic warns(Said said, int line) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				said, ProjectPath.of("Grey/main.frag"), line);
	}

	private static ProjectDiagnostic error(String message, int line) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, ProjectPath.of("Grey/main.frag"), line);
	}

	private void bar() {
		world.activity().findViewById(R.id.bar_state).performClick();
		world.work();
	}

	private float secondLine() {
		return ReflectionHelpers.callInstanceMethod(CodeView.class, code(),
				"lineTop", ReflectionHelpers.ClassParameter.from(int.class, 1));
	}

	private void enableAccessibility() {
		Shadows.shadowOf((AccessibilityManager) world.activity()
				.getSystemService(Context.ACCESSIBILITY_SERVICE))
				.setEnabled(true);
	}

	private String said() {
		return AccessibilityNodeInfoCompat.wrap(
				code().createAccessibilityNodeInfo())
				.getStateDescription().toString();
	}

	private void report(ProjectDiagnostic... said) {
		screen().onInfoLog(List.of(said));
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
