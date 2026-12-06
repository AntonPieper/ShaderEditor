package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ErrorsHeardTest {
	@Test
	public void saysTheNumberOnlyWhenItChanges() {
		ErrorsHeard errors = new ErrorsHeard();
		assertEquals(-1, errors.result(0, false));
		assertEquals(1, errors.result(1, false));
		// Another message, as the next key of a word makes.
		assertEquals(-1, errors.result(1, false));
		assertEquals(2, errors.result(2, false));
		assertEquals(0, errors.result(0, false));
		assertEquals(-1, errors.result(0, false));
	}

	@Test
	public void holdsANewNumberUntilTheLandingIsSaid() {
		ErrorsHeard errors = new ErrorsHeard();
		assertEquals(-1, errors.result(1, true));
		assertEquals(1, errors.held(true));
		assertEquals(-1, errors.held(true));
		assertEquals(-1, errors.result(1, false));
	}

	@Test
	public void dropsAHeldNumberWhenTheResultsGoBack() {
		ErrorsHeard errors = new ErrorsHeard();
		errors.result(1, false);
		errors.result(2, true);
		assertEquals(-1, errors.result(1, true));
		assertEquals(-1, errors.held(true));
	}

	@Test
	public void aHeldNumberNotShownIsSaidByTheNextResults() {
		ErrorsHeard errors = new ErrorsHeard();
		errors.result(1, true);
		assertEquals(-1, errors.held(false));
		assertEquals(1, errors.result(1, false));
	}

	@Test
	public void afterClearTheErrorsAreSaidAgain() {
		ErrorsHeard errors = new ErrorsHeard();
		errors.result(1, false);
		errors.clear();
		assertEquals(1, errors.result(1, false));
	}
}
