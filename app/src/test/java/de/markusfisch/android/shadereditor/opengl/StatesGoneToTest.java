package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SharedState;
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
		return new KeptStorage(shader());
	}

	@NonNull
	private KeptStorage.Shader shader() {
		return new KeptStorage.Shader() {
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
		};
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

	// Each state has its own last seconds, which wait for it; each picture
	// written has its small one, also where only leaving is looked at.
	@Test
	public void theLastSecondsWaitForTheirState() throws Exception {
		start(sim(KEEP));
		paint();
		assertTrue(engine.keepNow(run.keep));
		paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		int before = run.keep.way().walk().count();
		assertTrue(before > 0);
		assertNotNull(run.keep.way().earlier().get(0).thumb());
		int second = begin();
		assertNull(run.keep.way().walk());
		goTo(1);
		assertEquals(before, run.keep.way().walk().count());
		goTo(second);
	}

	// Gone back to a second, the picture stands, and no write of it comes:
	// what Undo leaves is it, with its small picture.
	@Test
	public void whatIsLeftByUndoHasItsSmallPicture() throws Exception {
		start(sim(KEEP));
		paint();
		assertTrue(engine.keepNow(run.keep));
		paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		var way = run.keep.way();
		assertTrue(engine.keepNow(run.keep));
		run.keep.goBackTo(way, 0);
		frames(4 * 60);
		settle();
		engine.undoRestart();
		frames(2);
		settle();
		var left = run.keep.way().earlier().get(0);
		assertTrue(left.left());
		assertNotNull(left.thumb());
	}

	@Test
	public void whatIsSharedStaysWhicheverStateRuns() throws Exception {
		start(sim(KEEP.replace("keep=yes", "keep=shared")));
		float[] first = paint();
		int second = begin();
		assertTexels("rgba8", first, shown());
		goTo(1);
		assertTexels("rgba8", first, shown());
		leave();
		start(sim(KEEP.replace("keep=yes", "keep=shared")));
		assertTexels("rgba8", first, shown());
		goTo(second);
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

	// The earlier pictures go and come back with their states.
	@Test
	public void thePastOfTheOneBegunGoesAndTheOtherComesBack()
			throws Exception {
		start(sim(KEEP));
		for (int i = 0; i < 3; ++i) {
			paint();
			assertTrue(engine.keepNow(run.keep));
			settle();
		}
		var store = shader().store();
		var before = pastOf(store);
		assertFalse(before.isEmpty());
		var gone = run.keep.delete(1);
		redraw();
		for (int i = 0; i < 2; ++i) {
			paint();
			assertTrue(engine.keepNow(run.keep));
			settle();
		}
		assertFalse(pastOf(store).isEmpty());
		run.keep.restore(gone);
		assertEquals(before, pastOf(store));
		// Neither its list nor its past is left: its number is free.
		assertEquals(gone.instead(), store.next(store.open(MAIN)));
	}

	private static List<Object> pastOf(KeptStore store) throws IOException {
		List<Object> past = new ArrayList<>();
		for (var picture : store.earlier(store.open(MAIN))) {
			past.add(List.of(picture.id(), picture.when(), picture.values()));
		}
		return past;
	}

	// The name of the one deleted is not one of the one begun.
	@Test
	public void theOneBegunGoesBesideANamedOne() throws Exception {
		start(sim(KEEP));
		paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		var store = shader().store();
		store.name(store.open(MAIN), 1, "Pond at night");
		var gone = run.keep.delete(1);
		run.keep.restore(gone);
		assertEquals(1, run.keep.states().size());
	}

	// One that was touched since holds what somebody did.
	@Test
	public void theOneBegunStaysOnceItWasTouched() throws Exception {
		start(sim(KEEP));
		paint();
		assertTrue(engine.keepNow(run.keep));
		var gone = run.keep.delete(1);
		run.keep.touched();
		run.keep.restore(gone);
		assertEquals(2, run.keep.states().size());
	}

	// Another window's engine shares the writer: what it drew before it
	// noticed is of the state before, and it starts anew.
	@Test
	public void anotherWindowDoesNotWriteWhatItDrewBefore() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		var one = engine;
		var window = engine();
		window.onContextCreated(glesVersion);
		window.onSurfaceChanged(4, 8);
		engine = window;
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

	// What keep=yes marks of a state is put aside whole, and coming back in
	// it runs as a state of its own, with the engine.
	@Test
	public void aStateThatArrivesRuns() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		assertTrue(engine.keepNow(run.keep));
		var names = engine.keptNames(run.keep);
		assertEquals(1, names.size());
		SharedState.Outgoing sent = run.keep.pin(1, names, "Sent");
		assertEquals(names, sent.values().keySet());
		float[] later = paint();
		assertTrue(engine.keepNow(run.keep));
		run.keep.settle();

		var taken = arrive(sent);
		assertTrue(taken.added());
		goTo(taken.number());
		assertTexels("rgba8", first, shown());
		goTo(1);
		assertTexels("rgba8", later, shown());
		goTo(taken.number());
		run.keep.drop(taken.number(), 1);
		redraw();
		assertTexels("rgba8", later, shown());
		assertEquals(1, run.keep.states().size());
	}

	// Into a shader that is new it is the first state.
	@Test
	public void theFirstStateTakesThePlaceOfNone() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		assertTrue(engine.keepNow(run.keep));
		SharedState.Outgoing sent = run.keep.pin(1,
				engine.keptNames(run.keep), "Sent");
		// As it came from elsewhere: nothing of it is in the store that is
		// cleared.
		Map<KeptStore.Value, byte[]> bytes = new HashMap<>();
		for (KeptStore.Value value : sent.values().values()) {
			bytes.put(value, TestStores.picture(sent, value));
		}
		sent.pinned().release();
		leave();
		// What that run still writes is written before it is cleared.
		run.keep.settle();
		TestStores.clear(folder.getRoot(), MAIN);
		// Nothing runs the new shader before its state is there: a run would
		// write a state of its own, sooner or later.
		KeptStore store = shader().store();
		var taken = store.arrive(store.open(MAIN), sent.values(), bytes::get,
				sent.name(), null, true);
		assertEquals(1, taken.number());
		run = new Run(new Keep(storage()));
		run.keep.forget();
		again(sim(KEEP));
		assertTexels("rgba8", first, shown());
	}

	private KeptStore.Arrived arrive(SharedState.Outgoing sent)
			throws IOException {
		KeptStore store = shader().store();
		return store.arrive(store.open(MAIN), sent.values(), value -> {
			try {
				return TestStores.picture(sent, value);
			} catch (IOException e) {
				return null;
			}
		}, sent.name(), null, false);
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

	// The phone is full and what the other state kept cannot be read for a
	// while: nothing is written over it.
	@Test
	public void whatCannotBeReadIsNotWrittenOver() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		int second = begin();
		paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		paint();
		var full = block("list-2.tmp");
		var list = new File(full.getParentFile(), "list");
		var away = new File(folder.getRoot(), "away");
		assertTrue(list.renameTo(away));
		var broken = block("list");
		goTo(1);
		for (var block : List.of(full, broken)) {
			assertTrue(new File(block, "x").delete());
			assertTrue(block.delete());
		}
		assertTrue(away.renameTo(list));
		paint();
		leave();
		start(sim(KEEP));
		assertTexels("rgba8", first, shown());
		assertEquals(2, second);
	}

	// New where nobody touched the state starts it over with Restart, which
	// would empty what all states share.
	@Test
	public void newTwiceLeavesWhatIsShared() throws Exception {
		start(sim(KEEP.replace("keep=yes", "keep=shared")));
		float[] first = paint();
		int second = begin();
		assertTrue(second != begin());
		assertTexels("rgba8", first, shown());
	}

	// A look, a Restart or a saved frame of the state left goes into no
	// other: each waits behind the writer while the other is gone to.
	@Test
	public void whatWasBegunInOneStateGoesIntoNoOther() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		int second = begin();
		float[] other = paint();
		goTo(1);
		var goes = goingTo(second, () -> {
			paint();
			engine.keepNow(run.keep);
			engine.restart();
			engine.drawFrame();
		});
		goes.join();
		redraw();
		assertTexels("rgba8", other, shown());
		goTo(1);
		assertNotNull(shown());

		// Asked before the frame that notices.
		assertTrue(engine.keepNow(run.keep));
		engine.restart();
		run.keep.goTo(second);
		redraw();
		assertTexels("rgba8", other, shown());

		// What the view took before it paused.
		goTo(1);
		leave();
		run.keep.goTo(second);
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		awaitBuild();
		leave();
		start(sim(KEEP));
		assertTexels("rgba8", other, shown());
		assertNotNull(first);
	}

	private interface Meanwhile {
		void run() throws Exception;
	}

	// goTo(number) waits on a thread of its own behind the writer while
	// meanwhile runs.
	@NonNull
	private Thread goingTo(int number, @NonNull Meanwhile meanwhile)
			throws Exception {
		var gate = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				gate.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		var goes = new Thread(() -> {
			try {
				run.keep.goTo(number);
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		});
		goes.start();
		while (goes.getState() != Thread.State.WAITING) {
			Thread.onSpinWait();
		}
		try {
			meanwhile.run();
		} finally {
			gate.countDown();
		}
		return goes;
	}

	// What could not be written of a state that was left is still told.
	@Test
	public void whatAStateLeftLacksIsStillTold() throws Exception {
		start(sim(KEEP));
		paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		paint();
		var block = block("list.tmp");
		int second = begin();
		assertEquals(second, run.keep.running());
		assertNotNull(run.keep.problem());
		assertTrue(new File(block, "x").delete());
		assertTrue(block.delete());
		paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		assertNull(run.keep.problem());
	}

	// New in a state nobody has touched makes no second one, and leaves it
	// as it is: Restart, which has Undo, is what empties it.
	@Test
	public void newMakesNoSecondOneWhileNobodyTouchedIt() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		int second = begin();
		float[] unasked = paint();
		assertTrue(engine.keepNow(run.keep));
		assertEquals(second, run.keep.begin());
		assertEquals(2, run.keep.states().size());
		goTo(1);
		goTo(second);
		assertTexels("rgba8", unasked, shown());
		run.keep.touched();
		settle();
		paint();
		assertEquals(3, begin());
		goTo(1);
		assertTexels("rgba8", first, shown());
	}

	// The wallpaper starts from what it was given and writes nothing.
	@Test
	public void aReadOnlyOneStartsFromWhatIsKeptAndWritesNone()
			throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		leave();
		run = new Run(new Keep(KeptStorage.readOnly(shader())));
		again(sim(KEEP));
		assertTexels("rgba8", first, shown());
		paint();
		leave();
		start(sim(KEEP));
		assertTexels("rgba8", first, shown());
	}

	// A tuned build that swaps in first after New goes on from nothing.
	@Test
	public void aTunedBuildAfterNewGoesOnFromNothing() throws Exception {
		start(sim(KEEP));
		paint();
		assertTrue(engine.keepNow(run.keep));
		run.keep.begin();
		engine.continuePlan(sim(KEEP), 1f, run, List.of(), null);
		frame();
		assertEquals(0f, last("")[2], 0f);
	}

	@Test
	public void goingOverFailsWholeWhereItCannotBeSaid() throws Exception {
		start(sim(KEEP));
		float[] first = paint();
		assertTrue(engine.keepNow(run.keep));
		settle();
		block("now.tmp");
		assertThrows(IOException.class, () -> run.keep.begin());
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
	}

	// Another engine in the same process: what the writer holds is there, and
	// no read asks for the frame.
	private void again(@NonNull Preparation preparation) throws Exception {
		show(preparation);
		awaitBuild();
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
		int before = device.draws.size();
		engine.drawFrame();
		for (Thread thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				thread.join(60_000);
				assertFalse("the read of what is kept does not end",
						thread.isAlive());
			}
		}
		if (device.draws.size() > before) {
			drawAsBefore();
		}
		frame();
		drawAsBefore();
	}

	// What the person did: the texture drawn last holds numbers that are new.
	@NonNull
	private float[] paint() throws Exception {
		// Only what was drawn since the last look is read again.
		frame();
		var all = write("rgba8", completed());
		int seed = ++painted;
		for (int i = 0; i < all.length; ++i) {
			all[i] = (i * 7 + seed * 31) % 256 / 255f;
		}
		var some = java.util.Arrays.copyOf(all, 4 * 2 * 4);
		device.texels.put(completed(), some);
		// The device may draw into what it was given.
		return some.clone();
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

	// The first frame of the other state, with nothing left in the textures
	// of the device but what is put into them.
	private void redraw() throws Exception {
		device.texels.clear();
		frame();
		drawAsBefore();
		settle();
	}

	// The shader leaves its picture as it was, which the device of the tests
	// does not draw.
	private void drawAsBefore() {
		device.texels.put(completed(), shown());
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

	// Between two pieces of a state that arrives the store is free: what a
	// running shader is looked at then is written and let go.
	@Test
	public void looksDoNotPileUpWhileAStateArrives() throws Exception {
		var store = TestStores.kept(folder.getRoot());
		var open = store.open(ProjectPath.of("other.frag"));
		var inside = new CountDownLatch(1);
		var go = new CountDownLatch(1);
		var one = new byte[]{1};
		var arriving = new Thread(() -> {
			try {
				store.arrive(open, java.util.Map.of(
						"other.frag\nc 1x1 R8", KeptStore.Value.of(one)),
						value -> {
							inside.countDown();
							try {
								go.await();
							} catch (InterruptedException e) {
								return null;
							}
							return one;
						}, null, null, true);
			} catch (IOException e) {
				throw new AssertionError(e);
			}
		});
		var keep = new Keep(storage());
		keep.load(List.of());
		arriving.start();
		inside.await();
		try {
			for (int i = 0; i < 3; ++i) {
				keep.take(keep.nextLook(), keep.era(), java.util.Map.of(
						"main.frag\nc 2x2 RGBA8", new byte[]{(byte) i}), false);
				// Returns once it is through DISK.
				keep.settle();
			}
			assertEquals(1, store.values(store.open(MAIN), 1).size());
		} finally {
			go.countDown();
			arriving.join();
		}
		assertEquals(1, store.values(open, 1).size());
	}
}
