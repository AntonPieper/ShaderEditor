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
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.DataFormatException;
import java.util.concurrent.atomic.AtomicBoolean;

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
		// It is of the earlier picture now.
		assertTrue(sand.exists());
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
		// The list, the score, the sand, whose they are, and the earlier
		// picture with its two.
		assertEquals(7, place.list().length);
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

	@Test
	public void theLastSecondsGoWithTheirState() throws IOException {
		var open = kept.open(POND);
		write(open, values(1, 1));
		kept.saveSeconds(open, List.of(1, 2),
				Map.of(1, new byte[]{1}, 2, new byte[]{2}));
		kept.saveSeconds(open, List.of(2, 3), Map.of(3, new byte[]{3}));
		assertEquals(2, kept.seconds(open).size());
		assertArrayEquals(new byte[]{2}, kept.seconds(open).get(0));
		kept.run(open, 2);
		assertEquals(0, kept.seconds(open).size());
		// A Restart is one more of them.
		kept.run(open, 1);
		kept.leave(open, false);
		assertEquals(2, kept.seconds(open).size());
	}

	// Gone back to, a picture keeps its own time; its small picture goes
	// with it, and what is shared comes back only from the last Restart.
	@Test
	public void goingBackKeepsTheTimeAndThePictureGoesAlong()
			throws IOException {
		var open = kept.open(POND);
		long day = 24 * 3600_000L;
		long start = System.currentTimeMillis() - 2 * day;
		var first = values(1, 1);
		var second = values(2, 2);
		writeAt(open, first, start);
		kept.setThumb(open, new byte[]{1});
		writeAt(open, second, start + day);
		kept.setThumb(open, new byte[]{2});
		var earlier = kept.earlier(open);
		assertEquals(1, earlier.size());
		assertArrayEquals(new byte[]{1},
				kept.thumb(open, earlier.get(0).values()));
		long when = earlier.get(0).when();
		kept.goBack(open, earlier.get(0).id());
		assertArrayEquals(new byte[]{1}, kept.thumb(open, kept.read(open).values()));
		var after = kept.earlier(open);
		assertEquals(1, after.size());
		assertTrue(after.get(0).left());
		assertArrayEquals(new byte[]{2},
				kept.thumb(open, after.get(0).values()));
		// Drawn on: what one went back to is there with its own time.
		writeAt(open, values(3, 3), start + 2 * day);
		assertTrue(kept.earlier(open).stream()
				.anyMatch(one -> one.when() == when));
	}

	// The first one that is kept has no time of arriving of its own: what
	// stood counts from when it was written, not from 1970.
	@Test
	public void theFirstPictureStoodNoLongerThanItWasThere()
			throws IOException {
		var open = kept.open(POND);
		long before = System.currentTimeMillis();
		write(open, values(1, 1));
		var second = values(2, 2);
		Map<String, KeptStore.Value> named = new LinkedHashMap<>();
		for (var one : second.entrySet()) {
			named.put(one.getKey(), KeptStore.Value.of(one.getValue()));
		}
		long now = System.currentTimeMillis();
		kept.write(open, named, bytes(second),
				new KeptStore.Since(now, 1000, now, 0));
		// The time of a file is rounded to what its file system keeps.
		assertTrue(kept.earlier(open).get(0).stood() <= now - before + 2000);
	}

	// Its small picture stays with what it shows, however often that is
	// written and left, and no other one gets it.
	@Test
	public void aSmallPictureGoesWithWhatItShows() throws IOException {
		var open = kept.open(POND);
		long start = System.currentTimeMillis() - 24 * 3600_000L;
		var first = values(1, 1);
		var second = values(2, 2);
		writeAt(open, first, start);
		kept.setThumb(open, new byte[]{1});
		writeAt(open, second, start + 60_000);
		assertNull(kept.thumb(open, kept.read(open).values()));
		kept.setThumb(open, new byte[]{2});
		// The first again, of which no new picture is taken.
		writeAt(open, first, start + 120_000);
		assertArrayEquals(new byte[]{1},
				kept.thumb(open, kept.read(open).values()));
		writeAt(open, second, start + 180_000);
		for (var one : kept.earlier(open)) {
			assertNotNull(kept.thumb(open, one.values()));
		}
	}

	@Test
	public void theLastSecondsPlaceIsGoneBackToAsOneOfThePast()
			throws IOException {
		var open = kept.open(POND);
		write(open, values(1, 1));
		var then = values(7, 7);
		Map<String, KeptStore.Value> named = new LinkedHashMap<>();
		for (var one : then.entrySet()) {
			named.put(one.getKey(), KeptStore.Value.of(one.getValue()));
		}
		kept.goBack(open, named, bytes(then), 5000);
		assertValues(7, 7, POND);
		assertTrue(kept.earlier(open).get(0).left());
		kept.undo(open);
		assertValues(1, 1, POND);
		assertEquals(5000, kept.earlier(open).get(0).when());
	}

	@Test
	public void whatIsSharedComesBackOnlyWithWhatTheLastRestartLeft()
			throws IOException {
		var open = kept.open(POND);
		String name = SCORE + KeptStore.SHARED;
		writeAt(open, Map.of(SAND, sand(1), name, new byte[]{1}), 1000);
		writeAt(open, Map.of(SAND, sand(2), name, new byte[]{2}), 2000);
		kept.leave(open, false);
		writeAt(open, Map.of(SAND, sand(3), name, new byte[]{3}), 3000);
		var earlier = kept.earlier(open);
		var left = earlier.stream().filter(KeptStore.Picture::left)
				.findFirst().orElseThrow(AssertionError::new);
		var older = earlier.stream().filter(one -> !one.left())
				.findFirst().orElseThrow(AssertionError::new);
		kept.goBack(open, older.id());
		assertEquals(KeptStore.Value.of(new byte[]{3}),
				kept.read(open).values().get(name));
		kept.goBack(open, left.id());
		assertEquals(KeptStore.Value.of(new byte[]{2}),
				kept.read(open).values().get(name));
	}

	private void writeAt(KeptStore.Open open, Map<String, byte[]> values,
			long now) throws IOException {
		Map<String, KeptStore.Value> named = new LinkedHashMap<>();
		for (var one : values.entrySet()) {
			named.put(one.getKey(), KeptStore.Value.of(one.getValue()));
		}
		kept.write(open, named, bytes(values),
				new KeptStore.Since(now, 60_000, 0, 0));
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
	public void restartLeavesAllAsAnEarlierPicture() throws IOException {
		write(POND, values(1, 2));
		File sand = large();
		kept.leave(kept.open(POND), false);
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		// It is the earlier picture's now, also through a rename and a write.
		write(POND, values(3, 4));
		assertTrue(sand.isFile());
		move("Pond", "Sea");
		var sea = ProjectPath.of("Sea/main.frag");
		kept.leave(kept.open(sea), false);
		var pictures = kept.earlier(kept.open(sea));
		assertEquals(2, pictures.size());
		assertTrue(pictures.get(0).left());
		assertFalse(pictures.get(1).left());
		assertTrue(pictures.get(1).values().containsKey(
				"Sea/sand.frag\nc 64x64 RGBA8"));
	}

	// 24 pictures of a few bytes: by count, and the first stays.
	@Test
	public void thereAreNeverMoreThanTheMost() throws IOException {
		for (int i = 0; i < 40; ++i) {
			write(POND, values(i, 1));
		}
		var pictures = kept.earlier(kept.open(POND));
		assertEquals(Earlier.MOST_PICTURES - 1, pictures.size());
		assertArrayEquals(new byte[]{0, 0, 0, 0}, kept.bytes(kept.open(POND),
				pictures.get(pictures.size() - 1).values().get(SCORE)));
		// One score each, and the one sand; those gone took theirs along.
		assertEquals(Earlier.MOST_PICTURES + 1, contents(POND));
	}

	// One picture larger than the bound: the first and the newest stay.
	@Test
	public void whatIsLargerThanTheBoundKeepsTheFirstAndTheNewest()
			throws IOException {
		var random = new java.util.Random(1);
		for (int i = 0; i < 4; ++i) {
			byte[] large = new byte[13_000_000];
			random.nextBytes(large);
			var value = KeptStore.Value.of(large);
			var values = new LinkedHashMap<String, KeptStore.Value>();
			values.put(SAND, value);
			kept.write(kept.open(POND), values, one -> large);
		}
		assertEquals(1, kept.earlier(kept.open(POND)).size());
		assertEquals(2, contents(POND));
	}

	// Killed after the earlier picture was written and before the list: the
	// same write again makes no second one of it.
	@Test
	public void whatWasCutOffBeforeTheListIsOnePicture() throws IOException {
		write(POND, values(1, 2));
		File list = new File(large().getParentFile(), "list");
		byte[] before = Files.readAllBytes(list.toPath());
		write(POND, values(3, 4));
		Files.write(list.toPath(), before);
		write(POND, values(3, 4));
		assertEquals(1, kept.earlier(kept.open(POND)).size());
		assertValues(3, 4, POND);
	}

	// The past is given up before what runs.
	@Test
	public void whatRunsIsWrittenWhereThePastCannotBe() throws IOException {
		write(POND, values(1, 2));
		// Not empty, so that it stays in the way of more than one try.
		assertTrue(new File(large().getParentFile(), "earlier.tmp/x")
				.mkdirs());
		write(POND, values(3, 4));
		assertValues(3, 4, POND);
		assertTrue(kept.earlier(kept.open(POND)).isEmpty());
		assertThrows(IOException.class,
				() -> kept.leave(kept.open(POND), false));
		assertValues(3, 4, POND);
	}

	// A full storage: the past goes, one by one and what was left last, until
	// what runs has room. The storage is played: the new picture has none
	// until so many of the old ones are gone.
	@Test
	public void thePastMakesRoomForWhatRuns() throws IOException {
		write(POND, values(1, 1));
		kept.leave(kept.open(POND), false);
		for (int i = 2; i < 6; ++i) {
			write(POND, values(1, i));
		}
		write(LAKE, values(1, 8));
		write(LAKE, values(1, 9));
		File place = place(POND);
		int before = contents(place);
		File inTheWay = inTheWay(place, sand(7));
		var full = new KeptStore(store.folder(), store, (there, bytes) -> {
			// Asked before each one goes: there is room after the second.
			if (contents(place) == before - 1) {
				ShaderPlaces.delete(inTheWay);
			}
			return true;
		});
		full.write(full.open(POND), stored(values(1, 7)),
				bytes(values(1, 7)));
		assertValues(1, 7, POND);
		// Those that went are not told of anymore.
		var pictures = kept.earlier(kept.open(POND));
		assertEquals(3, pictures.size());
		assertTrue(pictures.get(2).left());
		for (var picture : pictures) {
			for (var value : picture.values().values()) {
				assertNotNull(kept.bytes(kept.open(POND), value));
			}
		}
		assertEquals(1, kept.earlier(kept.open(LAKE)).size());

		// Then the ones of the folder's other shaders.
		File again = inTheWay(place, sand(6));
		var fuller = new KeptStore(store.folder(), store, (there, bytes) -> {
			// Only what runs is left here.
			if (contents(place) == 2) {
				ShaderPlaces.delete(again);
			}
			return true;
		});
		fuller.write(fuller.open(POND), stored(values(1, 6)),
				bytes(values(1, 6)));
		assertValues(1, 6, POND);
		assertValues(1, 9, LAKE);
		assertTrue(kept.earlier(kept.open(LAKE)).isEmpty());
	}

	// Drawn as it was once: what the past alone holds of it is needed now.
	@Test
	public void roomIsNotMadeOfWhatRunsNeeds() throws IOException {
		write(POND, values(1, 1));
		write(POND, values(2, 2));
		write(POND, values(3, 3));
		File inTheWay = inTheWay(place(POND), sand(7));
		var full = new KeptStore(store.folder(), store, (there, bytes) -> {
			// All that may go is gone: the sands 1 and 2, the score 2.
			if (contents(place(POND)) == 4) {
				ShaderPlaces.delete(inTheWay);
			}
			return true;
		});
		full.write(full.open(POND), stored(values(1, 7)),
				bytes(values(9, 7)));
		assertValues(1, 7, POND);
	}

	// What fails for another reason costs no past.
	@Test
	public void onlyAFullStorageCostsThePast() throws IOException {
		write(POND, values(1, 1));
		write(POND, values(1, 2));
		inTheWay(place(POND), sand(7));
		var free = new KeptStore(store.folder(), store, (there, bytes) -> false);
		assertThrows(IOException.class, () -> free.write(free.open(POND),
				stored(values(1, 7)), bytes(values(1, 7))));
		assertValues(1, 2, POND);
		assertEquals(1, kept.earlier(kept.open(POND)).size());
	}

	// The first picture after a Restart has its own time, not the Restart's.
	@Test
	public void theFirstPictureAfterARestartHasItsTime() throws IOException {
		var shader = kept.open(POND);
		write(POND, values(1, 1));
		kept.leave(shader, false);
		long now = System.currentTimeMillis() + 600_000;
		for (int i = 2; i < 4; ++i) {
			kept.write(shader, stored(values(1, i)), bytes(values(1, i)),
					new KeptStore.Since(now + i, 1000, 0, 0));
		}
		assertEquals(now + 2, kept.earlier(shader).get(0).when());
	}

	// Of another version, or damaged: no past, and the next write goes on.
	@Test
	public void aDamagedPastCostsOnlyItself() throws IOException {
		write(POND, values(1, 1));
		write(POND, values(1, 2));
		File earlier = new File(place(POND), "earlier");
		byte[] whole = Files.readAllBytes(earlier.toPath());
		for (int length : new int[]{0, 1, 80, whole.length - 1}) {
			Files.write(earlier.toPath(), Arrays.copyOf(whole, length));
			assertTrue(kept.earlier(kept.open(POND)).isEmpty());
			assertValues(1, 2, POND);
		}
		write(POND, values(1, 3));
		assertValues(1, 3, POND);
		assertEquals(1, kept.earlier(kept.open(POND)).size());
	}

	private static File inTheWay(File place, byte[] of) {
		File file = new File(place, KeptStore.Value.of(of).content() + ".tmp");
		assertTrue(new File(file, "x").mkdirs());
		return file;
	}

	private File place(ProjectPath shader) {
		for (File place : new File(folder.getRoot(), KeptStore.FOLDER)
				.listFiles()) {
			if (shader.equals(ShaderPlaces.shader(place))) {
				return place;
			}
		}
		throw new AssertionError(shader);
	}

	private static Map<String, KeptStore.Value> stored(
			Map<String, byte[]> values) {
		var stored = new LinkedHashMap<String, KeptStore.Value>();
		for (var value : values.entrySet()) {
			stored.put(value.getKey(), KeptStore.Value.of(value.getValue()));
		}
		return stored;
	}

	private static KeptStore.Bytes bytes(Map<String, byte[]> values) {
		return value -> {
			for (byte[] bytes : values.values()) {
				if (KeptStore.Value.of(bytes).equals(value)) {
					return bytes;
				}
			}
			return null;
		};
	}

	private static int contents(File place) {
		return place.list((folder, name) -> name.startsWith("p-") &&
				!name.endsWith(".tmp")).length;
	}

	// A clock set back: nothing stood for less than no time.
	@Test
	public void aClockSetBackStandsForNothing() throws IOException {
		var shader = kept.open(POND);
		long now = System.currentTimeMillis();
		for (int i = 0; i < 3; ++i) {
			var values = new LinkedHashMap<String, KeptStore.Value>();
			byte[] score = {(byte) i};
			values.put(SCORE, KeptStore.Value.of(score));
			kept.write(shader, values, one -> score, new KeptStore.Since(
					now - i * 100_000, 1000, now - i * 100_000, now - 900_000));
		}
		for (var picture : kept.earlier(shader)) {
			assertTrue(picture.stood() >= 0);
		}
	}

	@Test
	public void aTwinAndASharedStateTravelWithoutThePast()
			throws IOException {
		write(POND, values(1, 2));
		write(POND, values(3, 4));
		int twin = kept.copy(kept.open(POND), 1);
		kept.run(kept.open(POND), twin);
		assertTrue(kept.earlier(kept.open(POND)).isEmpty());
		kept.run(kept.open(POND), 1);
		assertEquals(1, kept.earlier(kept.open(POND)).size());
		File out = folder.newFolder("out");
		assertEquals(2, kept.export(kept.open(POND), 1,
				Set.of(SCORE, SAND), "Pond", out,
				new AtomicBoolean()).values().size());
		assertEquals(2, out.list().length);
	}

	// Deleted with Undo, the past is back too; gone for good, it is gone.
	@Test
	public void thePastGoesWithItsState() throws IOException {
		write(POND, values(1, 2));
		write(POND, values(3, 4));
		kept.run(kept.open(POND), 2);
		kept.delete(kept.open(POND), 1);
		kept.restore(kept.open(POND), 1);
		kept.run(kept.open(POND), 1);
		assertEquals(1, kept.earlier(kept.open(POND)).size());
		kept.run(kept.open(POND), 2);
		kept.delete(kept.open(POND), 1);
		kept.setPicture(kept.open(POND), 2, new byte[0]);
		write(POND, values(5, 6));
		kept.run(kept.open(POND), 3);
		// The next delete is for good.
		kept.delete(kept.open(POND), 2);
		assertEquals(2, contents(POND));
	}

	private int contents(ProjectPath shader) {
		int contents = 0;
		for (File file : new File(folder.getRoot(), KeptStore.FOLDER)
				.listFiles()[0].listFiles()) {
			if (file.getName().startsWith("p-")) {
				++contents;
			}
		}
		return contents;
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

	@Test
	public void aDamagedFileIsReplacedByTheSameContent() throws IOException {
		write(POND, values(1, 2));
		byte[] sand = Files.readAllBytes(large().toPath());
		sand[sand.length / 2] ^= 8;
		Files.write(large().toPath(), sand);
		var value = kept.read(kept.open(POND)).values().get(SAND);
		assertNull(kept.bytes(kept.open(POND), value));
		write(POND, values(1, 2));
		assertValues(1, 2, POND);
	}

	// A painting left by a Restart shares a small file with what runs, the eye
	// at its start: that one is damaged and read.
	@Test
	public void aDamagedFileTakesNoLeftPaintingWithIt() throws IOException {
		write(POND, values(1, 2));
		var first = kept.read(kept.open(POND)).values();
		kept.leave(kept.open(POND), false);
		write(POND, values(1, 3));
		var eye = new File(large().getParentFile(), first.get(SCORE).content());
		Files.write(eye.toPath(), new byte[]{1, 2, 3});
		assertNull(kept.bytes(kept.open(POND), first.get(SCORE)));
		write(POND, values(4, 3));
		kept.undo(kept.open(POND));
		assertArrayEquals(sand(2), kept.bytes(kept.open(POND),
				kept.read(kept.open(POND)).values().get(SAND)));
	}

	@Test
	public void aDamagedFileTakesNoLeftWorldWithIt() throws IOException {
		var page = KeptStore.Value.of(sand(2));
		String name = KeptWorld.name("Pond/sim.frag",
				"4x4 of 64x64 1\nPond/sim.frag\nc RGBA8 1");
		var all = new LinkedHashMap<KeptStore.Value, byte[]>();
		all.put(page, sand(2));
		var values = new LinkedHashMap<String, KeptStore.Value>();
		byte[] world = new KeptWorld(0, 0, 4, 4, 4, Map.of(0L, page)).bytes();
		all.put(KeptStore.Value.of(world), world);
		values.put(name, KeptStore.Value.of(world));
		all.put(KeptStore.Value.of(new byte[]{1}), new byte[]{1});
		values.put(SCORE, KeptStore.Value.of(new byte[]{1}));
		kept.write(kept.open(POND), values, all::get);
		kept.leave(kept.open(POND), false);
		var eye = values.get(SCORE);
		var running = new LinkedHashMap<>(values);
		running.remove(name);
		kept.write(kept.open(POND), running, all::get);
		var place = new File(folder.getRoot(), KeptStore.FOLDER).listFiles()[0];
		Files.write(new File(place, eye.content()).toPath(), new byte[]{2, 3});
		assertNull(kept.bytes(kept.open(POND), eye));
		kept.write(kept.open(POND), Map.of(), all::get);
		assertTrue(new File(place, page.content()).isFile());
		assertEquals(1, kept.earlier(kept.open(POND)).stream()
				.filter(KeptStore.Picture::left).count());
	}

	// Going back to a place of the last seconds has the good bytes at hand.
	@Test
	public void goingBackWritesOverADamagedFile() throws IOException {
		write(POND, values(1, 2));
		var good = kept.read(kept.open(POND)).values().get(SAND);
		write(POND, values(1, 3));
		var file = new File(new File(folder.getRoot(), KeptStore.FOLDER)
				.listFiles()[0], good.content());
		Files.write(file.toPath(), new byte[]{1, 2, 3});
		assertNull(kept.bytes(kept.open(POND), good));
		kept.goBack(kept.open(POND), Map.of(SAND, good), value -> sand(2),
				1000);
		assertArrayEquals(sand(2), kept.bytes(kept.open(POND), good));
	}

	// Each call of the app has a KeptStore of its own.
	@Test
	public void aDamagedPageOfAWorldIsReplacedByTheSameContent()
			throws IOException {
		var page = KeptStore.Value.of(sand(2));
		byte[] world = new KeptWorld(0, 0, 4, 4, 4, Map.of(0L, page)).bytes();
		var values = Map.of(KeptWorld.name("Pond/sim.frag",
				"4x4 of 64x64 1\nPond/sim.frag\nc RGBA8 1"),
				KeptStore.Value.of(world));
		KeptStore.Bytes all = value -> value.equals(page) ? sand(2) : world;
		kept.write(kept.open(POND), values, all);
		var place = new File(folder.getRoot(), KeptStore.FOLDER).listFiles()[0];
		Files.write(new File(place, page.content()).toPath(), new byte[]{2});
		var other = new KeptStore(store.folder(), store);
		assertNull(other.bytes(other.open(POND), page));
		kept.write(kept.open(POND), values, all);
		assertArrayEquals(sand(2), kept.bytes(kept.open(POND), page));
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
	public void whatWasLeftComesBackWhole() throws IOException {
		write(POND, values(1, 2));
		kept.leave(kept.open(POND), false);
		write(POND, values(3, 4));
		// Again, while the first can be undone.
		kept.leave(kept.open(POND), true);
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		write(POND, values(5, 6));
		kept.undo(kept.open(POND));
		assertValues(1, 2, POND);
		// What was gone back from is the one marked now.
		kept.undo(kept.open(POND));
		assertValues(5, 6, POND);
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
	// Android 6 throws a plain IOException for packing it cannot unpack.
	@Test
	public void brokenPackingIsDamageAndAFailedReadIsNot() throws Exception {
		KeptStore.Value value = KeptStore.Value.of(new byte[]{1});
		assertNull(KeptStore.unpacked(failing(new IOException()
				.initCause(new DataFormatException())), value));
		assertThrows(IOException.class, () -> KeptStore.unpacked(
				failing(new IOException("EIO")), value));
	}

	private static InputStream failing(Throwable why) {
		return new InputStream() {
			@Override
			public int read() throws IOException {
				throw (IOException) why;
			}
		};
	}
}
