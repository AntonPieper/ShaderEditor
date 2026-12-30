package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.opengl.WorldPages.Layer;
import de.markusfisch.android.shadereditor.opengl.WorldWindow.Part;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.KeptWorld;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.Said;

public class WorldPagesTest {
	private static final int WIDTH = 400;
	private static final int HEIGHT = 300;

	private final Random random = new Random(1);
	private final Executor worker = WorldPages.worker;

	@Before
	public void setUp() {
		WorldPages.worker = Runnable::run;
	}

	@After
	public void tearDown() {
		WorldPages.worker = worker;
	}

	// Of a world of one byte a step, by place, 0 where nothing is known.
	@NonNull
	private static byte[] find(@NonNull WorldPages pages, @NonNull Part part) {
		var all = new byte[part.width() * part.height()];
		var found = pages.find(List.of(part));
		assertTrue(found.isDone());
		int count = 0;
		for (var piece : found.pieces) {
			var at = piece.at();
			var texels = piece.texels().get(0);
			for (int y = 0; y < at.height(); ++y) {
				int row = (at.y() - part.y() + y) * part.width() + at.x() -
						part.x();
				for (int x = 0; x < at.width(); ++x) {
					assertEquals("twice", 0, all[row + x]);
					all[row + x] = texels.get();
					++count;
				}
			}
			assertFalse(texels.hasRemaining());
		}
		assertEquals(found.whole, count == all.length);
		return all;
	}

	private static void put(@NonNull WorldPages pages, @NonNull Part part,
			@Nullable byte[] texels) {
		var raw = texels != null ? new byte[texels.length * 4] : null;
		for (int i = 0; texels != null && i < texels.length; ++i) {
			raw[i * 4] = texels[i];
		}
		pages.put(part, raw, () -> { });
	}

	@NonNull
	private Part part() {
		int x = random.nextInt(WIDTH);
		int y = random.nextInt(HEIGHT);
		return new Part(x, y, 1 + random.nextInt(WIDTH - x),
				1 + random.nextInt(HEIGHT - y));
	}

