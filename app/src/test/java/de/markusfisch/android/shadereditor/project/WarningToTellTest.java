package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;

public class WarningToTellTest {
	private static final ProjectDiagnostic A = warning(8);
	private static final ProjectDiagnostic B = warning(9);

	@Test
	public void aMarkedNewWarningNeedsNoBar() {
		assertNull(ProjectDiagnostic.firstToTell(List.of(A), List.of(),
				w -> true));
	}

	@Test
	public void aKnownWarningGetsNoBarWhenItIsUnmarkedLater() {
		assertNull(ProjectDiagnostic.firstToTell(List.of(A), List.of(A),
				w -> false));
	}

	@Test
	public void aNewUnmarkedWarningGetsTheBar() {
		assertEquals(A, ProjectDiagnostic.firstToTell(List.of(A), List.of(),
				w -> false));
	}

	@Test
	public void ofTwoNewOnesTheFirstUnmarkedGetsIt() {
		assertEquals(B, ProjectDiagnostic.firstToTell(List.of(A, B),
				List.of(), w -> w.equals(A)));
	}

	@Test
	public void theReleaseOnlyMarksWholeNumbersWithoutHighp() {
		for (Said said : List.of(
				Said.of(Said.Kind.LONG_HIGHP, "frame", "main.frag"),
				Said.of(Said.Kind.NARROW_HIGHP, "h", ""))) {
			var warning = new ProjectDiagnostic(Severity.WARNING, said, null, 7);
			assertNull(ProjectDiagnostic.firstToTell(List.of(warning),
					List.of(), w -> w.isQuiet(false)));
			assertEquals(warning, ProjectDiagnostic.firstToTell(
					List.of(warning), List.of(), w -> w.isQuiet(true)));
			// Beside another one, that one has the bar.
			assertEquals(A, ProjectDiagnostic.firstToTell(
					List.of(warning, A), List.of(), w -> w.isQuiet(false)));
		}
	}

	private static ProjectDiagnostic warning(int line) {
		return new ProjectDiagnostic(Severity.WARNING, "w", null, line);
	}
}
