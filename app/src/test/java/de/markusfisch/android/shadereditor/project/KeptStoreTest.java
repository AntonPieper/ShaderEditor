package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

// What shaders keep is whole or as it was, and follows its files.
public class KeptStoreTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final ProjectPath LAKE = ProjectPath.of("Lake/main.frag");
	private static final String SCORE = "Pond/rule.vert\n.best INT1";
	private static final String SAND = "Pond/sand.frag\nc 64x64 RGBA8";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private PictureStore store;
	private KeptStore kept;

	@Before
	public void open() {
		store = Previews.store(folder.getRoot());
		kept = new KeptStore(store.folder(), store);
	}

	@Test
	public void eachShaderHasItsOwn() throws IOException {
		assertTrue(kept.read(POND).values().isEmpty());
		kept.write(POND, values(1, 2));
		assertValues(1, 2, POND);
		assertTrue(kept.read(LAKE).values().isEmpty());
	}

	// A large one that stays is not written again, and one that went is
	// deleted.
	@Test
	public void onlyWhatChangedIsWritten() throws IOException {
		kept.write(POND, values(1, 2));
		File sand = large();
		assertTrue(sand.setLastModified(1000000));
		kept.write(POND, values(3, 2));
		assertEquals(sand, large());
		assertEquals(1000000, sand.lastModified());
		kept.write(POND, values(3, 4));
		assertFalse(sand.exists());
		assertValues(3, 4, POND);
	}

	// The app ends at any step: before the list is renamed, all is as it was.
	@Test
	public void aWriteThatWasCutShortLeavesTheOneBefore()
			throws IOException {
		kept.write(POND, values(1, 2));
		File place = large().getParentFile();
		Files.write(new File(place, "list.tmp").toPath(), new byte[]{1, 2});
		Files.write(new File(place, "p-0.tmp").toPath(), new byte[]{1});
		Files.write(new File(place, "p-0").toPath(), new byte[]{1});
		assertValues(1, 2, POND);
		kept.write(POND, values(5, 6));
		assertValues(5, 6, POND);
		// The list, the sand and whose they are.
		assertEquals(3, place.list().length);
	}

	@Test
	public void aFullStorageLeavesTheOneBefore() throws IOException {
		kept.write(POND, values(1, 2));
		// No file can be made under this name.
		File cut = new File(large().getParentFile(), "list.tmp");
		assertTrue(cut.mkdir());
		assertThrows(IOException.class,
				() -> kept.write(POND, values(7, 8)));
		assertValues(1, 2, POND);
	}

	@Test
	public void whatIsDamagedIsLeftOutAndSaid() throws IOException {
		kept.write(POND, values(1, 2));
		byte[] sand = Files.readAllBytes(large().toPath());
		sand[sand.length / 2] ^= 8;
		Files.write(large().toPath(), sand);
		var left = kept.read(POND);
		assertTrue(left.damaged());
		assertEquals(1, left.values().size());
		assertArrayEquals(new byte[]{1, 0, 0, 0}, left.values().get(SCORE));

		var list = new File(large().getParentFile(), "list");
		byte[] whole = Files.readAllBytes(list.toPath());
		for (int length = 0; length < whole.length; ++length) {
			Files.write(list.toPath(), Arrays.copyOf(whole, length));
			assertTrue(kept.read(POND).damaged());
			assertTrue(kept.read(POND).values().isEmpty());
		}
		for (int i = 0; i < whole.length; ++i) {
			byte[] other = whole.clone();
			other[i] ^= 1;
			Files.write(list.toPath(), other);
			assertTrue(kept.read(POND).damaged());
		}
	}

	@Test
	public void itFollowsItsFilesAndGoesWithThem() throws IOException {
		kept.write(POND, values(1, 2));
		// A pass, the file that runs, its folder.
		move("Pond/rule.vert", "Pond/game.vert");
		assertArrayEquals(new byte[]{1, 0, 0, 0}, kept.read(POND).values()
				.get("Pond/game.vert\n.best INT1"));
		move("Pond/main.frag", "Pond/a.frag");
		move("Pond", "Sea");
		var there = kept.read(ProjectPath.of("Sea/a.frag"));
		assertFalse(there.damaged());
		assertArrayEquals(sand(2), there.values().get(
				"Sea/sand.frag\nc 64x64 RGBA8"));
		assertTrue(kept.read(POND).values().isEmpty());
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Sea"), null)));
		assertTrue(kept.read(ProjectPath.of("Sea/a.frag")).values()
				.isEmpty());
	}

	private void move(String from, String to) {
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of(from), ProjectPath.of(to))));
	}

	private File large() {
		File place = new File(folder.getRoot(), KeptStore.FOLDER)
				.listFiles()[0];
		return place.listFiles((in, name) -> name.startsWith("p-") &&
				name.length() > 10)[0];
	}

	private void assertValues(int score, int sand, ProjectPath shader)
			throws IOException {
		var read = kept.read(shader);
		assertFalse(read.damaged());
		assertEquals(2, read.values().size());
		assertArrayEquals(new byte[]{(byte) score, 0, 0, 0},
				read.values().get(SCORE));
		assertArrayEquals(sand(sand), read.values().get(SAND));
	}

	private static Map<String, byte[]> values(int score, int sand) {
		var values = new LinkedHashMap<String, byte[]>();
		values.put(SCORE, new byte[]{(byte) score, 0, 0, 0});
		values.put(SAND, sand(sand));
		return values;
	}

	private static byte[] sand(int number) {
		byte[] bytes = new byte[64 * 64 * 4];
		for (int i = 0; i < bytes.length; ++i) {
			bytes[i] = (byte) (i * number >> 3);
		}
		return bytes;
	}
}