	@Test
	public void theLargestWorldHasAnEnd() {
		var pages = new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)), 1,
				1 << 20, null);
		int end = HostDirective.MAX_WORLD;
		var part = new Part(end - 16, end - 2, 16, 2);
		var texels = new byte[32];
		random.nextBytes(texels);
		put(pages, part, texels);
		assertArrayEquals(texels, find(pages, part));
	}

	// With pages packed after every task, some or none.
	@Test
	public void givesBackWhatWasPutInAndNothingElse() {
		for (long limit : new long[]{1 << 20, 1 << 18, 1 << 30}) {
			var pages = new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)),
					1, limit, null);
			var large = new byte[WIDTH * HEIGHT];
			for (int i = 0; i < 60; ++i) {
				var part = part();
				if (random.nextBoolean()) {
					part = new Part(part.x(), part.y(), 1 + part.width() / 9,
							1 + part.height() / 9);
				}
				var texels = new byte[part.width() * part.height()];
				Arrays.fill(texels, (byte) (1 + random.nextInt(255)));
				for (int k = 0; k < texels.length; k += 1 + random.nextInt(9)) {
					texels[k] = (byte) (1 + random.nextInt(255));
				}
				put(pages, part, texels);
				for (int k = 0; k < texels.length; ++k) {
					large[(part.y() + k / part.width()) * WIDTH + part.x() +
							k % part.width()] = texels[k];
				}
				var asked = part();
				var expected = new byte[asked.width() * asked.height()];
				for (int k = 0; k < expected.length; ++k) {
					expected[k] = large[(asked.y() + k / asked.width()) *
							WIDTH + asked.x() + k % asked.width()];
				}
				assertArrayEquals(expected, find(pages, asked));
			}
			assertFalse(pages.isFull());
		}
	}

	@Test
	public void forgetsWhatWasLeftLongestAgoOnceItIsFull() {
		int page = 256;
		// Noise, which packs to no less, for eight pages and two plain.
		var pages = new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)), 1,
				9 * page * page, null);
		var noise = new byte[page * page];
		int n = 0;
		for (; !pages.isFull(); ++n) {
			assertTrue("is never full", n < 20);
			random.nextBytes(noise);
			noise[0] = 1;
			put(pages, new Part(n * page, 0, page, page), noise);
			// The first is used all the time.
			assertEquals(1, find(pages, new Part(0, 0, 1, 1))[0]);
		}
		assertTrue(n + "", n > 9);
		assertTrue(pages.bytes() <= 12 * page * page);
		assertEquals("the oldest", 0, find(pages, new Part(page, 0, 1, 1))[0]);
		assertEquals(1, find(pages, new Part(2 * page, 0, 1, 1))[0]);
		assertArrayEquals(noise, find(pages, new Part((n - 1) * page, 0, page,
				page)));
	}

	// Rather new land than what was there long before.
	@Test
	public void whatIsLostOnItsWayIsNotWhatWasThereBefore() {
		var pages = new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)), 1,
				1 << 20, null);
		put(pages, new Part(0, 0, 200, 9), new byte[1800]);
		put(pages, new Part(100, 0, 50, 9), null);
		assertTrue(pages.isFull());
		assertFalse(pages.find(List.of(new Part(100, 0, 50, 9))).whole);
		assertNull(pages.find(List.of(new Part(0, 0, 200, 9))).pieces.stream()
				.filter(piece -> piece.at().x() < 150).findAny().orElse(null));
	}

	// What the storage has, and no more than that while it fails.
	private static final class Storage implements Keep.Storage {
		private final Map<KeptStore.Value, byte[]> pieces = new HashMap<>();
		private Map<String, KeptStore.Value> list = Map.of();
		private volatile boolean fails;

		@NonNull
		@Override
		public KeptStore.Kept read() {
			return new KeptStore.Kept(new HashMap<>(list), false);
		}

		@Override
		public byte[] bytes(@NonNull KeptStore.Value value)
				throws IOException {
			if (fails) {
				throw new IOException("Too many open files");
			}
			return pieces.get(value);
		}

		@Override
		public Map<String, KeptStore.Value> write(
				@NonNull Map<String, KeptStore.Value> values,
				@NonNull KeptStore.Bytes bytes,
				@NonNull KeptStore.Since since) throws IOException {
			for (var value : values.values()) {
				pieces.put(value, bytes.of(value));
				for (var page : KeptWorld.parse(pieces.get(value)).pages()
						.values()) {
					var all = bytes.of(page);
					if (all != null) {
						pieces.put(page, all);
					}
				}
			}
			list = values;
			return values;
		}

		@Override
		public void leave(boolean again) {
		}

		@Override
		public void undo() {
		}
	}

	@NonNull
	private byte[] noise(int page) {
		var noise = new byte[page * page];
		random.nextBytes(noise);
		return noise;
	}

	// What leaves is larger than what may be on its way, and waits behind a
	// look that was there before.
	@Test
	public void aLargeStripBehindALookLands() {
		int width = 2048;
		int height = 1152;
		var says = new FakeGlDevice() {
			@Override
			void copyTexels(@NonNull GlTexture2D texture, int level, int x,
					int y, int w, int h, int layout, int type, int buffer,
					int offset) {
				if (w == 1 && h == 1) {
					ByteBuffer.wrap(readBuffers.get(buffer))
							.order(ByteOrder.nativeOrder()).putInt(width);
				}
			}
		};
		var keep = new Keep(new Storage());
		keep.load(List.of());
		var target = new RenderPlan.Target(1, width, height, Format.R32UI, 1,
				null, 0, 1, 1, null, ProjectPath.of("main.frag"), 1);
		var pass = new RenderPlan.Pass(0, List.of(), target, List.of(), true,
				true);
		var window = new WorldWindow(says, new RenderPlan(List.of(),
				List.of(pass), 0, List.of(), List.of(), null, null,
				new RenderPlan.World(0, new RenderPlan.Size(2 * width, height),
						1, 0, 1, List.of(new RenderPlan.Size(1, 1),
								new RenderPlan.Size(0, 0)))),
				List.of(new Layer(0, 0, Format.R32UI, 1)));
		window.keepIn(keep);
		window.ask();
		window.look((GlTexture2D) null);
		window.look(layer -> null);
		assertTrue(window.move());
		window.leave(layer -> null);
		for (int i = 0; i < 200 && window.isLooking(); ++i) {
			window.move();
		}
		assertFalse("it never ends", window.isLooking());
		keep.settle();
	}

	// Nothing is forgotten for want of memory: the window waits until it is
	// written. After that it is let go, and read again where it is asked for.
	@Test
	public void whatIsKeptWaitsForTheStorage() throws Exception {
		int page = 256;
		var storage = new Storage();
		var pages = new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)), 1,
				13 * page * page / 2, new Keep(storage));
		var all = new ArrayList<byte[]>();
		for (int i = 0; i < 12; ++i) {
			all.add(noise(page));
			assertEquals(i > 6, pages.isBehind());
			put(pages, new Part(i * page, 0, page, page), all.get(i));
		}
		assertTrue(pages.isUrgent(false));
		assertFalse(pages.isFull());
		var save = pages.save(11 * page, 0, page, page);
		assertFalse("asked once", pages.isUrgent(false));
		assertTrue("but not written", pages.isUrgent(true));
		var index = save.await();
		assertTrue("not before it is there", pages.isBehind());
		storage.pieces.putAll(save.pieces);
		save.stored();
		assertFalse(pages.isBehind());
		assertTrue(pages.bytes() <= 8 * page * page);

		// Also in the next run of the app.
		var next = new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)), 1,
				13 * page * page / 2, new Keep(storage));
		assertTrue(next.open(KeptWorld.parse(index), 99 * page, page,
				Map.of()));
		for (var one : List.of(pages, next)) {
			for (int i = 0; i < 12; ++i) {
				assertArrayEquals(all.get(i), find(one, new Part(i * page, 0,
						page, page)));
			}
			assertTrue(one.bytes() <= 8 * page * page);
		}
		// A piece that is gone is new land, the others stay.
		storage.pieces.remove(KeptWorld.parse(index).pages().get(
				KeptWorld.at(0, 0)));
		assertFalse(next.find(List.of(new Part(0, 0, 1, 1))).whole);
		assertArrayEquals(all.get(1), find(next, new Part(page, 0, page,
				page)));
	}

	private static final String NAME = KeptWorld.name("main.frag",
			"256x256 of 65536x65536 1\nmain.frag\nc R8 1");

	private WorldPages pages(@NonNull Keep keep) {
		return new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)), 1,
				1 << 24, keep);
	}

	private static void write(@NonNull Keep keep, @NonNull WorldPages pages) {
		keep.take(keep.nextLook(), keep.era(), new HashMap<>(), false, true,
				null, NAME, pages.save(0, 0, 256, 256));
		keep.settle();
	}

	@NonNull
	private static KeptWorld written(@NonNull Storage storage) {
		return KeptWorld.parse(storage.pieces.get(storage.list.get(NAME)));
	}

	// The window waits, the person hears it, and nothing is written over it.
	@Test
	public void aPageThatCannotBeReadNowStays() throws Exception {
		int page = 256;
		var storage = new Storage();
		var first = new Keep(storage);
		first.load(List.of(NAME));
		var pages = pages(first);
		var all = new ArrayList<byte[]>();
		for (int i = 0; i < 3; ++i) {
			all.add(noise(page));
			put(pages, new Part(i * page, 0, page, page), all.get(i));
		}
		write(first, pages);
		var was = written(storage).pages();

		var keep = new Keep(storage);
		keep.load(List.of(NAME));
		var next = pages(keep);
		assertTrue(next.open(written(storage), 99 * page, page, Map.of()));
		storage.fails = true;
		var found = next.find(List.of(new Part(page, 0, page, page)));
		assertTrue(found.refused);
		assertFalse(found.noRoom);
		put(next, new Part(page, 0, page, 1), new byte[page]);
		keep.settle();
		assertEquals(Said.Kind.WORLD_NOT_READ, keep.problem().kind());
		// A look that cannot be put in is of no frame.
		next.put(new Part(2 * page, 0, page, 1), new byte[4 * page], true,
				() -> { });
		assertNull(next.save(0, 0, page, page).await());
		storage.fails = false;
		write(keep, next);
		assertEquals(was, written(storage).pages());
		assertArrayEquals(all.get(1), find(next, new Part(page, 0, page,
				page)));
		keep.settle();
		assertNull(keep.problem());

		// What a build starts with: it keeps nothing then.
		keep.unreadable();
		write(keep, pages(keep));
		assertEquals(was, written(storage).pages());
	}

	// The GPU or the memory does not give what left the window.
	@Test
	public void aLostStripLeavesItsPageAsItWasSavedLast() throws Exception {
		int page = 256;
		var storage = new Storage();
		var keep = new Keep(storage);
		keep.load(List.of(NAME));
		var pages = pages(keep);
		var row = new Part(0, 0, page, 1);
		var whole = new Part(0, 0, page, page);
		var one = noise(page);
		put(pages, whole, one);
		write(keep, pages);
		put(pages, row, null);
		assertArrayEquals(one, find(pages, whole));
		// Changed since.
		put(pages, row, new byte[page]);
		put(pages, row, null);
		assertArrayEquals(one, find(pages, whole));
		// Saved, but not on the storage yet.
		var two = noise(page);
		put(pages, whole, two);
		var save = pages.save(0, 0, page, page);
		put(pages, row, new byte[page]);
		put(pages, row, null);
		assertArrayEquals(two, find(pages, whole));
		storage.pieces.putAll(save.pieces);
		save.stored();
		put(pages, row, new byte[page]);
		put(pages, row, null);
		assertArrayEquals(two, find(pages, whole));
		assertFalse("nothing was forgotten", pages.isFull());
		keep.settle();
		assertEquals(Said.Kind.KEEP_NOT_WRITTEN, keep.problem().kind());
	}

	// The GL thread asks for what the next frame starts with, while the
	// storage writes the old world.
	@Test
	public void aRestartAndAnotherWorldWaitForNoWrite() throws Exception {
		var keep = new Keep(new Storage());
		keep.load(List.of(NAME));
		var pages = pages(keep);
		put(pages, new Part(0, 0, 9, 9), new byte[81]);
		write(keep, pages);
		put(pages, new Part(0, 0, 9, 9), noise(9));
		var gate = new CountDownLatch(1);
		var gl = Executors.newSingleThreadExecutor();
		try {
			Keep.later(() -> {
				try {
					gate.await();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
			keep.take(keep.nextLook(), keep.era(), new HashMap<>(), true, true,
					null, NAME, pages.save(0, 0, 256, 256));
			var other = NAME.replace("R8", "R16F");
			assertFalse(keep.has(other));
			assertNull(gl.submit(() -> keep.get(other)).get(60,
					TimeUnit.SECONDS));
			assertTrue(keep.restart(false));
			assertNull(gl.submit(() -> keep.get(NAME)).get(60,
					TimeUnit.SECONDS));
		} finally {
			gate.countDown();
			gl.shutdown();
			keep.settle();
		}
	}

	// It can come from anybody: a window as large as the world, pages of one
	// step, or some that lie across others. No page of it is loaded.
	@Test
	public void aWorldThatIsNotWhatItsNameSaysIsNotLoaded() {
		var one = new byte[]{1, 2, 3};
		var value = KeptStore.Value.of(one);
		int most = Integer.MAX_VALUE;
		for (var world : List.of(
				new KeptWorld(0, 0, most, most, 256, many(256, value)),
				new KeptWorld(0, 0, 256, 256, 1, many(1, value)),
				new KeptWorld(0, 0, 256, 256, 256, many(1, value)))) {
			var storage = new Storage();
			storage.pieces.put(value, one);
			storage.pieces.put(KeptStore.Value.of(world.bytes()),
					world.bytes());
			storage.list = Map.of(NAME, KeptStore.Value.of(world.bytes()));
			var keep = new Keep(storage);
			keep.need();
			keep.load(List.of(NAME));
			assertEquals(0, keep.held());
			assertEquals(Said.Kind.KEEP_DAMAGED, keep.problem().kind());
		}
	}

	@NonNull
	private static Map<Long, KeptStore.Value> many(int apart,
			@NonNull KeptStore.Value value) {
		var pages = new HashMap<Long, KeptStore.Value>();
		for (int i = 0; i < 99; ++i) {
			pages.put(KeptWorld.at(i * apart, 0), value);
		}
		return pages;
	}

	// All of one moment: what is put in while it is packed is of the next.
	@Test
	public void aSaveIsAsItWasWhenItWasAsked() throws Exception {
		var tasks = new ArrayDeque<Runnable>();
		int page = 256;
		for (int late = 0; late < 9; ++late) {
			var storage = new Storage();
			WorldPages.worker = tasks::add;
			var pages = new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)),
					1, 1 << 24, new Keep(storage));
			var all = new byte[page * page];
			for (int i = 0; i < 5; ++i) {
				Arrays.fill(all, (byte) (1 + i));
				put(pages, new Part(i * page, 0, page, page), all);
			}
			var save = pages.save(0, 0, page, page);
			for (int i = 0; i < 5 + late && !tasks.isEmpty(); ++i) {
				tasks.remove().run();
			}
			Arrays.fill(all, (byte) 99);
			for (int i = 0; i < 7; ++i) {
				put(pages, new Part(i * page, 0, page, page), all);
			}
			var second = pages.save(0, 0, page, page);
			while (!tasks.isEmpty()) {
				tasks.remove().run();
			}
			WorldPages.worker = Runnable::run;
			for (var one : List.of(save, second)) {
				storage.pieces.putAll(one.pieces);
				var there = new WorldPages(List.of(new Layer(0, 0, Format.R8,
						1)), 1, 1 << 24, new Keep(storage));
				var world = KeptWorld.parse(one.await());
				assertEquals(one == save ? 5 : 7, world.pages().size());
				assertTrue(there.open(world, 99 * page, page, Map.of()));
				for (int i = 0; i < world.pages().size(); ++i) {
					assertEquals(late + " " + i, one == save ? 1 + i : 99,
							find(there, new Part(i * page, 0, 1, 1))[0]);
				}
			}
		}
	}

	@Test
	public void aWorldThatKeepsNothingIsNotWaitedFor() {
		WorldPages.worker = run -> {
			throw new AssertionError();
		};
		var found = new WorldPages(List.of(), 1, 9, null).find(
				List.of(new Part(0, 0, 9, 9)));
		assertTrue(found.isDone());
		assertFalse(found.whole);
	}
}
