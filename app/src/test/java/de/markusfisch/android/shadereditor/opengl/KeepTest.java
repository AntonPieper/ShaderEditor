package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.KeptWorld;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// keep=yes: what an output held last is what it starts as the next time.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class KeepTest extends StateFixture {
	private static final String KEEP = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes";

	// A storage in memory, which a new app finds as the old one left it.
	private static class Storage implements Keep.Storage {
		Map<String, KeptStore.Value> stored = Map.of();
		final Map<KeptStore.Value, byte[]> bytes = new HashMap<>();
		private Map<String, KeptStore.Value> left = Map.of();
		private boolean damaged;
		private boolean unreadable;
		private boolean bytesFail;
		private boolean fails;
		private Runnable onWrite = () -> {
		};
		// Nothing can be written, but a rename needs no room.
		private boolean full;
		private long free;
		private int writes;
		private KeptStore.Since since;
		private int reads;
		private List<KeptStore.Picture> past = List.of();
		private final Map<Integer, byte[]> steps = new LinkedHashMap<>();
		private int stepsSaved;
		private boolean readOnly;
		// The last that was asked for, over what is stored here then.
		private Storage second;

		@NonNull
		@Override
		public synchronized Keep.Storage onlyRead() {
			var source = this;
			second = new Storage() {
				@NonNull
				@Override
				public KeptStore.Kept read() throws IOException {
					return source.read();
				}

				@Override
				public byte[] bytes(@NonNull KeptStore.Value value)
						throws IOException {
					return source.bytes(value);
				}
			};
			second.readOnly = true;
			return second;
		}

		@Override
		public boolean isReadOnly() {
			return readOnly;
		}

		@Override
		public int running() {
			return 1;
		}

		@Override
		public boolean lacks(long bytes) {
			return full && free < bytes;
		}

		@Override
		public synchronized List<KeptStore.Picture> earlier() {
			return past;
		}

		@Override
		public synchronized List<byte[]> seconds() {
			return new ArrayList<>(steps.values());
		}

		@Override
		public synchronized void saveSeconds(@NonNull List<Integer> ids,
				@NonNull Map<Integer, byte[]> fresh) {
			steps.keySet().retainAll(ids);
			steps.putAll(fresh);
			stepsSaved += fresh.size();
		}

		@NonNull
		@Override
		public synchronized KeptStore.Kept read() throws IOException {
			if (unreadable) {
				throw new IOException("locked");
			}
			return new KeptStore.Kept(new LinkedHashMap<>(stored), damaged);
		}

		@Override
		public synchronized byte[] bytes(@NonNull KeptStore.Value value)
				throws IOException {
			if (bytesFail) {
				throw new IOException("locked");
			}
			++reads;
			return bytes.get(value);
		}

		@Override
		public synchronized Map<String, KeptStore.Value> write(
				@NonNull Map<String, KeptStore.Value> values,
				@NonNull KeptStore.Bytes of,
				@NonNull KeptStore.Since since) throws IOException {
			++writes;
			this.since = since;
			onWrite.run();
			if (fails || full) {
				throw new IOException("full");
			}
			for (var one : values.entrySet()) {
				if (!bytes.containsKey(one.getValue())) {
					var all = of.of(one.getValue());
					assertNotNull(one.getKey(), all);
					var world = KeptWorld.isWorld(one.getKey())
							? KeptWorld.parse(all) : null;
					for (var page : world != null ? world.pages().values()
							: List.<KeptStore.Value>of()) {
						if (!bytes.containsKey(page)) {
							bytes.put(page, of.of(page));
						}
					}
					bytes.put(one.getValue(), all);
				}
			}
			stored = values;
			return values;
		}

		@Override
		public synchronized void leave(boolean again)
				throws IOException {
			if (fails) {
				throw new IOException("full");
			}
			if (!again) {
				left = stored;
			}
			stored = Map.of();
		}

		@Override
		public synchronized void undo() throws IOException {
			if (fails) {
				throw new IOException("full");
			}
			stored = left;
			left = Map.of();
		}
	}

	// The picture of a run of the app.
	private record Run(@NonNull Keep keep) implements Keep.Holder {
	}

	private final Storage storage = new Storage();
	// What the code layer limits the screen to.
	private int ceiling = 255;
	private final List<String> said = new ArrayList<>();
	private Run run = new Run(new Keep(storage));
	private int keptAside;
	private int restarts;
	private int held;

	// Such as while an update of a library is decided: a Restart starts it
	// anew, its Undo has the painting again, and the storage hears of neither.
	@Test
	public void aRestartOfWhatIsOnlyReadLeavesTheStorage() throws Exception {
		storage.stored = Map.of("a", new KeptStore.Value("x", 1));
		storage.bytes.put(storage.stored.get("a"), new byte[]{7});
		var stored = storage.stored;
		storage.readOnly = true;
		var keep = new Keep(storage);
		keep.load(List.of("a"));
		assertArrayEquals(new byte[]{7}, keep.get("a"));
		assertTrue(keep.restart(false));
		keep.settle();
		assertNull(keep.get("a"));
		assertSame(stored, storage.stored);
		assertTrue(keep.undo());
		assertArrayEquals(new byte[]{7}, keep.get("a"));
		assertSame(stored, storage.stored);
		assertEquals(0, storage.writes);
	}

	// Gone back to, a picture keeps its time: the row is by that, not by
	// the order they were put aside in, and the one left is before all.
	@Test
	public void theEarlierOnesStandByAgeAfterTheOneLeft() throws Exception {
		storage.past = List.of(picture(3, 200, false), picture(2, 300, false),
				picture(4, 100, true), picture(1, 250, false));
		var ids = new ArrayList<Integer>();
		for (var one : run.keep.way().earlier()) {
			ids.add(one.id());
		}
		assertEquals(List.of(4, 2, 1, 3), ids);
	}

	private static KeptStore.Picture picture(int id, long when, boolean left) {
		return new KeptStore.Picture(id, when, 0, left, Map.of());
	}

	@Test
	public void aPictureIsThereAgainAfterTheAppWasLeft() throws Exception {
		for (String format : new String[]{"rgba8", "rg8", "r16f",
				"rgba32f"}) {
			storage.stored = Map.of();
			startApp(kept(format), 3);
			float[] pixels = write(format, 4 * 2, completed());
			leave();
			startApp(kept(format), 1);
			assertTexels(format, pixels, device.texels.get(readBySim()));
			// The app carries bytes, no clock.
			assertEquals(0f, last("state")[2], 0f);
		}
	}

	// A film drawn picture by picture.
	@Test
	public void aFilmStartsFromWhatIsKeptAndWritesNothing()
			throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		leave();
		int writes = storage.writes;
		var stored = storage.stored;
		var shader = engine.again();
		var film = new ExactRun(host(), new ExactRun.Start(SECOND, 0, .5f),
				30, 1);
		var engine = new ShaderEngine(film, device);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		shader.accept(engine);
		// Longer than it takes until what runs is written.
		assertEquals(ExactRun.End.WHOLE, film.run(engine, 300,
				(n, nanos) -> {
					if (n == 0) {
						assertTexels("rgba8", pixels,
								device.texels.get(readBySim()));
					}
					return true;
				}));
		film.end();
		engine.onDetached();
		settle();
		assertEquals(writes, storage.writes);
		assertSame(stored, storage.stored);
		assertEquals(0, storage.second.writes);
	}

	// Drawn again from what was played, and kept no more than any film:
	// what was painted after that is what stays.
	@Test
	public void aPlayedFilmWritesNothing() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] then = write("rgba8", 4 * 2, readBySim());
		device.texels.put(completed(), then);
		var played = engine.play(60 * SECOND);
		assertNotNull(played);
		// Longer than it takes until what runs is written.
		for (int i = 0; i < 10; ++i) {
			now += SECOND;
			engine.drawFrame();
		}
		var last = new float[4 * 2 * 4];
		Arrays.fill(last, 1f);
		device.texels.put(completed(), last);
		leave();
		int writes = storage.writes;
		var stored = storage.stored;
		device.texels.clear();
		var film = new ExactRun(host(), played, 30);
		var engine = new ShaderEngine(film, device);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		assertEquals(301, played.pictures(30));
		assertEquals(ExactRun.End.WHOLE, film.run(engine, 301,
				(n, nanos) -> {
					if (n == 0) {
						assertTexels("rgba8", then,
								device.texels.get(readBySim()));
					}
					return true;
				}));
		film.end();
		engine.onDetached();
		settle();
		assertEquals(writes, storage.writes);
		assertSame(stored, storage.stored);
		assertEquals(0, storage.second.writes);
		startApp(kept("rgba8"), 1);
		assertTexels("rgba8", last, device.texels.get(readBySim()));
	}

	// The storage is busy as the view pauses: a film asked for right after it
	// waits, and starts from what was on the screen.
	@Test
	public void aFilmStartsFromWhatTheViewLeftLast() throws Exception {
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		engine.onSurfaceChanged(8, 4);
		frames(2);
		var last = new float[4 * 2 * 4];
		Arrays.fill(last, 1f);
		device.texels.put(completed(), last);
		var shader = engine.again();
		Keep.later(() -> {
			// Until the film waits for it.
			while (Thread.getAllStackTraces().keySet().stream().noneMatch(
					one -> one.getName().equals("PlanImageDecoder") &&
							one.getState() == Thread.State.WAITING)) {
				Thread.yield();
			}
		});
		engine.keepState();
		engine.onHidden();
		var film = new ExactRun(host(), new ExactRun.Start(SECOND, 0, .5f),
				30, 1);
		var engine = new ShaderEngine(film, device);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		shader.accept(engine);
		assertEquals(ExactRun.End.WHOLE, film.run(engine, 1,
				(n, nanos) -> {
					assertTexels("rgba8", last,
							device.texels.get(readBySim()));
					return true;
				}));
		film.end();
		engine.onDetached();
		settle();
	}

	// WorldKeepTest has all the rest of it, but looks by itself.
	@Test
	public void aWorldIsWrittenWhileItRunsAndIsThereAgain() throws Exception {
		var world = prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "uniform int frame;",
						"void main() { gl_FragColor = texture2D(sim, " +
								"vec2(0.0)) * float(frame); }"),
				"eye.frag", lines("#version 300 es",
						"#pragma se pass size=1x1", "out uvec2 corner;",
						"void main() { corner = uvec2(0); }"),
				"sim.frag", past(KEEP.replace("4x2",
						"4x2 world=64x64 window=\"eye.frag\"")));
		startApp(world, 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		// Nobody leaves it.
		for (int i = 0; i < 40; ++i) {
			frames(1);
			settle();
		}
		assertTrue(KeptWorld.isIn(storage.stored.keySet()));
		assertNull(run.keep.problem());
		startApp(world, 1);
		assertTexels("rgba8", pixels, device.texels.get(readBySim()));
	}

	// Behind the code the screen is darkened. The picture of an earlier
	// state is taken from what the shader drew, not from the screen.
	@Test
	public void theSmallPictureIsNotDarkenedAsTheScreenBehindTheCode()
			throws Exception {
		ceiling = PictureLimit.BALANCED;
		startApp(kept("rgba8"), 40);
		settle();
		assertEquals(1, storage.writes);
		assertFalse(device.calls.contains("blitScreen"));
		assertTrue(device.draws.stream().anyMatch(draw ->
				"204x255".equals(draw.viewport()) &&
						draw.uniforms().get("limit")[0] == 0f));
	}

	// The Keep outlives the screen, and must not hold on to it.
	@Test
	public void aDetachedEngineIsNotToldOfProblems() throws Exception {
		startApp(kept("rgba8"), 1);
		settle();
		engine.onDetached();
		var asked = new int[1];
		engine.setRenderRequester(() -> ++asked[0]);
		storage.fails = true;
		run.keep.take(run.keep.nextLook(), 0, Map.of("a\n", new byte[]{1}),
				false);
		settle();
		assertNotNull(run.keep.problem());
		assertEquals(0, asked[0]);
	}

	// Nobody leaves: it is killed. No frame waited for the GPU.
	@Test
	public void itIsLookedAtWhileItRunsWithoutAWait() throws Exception {
		int reads = device.reads;
		device.fencesPass = false;
		startApp(kept("rgba8"), 1);
		frames(40);
		settle();
		assertEquals(0, storage.writes);
		// The picture, and the small one of the screen.
		assertEquals(reads + 2, device.reads);
		device.fencesPass = true;
		frame();
		settle();
		assertEquals(1, storage.writes);
		// What changes all the time is looked at less and less often.
		frames(4 * 60);
		settle();
		assertTrue("" + storage.writes, storage.writes < 8);
	}

	// The context went without a word: what the last look found is there,
	// in the first frame.
	@Test
	public void aLostContextDrawsAtOnce() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		leave();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		device.draws.clear();
		frame();
		assertTexels("lost", pixels, device.texels.get(readBySim()));
	}

	// It is taken out over several frames, all of one frame.
	@Test
	public void aLargePictureIsReadWholeWhileItRuns() throws Exception {
		var large = KEEP.replace("4x2", "512x300");
		startApp(sim(large), 1);
		int size = 512 * 300 * 4;
		frames(3);
		settle();
		frames(8);
		var pixels = new float[size];
		for (int i = 0; i < size; ++i) {
			pixels[i] = (i % 251) / 255f;
		}
		for (int texture : List.of(completed(), readBySim())) {
			device.texels.put(texture, pixels.clone());
		}
		frames(12);
		settle();
		var kept = storage.bytes.get(
				storage.stored.values().iterator().next());
		assertEquals(size, kept.length);
		for (int i = 0; i < size; ++i) {
			assertEquals("" + i, i % 251, kept[i] & 0xff);
		}
	}

	// Else what was painted since the last read would be gone.
	@Test
	public void restartWaitsForAPictureThatCanBeRead() throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		startApp(kept("rgba8"), 3);
		var painted = write("rgba8", 4 * 2, completed());
		device.readsBack = false;
		engine.restart();
		frames(3);
		settle();
		assertEquals(Map.of(), storage.left);
		assertEquals(0, keptAside);
		assertEquals(1, held);
		device.readsBack = true;
		engine.restart();
		beginAnew(3);
		engine.undoRestart();
		frame();
		assertPainted(painted);
	}

	// On a device that never reads it, nothing else would start it again;
	// what was read before is still for Undo.
	@Test
	public void restartAnywayLeavesWhatCouldNotBeRead() throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 3);
		var read = write("rgba8", 4 * 2, completed());
		leave();
		startApp(kept("rgba8"), 3);
		device.texels.put(completed(), read.clone());
		read = read.clone();
		write("rgba8", 4 * 2, completed());
		device.readsBack = false;
		engine.restart();
		frames(3);
		settle();
		assertEquals(1, held);
		engine.restart(false, true);
		beginAnew(3);
		settle();
		assertEquals(1, held);
		assertEquals(1, keptAside);
		engine.restart();
		frame();
		assertEquals(2, held);
		engine.undoRestart();
		frame();
		assertPainted(read);
	}

	// "Restart anyway" was said of the shader that was held, not of the one
	// that runs by the time it is tapped.
	@Test
	public void restartAnywayOfOneShaderLeavesAnotherAlone() throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		device.readsBack = false;
		engine.restart();
		frames(3);
		settle();
		assertEquals(1, held);
		// Another shader, with a painting that cannot be read either.
		device.readsBack = true;
		engine.setPlan(kept("rgba8"), 1f, new Run(new Keep(new Storage())),
				null);
		awaitBuild();
		write("rgba8", 4 * 2, completed());
		device.readsBack = false;
		engine.restart(false, true);
		frames(3);
		settle();
		assertEquals(0, restarts);
		assertEquals(1, held);
	}

	@Test
	public void restartGoesBackToTheFirstStart() throws Exception {
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		startApp(kept("rgba8"), 1);
		engine.restart();
		frame();
		assertNull(device.texels.get(readBySim()));
		settle();
		assertEquals(Map.of(), storage.stored);
		// All of it, as it was at the tap.
		assertEquals(1, storage.left.size());
	}

	@Test
	public void undoOfARestartBringsThePaintingBack() throws Exception {
		startApp(kept("rgba8"), 3);
		var painted = write("rgba8", 4 * 2, completed());
		engine.restart();
		beginAnew(3);
		assertEquals(1, keptAside);
		settle();
		var before = storage.left;
		engine.undoRestart();
		frame();
		assertPainted(painted);
		assertEquals(before, storage.stored);
		assertEquals(Map.of(), storage.left);
	}

	// Where only a world is kept, it is not there yet at the tap: the look
	// just taken has still to be written.
	@Test
	@Config(sdk = 23)
	public void aRestartOfAWorldNotWrittenYetCanBeUndoneOnAndroid6()
			throws Exception {
		device.copiesTexels = false;
		restartAWorldNotWrittenYet();
	}

	@Test
	public void aRestartOfAWorldNotWrittenYetCanBeUndone() throws Exception {
		restartAWorldNotWrittenYet();
	}

	private void restartAWorldNotWrittenYet() throws Exception {
		var world = prepare("main.frag", lines("#pragma se input \"sim.frag\"",
				"uniform sampler2D sim;",
				"void main() { gl_FragColor = texture2D(sim, vec2(0.0)); }"),
				"eye.frag", lines("#version 300 es",
						"#pragma se pass size=1x1", "out uvec2 corner;",
						"void main() { corner = uvec2(0); }"),
				"sim.frag", past(KEEP.replace("4x2",
						"4x2 world=4096x4096 window=\"eye.frag\"")));
		// One frame: no look behind it has ended yet.
		startApp(world, 1);
		var painted = write("rgba8", 4 * 2, completed());
		assertEquals(Map.of(), storage.stored);
		var disk = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				// Ends by itself only where the Restart waits for it.
				disk.await(5, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		// Counts the uploads, none of which fails.
		device.fail("writeTexels", 1000);
		engine.restart();
		frame();
		// What was just looked at is not read back into the new picture.
		assertEquals(999, device.failAfter);
		device.failAt = null;
		disk.countDown();
		settle();
		assertEquals(1, keptAside);
		assertEquals(Map.of(), storage.stored);
		assertEquals(1, storage.left.size());
		engine.undoRestart();
		frame();
		assertPainted(painted);
	}

	// Two quick taps, the second on what has hardly begun.
	@Test
	public void aSecondRestartLeavesThePaintingToUndo() throws Exception {
		startApp(kept("rgba8"), 3);
		var painted = write("rgba8", 4 * 2, completed());
		engine.restart();
		beginAnew(3);
		engine.restart(true, false);
		beginAnew(3);
		assertEquals(2, keptAside);
		engine.undoRestart();
		frame();
		assertPainted(painted);
	}

	// What could not be left is not written over once it can be written.
	@Test
	public void aFullPhoneLosesNothingToARestart() throws Exception {
		startApp(kept("rgba8"), 3);
		var painted = write("rgba8", 4 * 2, completed());
		leave();
		startApp(kept("rgba8"), 1);
		// Drawn again, which the device of the tests does not.
		device.texels.put(completed(), painted);
		storage.fails = true;
		engine.restart();
		beginAnew(3);
		settle();
		assertEquals(1, storage.stored.size());
		engine.undoRestart();
		frame();
		assertPainted(painted);
		device.texels.put(completed(), painted);
		engine.restart();
		beginAnew(3);
		settle();
		storage.fails = false;
		frames(3 * 64);
		settle();
		assertEquals(1, storage.left.size());
		engine.undoRestart();
		frame();
		assertPainted(painted);
	}

	@Test
	public void undoBringsBackWhatAFullPhoneCouldNotTake()
			throws Exception {
		// Never written, and written once in an older state.
		for (boolean older : new boolean[]{false, true}) {
			storage.full = false;
			storage.stored = Map.of();
			storage.left = Map.of();
			startApp(kept("rgba8"), 1);
			if (older) {
				write("rgba8", 4 * 2, completed());
				leave();
				startApp(kept("rgba8"), 1);
			}
			storage.full = true;
			var painted = write("rgba8", 4 * 2, completed());
			painted[0] = 77 / 255f;
			engine.restart();
			beginAnew(3);
			// The second one leaves it to the first.
			engine.restart(true, false);
			beginAnew(3);
			engine.undoRestart();
			frame();
			assertPainted(painted);
			// And it is kept once there is room.
			storage.full = false;
			device.texels.put(completed(), painted);
			leave();
			startApp(kept("rgba8"), 1);
			assertPainted(painted);
		}
	}

	// What the earlier pictures are told: the seconds it changed, how long
	// the picture before stood, and when a hand came.
	@Test
	public void aWriteTellsWhatHappenedSinceTheOneBefore() throws Exception {
		var now = new long[]{1000};
		var keep = new Keep(storage, () -> now[0]);
		keep.load(List.of());
		look(keep, 1);
		assertEquals(1000, storage.since.run());
		assertEquals(1000, storage.since.stoodUntil());
		assertEquals(0, storage.since.handAt());
		// Changing all the time, the picture before stood for no time.
		now[0] += 3000;
		look(keep, 2);
		assertEquals(3000, storage.since.run());
		assertEquals(0, storage.since.stoodUntil());
		// Found the same for an hour, and then a hand came.
		now[0] += 1000;
		look(keep, 2);
		now[0] += 3_600_000;
		keep.hand();
		now[0] += 1000;
		keep.hand();
		look(keep, 3);
		assertEquals(1000, storage.since.run());
		assertEquals(now[0], storage.since.stoodUntil());
		assertEquals(now[0] - 1000, storage.since.handAt());
		// A clock set back adds nothing.
		now[0] -= 10_000_000;
		look(keep, 4);
		assertEquals(0, storage.since.run());
		assertEquals(0, storage.since.handAt());
	}

	// The looks between two writes add to the last seconds only, and these
	// reach the storage as the app is left, what is new alone.
	@Test
	public void theLastSecondsAreLookedAtAndSavedAsTheAppIsLeft()
			throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of());
		for (int i = 1; i <= 4; ++i) {
			keep.take(keep.nextLook(), 0,
					Map.of("a\n", new byte[]{(byte) i}), false, i == 1,
					null);
		}
		keep.settle();
		assertEquals(1, storage.writes);
		assertTrue(storage.steps.isEmpty());
		keep.take(keep.nextLook(), 0, Map.of("a\n", new byte[]{5}), true);
		keep.saveSeconds();
		keep.settle();
		assertEquals(4, storage.steps.size());
		keep.saveSeconds();
		keep.settle();
		assertEquals(4, storage.stepsSaved);
		// A process that starts finds them beside what it reads.
		var again = new Keep(storage);
		again.load(List.of("a\n"));
		again.take(again.nextLook(), 0, Map.of("a\n", new byte[]{6}), true);
		again.saveSeconds();
		again.settle();
		assertEquals(5, storage.steps.size());
	}

	@Test
	public void aLargeStepPutsTheNextLookLaterAndNoneIsTooLarge()
			throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of());
		var random = new java.util.Random(1);
		byte[] picture = new byte[200_000];
		take(keep, picture.clone());
		assertEquals(1_000_000_000L, keep.pause());
		random.nextBytes(picture);
		take(keep, picture.clone());
		assertEquals(4_000_000_000L, keep.pause());
		keep.saveSeconds();
		keep.settle();
		assertEquals(1, storage.steps.size());
		take(keep, new byte[(1 << 24) + 1]);
		assertEquals(keep.writePause(), keep.pause());
		Keep.trimMemory();
		keep.settle();
	}

	@Test
	public void memoryThatRunsShortWritesTheSecondsAndReadsThemBack()
			throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of());
		take(keep, new byte[]{1});
		take(keep, new byte[]{2});
		Keep.trimMemory();
		keep.settle();
		assertEquals(1, storage.steps.size());
		take(keep, new byte[]{3});
		keep.saveSeconds();
		keep.settle();
		assertEquals(2, storage.steps.size());
	}

	@Test
	public void theWayBackGoesBackAndCanBeUndone() throws Exception {
		var back = new ArrayList<Map<String, KeptStore.Value>>();
		var store = new Storage() {
			@Override
			public synchronized void goBack(
					@NonNull Map<String, KeptStore.Value> values,
					@NonNull KeptStore.Bytes of, long when) {
				back.add(values);
				stored = values;
				for (var one : values.values()) {
					bytes.put(one, of.of(one));
				}
			}
		};
		var keep = new Keep(store);
		keep.load(List.of());
		take(keep, new byte[]{1});
		take(keep, new byte[]{2});
		take(keep, new byte[]{3});
		var way = keep.way();
		assertEquals(2, way.walk().count());
		assertArrayEquals(new byte[]{3}, way.present().get("a\n"));
		int turn = keep.turn();
		keep.goBackTo(way, 0);
		assertEquals(1, back.size());
		assertArrayEquals(new byte[]{1}, keep.get("a\n"));
		assertTrue(keep.turn() != turn);
		// What was left is one step back, and all before it still there.
		take(keep, new byte[]{4});
		var after = keep.way();
		assertEquals(3, after.walk().count());
		assertArrayEquals(new byte[]{3}, after.walk().to(2).get("a\n"));
		assertArrayEquals(new byte[]{1}, after.walk().to(0).get("a\n"));
		assertTrue(keep.undo());
		// The sheet of before is of a picture that runs no more.
		assertThrows(IOException.class, () -> keep.goBackTo(way, 1));
	}

	// Full: what runs would be nowhere once it is gone back from.
	@Test
	public void nothingIsGoneBackToWhileWhatRunsCannotBeWritten()
			throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of());
		take(keep, new byte[]{1});
		storage.full = true;
		take(keep, new byte[]{2});
		var way = keep.way();
		int turn = keep.turn();
		assertThrows(IOException.class, () -> keep.goBackTo(way, 0));
		assertThrows(IOException.class, () -> keep.goBack(way, 1));
		assertEquals(turn, keep.turn());
		assertArrayEquals(new byte[]{2}, keep.get("a\n"));
	}

	@Test
	public void aStateNeverWrittenSaysHowMuchRoomItLacks() throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of());
		storage.full = true;
		take(keep, new byte[]{1, 2, 3});
		var lacking = assertThrows(KeptStore.NoRoom.class,
				() -> keep.pin(1, Set.of("a\n"), "Pond"));
		assertEquals(3, lacking.bytes);
	}

	// What waits is compared with what is free.
	@Test
	public void aWorldLargerThanTheRoomLacksRoom() throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of());
		storage.full = true;
		storage.free = 40 << 20;
		take(keep, new byte[60 << 20]);
		assertEquals(60 << 20, assertThrows(KeptStore.NoRoom.class,
				() -> keep.pin(1, Set.of("a\n"), "Pond")).bytes);
	}

	@Test
	public void whatCannotBeReadIsNotForLackOfRoom() throws Exception {
		var keep = new Keep(storage);
		storage.unreadable = true;
		storage.full = true;
		keep.load(List.of());
		assertFalse(assertThrows(IOException.class, () -> keep.pin(1,
				Set.of("a\n"), "Pond")) instanceof KeptStore.NoRoom);
	}

	@Test
	public void theSecondsOutliveARestartAndItsUndo() throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of());
		take(keep, new byte[]{1});
		take(keep, new byte[]{2});
		assertTrue(keep.restart(false));
		take(keep, new byte[]{9});
		assertTrue(keep.undo());
		take(keep, new byte[]{2});
		var walk = keep.way().walk();
		assertEquals(3, walk.count());
		assertArrayEquals(new byte[]{9}, walk.to(2).get("a\n"));
		assertArrayEquals(new byte[]{1}, walk.to(0).get("a\n"));
	}

	// What is looked at is in the textures alone, and goes as it came.
	@Test
	public void aPreviewIsPutBackAndWrittenNowhere() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		assertTrue(engine.keepNow(run.keep));
		settle();
		var way = run.keep.way();
		var name = way.present().keySet().iterator().next();
		var other = new LinkedHashMap<>(way.present());
		other.put(name, new byte[way.present().get(name).length]);
		var ended = new boolean[1];
		assertTrue(engine.preview(run.keep, other, () -> ended[0] = true));
		assertTexels("shown", new float[pixels.length],
				device.texels.get(completed()));
		int writes = storage.writes;
		engine.endPreview();
		assertTexels("put back", pixels, device.texels.get(completed()));
		assertFalse(ended[0]);
		// The engine ends it where it has to look, as on leaving.
		engine.preview(run.keep, other, () -> ended[0] = true);
		leave();
		assertTrue(ended[0]);
		assertEquals(writes, storage.writes);
		startApp(kept("rgba8"), 1);
		assertTexels("opened again", pixels,
				device.texels.get(readBySim()));
	}

	// A shader somebody paused: Cancel shows the frame it stood at, with its
	// clock and the passes that are not kept as they were.
	@Test
	public void cancelStepsNothing() throws Exception {
		startApp(kept("rgba8"), 3);
		engine.setPaused(true);
		frame();
		float[] pixels = write("rgba8", 4 * 2, completed());
		float[] clock = last("sim.frag");
		var way = run.keep.way();
		var other = new LinkedHashMap<>(way.present());
		other.replaceAll((name, bytes) -> new byte[bytes.length]);
		for (int i = 0; i < 3; ++i) {
			assertTrue(engine.preview(run.keep, other, () -> {
			}));
			frame();
		}
		assertTrue(engine.preview(run.keep, null, () -> {
		}));
		engine.endPreview();
		int draws = device.draws.size();
		frame();
		assertEquals(0, drawsOf("self", draws));
		engine.step();
		frame();
		assertTexels("stepped from what stood", pixels,
				device.texels.get(readBySim()));
		assertEquals(clock[0], last("sim.frag")[0], 0f);
		assertEquals(clock[2] + 1, last("sim.frag")[2], 0f);
	}

	private static void take(@NonNull Keep keep, byte[] bytes) {
		keep.take(keep.nextLook(), 0, Map.of("a\n", bytes), false);
		keep.settle();
	}

	private static void look(@NonNull Keep keep, int pixel) {
		keep.take(keep.nextLook(), 0,
				Map.of("a\n", new byte[]{(byte) pixel}), false);
		keep.settle();
	}

	@Test
	public void undoOfWhatWasNotWrittenHasTheNamesOfNow() throws Exception {
		var bytes = new byte[]{1};
		var keep = new Keep(storage);
		keep.load(List.of());
		storage.full = true;
		storage.onWrite = keep::done;
		keep.take(keep.nextLook(), 0, Map.of("a.frag\nc", bytes), false);
		assertTrue(keep.restart(false));
		keep.renamed(ProjectPath.of("a.frag"), ProjectPath.of("b.frag"));
		assertTrue(keep.undo());
		assertArrayEquals(bytes, keep.get("b.frag\nc"));
		assertNull(keep.get("a.frag\nc"));
	}

	@Test
	public void undoTakesTheWarningBack() throws Exception {
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		startApp(kept("rgba8"), 1);
		settle();
		storage.fails = true;
		engine.restart();
		beginAnew(3);
		settle();
		frame();
		assertEquals(1, count("cannot be written"));
		storage.fails = false;
		engine.undoRestart();
		frame();
		settle();
		assertEquals(1, storage.stored.size());
		int writes = storage.writes;
		frames(5 * 64);
		settle();
		frame();
		assertEquals("writes since: " + (storage.writes - writes), 0,
				count("cannot be written"));
	}
	@Test
	public void aRestartAfterUndoInOneFrameKeepsThePainting()
			throws Exception {
		startApp(kept("rgba8"), 3);
		var painted = write("rgba8", 4 * 2, completed());
		engine.restart(false, false);
		beginAnew(3);
		engine.undoRestart();
		engine.restart(false, false);
		beginAnew(3);
		settle();
		engine.undoRestart();
		frame();
		assertPainted(painted);
	}
	// The one before had nothing to put aside, or its Undo was used.
	@Test
	public void againWithoutAnUndoPutsThePaintingAside() throws Exception {
		startApp(kept("rgba8"), 3);
		var painted = write("rgba8", 4 * 2, completed());
		engine.restart(true, false);
		beginAnew(3);
		engine.undoRestart();
		frame();
		painted = write("rgba8", 4 * 2, completed());
		engine.restart(true, false);
		beginAnew(3);
		engine.undoRestart();
		frame();
		assertPainted(painted);
	}

	@Test
	public void withNothingKeptARestartOffersNothing() throws Exception {
		startApp(sim(""), 3);
		engine.restart();
		frames(2);
		engine.undoRestart();
		frames(2);
		assertEquals(0, keptAside);
	}

	private void assertPainted(float[] painted) {
		assertArrayEquals(painted, device.texels.get(readBySim()), 0f);
	}

	// Frames of a garden begun anew: no texture has the painting any more.
	private void beginAnew(int frames) throws Exception {
		frame();
		device.texels.clear();
		frames(frames - 1);
	}

	// A look that ended while the one before it was being written.
	@Test
	public void eachIsWrittenWithItsOwnBytes() throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of("a\n"));
		var held = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				held.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		for (byte i = 0; i < 5; ++i) {
			keep.take(keep.nextLook(), 0, Map.of("a\n", new byte[]{i}), false);
		}
		held.countDown();
		settle();
		for (var one : storage.bytes.entrySet()) {
			assertEquals(KeptStore.Value.of(one.getValue()), one.getKey());
		}
		assertEquals(KeptStore.Value.of(new byte[]{4}),
				storage.stored.get("a\n"));
	}

	// The build that draws has the old name, the next one the new.
	@Test
	public void aRenamedPassGoesOn() throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		int reads = device.reads;
		run.keep.renamed(ProjectPath.of("sim.frag"),
				ProjectPath.of("sand.frag"));
		engine.setPlan(TestProjects.prepare("main.frag", TestProjects.lines(
				"#pragma se input \"sand.frag\"", "uniform sampler2D sim;",
				"void main() { gl_FragColor = texture2D(sim, vec2(0.0)); }"),
				"sand.frag", past(KEEP)), 1f, run, null);
		frame();
		assertTexels("renamed", pixels, device.texels.get(readBySim()));
		assertEquals(reads, device.reads);
		leave();
		assertEquals("sand.frag", storage.stored.keySet().iterator().next()
				.split("\n")[0]);
	}

	@Test
	public void anEditAndATurnGoOnFromTheFrameBefore() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		// Drawn at once, as all of it is in memory.
		engine.setPlan(sim(KEEP + "\n// edited"), 1f, run, null);
		frame();
		assertTexels("edit", pixels, device.texels.get(readBySim()));
		pixels = write("rgba8", 4 * 2, completed());
		engine.onSurfaceChanged(4, 8);
		frame();
		assertTexels("turn", pixels, device.texels.get(readBySim()));
	}

	// A text an input reads is a file of the build like any other.
	@Test
	public void anEditOfATextKeepsThePainting() throws Exception {
		startApp(painting("one"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		engine.setPlan(painting("three"), 1f, run, null);
		// The text is made off the GL thread.
		frame();
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				thread.join();
			}
		}
		frames(2);
		assertTexels("text", pixels, device.texels.get(readBySim()));
		assertEquals(5, device.wholes.get(device.wholes.size() - 1).width());
	}

	@NonNull
	private Preparation painting(@NonNull String text) {
		return prepare("main.frag", lines("#pragma se input \"sim.frag\"",
				"uniform sampler2D sim;",
				"void main() { gl_FragColor = texture2D(sim, vec2(0.0)); }"),
				"sim.frag", lines("#version 300 es",
						"precision highp float;", KEEP,
						"out vec4 c;",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;",
						"#pragma se input \"a.txt\"",
						"uniform highp usampler2D a;",
						"void main() { c = texture(self, vec2(0)) + " +
								"vec4(texelFetch(a, ivec2(0), 0).r); }"),
				"a.txt", text);
	}

	// Nor is anything read, neither from the GPU nor from the storage.
	@Test
	public void anEditElsewhereWaitsForNothing() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		settle();
		device.fencesPass = false;
		int reads = device.reads;
		for (int i = 0; i < 5; ++i) {
			engine.setPlan(sim(KEEP + "\n// " + i), 1f, run, null);
			frame();
			assertTexels("" + i, pixels, device.texels.get(readBySim()));
			device.texels.put(completed(), pixels.clone());
		}
		// A look that was under way may have been asked for.
		assertTrue("" + (device.reads - reads), device.reads - reads <= 1);
		assertEquals(0, storage.reads);
	}

	// What is wrong with the storage must not cost what it has.
	@Test
	public void whatCannotBeReadIsNotWrittenOver() throws Exception {
		startApp(kept("rgba8"), 3);
		leave();
		var before = storage.stored;
		int writes = storage.writes;
		storage.unreadable = true;
		startApp(kept("rgba8"), 9);
		storage.unreadable = false;
		write("rgba8", 4 * 2, completed());
		engine.setPlan(sim(KEEP + "\n// edited"), 1f, run, null);
		frames(9);
		leave();
		assertEquals(1, count("cannot be read now"));
		assertEquals(writes, storage.writes);
		assertEquals(before, storage.stored);
	}

	// Another shader that does not build takes the picture away.
	@Test
	public void aBrokenShaderTakesNothingAlong() throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		device.failAt = "createProgram";
		engine.setPlan(sim(""), 1f, "other.frag", null);
		frames(2);
		device.failAt = null;
		settle();
		startApp(kept("rgba8"), 1);
		assertTexels("back", pixels, device.texels.get(readBySim()));
	}

	// The keyboard makes the picture smaller: nothing is read for it.
	@Test
	public void anotherSizeOfTheScreenReadsNothing() throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		int reads = device.reads;
		engine.onSurfaceChanged(8, 3);
		// Before a frame, too.
		engine.onSurfaceChanged(8, 2);
		engine.setPlan(sim(KEEP + "\n// edited"), 1f, run, null);
		frame();
		assertTexels("smaller", pixels, device.texels.get(readBySim()));
		assertEquals(reads, device.reads);
	}

	// On the way only: a shader that runs holds none of it in the heap.
	@Test
	public void nothingStaysInMemoryButWhileItIsOutOfSight()
			throws Exception {
		startApp(kept("rgba8"), 9);
		settle();
		assertEquals(0, run.keep.held());
		leave();
		assertEquals(1, run.keep.held());
		// The context stayed.
		frames(3);
		settle();
		assertEquals(0, run.keep.held());
		startApp(kept("rgba8"), 3);
		settle();
		assertEquals(0, run.keep.held());
		// Another shader runs.
		engine.setPlan(sim(""), 1f, "other.frag", null);
		frame();
		settle();
		assertEquals(0, run.keep.held());
	}

	@Test
	public void twoPassesKeepEachItsOwn() throws Exception {
		var two = TestProjects.prepare("main.frag", TestProjects.lines(
				"#pragma se input \"a.frag\"", "uniform sampler2D a;",
				"#pragma se input \"b.frag\"", "uniform sampler2D b;",
				"void main() { gl_FragColor = texture2D(a, vec2(0.0)) + " +
						"texture2D(b, vec2(0.0)); }"),
				"a.frag", past(KEEP),
				"b.frag", past(KEEP.replace("keep", "format=r16f keep")));
		startApp(two, 3);
		float[] b = write("r16f", 4 * 2, device.draws.get(lastPast(1))
				.target());
		float[] a = write("rgba8", 4 * 2, device.draws.get(lastPast(2))
				.target());
		leave();
		assertEquals(2, storage.stored.size());
		startApp(two, 1);
		for (int back = 1; back <= 2; ++back) {
			var draw = device.draws.get(lastPast(back));
			assertTexels("" + back, back == 1 ? b : a,
					device.texels.get(draw.units().get(unit(draw, "self"))));
		}
	}

	// Full screen beside the editor: both draw it, the last look counts.
	@Test
	public void twoScreensOfOneShaderDoNotLoseIt() throws Exception {
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		var first = engine;
		engine = engine();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(kept("rgba8"), 1f, run, null);
		frames(3);
		var pixels = write("rgba8", 4 * 2, completed());
		device.texels.put(completed(), pixels);
		leave();
		engine = first;
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		frames(3);
		leave();
		startApp(kept("rgba8"), 1);
		assertNotNull(device.texels.get(readBySim()));
	}

	// While somebody types 8x2 it is 4x2 again; nothing of it is lost.
	@Test
	public void anotherSizeStartsAnewAndTheOldOneStays() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		engine.setPlan(sim(KEEP.replace("4x2", "8x2")), 1f, run, null);
		frame();
		assertNull(device.texels.get(readBySim()));
		engine.setPlan(sim(KEEP), 1f, run, null);
		frame();
		assertTexels("back", pixels, device.texels.get(readBySim()));
	}

	@Test
	public void whatIsNotKeptStartsAnew() throws Exception {
		startApp(sim("#pragma se pass size=4x2"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		assertEquals(0, storage.writes);
	}

	@Test
	public void damageAndAFullPhoneAreSaidOnceAtTheLine() throws Exception {
		storage.damaged = true;
		storage.fails = true;
		startApp(kept("rgba8"), 2);
		assertEquals(said.toString(), 1, count("is damaged"));
		frames(8);
		settle();
		frames(60);
		settle();
		assertEquals(said.toString(), 1, count("cannot be written"));
		// Once there is room, all of it is written, and that is taken back.
		storage.fails = false;
		frames(5 * 64);
		settle();
		frame();
		assertEquals(1, storage.stored.size());
		assertEquals(said.toString(), 0, count("cannot be written"));
	}

	// Android 6 cannot read a picture without a wait: it does on leaving.
	@Test
	public void withoutTheCallItIsReadOnLeavingOnly() throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 40);
		settle();
		assertEquals(0, storage.writes);
		leave();
		assertEquals(1, storage.writes);
	}

	// Too little memory, or an error of the GPU.
	@Test
	public void whatCannotBeReadAtAPauseIsSaidAndTriedAgain()
			throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		device.readsBack = false;
		engine.setPaused(true);
		frame();
		settle();
		frame();
		assertEquals(0, storage.writes);
		assertEquals(said.toString(), 1, count("cannot be written"));
		// The picture that stands, as no frame is drawn before.
		device.readsBack = true;
		leave();
		assertEquals(1, storage.writes);
		frame();
		assertEquals(said.toString(), 0, count("cannot be written"));
	}

	// A build that has all it asked for says so at any moment.
	@Test
	public void whatIsBeingWrittenIsNotDropped() throws Exception {
		var bytes = new byte[]{1};
		var keep = new Keep(storage);
		keep.load(List.of());
		storage.fails = true;
		storage.onWrite = keep::done;
		keep.take(keep.nextLook(), 0, Map.of("a\n", bytes), false);
		settle();
		assertArrayEquals(bytes, keep.get("a\n"));
	}

	// Also of the same picture, which has nothing to write.
	@Test
	public void theWarningGoesOnceItWasReadAgain() throws Exception {
		var keep = new Keep(storage);
		keep.load(List.of());
		keep.take(keep.nextLook(), 0, Map.of("a\n", new byte[]{1}), false);
		keep.missed();
		settle();
		assertNotNull(keep.problem());
		keep.take(keep.nextLook(), 0, Map.of("a\n", new byte[]{1}), false);
		settle();
		assertNull(keep.problem());
		assertEquals(1, storage.writes);
	}

	@Test
	public void aRestartBehindALoadThatFailsEndsNothing() throws Exception {
		var first = new Keep(storage);
		first.load(List.of());
		first.take(first.nextLook(), 0, Map.of("a\n", new byte[]{1}), false);
		settle();
		var keep = new Keep(storage);
		keep.load(List.of());
		var held = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				held.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		var crash = new AtomicReference<Throwable>();
		var before = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler((t, e) -> crash.set(e));
		try {
			storage.bytesFail = true;
			var loader = new Thread(() -> keep.load(List.of("a\n")));
			loader.start();
			while (loader.getState() != Thread.State.WAITING) {
				Thread.yield();
			}
			assertTrue(keep.restart(false));
			held.countDown();
			loader.join();
			settle();
		} finally {
			Thread.setDefaultUncaughtExceptionHandler(before);
		}
		assertNull(crash.get());
		// It was never left: Undo reads it again.
		storage.bytesFail = false;
		assertTrue(keep.undo());
		assertArrayEquals(new byte[]{1}, keep.get("a\n"));
	}

	@Test
	public void anotherShaderThatLoadsCostsNoReadAFrame()
			throws Exception {
		startApp(kept("rgba8"), 3);
		settle();
		var release = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				release.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		device.copiesTexels = false;
		int reads = device.reads;
		engine.setPlan(kept("rg8"), 1f, new Run(new Keep(new Storage())),
				null);
		frames(20);
		int during = device.reads - reads;
		release.countDown();
		settle();
		assertTrue("reads in 20 frames: " + during, during <= 1);
	}
	@Test
	public void anOvertakenShaderHoldsNothing() throws Exception {
		startApp(kept("rgba8"), 3);
		leave();
		var a = new Run(new Keep(storage));
		engine = engine();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		var release = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				release.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		engine.setPlan(kept("rgba8"), 1f, a, null);
		engine.drawFrame();
		engine.setPlan(sim(""), 1f, "other.frag", null);
		engine.drawFrame();
		release.countDown();
		// Its loader thread queues the read; wait for it without a clock.
		while (a.keep.held() == 0 && loaderRuns()) {
			settle();
		}
		settle();
		frames(8);
		settle();
		assertEquals(0, a.keep.held());
	}
	private static boolean loaderRuns() {
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				return true;
			}
		}
		return false;
	}
	// The GPU gives four numbers a pixel of any format, and has them all at
	// once: what is too much for that is read on leaving.
	@Test
	public void aLookTakesNoMoreOfTheGpuThanIsFair() {
		var keep = new Keep(storage);
		var look = new KeepLook(device);
		assertFalse(look.begin(List.of(new KeepLook.Part("a",
				ProjectPath.of("sim.frag"), 0, HostDirective.Format.R16F, null,
				0, 2048, 4096)), keep, 0, true, null, null));
		assertFalse(look.isBusy());
	}

	private Preparation kept(@NonNull String format) {
		return sim(KEEP.replace("keep", "format=" + format + " keep"));
	}

	// A new process: nothing but the storage is left.
	private void startApp(@NonNull Preparation preparation, int frames)
			throws Exception {
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		device.texels.clear();
		run = new Run(new Keep(storage));
		engine = engine();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(@NonNull List<ProjectDiagnostic> all) {
				said.clear();
				for (var one : all) {
					said.add(one.file() + ":" + one.line() + " " +
							one.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onRestarted(boolean undoable) {
				++restarts;
				keptAside += undoable ? 1 : 0;
			}

			@Override
			public void onRestartHeld() {
				++held;
			}
		});
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.limitPicture(ceiling, false);
		engine.setPlan(preparation, 1f, run, null);
		boolean keeps = false;
		for (var pass : preparation.plan().passes()) {
			keeps |= pass.keep() != null;
		}
		if (keeps) {
			awaitBuild();
		} else {
			// Built within the frame; nothing asks for another.
			frame();
		}
		frames(frames - 1);
	}

	private void awaitBuild() throws Exception {
		awaitKept();
		frame();
	}

	// What it kept is read on another thread, which then asks for a frame, as
	// this one may for other reasons. Held until the frame that asked is
	// over, so it is always the next one that draws the new build.
	private void awaitKept() throws Exception {
		var over = new CountDownLatch(1);
		var ready = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				over.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		var draws = Thread.currentThread();
		engine.setRenderRequester(() -> {
			if (Thread.currentThread() != draws) {
				ready.countDown();
			}
		});
		engine.drawFrame();
		over.countDown();
		ready.await();
		engine.setRenderRequester(null);
	}

	private void leave() throws Exception {
		engine.keepState();
		engine.onHidden();
		settle();
	}

	// What was handed to the other thread is done, and what that handed on.
	private void settle() throws Exception {
		for (int i = 0; i < 2; ++i) {
			var done = new CountDownLatch(1);
			Keep.later(done::countDown);
			done.await();
		}
	}

	private int count(@NonNull String words) {
		int count = 0;
		for (var one : said) {
			count += one.startsWith("sim.frag:2 ") && one.contains(words)
					? 1 : 0;
		}
		return count;
	}

	// Numbers of the format in each of pixels of the texture.
	private float[] write(@NonNull String format, int pixels, int texture) {
		var all = write(format, texture);
		var some = java.util.Arrays.copyOf(all, pixels * 4);
		device.texels.put(texture, some);
		return some;
	}

	private static Preparation world() {
		return prepare("main.frag", lines("#pragma se input \"sim.frag\"",
				"uniform sampler2D sim;", "uniform int frame;",
				"void main() { gl_FragColor = texture2D(sim, vec2(0.0)) * " +
						"float(frame); }"),
				"eye.frag", lines("#version 300 es",
						"#pragma se pass size=1x1", "out uvec2 corner;",
						"void main() { corner = uvec2(0); }"),
				"sim.frag", past(KEEP.replace("4x2",
						"4x2 world=4096x4096 window=\"eye.frag\"")));
	}

	// There nothing else is written while it runs.
	@Test
	@Config(sdk = 23)
	public void aFullWorldIsWrittenAgainAfterAFailure() throws Exception {
		var pages = fullWorld();
		storage.fails = true;
		write("rgba8", 4 * 2, completed());
		// At once, as the window stands.
		ReflectionHelpers.setField(engine, "looked", now);
		frame();
		settle();
		assertEquals(1, storage.writes);
		assertTrue(pages.isBehind());
		storage.fails = false;
		now += 65 * SECOND;
		frame();
		settle();
		afterPages();
		assertFalse(pages.isBehind());
		assertTrue(KeptWorld.isIn(storage.stored.keySet()));
	}

	// Each would wait for the GPU, for nothing.
	@Test
	@Config(sdk = 23)
	public void aFullWorldThatCannotBeReadIsNotReadInEveryFrame()
			throws Exception {
		fullWorld();
		device.readsBack = false;
		int before = run.keep.nextLook();
		ReflectionHelpers.setField(engine, "looked", now);
		long start = now;
		for (int i = 0; i < 40; ++i) {
			frame();
		}
		int looks = run.keep.nextLook() - before - 1;
		// The first at once, then one a second, as nothing is written.
		assertTrue(looks + " in " + (now - start), looks > 1 &&
				looks <= 1 + (now - start) / SECOND);
	}

	private WorldPages fullWorld() throws Exception {
		device.copiesTexels = false;
		startApp(world(), 3);
		var shaders = (ShaderSwap<?, ?>) ReflectionHelpers.getField(engine,
				"shaders");
		var window = ((PlanRuntime) shaders.current()).looksAtWorld().window();
		// As in the app, with less memory.
		var pages = new WorldPages(window.layers(), 1, 1 << 17, run.keep);
		ReflectionHelpers.setField(window, "pages", pages);
		var pixels = new byte[4 * 65536];
		new Random(37).nextBytes(pixels);
		pages.put(new WorldWindow.Part(256, 0, 256, 256), pixels, () -> {
		});
		afterPages();
		assertTrue(pages.isBehind());
		return pages;
	}

	private static void afterPages() throws Exception {
		var done = new CountDownLatch(1);
		WorldPages.worker.execute(done::countDown);
		done.await();
	}

	// Each would hold the window once more, and a storage that hangs gives
	// none of it back.
	@Test
	public void aWorldIsNotLookedAtWhileItIsWritten() throws Exception {
		startApp(world(), 3);
		settle();
		var gate = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				gate.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		int before = run.keep.nextLook();
		try {
			for (int i = 0; i < 45; ++i) {
				now += 65 * SECOND;
				frame();
				afterPages();
			}
			// Nor is a picture at rest drawn all the time for that.
			var shaders = (ShaderSwap<?, ?>) ReflectionHelpers.getField(engine,
					"shaders");
			long next = ReflectionHelpers.callInstanceMethod(engine, "nextLook",
					ReflectionHelpers.ClassParameter.from(PlanRuntime.class,
							shaders.current()),
					ReflectionHelpers.ClassParameter.from(long.class, now));
			assertEquals(now + SECOND, next);
		} finally {
			gate.countDown();
		}
		assertEquals(before + 2, run.keep.nextLook());
		settle();
		for (int i = 0; i < 9; ++i) {
			now += 65 * SECOND;
			frame();
			afterPages();
			settle();
		}
		assertTrue(run.keep.nextLook() > before + 3);
	}
}
