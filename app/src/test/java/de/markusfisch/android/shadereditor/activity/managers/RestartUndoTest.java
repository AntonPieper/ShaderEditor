package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;

import java.time.Duration;

// Restart of a shader that keeps a picture (keep=yes) offers its Undo.
@RunWith(RobolectricTestRunner.class)
public class RestartUndoTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void restartSaysSoAndUndoTakesItBack() {
		restart();
		assertEquals("Started again", message());
		assertTrue(world.undo().restarts());
		world.library().onRestarted(true);
		world.work();
		action().performClick();
		assertEquals(1, world.view.undone);
		world.work();
		assertFalse(world.undo().restarts());
	}

	@Test
	public void theUndoOutlivesATurn() {
		restart();
		world.turn();
		world.work();
		assertEquals("Started again", message());
		assertTrue(world.undo().restarts());
		action().performClick();
		assertEquals(1, world.view.undone);
	}

	// A tap before the message of the one before is there.
	@Test
	public void aDoubleTapIsOneRestart() {
		world.start("Pond/main.frag");
		assertFalse(world.undo().restarts());
		assertTrue(world.undo().restarts());
		world.library().onRestarted(false);
		assertFalse(world.undo().restarts());
	}

	@Test
	public void anotherShaderTakesTheUndoAway() {
		restart();
		world.open("Sea/main.frag");
		world.work();
		assertFalse(world.undo().restarts());
	}

	@Test
	public void aRestartThatIsHeldSaysWhatIsLostAndCanBeMade() {
		held();
		assertEquals("Not started again: the picture cannot be read and " +
				"would be lost", message());
		action().performClick();
		assertEquals(1, world.view.restarted);
		assertEquals(0, world.view.undone);
	}

	// Made anyway, it leaves the Undo to the one before.
	@Test
	public void theUndoBeforeStandsOverOneThatIsHeld() {
		restart();
		assertTrue(world.undo().restarts());
		world.library().onRestartHeld();
		world.work();
		assertTrue(world.undo().restarts());
		world.library().onRestarted(true);
		world.work();
		action().performClick();
		assertEquals(1, world.view.undone);
	}

	// Nothing was started again, and nothing is to be undone.
	@Test
	public void aTurnDoesNotMakeAStartOfOneThatIsHeld() {
		held();
		world.turn();
		world.work();
		assertNull(world.activity().findViewById(
				com.google.android.material.R.id.snackbar_text));
	}

	// Its button would start the other one.
	@Test
	public void anotherShaderTakesOneThatIsHeldAway() {
		held();
		Snackbar said = StateWorld.field(world.undo(), "said");
		assertTrue(said.isShownOrQueued());
		world.open("Sea/main.frag");
		world.work();
		assertFalse(said.isShownOrQueued());
	}

	// The held message takes the place of "Started again · Undo"; after it,
	// that Undo stands again.
	@Test
	public void theUndoBeforeStandsAgainOnceTheHeldMessageEnds() {
		restart();
		assertTrue(world.undo().restarts());
		world.library().onRestartHeld();
		world.work();
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(11));
		world.work();
		assertEquals("Started again", message());
		action().performClick();
		assertEquals(1, world.view.undone);
	}

	// Nothing of the other one runs, and the one that does is not to be
	// started by a button that was said of it while another is in front.
	@Test
	public void restartAnywayDoesNothingForAnotherShader() throws Exception {
		world.write("Bad/main.frag", "#include \"missing.glsl\"\n" +
				"void main() {}\n");
		held();
		Snackbar said = StateWorld.field(world.undo(), "said");
		world.open("Bad/main.frag");
		said.getView().findViewById(
				com.google.android.material.R.id.snackbar_action)
				.performClick();
		assertEquals(0, world.view.restarted);
	}

	// The word of it comes when another one runs already.
	@Test
	public void oneThatIsHeldLateSaysNothingOfAnotherShader() {
		world.start("Pond/main.frag");
		assertFalse(world.undo().restarts());
		world.open("Sea/main.frag");
		world.library().onRestartHeld();
		world.work();
		assertNull(StateWorld.field(world.undo(), "said"));
	}

	private void held() {
		world.start("Pond/main.frag");
		assertFalse(world.undo().restarts());
		world.library().onRestartHeld();
		world.work();
	}

	private void restart() {
		world.start("Pond/main.frag");
		assertFalse(world.undo().restarts());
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
