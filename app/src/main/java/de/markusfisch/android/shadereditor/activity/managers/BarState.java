package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

/**
 * What the shader needs, the one thing the bar and the row of tools say
 * beside its name: to be run, to go on, one of its lines looked at, or the
 * other side of a page. count is how many errors or warnings there are,
 * first the one a tap goes to when it is the only one.
 */
record BarState(@NonNull Kind kind, int count,
		@Nullable ProjectDiagnostic first, boolean elsewhere) {
	enum Kind {
		NONE,
		/** The page shows, its text is a tap away. */
		TEXT,
		/** The text of a page shows. */
		PAGE,
		/** The text was changed since it ran, or it is held back. */
		WAITS,
		PAUSED,
		FAILS,
		WARNS
	}

	static final BarState NONE = new BarState(Kind.NONE, 0, null, false);

	/**
	 * page is null for a file that has none, else whether it shows. A page
	 * runs nothing, so nothing else is said of it; what waits comes before
	 * what the last run found, which is not of the text there now.
	 */
	@NonNull
	static BarState of(@Nullable Boolean page, boolean waits, boolean paused,
			@NonNull List<ProjectDiagnostic> problems) {
		if (page != null) {
			return new BarState(page ? Kind.TEXT : Kind.PAGE, 0, null, false);
		} else if (waits) {
			return new BarState(Kind.WAITS, 0, null, false);
		}
		int errors = ProjectDiagnostic.errorCount(problems);
		if (errors == 0 && paused) {
			return new BarState(Kind.PAUSED, 0, null, false);
		} else if (problems.isEmpty()) {
			return NONE;
		}
		ProjectDiagnostic first = problems.get(0);
		for (ProjectDiagnostic problem : problems) {
			if (errors > 0 && problem.severity() ==
					ProjectDiagnostic.Severity.ERROR) {
				first = problem;
				break;
			}
		}
		return new BarState(errors > 0 ? Kind.FAILS : Kind.WARNS,
				errors > 0 ? errors : problems.size(), first,
				false);
	}

	/** This, with whether first is of another file than the one shown. */
	@NonNull
	BarState of(boolean elsewhere) {
		return new BarState(kind, count, first, elsewhere);
	}

	/** Whether a tap goes to the one line that is wrong. */
	boolean goesToLine() {
		return count == 1 && first != null && first.line() > 0;
	}
}
