package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

/**
 * The bar that tells the error of the last report: it stands for that
 * error, not for a time. A report that does not hold the error any more,
 * as the build of another file does, takes the bar down at once, so it
 * is never over a file it is not about.
 */
public final class ErrorBanner {
	/** What is shown. */
	public interface Bar {
		void hide();
	}

	@Nullable
	private Bar bar;
	@Nullable
	private ProjectDiagnostic about;

	/** bar tells error; the one before it is gone. */
	public void show(@NonNull ProjectDiagnostic error, @Nullable Bar bar) {
		hide();
		if (bar != null) {
			this.bar = bar;
			about = error;
		}
	}

	/**
	 * A report was made, whose first error is error or none: the bar
	 * stays only for that error.
	 */
	public void reported(@Nullable ProjectDiagnostic error) {
		if (bar != null && !(about != null &&
				about.equals(error))) {
			hide();
		}
	}

	/** Nothing is reported. */
	public void hide() {
		Bar shown = bar;
		bar = null;
		about = null;
		if (shown != null) {
			shown.hide();
		}
	}
}
