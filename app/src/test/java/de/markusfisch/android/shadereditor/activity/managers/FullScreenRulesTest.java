package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.pm.ActivityInfo;

import androidx.core.graphics.Insets;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.HostDirective;

public class FullScreenRulesTest {
	@Test
	public void itIsOfferedOnlyOverAPictureOfSomethingOpen() {
		assertTrue(FullScreenRules.offered(true, false));
		// A text with nothing running behind it, or a screen of its own.
		assertFalse(FullScreenRules.offered(false, false));
		assertFalse(FullScreenRules.offered(true, true));
	}

	@Test
	public void portraitIsUprightAndLandscapeEitherSide() {
		assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
				FullScreenRules.requested(
						HostDirective.Orientation.PORTRAIT));
		assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE,
				FullScreenRules.requested(
						HostDirective.Orientation.LANDSCAPE));
		assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
				FullScreenRules.requested(null));
	}

	// The status bar's place can be tapped either way; only buttons make
	// the navigation bar so, at the bottom or at a side.
	@Test
	public void navigationIsByGesturesWhereNothingOfItCanBeTapped() {
		assertTrue(FullScreenRules.byGestures(Insets.of(0, 36, 0, 0)));
		assertFalse(FullScreenRules.byGestures(Insets.of(0, 36, 0, 96)));
		assertFalse(FullScreenRules.byGestures(Insets.of(96, 36, 0, 0)));
		assertFalse(FullScreenRules.byGestures(Insets.of(0, 36, 96, 0)));
	}

	@Test
	public void theBarStandsAtTheStartUntilATouchUntilItWasCalled() {
		var bar = entered(false);
		assertTrue(bar.isShown());
		assertTrue(bar.hasHint());

		tap(bar);
		assertFalse(bar.isShown());
		// Again at the next entry, as long as it was never called.
		bar.enter(false);
		assertTrue(bar.isShown() && bar.hasHint());

		bar.enter(true);
		assertFalse(bar.isShown());
		assertFalse(bar.hasHint());
	}

	@Test
	public void backCallsItFirstAndLeavesWhereItIsThere() {
		var bar = entered(true);
		assertTrue(bar.call());
		assertTrue(bar.isShown());
		assertFalse(bar.hasHint());
		assertFalse(bar.call());

		// At the start it is there already: nothing is called.
		assertFalse(entered(false).call());
	}

	@Test
	public void aTouchOnThePictureTakesItAtOnce() {
		var bar = entered(true);
		bar.call();
		bar.touchDown(false);
		assertFalse(bar.isShown());
	}

	@Test
	public void aStrokeAndroidTakesLeavesItSoThatBackLeaves() {
		var bar = entered(true);
		bar.call();
		// A side stroke: the finger lands, Android lifts it, then Back.
		bar.touchDown(true);
		assertTrue(bar.isShown());
		assertFalse(bar.call());

		// A finger that comes up there was the shader's: the bar goes.
		bar.touchDown(true);
		bar.touchUp();
		assertFalse(bar.isShown());
	}

	@Test
	public void aFurtherFingerAwayFromTheEdgeCounts() {
		var bar = entered(true);
		bar.call();
		// A thumb rests at the side, another finger taps the middle.
		bar.touchDown(true);
		assertTrue(bar.touchDown(false));
		assertFalse(bar.isShown());
		assertFalse(bar.touchUp());
	}

	@Test
	public void aTouchSaysWhetherTheBarChanged() {
		var bar = entered(true);
		assertFalse(bar.touchDown(false));
		bar.call();
		assertFalse(bar.touchDown(true));
		assertTrue(bar.touchUp());
		// An error holds it: only the hint can still go.
		bar = entered(false);
		bar.setErrors(1);
		assertTrue(bar.touchDown(false));
		assertFalse(bar.touchDown(false));
	}

	@Test
	public void anErrorHoldsItUntilItIsCured() {
		var bar = entered(true);
		bar.setErrors(1);
		assertTrue(bar.isShown());
		tap(bar);
		assertTrue(bar.isShown());
		// With it there, one Back leaves.
		assertFalse(bar.call());

		bar.setErrors(0);
		assertFalse(bar.isShown());
	}

	@Test
	public void whatWasCalledStaysWhenAnErrorOverItIsCured() {
		var bar = entered(true);
		bar.call();
		bar.setErrors(2);
		bar.setErrors(0);
		assertTrue(bar.isShown());
	}

	@Test
	public void anErrorAtTheStartIsThereBesideTheHint() {
		var bar = new FullScreenRules.Bar();
		bar.setErrors(1);
		bar.enter(false);
		assertTrue(bar.hasHint());
		tap(bar);
		assertFalse(bar.hasHint());
		assertTrue(bar.isShown());
	}

	@Test
	public void itStandsAsideForTheControlsAndIsBackAfterThem() {
		var bar = entered(false);
		bar.setAside(true);
		assertFalse(bar.isShown());
		assertFalse(bar.hasHint());
		// An error comes all the same.
		bar.setErrors(1);
		assertTrue(bar.isShown());
		bar.setErrors(0);
		bar.setAside(false);
		assertTrue(bar.isShown());
		assertTrue(bar.hasHint());

		// Not after a touch on the picture, as ever.
		bar.setAside(true);
		tap(bar);
		bar.setAside(false);
		assertFalse(bar.isShown());
	}

	private static FullScreenRules.Bar entered(boolean learned) {
		var bar = new FullScreenRules.Bar();
		bar.enter(learned);
		return bar;
	}

	private static void tap(FullScreenRules.Bar bar) {
		bar.touchDown(false);
		bar.touchUp();
	}
}
