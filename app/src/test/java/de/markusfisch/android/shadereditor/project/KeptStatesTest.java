package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Several states of a shader: each is whole or as it was.
public class KeptStatesTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final String SAND = "Pond/sand.frag\nc 64x64 RGBA8";
	private static final String SLOT =
			"Pond/slot.frag\nc 64x64 RGBA8" + KeptStore.SHARED;

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private PictureStore store;
	private KeptStore kept;

	@Before
	public void open() {
		store = Previews.store(folder.getRoot());
		kept = new KeptStore(store.folder(), store);
	}

	// What the build before wrote is the first state, and nothing is added
	// to it until another is asked for.
	@Test
	public void whatWasKeptBeforeIsTheFirstState() throws IOException {
		write(1);
		assertEquals(List.of("list", "path"), lists());
		assertEquals(1, kept.running(open(POND)));
		assertEquals(1, kept.states(open(POND)).size());
		assertNull(kept.states(open(POND)).get(0).name());
		assertSand(1);
	}

	@Test
	public void eachStateKeepsItsOwnAndSharesWhatIsAlike()
			throws IOException {
		write(1);
		kept.run(open(POND), 2);
		assertTrue(kept.read(open(POND)).values().isEmpty());
		write(2);
		kept.run(open(POND), 3);
		write(2);
		assertEquals(2, pictures());
		assertEquals(List.of(1, 2, 3), numbers());
		kept.run(open(POND), 1);
		assertSand(1);
		// One of the two that share a picture goes, and comes back.
		kept.delete(open(POND), 2);
		assertEquals(List.of(1, 3), numbers());
		kept.restore(open(POND), 2);
		kept.run(open(POND), 2);
		assertSand(2);
		kept.run(open(POND), 1);
		kept.delete(open(POND), 2);
		kept.delete(open(POND), 3);
		// What was deleted before is gone, and the picture it shared stays.
		assertEquals(2, pictures());
		kept.restore(open(POND), 3);
		kept.run(open(POND), 3);
		assertSand(2);
	}

	// The process ends between any two steps of going over: the one before or
	// the one after, and both whole. A directory with something in it stands
	// for every step that does not happen.
	@Test
	public void goingOverIsOneRename() throws IOException {
		write(1);
		block("now.tmp");
		assertThrows(IOException.class, () -> kept.run(open(POND), 2));
		assertEquals(1, kept.running(open(POND)));
		assertSand(1);
		unblock("now.tmp");
		kept.run(open(POND), 2);
		assertEquals(2, kept.running(open(POND)));
		write(2);
		kept.run(open(POND), 1);
		assertSand(1);
	}

	// What runs and keeps nothing yet, as after Restart, stays a state.
	@Test
	public void whatKeepsNothingIsStillThereOnceItIsLeft()
			throws IOException {
		write(1);
		kept.setAside(open(POND), false);
		kept.run(open(POND), 2);
		assertEquals(List.of(1, 2), numbers());
		kept.run(open(POND), 1);
		assertTrue(kept.read(open(POND)).values().isEmpty());
		// Its Restart cannot be undone anymore.
		assertThrows(IOException.class, () -> kept.back(open(POND)));
	}

	@Test
	public void aTwinIsOneListMore() throws IOException {
		write(1);
		int twin = kept.copy(open(POND), 1);
		assertEquals(1, pictures());
		write(2);
		kept.run(open(POND), twin);
		assertSand(1);
	}

	@Test
	public void aFullStorageMakesNoHalfOfAStateNorOfATwin()
			throws IOException {
		write(1);
		block("list-2.tmp");
		assertThrows(IOException.class, () -> kept.copy(open(POND), 1));
		assertEquals(List.of(1), numbers());
		block("deleted");
		assertSand(1);
	}

	@Test
	public void deleteAndUndoWorkAlsoForTheAppThatComesNext()
			throws IOException {
		write(1);
		kept.run(open(POND), 2);
		write(2);
		kept.name(open(POND), 2, "Castle");
		kept.setPicture(open(POND), 2, new byte[]{9});
		kept.run(open(POND), 1);
		kept.delete(open(POND), 2);
		// Only the storage is left.
		open();
		kept.restore(open(POND), 2);
		assertEquals("Castle", kept.states(open(POND)).get(1).name());
		assertArrayEquals(new byte[]{9}, kept.picture(open(POND), 2));
		kept.run(open(POND), 2);
		assertSand(2);
		// The one that runs cannot go.
		assertThrows(IOException.class, () -> kept.delete(open(POND), 2));
	}

	@Test
	public void aNumberIsNeverGivenTwice() throws IOException {
		write(1);
		kept.run(open(POND), 2);
		kept.run(open(POND), 1);
		kept.delete(open(POND), 2);
		assertEquals(3, kept.next(open(POND)));
		kept.restore(open(POND), 2);
		assertEquals(3, kept.next(open(POND)));
	}

	@Test
	public void aDamagedListLosesNothingButItsOwn() throws IOException {
		write(1);
		kept.run(open(POND), 2);
		write(2);
		File list = new File(place(), "list-2");
		byte[] bytes = Files.readAllBytes(list.toPath());
		bytes[bytes.length - 1] ^= 1;
		Files.write(list.toPath(), bytes);
		assertTrue(kept.read(open(POND)).damaged());
		kept.run(open(POND), 1);
		write(1);
		assertSand(1);
		kept.run(open(POND), 2);
		assertTrue(kept.read(open(POND)).damaged());
		write(3);
		assertSand(3);
	}

	@Test
	public void aWhichRunsThatCannotBeReadIsNotWrittenOver()
			throws IOException {
		write(1);
		kept.run(open(POND), 2);
		write(2);
		Files.write(new File(place(), "now").toPath(), new byte[0]);
		assertThrows(IOException.class, () -> write(3));
		assertThrows(IOException.class, () -> kept.read(open(POND)));
	}

	@Test
	public void theStatesFollowTheShaderAndGoWithIt() throws IOException {
		write(1);
		kept.run(open(POND), 2);
		write(2);
		move("Pond/sand.frag", "Pond/dust.frag");
		move("Pond", "Sea");
		ProjectPath sea = ProjectPath.of("Sea/main.frag");
		assertEquals(2, kept.running(open(sea)));
		assertTrue(kept.read(open(sea)).values()
				.containsKey("Sea/dust.frag\nc 64x64 RGBA8"));
		kept.run(open(sea), 1);
		assertArrayEquals(sand(1), kept.bytes(open(sea), kept.read(open(sea))
				.values().get("Sea/dust.frag\nc 64x64 RGBA8")));
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Sea"), null)));
		assertEquals(List.of(1), numbers(sea));
	}

	// keep=shared: one picture for all states, which neither going to another
	// nor a twin, a deletion nor sharing one takes along; Restart does.
	@Test
	public void whatIsSharedBelongsToNoState() throws IOException {
		write(1);
		put(1, 7);
		assertEquals(List.of("list", "path", "shared"), lists());
		kept.run(open(POND), 2);
		assertEquals(List.of(SLOT), List.copyOf(
				kept.read(open(POND)).values().keySet()));
		put(2, 8);
		kept.run(open(POND), 1);
		assertSand(1);
		assertSlot(8);
		assertTrue(!kept.values(open(POND), 1).containsKey(SLOT));
		int twin = kept.copy(open(POND), 1);
		kept.delete(open(POND), twin);
		assertSlot(8);
		File out = new File(folder.getRoot(), "out");
		assertEquals(List.of(SAND), List.copyOf(kept.export(open(POND), 1,
				Set.of(SAND, SLOT), "Pond", out).values().keySet()));

		kept.setAside(open(POND), false);
		assertTrue(kept.read(open(POND)).values().isEmpty());
		kept.back(open(POND));
		assertSand(1);
		assertSlot(8);

		// A second Restart leaves what the first one put aside.
		kept.setAside(open(POND), false);
		put(3, 9);
		kept.setAside(open(POND), true);
		kept.back(open(POND));
		assertSlot(8);
		// Where nothing was shared before, nothing is after Undo.
		kept.setAside(open(POND), false);
		kept.back(open(POND));
		assertSlot(8);
	}

	// The state just begun has no list of its own yet.
	@Test
	public void aRestartRightAfterNewPutsWhatIsSharedAside()
			throws IOException {
		put(1, 7);
		kept.run(open(POND), 2);
		kept.setAside(open(POND), false);
		assertTrue(kept.read(open(POND)).values().isEmpty());
		put(2, 8);
		kept.back(open(POND));
		assertSlot(7);
	}

	@Test
	public void aCopyOfTheShaderTakesWhatIsShared() throws IOException {
		put(1, 7);
		var library = TestStores.kept(new File(folder.getRoot(), "library"));
		ProjectPath copy = ProjectPath.of("Sea/main.frag");
		kept.copyRunning(open(POND), library, library.open(copy),
				file -> ProjectPath.of(file.toString().replace("Pond/",
						"Sea/")));
		assertTrue(library.read(library.open(copy)).values()
				.containsKey("Sea/slot.frag\nc 64x64 RGBA8" +
						KeptStore.SHARED));
	}

	private void put(int sandSeed, int slotSeed) throws IOException {
		Map<String, KeptStore.Value> values = new LinkedHashMap<>();
		values.put(SAND, KeptStore.Value.of(sand(sandSeed)));
		values.put(SLOT, KeptStore.Value.of(sand(slotSeed)));
		kept.write(open(POND), values, value -> value.equals(
				KeptStore.Value.of(sand(sandSeed)))
				? sand(sandSeed) : sand(slotSeed));
	}

	private void assertSlot(int seed) throws IOException {
		var value = kept.read(open(POND)).values().get(SLOT);
		assertArrayEquals(sand(seed), kept.bytes(open(POND), value));
	}

	// Save a copy: the state that runs, under the copy's names, and nothing
	// over what another shader keeps.
	@Test
	public void aCopyGetsWhatTheStateThatRunsKeeps() throws IOException {
		write(1);
		kept.run(open(POND), 2);
		write(2);
		var library = TestStores.kept(new File(folder.getRoot(), "library"));
		ProjectPath copy = ProjectPath.of("Sea/main.frag");
		KeptStore.Places at = file -> ProjectPath.of(
				file.toString().replace("Pond/", "Sea/"));
		kept.copyRunning(open(POND), library, library.open(copy), at);
		var there = library.read(library.open(copy)).values();
		assertArrayEquals(sand(2), library.bytes(library.open(copy),
				there.get("Sea/sand.frag\nc 64x64 RGBA8")));
		assertEquals(1, library.states(library.open(copy)).size());
		kept.run(open(POND), 1);
		kept.copyRunning(open(POND), library, library.open(copy), at);
		assertEquals(there, library.read(library.open(copy)).values());
	}

	// After each write the store reads every list. Printed for the report,
	// beside a write with one state.
	@Test
	public void aHundredStates() throws IOException {
		long alone = microseconds();
		for (int number = 2; number <= 100; ++number) {
			kept.run(open(POND), number);
			write(number);
		}
		System.out.println("A write with one state: " + alone +
				" us, among 100: " + microseconds() + " us");
		assertEquals(100, kept.states(open(POND)).size());
		kept.run(open(POND), 1);
		assertSand(149);
		assertNull(kept.picture(open(POND), 1));
	}

	// A "now" that was said stays said, whatever else cannot be read.
	@Test
	public void aListThatCannotBeReadKeepsNothingFromBeingWritten()
			throws IOException {
		write(1);
		kept.run(open(POND), 2);
		write(2);
		kept.run(open(POND), 1);
		assertTrue(new File(place(), "list-3").mkdir());
		kept.run(open(POND), 2);
		assertEquals(2, kept.running(open(POND)));
		write(3);
		assertSand(3);
		// Nothing is cleared away while it is not known what it names.
		kept.run(open(POND), 1);
		assertSand(1);
	}

	// Whatever a half-done deletion or twin left, its number is taken.
	@Test
	public void aNumberWithAnyFileLeftIsNotGivenAgain() throws IOException {
		write(1);
		kept.run(open(POND), 2);
		kept.run(open(POND), 1);
		kept.setPicture(open(POND), 3, new byte[]{9});
		kept.name(open(POND), 4, "Castle");
		assertEquals(5, kept.next(open(POND)));
	}

	private long microseconds() throws IOException {
		long start = System.nanoTime();
		for (int i = 0; i < 50; ++i) {
			write(100 + i);
		}
		return (System.nanoTime() - start) / 50000;
	}

	private KeptStore.Open open(ProjectPath shader) {
		return kept.open(shader);
	}

	private void move(String from, String to) {
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of(from), ProjectPath.of(to))));
	}

	private static byte[] sand(int seed) {
		var bytes = new byte[64 * 64 * 4];
		bytes[0] = (byte) seed;
		bytes[1] = (byte) (seed >> 8);
		return bytes;
	}

	private static Map<String, byte[]> values(int seed) {
		return Map.of(SAND, sand(seed));
	}

	private void write(int seed) throws IOException {
		var named = new LinkedHashMap<String, KeptStore.Value>();
		named.put(SAND, KeptStore.Value.of(sand(seed)));
		kept.write(open(POND), named, value -> sand(seed));
	}

	private void assertSand(int seed) throws IOException {
		var value = kept.read(open(POND)).values().get(SAND);
		assertArrayEquals(sand(seed), kept.bytes(open(POND), value));
	}

	private List<Integer> numbers() throws IOException {
		return numbers(POND);
	}

	private List<Integer> numbers(ProjectPath shader) throws IOException {
		var numbers = new ArrayList<Integer>();
		for (var state : kept.states(open(shader))) {
			numbers.add(state.number());
		}
		return numbers;
	}

	private File place() {
		return new File(folder.getRoot(), KeptStore.FOLDER).listFiles()[0];
	}

	private List<String> lists() {
		var names = new ArrayList<String>();
		for (String name : place().list()) {
			if (!name.startsWith("p-")) {
				names.add(name);
			}
		}
		java.util.Collections.sort(names);
		return names;
	}

	private int pictures() {
		int pictures = 0;
		for (String name : place().list()) {
			pictures += name.startsWith("p-") ? 1 : 0;
		}
		return pictures;
	}

	private void block(String name) throws IOException {
		assertTrue(new File(place(), name).mkdir());
		Files.write(new File(place(), name + "/x").toPath(), new byte[1]);
	}

	private void unblock(String name) {
		assertTrue(new File(place(), name + "/x").delete());
		assertTrue(new File(place(), name).delete());
	}
}
