package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.project.PassOutputs;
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

	// The chip says the lower of the limit and the running file's own, and
	// the menu offers nothing above that, which would do nothing.
	@Test
	public void theLimitIsNotAboveWhatTheRunningFileSays() {
		var r = row("main.frag", true);
		var state = PassesSheet.State.CLOSED.withPasses(new RunningPasses(
				List.of(new RunningPasses.Row(r.file(), r.kind(), true, true,
						r.reads(), r.pictures(), null, r.problems(),
						r.sizeLine(), 20, 1))));
		assertEquals(20, state.mostFrames());
		assertEquals(20, state.withLimit(60).mostFrames());
		assertEquals(15, state.withLimit(15).mostFrames());
		assertTrue(PassesSheet.offersLimit(0, 20));
		assertTrue(PassesSheet.offersLimit(15, 20));
		assertFalse(PassesSheet.offersLimit(30, 20));
		assertFalse(PassesSheet.offersLimit(15, 15));
		assertTrue(PassesSheet.offersLimit(60, 0));
	}

	// A running file that reads nothing but itself has no row to show,
	// unless it has several outputs: its row is how the others are seen.
	@Test
	public void aLoneFileWithSeveralOutputsIsListed() {
		var path = ProjectPath.parse("main.frag").value();
		var plain = row("main.frag", true);
		assertFalse(PassesSheet.lists(new RunningPasses(List.of(plain)),
				false));
		var several = new RunningPasses.Row(path, RunningPasses.Kind.PASS,
				true, true, plain.reads(), plain.pictures(), List.of(), null,
				plain.problems(), plain.sizeLine(), 0, 1,
				List.of(output("a", 0), output("b", 1)));
		assertTrue(PassesSheet.lists(new RunningPasses(List.of(several)),
				false));
	}

	// The row of a pass with several outputs stands for the one shown where
	// it is shown, and for the first elsewhere, as its facts are taken: a
	// location that is not read leaves the first.
	@Test
	public void theOutputChosenIsTheOneShownInTheRowShown() {
		var plain = row("move.frag", false);
		var move = new RunningPasses.Row(plain.file(), plain.kind(), false,
				true, plain.reads(), plain.pictures(), List.of(), null,
				plain.problems(), plain.sizeLine(), 0, 1,
				List.of(output("place", 0), output("speed", 1)));
		var state = PassesSheet.State.CLOSED
				.withPasses(new RunningPasses(List.of(move)));

		assertEquals(0, state.chosen(move));
		assertEquals(1, state.withShown(move.file(), 1).chosen(move));
		assertEquals(0, state.withShown(move.file(), 5).chosen(move));
		// Another pass shown: this row keeps its first.
		var other = ProjectPath.parse("main.frag").value();
		assertEquals(0, state.withShown(other, 1).chosen(move));
	}

	private static PassOutputs.Output output(String name, int location) {
		return new PassOutputs.Output(name, location, "vec4", false, false,
				1, null, null);
	}

	private static RunningPasses.Row row(String file, boolean output) {
		var path = ProjectPath.parse(file).value();
		return new RunningPasses.Row(path, RunningPasses.Kind.PASS, output,
				true, List.of(), List.of(), null, List.of(),
				new RunningPasses.SizeLine(path, 1, false, 1, 0, 0), 0, 1);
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

	private static PassesSheet.State restored(String pass) {
		return PassesSheet.State.CLOSED
				.withRestored(true, ProjectPath.parse(pass).value());
	}

	// A rotation: the pass is shown and the sheet open before any build.
	@Test
	public void aRestoredPassIsShownAndTheSheetOpenBeforeTheBuild() {
		var state = restored("blur.frag");

		assertTrue(state.open());
		assertEquals(ProjectPath.parse("blur.frag").value(), state.shown());
		assertTrue(state.restoring());
	}

	// The rows before the first build are empty: they do not drop it.
	@Test
	public void aRestoredPassWaitsForTheFirstRows() {
		var state = restored("blur.frag").heard(RunningPasses.NONE);

		assertEquals(ProjectPath.parse("blur.frag").value(), state.shown());
		assertTrue(state.restoring());
	}

	@Test
	public void aRestoredPassThatIsThereStaysShown() {
		var blur = row("blur.frag", false);
		var state = restored("blur.frag").heard(
				new RunningPasses(List.of(blur, row("main.frag", true))));

		assertEquals(blur.file(), state.shown());
		assertFalse(state.restoring());
		assertTrue(state.grown(blur));
	}

	@Test
	public void aRestoredPassThatIsGoneIsDropped() {
		var state = restored("blur.frag").heard(
				new RunningPasses(List.of(row("main.frag", true))));

		assertEquals(null, state.shown());
		assertFalse(state.restoring());
	}

	// A shader that does not build has no rows to wait for.
	@Test
	public void aRestoredPassOfABuildThatFailedIsDropped() {
		var state = restored("blur.frag").withProblemsHeard(
				List.of(new ProjectDiagnostic(Severity.ERROR, "a", null, 1)));

		assertEquals(null, state.shown());
		assertTrue(state.open());
	}

	// Showing another pass or the output ends the wait.
	@Test
	public void showingSomethingElseEndsTheWait() {
		var state = restored("blur.frag").withShown(null);

		assertFalse(state.restoring());
		assertEquals(null, state.heard(RunningPasses.NONE).shown());
	}

	// Without a restore a pass that is not drawn is dropped as before.
	@Test
	public void aPassShownThatDoesNotDrawIsDropped() {
		var state = PassesSheet.State.CLOSED
				.withShown(ProjectPath.parse("blur.frag").value())
				.heard(RunningPasses.NONE);

		assertEquals(null, state.shown());
	}

	// A database shader has no pass: the sheet alone comes back.
	@Test
	public void aRestoreWithoutAPassOnlyOpensTheSheet() {
		var state = PassesSheet.State.CLOSED.withRestored(true, null);

		assertTrue(state.open());
		assertFalse(state.restoring());
	}
}
