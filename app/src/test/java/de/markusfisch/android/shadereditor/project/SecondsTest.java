package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class SecondsTest {
	private static final String NAME = "a.frag\nc 4x4 RGBA8";

	@Test
	public void goesBackAndForthToEveryLook() {
		var seconds = new Seconds();
		List<byte[]> looks = looks(seconds, 20, 1000, 3);
		var walk = seconds.walk();
		assertEquals(looks.size() - 1, walk.count());
		for (int place : new int[]{19, 0, 7, 6, 18, 19, 3}) {
			assertArrayEquals(looks.get(place), walk.to(place).get(NAME));
		}
		// The times of the looks, the present last.
		assertEquals(1000, walk.when(0));
		assertEquals(20_000, walk.when(19));
	}

	@Test
	public void asFoundBeforeIsNoStep() {
		var seconds = new Seconds();
		byte[] one = {1, 2, 3, 4};
		assertEquals(0, seconds.add(Map.of(NAME, one), 1000));
		assertEquals(0, seconds.add(Map.of(NAME, one.clone()), 2000));
		assertEquals(0, seconds.count());
		assertTrue(seconds.add(Map.of(NAME, new byte[]{1, 2, 3, 5}), 3000) > 0);
		assertEquals(1, seconds.count());
		assertEquals(2000, seconds.walk().when(0));
	}

	@Test
	public void holdsNoMoreThanFourMegabytesAndTheOldestGo() {
		var seconds = new Seconds();
		List<byte[]> looks = looks(seconds, 100, 1 << 17, 1 << 17);
		assertTrue(seconds.bytes() <= Seconds.MOST_BYTES);
		assertTrue(seconds.count() < 99);
		assertTrue(seconds.count() > 20);
		var walk = seconds.walk();
		assertArrayEquals(looks.get(looks.size() - 1 - walk.count()),
				walk.to(0).get(NAME));
	}

	// As a sheet that is open while a file is renamed.
	@Test
	public void aWalkGoesOnWithTheNamesItHas() {
		var seconds = new Seconds();
		List<byte[]> looks = looks(seconds, 10, 100, 2);
		var walk = seconds.walk();
		seconds.renamed(ProjectPath.of("a.frag"), ProjectPath.of("z.frag"));
		assertArrayEquals(looks.get(4), walk.to(4).get(NAME));
		assertArrayEquals(looks.get(4),
				seconds.walk().to(4).get("z.frag\nc 4x4 RGBA8"));
	}

	@Test
	public void anotherSizeOrNameEndsWhatWasBefore() {
		var seconds = new Seconds();
		looks(seconds, 5, 100, 2);
		seconds.add(Map.of(NAME, new byte[8]), 10_000);
		assertEquals(0, seconds.count());
		seconds.add(Map.of("b.frag\nc", new byte[8]), 11_000);
		assertEquals(0, seconds.count());
	}

	@Test
	public void renamedIsWrittenAgainUnderTheNewName() throws IOException {
		var seconds = new Seconds();
		looks(seconds, 5, 100, 2);
		seconds.saved();
		seconds.renamed(ProjectPath.of("a.frag"), ProjectPath.of("z.frag"));
		assertEquals(4, seconds.unsaved().size());
		assertTrue(seconds.walk().to(0).containsKey("z.frag\nc 4x4 RGBA8"));
	}

	@Test
	public void readsOnlyWhatLeadsToWhatIsKeptNow() throws IOException {
		var seconds = new Seconds();
		List<byte[]> looks = looks(seconds, 6, 100, 2);
		List<byte[]> files = new ArrayList<>(seconds.unsaved().values());
		var now = Map.of(NAME, KeptStore.Value.of(looks.get(5)));
		var read = Seconds.read(files, now);
		assertEquals(5, read.count());
		read.base(Map.of(NAME, looks.get(5)), 0);
		assertArrayEquals(looks.get(0), read.walk().to(0).get(NAME));
		// Written after the last leaving: the steps lead elsewhere.
		assertEquals(0, Seconds.read(files, Map.of(NAME,
				KeptStore.Value.of(new byte[100]))).count());
		// A lost file ends it there.
		files.remove(2);
		assertEquals(2, Seconds.read(files, now).count());
		// One that is cut short is as if lost.
		files.set(files.size() - 1, new byte[]{1, 2});
		assertEquals(0, Seconds.read(files, now).count());
		// Only what is new goes to a file.
		seconds.saved();
		assertEquals(0, seconds.unsaved().size());
		seconds.add(Map.of(NAME, new byte[100]), 70_000);
		assertEquals(1, seconds.unsaved().size());
	}

	// count looks of size bytes, each differing from the one before in
	// changed of them, a second apart.
	private static List<byte[]> looks(Seconds seconds, int count, int size,
			int changed) {
		var random = new Random(1);
		List<byte[]> looks = new ArrayList<>();
		byte[] picture = new byte[size];
		for (int i = 0; i < count; ++i) {
			byte[] next = picture.clone();
			byte[] noise = new byte[changed];
			random.nextBytes(noise);
			System.arraycopy(noise, 0, next, changed < size
					? random.nextInt(size - changed) : 0, changed);
			picture = next;
			looks.add(picture);
			seconds.add(new LinkedHashMap<>(Map.of(NAME, picture)),
					(i + 1) * 1000L);
		}
		return looks;
	}
}
