package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
import java.util.Set;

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
	private byte[] sand;

	@Before
	public void open() {
		store = Previews.store(folder.getRoot());
		kept = new KeptStore(store.folder(), store);
	}

	@Test
	public void eachShaderHasItsOwn() throws IOException {
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		write(POND, values(1, 2));
		assertValues(1, 2, POND);
		assertTrue(kept.read(kept.open(LAKE)).values().isEmpty());
	}

	// A large one that stays is not written again, and one that went is
	// deleted.
	@Test
	public void onlyWhatChangedIsWritten() throws IOException {
		write(POND, values(1, 2));
		File sand = large();
		assertTrue(sand.setLastModified(1000000));
		write(POND, values(3, 2));
		assertEquals(sand, large());
		assertEquals(1000000, sand.lastModified());
		write(POND, values(3, 4));
		assertFalse(sand.exists());
		assertValues(3, 4, POND);
	}

	// The app ends at any step: before the list is renamed, all is as it was.
	@Test
	public void aWriteThatWasCutShortLeavesTheOneBefore()
			throws IOException {
		write(POND, values(1, 2));
		File place = large().getParentFile();
		Files.write(new File(place, "list.tmp").toPath(), new byte[]{1, 2});
		Files.write(new File(place, "p-0.tmp").toPath(), new byte[]{1});
		Files.write(new File(place, "p-0").toPath(), new byte[]{1});
		assertValues(1, 2, POND);
		write(POND, values(5, 6));
		assertValues(5, 6, POND);
		// The list, the score, the sand and whose they are.
		assertEquals(4, place.list().length);
	}

	@Test
	public void aFullStorageLeavesTheOneBefore() throws IOException {
		write(POND, values(1, 2));
		// No file can be made under this name.
		File cut = new File(large().getParentFile(), "list.tmp");
		assertTrue(cut.mkdir());
		assertThrows(IOException.class,
				() -> write(POND, values(7, 8)));
		assertValues(1, 2, POND);
	}

	@Test
	public void whatIsDamagedIsLeftOutAndSaid() throws IOException {
		write(POND, values(1, 2));
		byte[] sand = Files.readAllBytes(large().toPath());
		sand[sand.length / 2] ^= 8;
		Files.write(large().toPath(), sand);
		var left = kept.read(kept.open(POND)).values();
		assertNull(kept.bytes(kept.open(POND), left.get(SAND)));
		assertArrayEquals(new byte[]{1, 0, 0, 0},
				kept.bytes(kept.open(POND), left.get(SCORE)));

		var list = new File(large().getParentFile(), "list");
		byte[] whole = Files.readAllBytes(list.toPath());
		for (int length = 0; length < whole.length; ++length) {
			Files.write(list.toPath(), Arrays.copyOf(whole, length));
			assertTrue(kept.read(kept.open(POND)).damaged());
			assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		}
		for (int i = 0; i < whole.length; ++i) {
			byte[] other = whole.clone();
			other[i] ^= 1;
			Files.write(list.toPath(), other);
			assertTrue(kept.read(kept.open(POND)).damaged());
		}
	}

	@Test
	public void itFollowsItsFilesAndGoesWithThem() throws IOException {
		write(POND, values(1, 2));
		// A pass, the file that runs, its folder.
		move("Pond/rule.vert", "Pond/game.vert");
		assertArrayEquals(new byte[]{1, 0, 0, 0}, kept.bytes(kept.open(POND),
				kept.read(kept.open(POND)).values()
						.get("Pond/game.vert\n.best INT1")));
		move("Pond/main.frag", "Pond/a.frag");
		move("Pond", "Sea");
		var there = kept.read(kept.open(ProjectPath.of("Sea/a.frag")));
		assertFalse(there.damaged());
		assertArrayEquals(sand(2), kept.bytes(kept.open(
				ProjectPath.of("Sea/a.frag")),
				there.values().get("Sea/sand.frag\nc 64x64 RGBA8")));
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Sea"), null)));
		assertTrue(kept.read(kept.open(ProjectPath.of("Sea/a.frag"))).values()
				.isEmpty());
	}

	// The phone is full as the shader is renamed: where it is cannot be
	// noted until there is room again.
	private void renamedWhileFull() throws IOException {
		write(POND, values(1, 2));
		assertTrue(new File(large().getParentFile(), "path.tmp").mkdir());
		store.kept().follow(new Journal.Move(ProjectPath.of("Pond"),
				ProjectPath.of("Sea")));
		// The attempt took what was in its way along.
		assertFalse(new File(large().getParentFile(), "path.tmp").exists());
		assertTrue(store.follow());
	}

	@Test
	public void theRenameAfterOneCutShortTakesItAlong() throws IOException {
		renamedWhileFull();
		move("Sea", "Ocean");
		assertEquals(2, kept.read(kept.open(
				ProjectPath.of("Ocean/main.frag"))).values().size());
	}

	@Test
	public void aNewShaderHasNothingOfADeletedOneThatWasCutShort()
			throws IOException {
		renamedWhileFull();
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Sea"), null)));
		assertEquals(Map.of(), kept.read(kept.open(
				ProjectPath.of("Sea/main.frag"))).values());
	}

	private void move(String from, String to) {
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of(from), ProjectPath.of(to))));
	}

	private File large() {
		File place = new File(folder.getRoot(), KeptStore.FOLDER)
				.listFiles()[0];
		return new File(place, KeptStore.Value.of(sand).content());
	}

	private void write(ProjectPath shader, Map<String, byte[]> values)
			throws IOException {
		write(kept.open(shader), values);
	}

	private void write(KeptStore.Open shader, Map<String, byte[]> values)
			throws IOException {
		var named = new LinkedHashMap<String, KeptStore.Value>();
		for (var one : values.entrySet()) {
			named.put(one.getKey(), KeptStore.Value.of(one.getValue()));
		}
		sand = values.get(SAND);
		assertEquals(named, kept.write(shader, named, value -> {
			for (var one : named.entrySet()) {
				if (one.getValue().equals(value)) {
					return values.get(one.getKey());
				}
			}
			return null;
		}));
	}

	// Deleting sets a file aside, and Undo takes it back.
	@Test
	public void itComesBackWithUndoAlsoWhatWasWrittenLate()
			throws IOException {
		write(POND, values(1, 2));
		var open = kept.open(POND);
		var aside = ProjectPath.of(".shadereditor-deleted-1");
		move("Pond", aside.toString());
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		// By who drew it still.
		write(open, values(3, 4));
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		move(aside.toString(), "Pond");
		assertValues(3, 4, POND);
	}

	@Test
	public void restartSetsAllAside() throws IOException {
		write(POND, values(1, 2));
		File sand = large();
		kept.setAside(kept.open(POND), false);
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		// It is the other list's now, also through a rename and a write.
		write(POND, values(3, 4));
		assertTrue(sand.isFile());
		move("Pond", "Sea");
		var sea = ProjectPath.of("Sea/main.frag");
		kept.setAside(kept.open(sea), false);
		assertEquals(1, new File(folder.getRoot(), KeptStore.FOLDER)
				.listFiles().length);
		assertFalse(new File(new File(folder.getRoot(), KeptStore.FOLDER)
				.listFiles()[0], sand.getName()).exists());
		// Nothing kept: what went aside stays.
		File aside = new File(large().getParentFile(), "aside");
		long length = aside.length();
		kept.setAside(kept.open(sea), false);
		assertEquals(length, aside.length());
	}

	@Test
	public void aRenameOntoADeletedPassKeepsThePainting()
			throws IOException {
		var values = new LinkedHashMap<String, byte[]>();
		values.put("Pond/a.frag\n 2x2 R8", new byte[]{1, 1, 1, 1});
		values.put("Pond/b.frag\n 2x2 R8", new byte[]{2, 2, 2, 2});
		write(POND, values);
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Pond/b.frag"), null)));
		move("Pond/a.frag", "Pond/b.frag");
		assertArrayEquals(new byte[]{1, 1, 1, 1}, kept.bytes(kept.open(POND),
				kept.read(kept.open(POND)).values()
						.get("Pond/b.frag\n 2x2 R8")));
	}

	// Not damaged, only not readable now.
	@Test
	public void whatCannotBeReadNowIsNotTakenForDamaged()
			throws IOException {
		write(POND, values(1, 2));
		assertTrue(large().setReadable(false));
		var value = kept.read(kept.open(POND)).values().get(SAND);
		assertThrows(IOException.class, () ->
				kept.bytes(kept.open(POND), value));
	}

	// Who has it open writes where it is now, whatever was made under its
	// old name since.
	@Test
	public void anOpenShaderIsWrittenWhereItWent() throws IOException {
		write(POND, values(1, 2));
		var open = kept.open(POND);
		move("Pond", "Sea");
		kept.write(open, Map.of(), v -> null);
		assertTrue(kept.read(kept.open(ProjectPath.of("Sea/main.frag")))
				.values().isEmpty());
		// Another one comes under the name it left, and under its own.
		move("Lake", "Pond");
		assertNotNull(kept.write(open, Map.of(), v -> null));
		move("Hill", "Sea");
		assertNull(kept.write(open, Map.of(), v -> null));
	}

	// The project's queue and Keep's thread do not follow at once.
	@Test
	public void whoFollowsHoldsTheLock() throws IOException {
		var root = folder.newFolder();
		var held = new java.util.ArrayList<Boolean>();
		PictureStore[] stores = {null};
		stores[0] = new PictureStore(root, null, java.util.List.of(move -> {
			held.add(Thread.holdsLock(stores[0].lock()));
			return held.size() > 1;
		}));
		stores[0].kept().follow(new Journal.Move(POND, null));
		new KeptStore(root, stores[0]).write(new KeptStore(root, stores[0])
				.open(ProjectPath.of("Sea/main.frag")), Map.of(), v -> null);
		assertEquals(java.util.List.of(true, true), held);
	}

	@Test
	public void whatWentAsideComesBackWhole() throws IOException {
		write(POND, values(1, 2));
		kept.setAside(kept.open(POND), false);
		write(POND, values(3, 4));
		// Again, while the first can be undone.
		kept.setAside(kept.open(POND), true);
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		write(POND, values(5, 6));
		kept.back(kept.open(POND));
		assertValues(1, 2, POND);
		assertThrows(IOException.class, () -> kept.back(kept.open(POND)));
		assertValues(1, 2, POND);
	}

	// Without the bytes, which only the storage had.
	@Test
	public void whatIsNowhereIsLeftOut() throws IOException {
		write(POND, values(1, 2));
		var values = kept.read(kept.open(POND)).values();
		assertEquals(values, kept.write(kept.open(POND), values, name -> null));
		assertTrue(large().delete());
		assertEquals(Set.of(SCORE),
				kept.write(kept.open(POND), values, name -> null).keySet());
	}

	private void assertValues(int score, int sand, ProjectPath shader)
			throws IOException {
		var read = kept.read(kept.open(shader));
		assertFalse(read.damaged());
		assertEquals(2, read.values().size());
		assertArrayEquals(new byte[]{(byte) score, 0, 0, 0},
				kept.bytes(kept.open(shader), read.values().get(SCORE)));
		assertArrayEquals(sand(sand),
				kept.bytes(kept.open(shader), read.values().get(SAND)));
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
