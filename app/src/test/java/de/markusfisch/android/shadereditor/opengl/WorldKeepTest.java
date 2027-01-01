package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.annotation.NonNull;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.util.AbstractList;
import java.util.HashMap;
import java.util.HashSet;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.opengl.WorldTest.Large;
import de.markusfisch.android.shadereditor.opengl.WorldTest.Screen;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.KeptWorld;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.TestStores;

/** A world outlives the app: the same as WorldTest compares, from files. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class WorldKeepTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private final Random random = new Random(4);
	private final long[] free = {Long.MAX_VALUE};
	private final Executor worker = WorldPages.worker;
	private ExecutorService pool;
	private File root;
	private Keep keep;
	private Screen screen;
	private KeepLook look;
	// Whether there is no memory to read a page of the world.
	private boolean noMemory;
	private volatile boolean noHeap;
	// Run as a page is read from the storage.
	private Runnable reading;
	private boolean loading;
	// As the wallpaper's copy.
	private boolean copy;

	@Before
	public void setUp() throws Exception {
		pool = Executors.newSingleThreadExecutor();
		WorldPages.worker = pool;
		root = folder.newFolder();
	}

	@After
	public void tearDown() {
		keep.settle();
		WorldPages.worker = worker;
		pool.shutdown();
	}

	private Keep keep(boolean readOnly) {
		var shader = new KeptStorage.Shader() {
			@NonNull
			@Override
			public KeptStore store() {
				return TestStores.kept(root, free);
			}

			@NonNull
			@Override
			public ProjectPath path() {
				return ProjectPath.of("main.frag");
			}
		};
		Keep.Storage storage = copy ? KeptStorage.ofCopy(shader, readOnly)
				: readOnly ? KeptStorage.readOnly(shader)
				: new KeptStorage(shader);
		return new Keep(mayLackMemory(storage));
	}

	// storage, but with noMemory no page of a world can be read: what the
	// lists name is read, pages are what no list names.
	@NonNull
	private Keep.Storage mayLackMemory(@NonNull Keep.Storage storage) {
		var named = new HashSet<Object>();
		return (Keep.Storage) Proxy.newProxyInstance(
				Keep.Storage.class.getClassLoader(),
				new Class<?>[]{Keep.Storage.class}, (proxy, method, args) -> {
					if (reading != null && method.getName().equals("bytes") &&
							!named.contains(args[0])) {
						reading.run();
					}
					if (noMemory && method.getName().equals("bytes") &&
							!named.contains(args[0])) {
						if (loading) {
							// So the first frame asks for them again.
							return null;
						}
						throw new OutOfMemoryError("test");
					}
					try {
						var result = method.invoke(storage, args);
						if (result instanceof KeptStore.Kept kept) {
							named.addAll(kept.values().values());
						}
						return result;
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}

	// A new run of the app: nothing but the storage is left.
	private void start(@NonNull Screen device, boolean readOnly) {
		screen = device;
		keep = keep(readOnly);
		look = new KeepLook(device);
		var engine = WorldTest.link(device, "", "");
		engine.runtime.setKeep(keep, null);
		loading = true;
		keep.load(engine.runtime.keptNames());
		loading = false;
		engine.resize(WorldTest.WIDTH, WorldTest.HEIGHT);
	}

	private void draw(int frames) throws Exception {
		for (int i = 0; i < frames; ++i) {
			pool.submit(() -> {
			}).get();
			WorldTest.draw(screen, 1);
		}
	}

	private void go(int x, int y) throws Exception {
		screen.wishX = x;
		screen.wishY = y;
		draw(5);
		WorldTest.assertAt(screen, x, y);
	}

	private void wander(int count) throws Exception {
		for (int i = 0; i < count; ++i) {
			screen.wishX = random.nextInt(WorldTest.WORLD_WIDTH);
			screen.wishY = random.nextInt(WorldTest.WORLD_HEIGHT);
			draw(1 + random.nextInt(5));
		}
	}

	// As the world is now, for a device that starts from it: outside its
	// window as it was left, and the window where it is.
	private static Screen like(@NonNull Screen now) {
		var next = new Screen(like(now.cells), like(now.small));
		next.cornerX = next.wishX = now.cornerX;
		next.cornerY = next.wishY = now.cornerY;
		next.drawn = now.drawn;
		next.ahead = now.ahead;
		next.twin = now.twin != null ? like(now.twin) : null;
		return next;
	}

	private static Large like(@NonNull Large now) {
		var next = new Large(now.share, now.format, now.seed).keep();
		next.last = now.last.clone();
		next.before = now.last.clone();
		return next;
	}

	private void leave() {
		var build = screen.engine.runtime;
		assertTrue(look.now(build.looksAt(), keep, build.stateTurn(), null,
				false, null, build.looksAtWorld()));
		keep.settle();
		assertNull(keep.problem());
	}

	@Test
	public void itIsThereAgainAfterTheAppsEnd() throws Exception {
		var all = Format.values();
		for (int i = 0; i < all.length; ++i) {
			root = folder.newFolder();
			var device = WorldTest.screen(1 << i % 4, all[i],
					all[all.length - 1 - i]);
			device.copiesTexels = i % 3 != 0;
			for (int run = 0; run < 4; ++run) {
				start(device, false);
				wander(6);
				leave();
				device = like(screen);
				device.copiesTexels = i % 3 != 0;
			}
			start(device, false);
			draw(1);
			WorldTest.assertAt(screen, device.cornerX, device.cornerY);
			wander(6);
		}
	}

	// Killed: what a look behind the frames took is of the frame it began
	// in, wherever the window went until it was written.
	@Test
	public void aLookIsOfOneFrameWhileTheWindowGoesOn() throws Exception {
		var device = WorldTest.screen(2, Format.RGBA8, Format.R16F);
		for (int run = 0; run < 12; ++run) {
			start(device, false);
			screen.slow = 1 + run % 3;
			wander(5);
			var build = screen.engine.runtime;
			device = like(screen);
			assertTrue(look.begin(build.looksAt(), keep, build.stateTurn(),
					true, null, build.looksAtWorld()));
			for (int i = 0; look.isBusy(); ++i) {
				assertTrue("never ends", i < 200);
				wander(1);
				assertTrue(look.step());
			}
			keep.settle();
			assertNull(keep.problem());
		}
	}

	// The phone is turned, and the app is left before the next frame: what was
	// drawn since the last write is not lost, though a turn writes nothing.
	@Test
	public void aTurnIsNoWriteAndLosesNothing() throws Exception {
		var device = WorldTest.screen(2, Format.RGBA8, Format.R16F);
		for (int run = 0; run < 6; ++run) {
			start(device, false);
			wander(5);
			leave();
			wander(5);
			screen.engine.resize(20 + run % 2, 20);
			assertTrue(screen.engine.runtime.staysKept());
			assertTrue(screen.engine.runtime.needsFrame());
			if (run > 2) {
				wander(5);
			}
			leave();
			device = like(screen);
		}
	}

	// A file more gives the passes other places. The new build goes on with
	// what the old one has in memory, while the storage does nothing at all.
	@Test
	public void anEditThatMovesThePassesWaitsForNoWrite() throws Exception {
		var device = WorldTest.screen(2, Format.RGBA8, Format.R16F);
		device.twin = new Large(.5, Format.R16F, 2).keep();
		start(device, false);
		wander(5);
		leave();
		var gl = Executors.newSingleThreadExecutor();
		for (int edit = 0; edit < 4; ++edit) {
			wander(5);
			var before = screen.engine.runtime;
			var gate = new CountDownLatch(1);
			Keep.later(() -> {
				try {
					gate.await();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
			try {
				screen.more = !screen.more;
				screen.ahead = edit % 4 > 1;
				var engine = WorldTest.link(screen, "", "");
				engine.runtime.setKeep(keep, before);
				engine.frame.width = WorldTest.WIDTH;
				engine.frame.height = WorldTest.HEIGHT;
				engine.frame.surfaceWidth = WorldTest.WIDTH;
				engine.frame.surfaceHeight = WorldTest.HEIGHT;
				engine.runtime.createTargets(WorldTest.WIDTH,
						WorldTest.HEIGHT, before, before, engine.diagnostics);
				assertFalse(before.handsOnKept(engine.runtime));
				assertTrue(look.now(before.looksAt(), keep,
						before.stateTurn(), null, true, null,
						before.looksAtWorld()));
				before.release();
				int x = screen.cornerX;
				int y = screen.cornerY;
				for (var of : screen.all()) {
					of.before = of.last.clone();
				}
				screen.x = -1;
				gl.submit(() -> {
					draw(1);
					return null;
				}).get(60, TimeUnit.SECONDS);
				WorldTest.assertAt(screen, x, y);
			} finally {
				gate.countDown();
			}
			wander(5);
		}
		gl.shutdown();
		leave();
		start(like(screen), false);
		wander(3);
	}

	// The pages have the outputs in the order they were drawn in when the
	// world began, which an edit or a renamed pass changes.
	@Test
	public void anotherOrderOfThePassesIsTheSameWorld() throws Exception {
		var device = WorldTest.screen(2, Format.RGBA8, Format.R16F);
		device.twin = new Large(.5, Format.R16F, 2).keep();
		var order = "";
		for (int run = 0; run < 4; ++run) {
			device.ahead = run % 2 > 0;
			start(device, false);
			assertEquals(device.ahead, screen.engine.runtime.passes().stream()
					.map(pass -> pass.pass.target().file().toString())
					.filter("small.frag twin.frag"::contains)
					.findFirst().get().equals("twin.frag"));
			wander(6);
			leave();
			var names = String.join("", screen.engine.runtime.keptNames());
			assertEquals(run == 0 ? names : order, names);
			order = names;
			device = like(screen);
		}
	}

	@Test
	public void undoOfARestartHasTheWorldAgain() throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		wander(8);
		leave();
		wander(3);
		leave();
		var before = like(screen);
		var build = screen.engine.runtime;

		assertTrue(keep.restart(false));
		build.restart();
		screen.sow(false);
		screen.x = -1;
		screen.wishX = screen.wishY = 0;
		draw(1);
		WorldTest.assertAt(screen, 0, 0);
		wander(8);
		leave();

		assertTrue(keep.undo());
		build.restart();
		screen.cells.last = before.cells.last;
		screen.cells.before = before.cells.before;
		screen.small.last = before.small.last;
		screen.small.before = before.small.before;
		screen.cornerX = screen.wishX = before.cornerX;
		screen.cornerY = screen.wishY = before.cornerY;
		screen.x = -1;
		draw(1);
		WorldTest.assertAt(screen, before.cornerX, before.cornerY);
		wander(8);
	}

	@Test
	public void aWorldThereWasNoMemoryToReadIsNotWrittenOver()
			throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		wander(6);
		go(0, 0);
		leave();
		var was = like(screen);
		noMemory = true;
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		screen.x = -1;
		draw(1);
		noMemory = false;
		assertEquals(Said.Kind.KEEP_NOT_READ, keep.problem().kind());
		var build = screen.engine.runtime;
		look.now(build.looksAt(), keep, build.stateTurn(), null, false, null,
				build.looksAtWorld());
		keep.settle();
		start(was, false);
		draw(1);
		WorldTest.assertAt(screen, 0, 0);
	}

	@Test
	public void theWindowWaitsWhileThereIsNoMemoryForAPage() throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		go(0, 0);
		go(64, 64);
		leave();
		// With no room for pages they stay on the storage only, from the
		// next write on.
		Object window = screen.engine.runtime.looksAtWorld().window();
		ReflectionHelpers.setField(ReflectionHelpers.getField(window, "pages"),
				"limit", 0L);
		leave();
		draw(1);
		// As the engine does once the build has drawn: nor in memory there.
		keep.done();
		noMemory = true;
		// Back to where it was before.
		screen.wishX = screen.wishY = 0;
		draw(6);
		WorldTest.assertAt(screen, 64, 64);
		keep.settle();
		assertEquals(Said.Kind.WORLD_NOT_READ, keep.problem().kind());
		noMemory = false;
		// The next look has it try again.
		var build = screen.engine.runtime;
		assertTrue(look.now(build.looksAt(), keep, build.stateTurn(), null,
				false, null, build.looksAtWorld()));
		// With no room for pages the window stands until that is stored.
		keep.settle();
		draw(6);
		WorldTest.assertAt(screen, 0, 0);
		keep.settle();
		assertNull(keep.problem());
	}

	// The phone turns while the window waits for such a page. anew: a past of
	// the window's size starts anew then.
	@Test
	public void aTurnWhileAPageCannotBeReadLosesNothing() throws Exception {
		for (boolean anew : new boolean[]{false, true}) {
			root = folder.newFolder();
			start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
			go(0, 0);
			go(64, 64);
			leave();
			Object window = screen.engine.runtime.looksAtWorld().window();
			ReflectionHelpers.setField(ReflectionHelpers.getField(window,
					"pages"), "limit", 0L);
			leave();
			draw(1);
			keep.done();
			noMemory = true;
			screen.wishX = screen.wishY = 0;
			draw(2);
			turn(30, 20, anew);
			// What the turn's look could not store is told from the disk
			// thread and then the worker: before what the frames find.
			keep.settle();
			draw(6);
			WorldTest.assertAt(screen, 64, 64);
			keep.settle();
			assertEquals(Said.Kind.WORLD_NOT_READ, keep.problem().kind());
			noMemory = false;
			turn(20, 30, anew);
			keep.settle();
			draw(6);
			WorldTest.assertAt(screen, 0, 0);
			leave();
			start(like(screen), false);
			draw(1);
			WorldTest.assertAt(screen, 0, 0);
			go(64, 64);
		}
	}

	// As the engine does: what is kept is written, and the same build goes
	// on at another size.
	private void turn(int width, int height, boolean anew) {
		var engine = screen.engine;
		var build = engine.runtime;
		assertTrue(look.now(build.looksAt(), keep, build.stateTurn(), null,
				true, null, build.looksAtWorld()));
		if (anew) {
			engine.resize(width, height);
			return;
		}
		assertTrue(build.goesOnAt(width, height));
		screen.turns = true;
		engine.frame.width = engine.frame.surfaceWidth = width;
		engine.frame.height = engine.frame.surfaceHeight = height;
		build.resizeTargets(width, height, engine.pipeline,
				engine.diagnostics);
	}

	// Opened without memory nothing is kept, which a move that lacks memory
	// too, and then one that does not, leaves said.
	@Test
	public void thatNothingIsKeptStaysSaid() throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		wander(6);
		go(0, 0);
		leave();
		noMemory = true;
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		screen.x = -1;
		draw(1);
		noMemory = false;
		go(0, 0);
		go(64, 64);
		mayLackHeap();
		noHeap = true;
		screen.wishX = screen.wishY = 0;
		draw(6);
		keep.settle();
		noHeap = false;
		var build = screen.engine.runtime;
		look.now(build.looksAt(), keep, build.stateTurn(), null, false, null,
				build.looksAtWorld());
		keep.settle();
		draw(6);
		keep.settle();
		assertEquals(Said.Kind.KEEP_NOT_READ, keep.problem().kind());
	}

	// With noHeap every find of the pages' thread lacks memory.
	private void mayLackHeap() {
		Object pages = ReflectionHelpers.getField(
				screen.engine.runtime.looksAtWorld().window(), "pages");
		List<WorldPages.Layer> layers = ReflectionHelpers.getField(pages,
				"layers");
		ReflectionHelpers.setField(pages, "layers",
				new AbstractList<WorldPages.Layer>() {
					@Override
					public WorldPages.Layer get(int i) {
						if (noHeap) {
							throw new OutOfMemoryError("test");
						}
						return layers.get(i);
					}

					@Override
					public int size() {
						return layers.size();
					}
				});
	}

	// A look back in the sheet that lacks memory shows nothing of the world.
	@Test
	public void aLookBackWithoutMemoryLeavesWhatRunsKept() throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		go(0, 0);
		leave();
		var picture = new HashMap<>(keep.way().present());
		// The pages are not at hand, and storage has no memory for them.
		picture.keySet().removeIf(name -> name.startsWith("p-"));
		keep.done();
		noMemory = true;
		screen.engine.runtime.showKept(picture);
		noMemory = false;
		assertNull(keep.problem());
		assertTrue(keep.isUsed());
	}

	// Memory may be what is short then.
	@Test
	public void aResetLetsTheOldPagesGoBeforeItReads() throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		go(0, 0);
		go(64, 64);
		leave();
		var window = screen.engine.runtime.looksAtWorld().window();
		Object old = ReflectionHelpers.getField(window, "pages");
		byte[] index = null;
		for (var one : keep.way().present().entrySet()) {
			index = KeptWorld.isWorld(one.getKey()) ? one.getValue() : index;
		}
		keep.done();
		var held = new Object[1];
		reading = () -> held[0] = ReflectionHelpers.getField(window, "pages");
		assertTrue(window.open(index, Map.of()));
		reading = null;
		assertNotNull(held[0]);
		assertNotSame(old, held[0]);
	}

	// Known land goes on, and it is said once.
	@Test
	public void aFullPhoneLetsNobodyOnToNewLand() throws Exception {
		start(WorldTest.screen(1, Format.RGBA8, Format.R8), false);
		go(0, 0);
		go(16, 0);
		free[0] = 1 << 29;
		screen.wishX = 40;
		var engine = screen.engine;
		for (int i = 0; i < 9; ++i) {
			pool.submit(() -> {
			}).get();
			engine.draw(i);
		}
		assertEquals(16, screen.x);
		assertEquals(engine.diagnostics.toString(), 1,
				engine.diagnostics.size());
		assertEquals(Said.Kind.WORLD_NO_ROOM,
				engine.diagnostics.get(0).said().kind());
		engine.diagnostics.clear();
		go(0, 0);
		go(16, 0);
		leave();
		free[0] = Long.MAX_VALUE;
		go(40, 0);
	}

	// A wallpaper.
	@Test
	public void whoOnlyReadsGoesNowhere() throws Exception {
		start(WorldTest.screen(1, Format.RGBA8, Format.R8), false);
		go(0, 0);
		go(16, 0);
		leave();
		start(like(screen), true);
		draw(2);
		for (int x : new int[]{40, 0}) {
			screen.wishX = x;
			draw(6);
			WorldTest.assertAt(screen, 16, 0);
		}
	}

	// It writes what its window showed last, and has no more of the world.
	@Test
	public void aWallpaperStaysWhereItIsAndGoesOn() throws Exception {
		start(WorldTest.screen(1, Format.RGBA8, Format.R8), false);
		go(0, 0);
		go(16, 0);
		leave();
		copy = true;
		for (int run = 0; run < 3; ++run) {
			start(like(screen), false);
			draw(2);
			WorldTest.assertAt(screen, 16, 0);
			screen.wishX = 40;
			draw(6);
			WorldTest.assertAt(screen, 16, 0);
			leave();
		}
	}

	// The sheet shows an earlier picture where it was, at once.
	@Test
	public void anEarlierWorldIsShownWhereItWas() throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.RGBA8), false);
		go(24, 32);
		leave();
		var then = like(screen);
		go(0, 0);
		draw(3);
		leave();
		var way = keep.way();
		var earlier = way.earlier();
		assertEquals(1, earlier.size());
		var picture = keep.picture(way, earlier.get(0).id());
		assertNull("a world has no seconds", way.walk());
		screen.engine.runtime.showKept(picture);
		int width = WorldTest.WIDTH;
		var shown = new int[width * WorldTest.HEIGHT * 4];
		for (int i = 0; i < shown.length; ++i) {
			shown[i] = then.cells.last[((i / 4 / width + 32) *
					WorldTest.WORLD_WIDTH + i / 4 % width + 24) * 4 + i % 4];
		}
		var world = screen.engine.runtime.looksAtWorld();
		var layer = world.window().layers().get(0);
		assertArrayEquals(shown, screen.pixels.get(
				world.pictures().of(layer).getId()));
		keep.goBack(way, earlier.get(0).id());
		start(then, false);
		wander(6);
	}

	// Else the text of now would write over what it does not read.
	@Test
	public void aWorldOfOtherOutputsWaits() throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		wander(6);
		leave();
		var was = like(screen);
		var other = WorldTest.screen(2, Format.RGBA8, Format.R8);
		other.small.kept = false;
		start(other, false);
		wander(6);
		leave();
		start(was, false);
		wander(6);
	}

	// The pages of both take as many bytes, so only the name tells them apart.
	@Test
	public void aShareForEachAxisIsAWorldOfItsOwn() throws Exception {
		var wide = WorldTest.screen(new RenderPlan.Scale(.5, .25),
				Format.RGBA8, Format.R16F);
		start(wide, false);
		wander(6);
		leave();
		assertTrue(name().endsWith(" R16F 2x1"));
		wide = like(screen);
		var tall = WorldTest.screen(new RenderPlan.Scale(.25, .5),
				Format.RGBA8, Format.R16F);
		start(tall, false);
		draw(1);
		WorldTest.assertAt(screen, 0, 0);
		wander(6);
		leave();
		assertTrue(name().endsWith(" R16F 1x2"));
		tall = like(screen);
		for (var one : new Screen[]{wide, tall}) {
			start(one, false);
			draw(1);
			WorldTest.assertAt(screen, one.cornerX, one.cornerY);
			wander(6);
		}
	}

	// One number for both, as what is kept was named before there were two.
	@Test
	public void anEqualShareForBothAxesIsTheSameWorld() throws Exception {
		start(WorldTest.screen(new RenderPlan.Scale(.5), Format.RGBA8,
				Format.R16F), false);
		wander(6);
		leave();
		var name = name();
		assertTrue(name.endsWith(" RGBA8 2\nsmall.frag\ncolor R16F 1"));
		var next = WorldTest.screen(new RenderPlan.Scale(.5, .5),
				Format.RGBA8, Format.R16F);
		var was = like(screen);
		next.cells.last = was.cells.last;
		next.cells.before = was.cells.before;
		next.small.last = was.small.last;
		next.small.before = was.small.before;
		next.cornerX = next.wishX = was.cornerX;
		next.cornerY = next.wishY = was.cornerY;
		next.drawn = was.drawn;
		start(next, false);
		assertEquals(name, name());
		draw(1);
		WorldTest.assertAt(screen, was.cornerX, was.cornerY);
		wander(6);
	}

	private String name() {
		for (var name : screen.engine.runtime.keptNames()) {
			if (KeptWorld.isWorld(name)) {
				return name;
			}
		}
		throw new AssertionError("no world");
	}

	@Test
	public void aStorageThatFailsIsSaidAtTheLine() throws Exception {
		start(WorldTest.screen(2, Format.RGBA8, Format.R8), false);
		wander(3);
		// No folder can be made there.
		TestStores.block(root);
		var build = screen.engine.runtime;
		look.now(build.looksAt(), keep, build.stateTurn(), null, false, null,
				build.looksAtWorld());
		keep.settle();
		assertEquals(Said.Kind.KEEP_NOT_WRITTEN, keep.problem().kind());
		assertEquals("cells.frag", build.keepProblem().file().toString());
		wander(3);
		TestStores.unblock(root);
		leave();
		start(like(screen), false);
		wander(3);
	}
}
