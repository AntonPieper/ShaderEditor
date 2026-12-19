package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.project.ProjectPath;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;

public class PassesSheetStateTest {
	// A build that failed before anything ran: nothing runs, and the
	// sheet says how many errors are why; warnings are no reason.
	@Test
	public void countsTheErrorsOfABuildThatRunsNothing() {
		PassesSheet.State state = PassesSheet.State.CLOSED.withProblems(
				List.of(new ProjectDiagnostic(Severity.ERROR, "a", null, 1),
						new ProjectDiagnostic(Severity.WARNING, "b", null, 2),
						new ProjectDiagnostic(Severity.ERROR, "c", null, 3)));

		assertFalse(state.runs());
		assertEquals(2, state.errors());
		assertEquals(0, PassesSheet.State.CLOSED.errors());
	}

	private static RunningPasses.Row row(String file, boolean output) {
		var path = ProjectPath.parse(file).value();
		return new RunningPasses.Row(path, RunningPasses.Kind.PASS, output,
				true, List.of(), List.of(), null, List.of(),
				new RunningPasses.SizeLine(path, 1, false, 1, 0, 0));
	}

	// A pass shown is grown, the output only once it is tapped, and
	// only the one row.
	@Test
	public void theOutputGrowsWhenItIsTapped() {
		var bright = row("bright.frag", false);
		var main = row("main.frag", true);
		var state = PassesSheet.State.CLOSED
				.withPasses(new RunningPasses(List.of(bright, main)));

		assertFalse(state.grown(bright));
		assertFalse(state.grown(main));
		assertTrue(state.withTapped(true).grown(main));
		assertFalse(state.withTapped(true).grown(bright));
		var shown = state.withShown(bright.file());
		assertTrue(shown.grown(bright));
		assertFalse(shown.withTapped(true).grown(main));
	}
}
