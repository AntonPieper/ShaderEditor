package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.TestStores;

// A shader goes from one of its states to another, with the engine and the
// store the app has.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class StatesGoneToTest extends StateFixture {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final String KEEP = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes";

	// The picture of a run of the app.
	private record Run(@NonNull Keep keep) implements Keep.Holder {
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private final List<String> said = new ArrayList<>();
	private Run run;

	@Before
	public void open() {
		run = new Run(new Keep(storage()));
	}

	@NonNull
	private Keep.Storage storage() {
		return new KeptStorage(new KeptStorage.Shader() {
			@NonNull
			@Override
			public KeptStore store() {
				return TestStores.kept(folder.getRoot());
			}

			@NonNull
			@Override
			public ProjectPath path() {
				return MAIN;
			}
		});
	}

	@Test
	public void goingOverWritesTheOneThatRunsAndStartsTheOtherAnew()
			throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		int second = begin();
		assertEquals(2, second);
		assertTexels("rgba8", new float[first.length], shown());
		float[] other = paint();
		goTo(1);
		assertTexels("rgba8", first, shown());
		goTo(second);
		assertTexels("rgba8", other, shown());

		// The app that comes next finds the one that ran.
		leave();
		start(sim(KEEP));
		assertTexels("rgba8", other, shown());
		goTo(1);
		assertTexels("rgba8", first, shown());
	}

	// A twin stays as it was while the one that runs goes on, and a state
	// that was deleted comes back, also the one that ran.
	@Test
	public void twinAndDeleteAndUndo() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		assertTrue(engine.keepNow(run.keep));
		int twin = run.keep.copy(1);
		float[] later = paint();
		goTo(twin);
		assertTexels("rgba8", first, shown());
		goTo(1);
		assertTexels("rgba8", later, shown());

		// The one that runs: the other runs, and Undo goes back to it.
		assertTrue(engine.keepNow(run.keep));
		var gone = run.keep.delete(1);
		redraw();
		assertEquals(twin, run.keep.running());
		assertTexels("rgba8", first, shown());
		run.keep.restore(gone);
		redraw();
		assertEquals(1, run.keep.running());
		assertTexels("rgba8", later, shown());
	}

	// Deleting the only one begins one, which Undo takes away again.
	@Test
	public void theOnlyStateCanBeDeleted() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		assertTrue(engine.keepNow(run.keep));
		var gone = run.keep.delete(1);
		redraw();
		assertTexels("rgba8", new float[first.length], shown());
		run.keep.restore(gone);
		redraw();
		assertTexels("rgba8", first, shown());
		assertEquals(1, run.keep.states().size());
	}

	// Another window's engine shares the writer: what it drew before it
	// noticed is of the state before, and it starts anew.
	@Test
	public void anotherWindowDoesNotWriteWhatItDrewBefore() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		var one = engine;
		var window = turn();
		window.setPlan(sim(KEEP), 1f, run, null);
		awaitBuild();
		assertTexels("rgba8", first, shown());

		engine = one;
		int second = begin();
		// The other window has not drawn since.
		engine = window;
		engine.keepState();
		settle();
		goTo(1);
		goTo(second);
		assertTexels("rgba8", new float[first.length], shown());
	}

	// What a shader that does not build keeps is gone to for the next build.
	@Test
	public void aStateIsChosenWhileNothingDraws() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		leave();
		// No engine has this shader now.
		int second = run.keep.begin();
		run.keep.goTo(1);
		run.keep.goTo(second);
		again(sim(KEEP));
		assertTexels("rgba8", new float[first.length], shown());
		goTo(1);
		assertTexels("rgba8", first, shown());
	}

	// The phone is full: the state is left all the same, and what could not
	// be written of it is there when it is gone back to, and written later.
	@Test
	public void whatCannotBeWrittenIsNotLost() throws Exception {
		start(sim(KEEP));
		paint();
		float[] painted = paint();
		// Written once, so that there is a place to block.
		assertTrue(engine.keepNow(run.keep));
		settle();
		painted = paint();
		var block = block("list.tmp");
		int second = begin();
		goTo(1);
		assertTexels("rgba8", painted, shown());
		goTo(second);
		assertTrue(new File(block, "x").delete());
		assertTrue(block.delete());
		// The next write takes it along.
		paint();
		leave();
		start(sim(KEEP));
		goTo(1);
		assertTexels("rgba8", painted, shown());
	}

	// New in a state nobody has touched makes no second one: it starts anew.
	@Test
	public void newMakesNoSecondOneWhileNobodyTouchedIt() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		int second = begin();
		assertEquals(second, begin());
		assertEquals(2, run.keep.states().size());
		run.keep.touched();
		settle();
		paint();
		assertEquals(3, begin());
		goTo(1);
		assertTexels("rgba8", first, shown());
	}

	@Test
	public void goingOverFailsWholeWhereItCannotBeSaid() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		block("now.tmp");
		assertThrows(IOException.class, () -> run.keep.begin());
		redraw();
		assertEquals(1, run.keep.running());
		leave();
		start(sim(KEEP));
		assertTexels("rgba8", first, shown());
	}

	// Each state has its own picture of each size, and finds it again.
	@Test
	public void aPassResizedBetweenTwoStatesAndBack() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		int second = begin();
		float[] other = paint();
		var larger = sim(KEEP.replace("4x2", "2x2"));
		engine.setPlan(larger, 1f, run, null);
		awaitBuild();
		goTo(1);
		goTo(second);
		engine.setPlan(sim(KEEP), 1f, run, null);
		awaitBuild();
		assertTexels("rgba8", other, shown());
		goTo(1);
		assertTexels("rgba8", first, shown());
	}

	private File block(String name) throws IOException {
		var place = new File(folder.getRoot(), "kept").listFiles()[0];
		var block = new File(place, name);
		assertTrue(block.mkdir());
		Files.write(new File(block, "x").toPath(), new byte[1]);
		return block;
	}

	// A new process: nothing but the storage is left.
	private void start(@NonNull Preparation preparation) throws Exception {
		run = new Run(new Keep(storage()));
		show(preparation);
		awaitBuild();
		frames(2);
	}

	// Another engine in the same process: what the writer holds is there, and
	// no read asks for the frame.
	private void again(@NonNull Preparation preparation) throws Exception {
		show(preparation);
		awaitBuild();
		frames(2);
	}

	private void show(@NonNull Preparation preparation) {
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		device.texels.clear();
		engine = engine();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(@NonNull List<ProjectDiagnostic> all) {
				for (var one : all) {
					said.add(one.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(preparation, 1f, run, null);
	}

	// Draws until the build that was set is there. What it does not find in
	// memory, a thread of its own reads for it: that thread is waited for.
	private void awaitBuild() throws Exception {
		engine.drawFrame();
		for (Thread thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				thread.join(60_000);
				assertFalse("the read of what is kept does not end",
						thread.isAlive());
			}
		}
		frame();
	}

	// What the person did: the texture drawn last holds numbers that are new.
	@NonNull
	private float[] paint() throws Exception {
		// Only what was drawn since the last look is read again.
		frame();
		var all = write("rgba8", completed());
		for (int i = 0; i < all.length; ++i) {
			all[i] = (i * 7 + ++painted * 31) % 256 / 255f;
		}
		var some = java.util.Arrays.copyOf(all, 4 * 2 * 4);
		device.texels.put(completed(), some);
		return some;
	}

	private int painted;

	// The picture the pass goes on from.
	private float[] shown() {
		var texels = device.texels.get(readBySim());
		// Null where nothing was put into it.
		return texels == null ? new float[4 * 2 * 4]
				: java.util.Arrays.copyOf(texels, 4 * 2 * 4);
	}

	private void goTo(int number) throws Exception {
		assertTrue(engine.keepNow(run.keep));
		run.keep.goTo(number);
		redraw();
	}

	private int begin() throws Exception {
		assertTrue(engine.keepNow(run.keep));
		int number = run.keep.begin();
		redraw();
		return number;
	}

	private void redraw() throws Exception {
		frames(2);
		settle();
	}

	private void leave() throws Exception {
		engine.keepState();
		engine.onHidden();
		settle();
	}

	private void settle() throws Exception {
		for (int i = 0; i < 2; ++i) {
			var done = new CountDownLatch(1);
			Keep.later(done::countDown);
			done.await();
		}
	}
}
