package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

public class ErrorBannerTest {
	private static final ProjectDiagnostic GLYPHS_ERROR =
			new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					"cannot construct this type", null, 24);
	private static final ProjectDiagnostic OTHER_ERROR =
			new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					"syntax error", null, 3);

	private static final class Up implements ErrorBanner.Bar {
		boolean up = true;

		@Override
		public void hide() {
			up = false;
		}
	}

	@Test
	public void aBuildOfAnotherFileThatReportsNothingTakesTheBarDown() {
		// The error is told, then the next file is opened and built: its
		// report holds no error. The bar must not wait for its timer.
		ErrorBanner banner = new ErrorBanner();
		Up bar = new Up();
		banner.show(GLYPHS_ERROR, bar);
		banner.reported(null);
		assertFalse(bar.up);
	}

	@Test
	public void aReportOfAnotherErrorTakesTheBarDown() {
		ErrorBanner banner = new ErrorBanner();
		Up bar = new Up();
		banner.show(GLYPHS_ERROR, bar);
		banner.reported(OTHER_ERROR);
		assertFalse(bar.up);
	}

	@Test
	public void theSameErrorAgainLeavesTheBarAsItIs() {
		// While a number is tuned every step is built again.
		ErrorBanner banner = new ErrorBanner();
		Up bar = new Up();
		banner.show(GLYPHS_ERROR, bar);
		banner.reported(GLYPHS_ERROR);
		assertTrue(bar.up);
	}

	@Test
	public void aNewBarTakesTheOneBeforeDown() {
		ErrorBanner banner = new ErrorBanner();
		Up first = new Up();
		Up second = new Up();
		banner.show(GLYPHS_ERROR, first);
		banner.show(OTHER_ERROR, second);
		assertFalse(first.up);
		assertTrue(second.up);
	}

	@Test
	public void aBarThatWasNotShownIsNotKeptAndTheOldOneIsGone() {
		ErrorBanner banner = new ErrorBanner();
		Up bar = new Up();
		banner.show(GLYPHS_ERROR, bar);
		banner.show(OTHER_ERROR, null);
		assertFalse(bar.up);
		banner.reported(null);
	}

	@Test
	public void hidingTwiceHidesOnce() {
		ErrorBanner banner = new ErrorBanner();
		int[] hidden = {0};
		banner.show(GLYPHS_ERROR, () -> hidden[0]++);
		banner.hide();
		banner.hide();
		assertEquals(1, hidden[0]);
	}
}
