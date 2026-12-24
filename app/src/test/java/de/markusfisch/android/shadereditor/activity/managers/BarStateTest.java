package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.activity.managers.BarState.Kind;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;

public class BarStateTest {
	private static final ProjectDiagnostic ERROR = problem(Severity.ERROR, 19);
	private static final ProjectDiagnostic OTHER = problem(Severity.ERROR, 4);
	private static final ProjectDiagnostic WARNING =
			problem(Severity.WARNING, 7);

	@Test
	public void nothingIsSaidWhereAllIsWell() {
		assertEquals(BarState.NONE, of(null, false, false));
	}

	@Test
	public void aPageSaysOnlyWhatATapShows() {
		assertEquals(Kind.TEXT, of(true, true, true, ERROR).kind());
		assertEquals(Kind.PAGE, of(false, true, true, ERROR).kind());
	}

	@Test
	public void whatWaitsComesBeforeWhatTheLastRunFound() {
		assertEquals(Kind.WAITS, of(null, true, true, ERROR).kind());
	}

	@Test
	public void anErrorComesBeforeThePauseAndAWarningAfterIt() {
		assertEquals(Kind.FAILS, of(null, false, true, ERROR).kind());
		assertEquals(Kind.PAUSED, of(null, false, true, WARNING).kind());
		assertEquals(Kind.PAUSED, of(null, false, true).kind());
	}

	@Test
	public void warningsAreNotCountedAsErrors() {
		BarState state = of(null, false, false, WARNING, ERROR, WARNING);
		assertEquals(Kind.FAILS, state.kind());
		assertEquals(1, state.count());
		assertSame(ERROR, state.first());
		assertTrue(state.goesToLine());
		state = of(null, false, false, WARNING, ERROR, OTHER);
		assertEquals(2, state.count());
		assertFalse(state.goesToLine());
	}

	@Test
	public void onlyWarningsAreCounted() {
		BarState state = of(null, false, false, WARNING, WARNING);
		assertEquals(Kind.WARNS, state.kind());
		assertEquals(2, state.count());
		assertTrue(of(null, false, false, WARNING).goesToLine());
	}

	// Such as a program that does not link.
	@Test
	public void anErrorWithoutALineHasNoneToGoTo() {
		assertFalse(of(null, false, false, problem(Severity.ERROR, 0))
				.goesToLine());
	}

	private static BarState of(Boolean page, boolean waits, boolean paused,
			ProjectDiagnostic... problems) {
		return BarState.of(page, waits, paused, List.of(problems));
	}

	private static ProjectDiagnostic problem(Severity severity, int line) {
		return new ProjectDiagnostic(severity, "Wrong", null, line);
	}
}
