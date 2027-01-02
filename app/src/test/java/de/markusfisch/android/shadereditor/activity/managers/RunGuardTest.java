package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

public class RunGuardTest {
	private static class Kept implements RunGuard.Store {
		String pending = "";
		String held = "";

		@NonNull
		@Override
		public String pending() {
			return pending;
		}

		@Override
		public void setPending(@NonNull String file) {
			pending = file;
		}

		@NonNull
		@Override
		public String held() {
			return held;
		}

		@Override
		public void setHeld(@NonNull String file) {
			held = file;
		}
	}

	private final Kept kept = new Kept();

	// Adjust builds what runs, so a held file has none until Run.
	@Test
	public void thePanelOfAHeldFileStartsNothing() {
		inFront().running("lib", "Bad.frag");
		RunGuard guard = new RunGuard(kept);
		ProjectPath path = ProjectPath.of("Bad.frag");
		Control speed = new Control(path, 1, 2, Control.TIME, "Speed",
				Control.Kind.SPEED, 0, 2, List.of(), Control.Value.of(1), null, null);
		List<String> builds = new ArrayList<>();
		Adjusting.Host host = new Adjusting.Host() {
			@Override
			public void build(@NonNull Map<Control.Key, Control.Value> values,
					boolean open) {
				builds.add(open ? "uniforms" : "text");
			}

			@Override
			public boolean set(@NonNull Control.Key key,
					@NonNull Control.Value value) {
				return true;
			}

			@Override
			public void setSpeed(float speed) {
			}

			@Override
			public void keep(@NonNull Adjusting.Shader shader,
					@NonNull List<Control> controls,
					@NonNull Map<Control.Key, Control.Value> values,
					@NonNull Runnable refused) {
			}
		};
		var shader = new Adjusting.Shader("lib", path);

		Adjusting panel = new Adjusting(host).runs(shader,
				guard.offered("lib", "Bad.frag", List.of(speed)), Map.of());
		panel.open();

		assertEquals(List.of(), panel.controls());
		assertEquals(List.of(), builds);
		// Run releases it, and its build offers them.
		guard.release();
		panel = panel.runs(shader,
				guard.offered("lib", "Bad.frag", List.of(speed)), Map.of());
		panel.open();
		assertEquals(List.of("uniforms"), builds);
	}

	@NonNull
	private RunGuard inFront() {
		RunGuard guard = new RunGuard(kept);
		guard.setDraws(true);
		return guard;
	}

	// The app ended between handing a file to the engine and its
	// first frame: the next start holds that file, and no other.
	@Test
	public void aFileTheAppEndedOnIsHeldAtTheNextStart() {
		inFront().running("lib", "Bad.frag");

		RunGuard next = new RunGuard(kept);

		assertTrue(next.holds("lib", "Bad.frag"));
		assertFalse(next.holds("lib", "Good.frag"));
		assertFalse(next.holds("other", "Bad.frag"));
		assertEquals("", kept.pending);
	}

	// A file that failed to build draws nothing, so it cannot have ended
	// the app: it is not held at the next start. Run again, it is pending
	// again, as it never drew.
	@Test
	public void aFileThatFailedToBuildIsNotHeld() {
		RunGuard guard = inFront();
		guard.running("lib", "Bad.frag");
		guard.none();

		assertEquals("", kept.pending);
		assertFalse(new RunGuard(kept).holds("lib", "Bad.frag"));

		guard.running("lib", "Bad.frag");
		assertEquals("lib\nBad.frag", kept.pending);
	}

	// A file that failed to build and is then edited into one that hangs
	// before its first frame: the app ends on the second build, and the
	// next start holds the file.
	@Test
	public void aFileThatFailedThenHangsIsHeld() {
		RunGuard guard = inFront();
		guard.running("lib", "Bad.frag");
		guard.none();
		guard.running("lib", "Bad.frag");

		assertTrue(new RunGuard(kept).holds("lib", "Bad.frag"));
	}

