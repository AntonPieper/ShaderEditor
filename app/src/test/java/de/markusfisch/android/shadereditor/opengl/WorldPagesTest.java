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

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.opengl.WorldPages.Layer;
import de.markusfisch.android.shadereditor.opengl.WorldWindow.Part;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;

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
				1 << 20);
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
					1, limit);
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
		int page = 128;
		// Noise, which packs to no less, for eight pages and two plain.
		var pages = new WorldPages(List.of(new Layer(0, 0, Format.R8, 1)), 1,
				9 * page * page);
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
				1 << 20);
		put(pages, new Part(0, 0, 200, 9), new byte[1800]);
		put(pages, new Part(100, 0, 50, 9), null);
		assertTrue(pages.isFull());
		assertFalse(pages.find(List.of(new Part(100, 0, 50, 9))).whole);
		assertNull(pages.find(List.of(new Part(0, 0, 200, 9))).pieces.stream()
				.filter(piece -> piece.at().x() < 150).findAny().orElse(null));
	}

	@Test
	public void aWorldThatKeepsNothingIsNotWaitedFor() {
		WorldPages.worker = run -> {
			throw new AssertionError();
		};
		var found = new WorldPages(List.of(), 1, 9).find(
				List.of(new Part(0, 0, 9, 9)));
		assertTrue(found.isDone());
		assertFalse(found.whole);
	}
}
