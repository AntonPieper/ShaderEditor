package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

// Restart of a shader that keeps a picture (keep=yes) offers its Undo.
@RunWith(RobolectricTestRunner.class)
public class RestartUndoTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void restartSaysSoAndUndoTakesItBack() {
		restart();
		assertEquals("Started again", message());
		assertTrue(world.states().restarts());
		world.library().onRestarted(true);
		world.work();
		action().performClick();
		assertEquals(1, world.view.undone);
		world.work();
		assertFalse(world.states().restarts());
	}

	@Test
	public void theUndoOutlivesATurn() {
		restart();
		world.turn();
		world.work();
		assertEquals("Started again", message());
		assertTrue(world.states().restarts());
		action().performClick();
		assertEquals(1, world.view.undone);
	}

	// A tap before the message of the one before is there.
	@Test
	public void aDoubleTapIsOneRestart() {
		world.start("Pond/main.frag");
		assertFalse(world.states().restarts());
		assertTrue(world.states().restarts());
		world.library().onRestarted(false);
		assertFalse(world.states().restarts());
	}

	@Test
	public void anotherShaderTakesTheUndoAway() {
		restart();
		world.open("Sea/main.frag");
		world.work();
		assertFalse(world.states().restarts());
	}

	private void restart() {
		world.start("Pond/main.frag");
		assertFalse(world.states().restarts());
		world.library().onRestarted(true);
		world.work();
	}

	private String message() {
		return ((TextView) world.activity().findViewById(
				com.google.android.material.R.id.snackbar_text)).getText()
				.toString();
	}

	private View action() {
		return world.activity().findViewById(
				com.google.android.material.R.id.snackbar_action);
	}
}