	// A file that drew a frame is not pending anymore.
	@Test
	public void aFileThatRanIsNotHeld() {
		RunGuard guard = inFront();
		guard.running("lib", "Fine.frag");
		guard.ran();

		assertFalse(new RunGuard(kept).holds("lib", "Fine.frag"));
	}

	// A file that drew a frame is handed to the engine again, as on
	// every edit: the app ended after that, as by an update, ended on
	// no file that was starting.
	@Test
	public void aFileThatDrewIsNotPendingAgainInThatRun() {
		RunGuard guard = inFront();
		guard.running("lib", "Fine.frag");
		guard.ran();
		guard.running("lib", "Fine.frag");

		assertEquals("", kept.pending);
		assertFalse(new RunGuard(kept).holds("lib", "Fine.frag"));
	}

	// Left before its first frame, a file draws nothing: the app ended
	// then ended on nothing. Back, the engine goes on with it.
	@Test
	public void aFilePausedBeforeItsFirstFrameIsPendingAgainOnResume() {
		RunGuard guard = inFront();
		guard.running("lib", "New.frag");
		guard.setDraws(false);
		assertEquals("", kept.pending);
		guard.setDraws(true);

		assertTrue(new RunGuard(kept).holds("lib", "New.frag"));
	}

	@Test
	public void aFileThatDrewIsNotPendingOnResume() {
		RunGuard guard = inFront();
		guard.running("lib", "Fine.frag");
		guard.ran();
		guard.setDraws(false);
		guard.setDraws(true);

		assertEquals("", kept.pending);
	}

	@Test
	public void aFileChosenWhilePausedIsPendingOnResume() {
		RunGuard guard = new RunGuard(kept);
		guard.running("lib", "New.frag");
		assertEquals("", kept.pending);
		guard.setDraws(true);

		assertEquals("lib\nNew.frag", kept.pending);
	}

	@Test
	public void aFileThatFailedToBuildIsNotPendingOnResume() {
		RunGuard guard = inFront();
		guard.running("lib", "Bad.frag");
		guard.none();
		guard.setDraws(false);
		guard.setDraws(true);

		assertEquals("", kept.pending);
	}

	// A file that drew before takes the place of one that did not yet:
	// the frame that comes is not of the one it replaced.
	@Test
	public void aFileReplacedBeforeItsFirstFrameIsNotPending() {
		RunGuard guard = inFront();
		guard.running("lib", "Fine.frag");
		guard.ran();
		guard.running("lib", "New.frag");
		guard.running("lib", "Fine.frag");
		assertEquals("", kept.pending);
		guard.ran();

		guard.running("lib", "New.frag");
		assertEquals("lib\nNew.frag", kept.pending);
	}

	// The hold lasts over starts, and while other files run, until
	// the user asks to run the file.
	@Test
	public void theHoldLastsUntilTheUserRunsTheFile() {
		inFront().running("lib", "Bad.frag");
		RunGuard second = inFront();
		second.running("lib", "Good.frag");
		second.ran();

		RunGuard third = new RunGuard(kept);
		assertTrue(third.holds("lib", "Bad.frag"));

		third.release();
		assertFalse(third.holds("lib", "Bad.frag"));
		assertFalse(new RunGuard(kept).holds("lib", "Bad.frag"));
	}

	// Run by the user, a file that ends the app again is held again.
	@Test
	public void aFileRunByTheUserThatEndsTheAppAgainIsHeldAgain() {
		inFront().running("lib", "Bad.frag");
		RunGuard second = inFront();
		second.release();
		second.running("lib", "Bad.frag");

		assertTrue(new RunGuard(kept).holds("lib", "Bad.frag"));
	}

	// The engine is handed the same file many times while it is
	// typed in: it is kept once.
	@Test
	public void theSameFilePendingIsKeptOnce() {
		int[] writes = {0};
		RunGuard guard = new RunGuard(new Kept() {
			@Override
			public void setPending(@NonNull String file) {
				++writes[0];
				super.setPending(file);
			}
		});

		guard.setDraws(true);
		guard.running("lib", "A.frag");
		guard.running("lib", "A.frag");
		guard.ran();
		guard.ran();

		assertEquals(2, writes[0]);
	}
}
