package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.Screens;

// A launch that lands on the app's own task, as from an installer's Open.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class StartOverRunningTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<StartActivity> launch() {
		var start = screens.build(StartActivity.class,
				new Intent(Intent.ACTION_MAIN));
		shadowOf(start.get()).setIsTaskRoot(false);
		return start;
	}

	// Gone under its start window, it leaves the screen below hidden after
	// the next turn.
	@Test
	public void waitsForItsWindowWhereTheProcessWasGone() {
		var start = launch();

		start.setup();
		start.windowFocusChanged(false);
		assertFalse(start.get().isFinishing());

		start.windowFocusChanged(true);
		assertTrue(start.get().isFinishing());
		assertNull(shadowOf(start.get()).getNextStartedActivity());
	}

	@Test
	public void goesAtOnceOverALivingScreen() {
		screens.build(MainActivity.class).setup();

		var start = launch().create();

		assertTrue(start.get().isFinishing());
		assertNull(shadowOf(start.get()).getNextStartedActivity());
	}
}
