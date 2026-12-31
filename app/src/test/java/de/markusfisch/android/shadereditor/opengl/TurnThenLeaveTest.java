package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.TestStores;

// What keep= marks, where somebody leaves right after a turn, and what else
// must not wait for the next frame.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class TurnThenLeaveTest extends StateFixture {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final String FIXED = "#pragma se pass size=4x2";
	private static final String KEEP = FIXED + "\n#pragma se output keep=yes";

	private record Run(Keep keep) implements Keep.Holder {
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private Run stored() {
		return new Run(new Keep(new KeptStorage(new KeptStorage.Shader() {
			@Override
			public KeptStore store() {
				return TestStores.kept(folder.getRoot());
			}

			@Override
			public ProjectPath path() {
				return MAIN;
			}
		})));
	}

	// What is kept is read on one thread and written on another.
	private static void settle() throws Exception {
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				thread.join();
			}
		}
		for (int i = 0; i < 2; ++i) {
			var done = new CountDownLatch(1);
			Keep.later(done::countDown);
			done.await();
		}
	}

	private float[] painted() throws Exception {
		var run = stored();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(sim(KEEP), 1f, run, null);
		for (int i = 0; i < 5; ++i) {
			frame();
			settle();
		}
		var some = new float[4 * 2 * 4];
		for (int i = 0; i < some.length; ++i) {
			some[i] = (i * 7 + 31) % 256 / 255f;
		}
		device.texels.put(completed(), some);
		this.run = run;
		return some.clone();
	}

	private Run run;

	private float[] nextApp() throws Exception {
		settle();
		device.texels.clear();
		engine = engine();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(sim(KEEP), 1f, stored(), null);
		int from = device.draws.size();
		for (int i = 0; i < 3; ++i) {
			frame();
			settle();
			if (drawsOf("self", from) == 0) {
				continue;
			}
			var texels = device.texels.get(readBySim());
			if (texels != null) {
				return Arrays.copyOf(texels, 4 * 2 * 4);
			}
		}
		return new float[4 * 2 * 4];
	}

	// Nobody knows whether the microphone was read when that was written: a
	// tap of its sound gets silence (ShaderEngine.room).
	@Test
	public void whatIsKeptMayBeTheRoom() throws Exception {
		engine.setPlan(sim(FIXED), 1f, "main.frag", null);
		frame();
		frame();
		assertFalse(engine.room);
		painted();
		assertTrue(engine.room);
	}

	// Control: Home without a turn.
	@Test
	public void homeWritesWhatIsKept() throws Exception {
		var painted = painted();
		engine.keepState();
		engine.onHidden();
		assertTexels("rgba8", painted, nextApp());
	}

	// The same, but the phone turned first and no frame came yet.
	@Test
	public void homeRightAfterATurnWritesWhatIsKept() throws Exception {
		var painted = painted();
		turn().setPlan(sim(KEEP), 1f, run, null);
		engine.keepState();
		engine.onHidden();
		assertTexels("rgba8", painted, nextApp());
	}

	// Back right after the turn: the view ends the engine.
	@Test
	public void backRightAfterATurnWritesWhatIsKept() throws Exception {
		var painted = painted();
		turn().setPlan(sim(KEEP), 1f, run, null);
		engine.keepState();
		engine.onHidden();
		engine.onDetached();
		assertTexels("rgba8", painted, nextApp());
	}

	// Written at the turn itself: the app may end before anything else runs.
	@Test
	public void theAppThatEndsAtTheTurnKeepsIt() throws Exception {
		var painted = painted();
		int reads = device.reads;
		engine.endScreen();
		// What is kept, and the small picture of it.
		assertEquals(reads + 2, device.reads);
		assertTexels("rgba8", painted, nextApp());
	}

	// Nothing new was drawn since.
	@Test
	public void theNextTurnReadsNothingMore() throws Exception {
		painted();
		turn().setPlan(sim(KEEP), 1f, run, null);
		int reads = device.reads;
		turn().setPlan(sim(KEEP), 1f, run, null);
		engine.keepState();
		engine.onHidden();
		assertEquals(reads, device.reads);
	}

	// leaveScreen() is on the main thread, where no context is current.
	@Test
	public void leavingMakesNoCallOfGl() {
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		// The build waits for what is kept, as the storage is busy, and a
		// newer request replaces it.
		var busy = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				busy.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		try {
			engine.setPlan(sim(KEEP), 1f, stored(), null);
			engine.drawFrame();
			engine.request();
			int from = device.calls.size();
			engine.leaveScreen();
			engine.isSettled();
			assertEquals(List.of(), List.copyOf(
					device.calls.subList(from, device.calls.size())));
			// It goes with the next frame.
			engine.onSurfaceChanged(8, 4);
			engine.drawFrame();
			assertTrue(device.calls.subList(from, device.calls.size())
					.contains("deleteProgram"));
		} finally {
			busy.countDown();
		}
	}
}
