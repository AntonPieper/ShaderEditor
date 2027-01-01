package de.markusfisch.android.shadereditor.project;

import android.app.Application;
import android.os.Process;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.runner.RunWith;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.DeflaterOutputStream;

import de.markusfisch.android.shadereditor.project.KeptStore.Value;

/** A world is whole and of one moment, whatever happens to the storage. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class KeptWorldTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final ProjectPath LAKE = ProjectPath.of("Lake/main.frag");
	private static final String EYE = "Pond/eye.frag\nat 1x1 RG32UI";
	private static final String WORLD = KeptWorld.name("Pond/cells.frag",
			"4x4 of 64x64 1\nPond/cells.frag\nc R8 1\nPond/small.frag\nd R8 1");
	private static final int SIDE = 4;

	/** All that is kept at one tick: the eye, and the world's pages. */
	private static final class Tick {
		final Map<String, Value> values = new LinkedHashMap<>();
		final Map<Value, byte[]> bytes = new HashMap<>();
		final Map<Long, Value> pages = new TreeMap<>();

		private Value add(byte[] one) {
			bytes.put(Value.of(one), one);
			return Value.of(one);
		}
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private File root;
	private PictureStore store;
	private KeptStore kept;

	@Before
	public void open() throws IOException {
		root = folder.newFolder();
		store = Previews.store(root);
		kept = new KeptStore(store.folder(), store);
	}

	@After
	public void letGo() {
		StateFile.stepped = () -> {
		};
	}

	// Pages 0 to 5 in a row. Those from 2 on are as they were at tick 0, as
	// they are far away.
	private static Tick tick(int number) {
		var tick = new Tick();
		tick.values.put(EYE, tick.add(new byte[]{(byte) number, 9}));
		for (int i = 0; i < 6; ++i) {
			tick.pages.put(KeptWorld.at(i * SIDE, 0), tick.add(
					new byte[]{7, (byte) i, (byte) (i < 2 ? number : 0)}));
		}
		tick.values.put(WORLD, tick.add(new KeptWorld(number % 4, 0, 4, 4,
				SIDE, tick.pages).bytes()));
		return tick;
	}

	private void write(Tick tick) throws IOException {
		var written = kept.write(kept.open(POND), tick.values,
				tick.bytes::get);
		assertEquals(tick.values, written);
	}

	private static boolean holds(KeptStore kept, Tick tick)
			throws IOException {
		var open = kept.open(POND);
		var now = kept.read(open);
		assertFalse("a list cut short", now.damaged());
		if (!now.values().equals(tick.values)) {
			return false;
		}
		for (var one : tick.bytes.entrySet()) {
			assertArrayEquals("a piece the list names",
					one.getValue(), kept.bytes(open, one.getKey()));
		}
		return true;
	}

	private void assertHolds(int number) throws IOException {
		assertTrue("tick " + number, holds(kept, tick(number)));
	}

	private File place() {
		File[] places = new File(store.folder(), KeptStore.FOLDER).listFiles();
		assertNotNull(places);
		assertEquals(1, places.length);
		return places[0];
	}

	private File file(Value value) {
		return new File(place(), value.content());
	}

	private static void copy(File from, File to) throws IOException {
		File[] files = from.listFiles();
		if (files == null) {
			Files.copy(from.toPath(), to.toPath());
			return;
		}
		assertTrue(to.mkdir());
		for (File file : files) {
			copy(file, new File(to, file.getName()));
		}
	}

	private interface Work {
		void run() throws IOException;
	}

	private interface Check {
		void of(KeptStore kept) throws IOException;
	}

	// The storage as a kill after each step of work leaves it, and that the
	// app goes on there: what it writes next is whole too.
	private void killedAtEachStep(int least, Work work, Check check)
			throws IOException {
		List<File> left = new ArrayList<>();
		StateFile.stepped = () -> {
			File at = new File(root.getParentFile(),
					"killed" + left.size() + "-" + System.nanoTime());
			try {
				copy(root, at);
			} catch (IOException e) {
				throw new AssertionError(e);
			}
			left.add(at);
		};
		work.run();
		// Also as it is at the end. Always copies, as a check may change it.
		StateFile.stepped.run();
		letGo();
		assertTrue(left.size() + " steps", left.size() > least);
		for (File at : left) {
			var there = Previews.store(at);
			var after = new KeptStore(there.folder(), there);
			check.of(after);
			var next = tick(9);
			after.write(after.open(POND), next.values, next.bytes::get);
			assertTrue(holds(after, next));
		}
	}

	@Test
	public void aKillAtAnyStepLeavesOneTick() throws IOException {
		write(tick(1));
		// Two pages, the index, the eye, what is remembered and the list, each
		// made, filled and renamed.
		killedAtEachStep(18, () -> write(tick(2)), after ->
				assertTrue(holds(after, tick(1)) || holds(after, tick(2))));
		assertHolds(2);
	}

	// A wallpaper's, which has no earlier pictures: its runtime, a piece as
	// any other, is always that of its world.
	@Test
	public void norDoesItPartAWallpapersWorldFromItsRuntime()
			throws IOException {
		var ticks = new Tick[]{tick(1), tick(2)};
		for (int i = 0; i < 2; ++i) {
			ticks[i].values.put("\n.ran", ticks[i].add(
					new byte[]{0, 0, 0, 0, 0, 0, 1, (byte) i}));
			ticks[i].values.put("Pond/all.frag\na 1x1 RGBA8" +
					KeptStore.SHARED, ticks[i].add(
					new byte[]{9, 9, 9, (byte) i}));
		}
		// As it is set: what is shared has a list of its own.
		write(ticks[0]);
		killedAtEachStep(15, () -> kept.write(kept.open(POND),
				ticks[1].values, ticks[1].bytes::get, null), after ->
				assertTrue(holds(after, ticks[0]) || holds(after, ticks[1])));
		assertTrue(holds(kept, ticks[1]));
		assertEquals(List.of(), kept.earlier(kept.open(POND)));
		killedAtEachStep(15, () -> kept.write(kept.open(POND),
				ticks[0].values, ticks[0].bytes::get, null), after ->
				assertTrue(holds(after, ticks[0]) || holds(after, ticks[1])));
	}

	// Of the first of all nothing is there or all.
	@Test
	public void aKillInTheFirstWriteLeavesNoneOrAll() throws IOException {
		killedAtEachStep(24, () -> write(tick(1)), after -> assertTrue(
				after.read(after.open(POND)).values().isEmpty() ||
						holds(after, tick(1))));
	}

	// Restart, a new world, Undo: killed anywhere, the old one is in the list
	// or among the earlier pictures, where one goes back to it.
	@Test
	public void aKillInRestartOrUndoLosesNoWorld() throws IOException {
		write(tick(1));
		Check stays = after -> {
			if (!holds(after, tick(1))) {
				boolean found = false;
				for (var picture : after.earlier(after.open(POND))) {
					if (picture.values().equals(tick(1).values)) {
						after.goBack(after.open(POND), picture.id());
						found = true;
						break;
					}
				}
				assertTrue("it is gone", found);
				assertTrue(holds(after, tick(1)));
			}
		};
		killedAtEachStep(4, () -> kept.leave(kept.open(POND), false), stays);
		assertTrue(kept.read(kept.open(POND)).values().isEmpty());
		// Looked at before each write of the next one goes over it.
		write(tick(3));
		killedAtEachStep(8, () -> kept.undo(kept.open(POND)), stays);
		assertHolds(1);
	}

	// More of them than the earlier pictures are, as those are thinned out.
	@Test
	public void restartsLoseNoWorldThatWasLeft() throws IOException {
		var open = kept.open(POND);
		var all = new HashSet<Map<String, Value>>();
		for (int i = 1; i <= 2 * Earlier.MOST_PICTURES; ++i) {
			write(tick(i));
			all.add(tick(i).values);
			kept.leave(open, false);
		}
		int second = 0;
		for (var picture : kept.earlier(open)) {
			all.remove(picture.values());
			second = picture.values().equals(tick(2).values) ? picture.id()
					: second;
		}
		assertEquals(Set.of(), all);
		kept.goBack(open, second);
		assertHolds(2);
	}

	@Test
	public void deletingOneOfTwoStatesLeavesTheOtherItsPages()
			throws IOException {
		write(tick(1));
		var open = kept.open(POND);
		int files = pieces().size();
		int twin = kept.copy(open, 1);
		assertEquals("the pages are shared", files, pieces().size());
		// One goes on, so that each has pages of its own beside the shared.
		write(tick(2));
		kept.run(open, twin);
		kept.delete(open, 1);
		assertHolds(1);
		// For good, as another one is deleted.
		int third = kept.copy(open, twin);
		kept.delete(open, third);
		assertHolds(1);
		assertFalse(file(tick(2).pages.get(0L)).exists());
		kept.restore(open, third);
		assertHolds(1);
	}

	// Other work on the store cleans up after each page that was written,
	// before any list names it.
	@Test
	public void aCleanUpWhileAWorldIsWrittenTakesNoPageOfIt()
			throws IOException {
		write(tick(1));
		var open = kept.open(POND);
		int twin = kept.copy(open, 1);
		var tick = tick(2);
		int[] cleaned = {0};
		var written = kept.write(open, tick.values, value -> {
			// Nobody else gets in while the list itself is written.
			if (!Thread.holdsLock(store.lock())) {
				++cleaned[0];
				try {
					kept.write(open, twin, tick(1).values,
							tick(1).bytes::get);
				} catch (IOException e) {
					throw new AssertionError(e);
				}
			}
			return tick.bytes.get(value);
		});
		assertEquals(tick.values, written);
		assertTrue(cleaned[0] > 3);
		assertHolds(2);
		kept.run(open, twin);
		assertHolds(1);
	}

	private Set<String> pieces() {
		var pieces = new HashSet<String>();
		for (String name : place().list()) {
			if (name.startsWith("p-")) {
				pieces.add(name);
			}
		}
		return pieces;
	}

	// Whatever cannot be written: each piece, the list, what is remembered.
	@Test
	public void aFullStorageLeavesTheWorldBefore() throws IOException {
		write(tick(1));
		var tick = tick(2);
		var names = new ArrayList<String>();
		for (var value : tick.bytes.keySet()) {
			if (!file(value).exists()) {
				names.add(value.content());
			}
		}
		assertEquals(4, names.size());
		names.add("list");
		var full = new KeptStore(store.folder(), store, (at, bytes) -> true);
		for (String name : names) {
			File inTheWay = new File(place(), name + ".tmp");
			assertTrue(new File(inTheWay, "x").mkdirs());
			assertThrows(name, IOException.class, () -> full.write(
					full.open(POND), tick.values, tick.bytes::get));
			assertHolds(1);
			ShaderPlaces.delete(inTheWay);
		}
		write(tick);
		assertHolds(2);
	}

	// Neither its own past nor what another shader kept.
	@Test
	public void aWorldTakesNoRoomOfOthers() throws IOException {
		var lake = kept.open(LAKE);
		for (byte i = 1; i < 3; ++i) {
			byte[] one = {i};
			kept.write(lake, Map.of("Lake/a.frag\nc 1x1 R8", Value.of(one)),
					value -> one);
		}
		File other = place();
		var before = Set.of(other.list());
		write(tick(1));
		var full = new KeptStore(store.folder(), store, (at, bytes) -> true);
		var tick = tick(2);
		File own = null;
		for (File at : new File(store.folder(), KeptStore.FOLDER).listFiles()) {
			own = at.equals(other) ? own : at;
		}
		assertTrue(new File(own, "list.tmp/x").mkdirs());
		assertThrows(IOException.class, () -> full.write(full.open(POND),
				tick.values, tick.bytes::get));
		assertEquals(before, Set.of(other.list()));
		// Nor does another one take a world that was left.
		ShaderPlaces.delete(new File(own, "list.tmp"));
		kept.leave(kept.open(POND), false);
		assertTrue(new File(other, "list.tmp/x").mkdirs());
		byte[] more = {5};
		assertThrows(IOException.class, () -> full.write(full.open(LAKE),
				Map.of("Lake/a.frag\nc 1x1 R8", Value.of(more)),
				value -> more));
		kept.undo(kept.open(POND));
		assertHolds(1);
	}

	@Test
	public void newLandNeedsAGigabyteAlsoBeforeAnythingIsKept() {
		long[] free = {(1 << 30) - 1};
		var phone = new KeptStore(new File(root, "not/yet"), store,
				(at, bytes) -> {
					assertTrue(at.exists());
					return free[0] < bytes;
				});
		assertFalse(phone.hasRoom());
		++free[0];
		assertTrue(phone.hasRoom());
	}

	@Test
	public void aMissingOrDamagedPieceIsThatPageOnly() throws IOException {
		write(tick(1));
		var tick = tick(1);
		var open = kept.open(POND);
		assertTrue(file(tick.pages.get(0L)).delete());
		Files.write(file(tick.pages.get(4L)).toPath(), new byte[]{1, 2});
		assertEquals(tick.values, kept.read(open).values());
		int there = 0;
		for (var page : tick.pages.values()) {
			there += kept.bytes(open, page) != null ? 1 : 0;
		}
		assertEquals(4, there);
		// It goes on, and what is there stays.
		write(tick(2));
		assertHolds(2);
	}

	// What a newer app wrote is not read, and not deleted.
	@Test
	public void aNewerListStaysAsItIs() throws IOException {
		write(tick(1));
		File list = new File(place(), "list");
		byte[] old = Files.readAllBytes(list.toPath());
		var body = new ByteArrayOutputStream();
		var data = new DataOutputStream(body);
		data.writeInt(2);
		data.write(3);
		var newer = new ByteArrayOutputStream();
		new DataOutputStream(newer).writeUTF(
				ProjectFiles.revision(body.toByteArray()));
		body.writeTo(newer);
		Files.write(list.toPath(), newer.toByteArray());
		var pieces = pieces();
		var open = kept.open(POND);
		assertThrows(IOException.class, () -> kept.read(open));
		assertThrows(IOException.class, () -> kept.leave(open, false));
		var other = tick(2);
		kept.write(open, 2, other.values, other.bytes::get);
		// A rename goes on for all others.
		assertTrue(kept.follow(new Journal.Move(ProjectPath.of("Sea"),
				ProjectPath.of("Ocean"))));
		assertArrayEquals(newer.toByteArray(), Files.readAllBytes(
				list.toPath()));
		assertTrue(pieces().containsAll(pieces));
		Files.write(list.toPath(), old);
		assertHolds(1);
	}

	// Their pages differ, so the name stays; it is found all the same.
	@Test
	public void theOutputsOfAWorldAreItsNameInAnyOrder() {
		String turned = KeptWorld.name("Pond/cells.frag",
				"4x4 of 64x64 1\nPond/small.frag\nd R8 1\nPond/cells.frag" +
						"\nc R8 1");
		assertTrue(KeptWorld.isSame(WORLD, turned));
		assertEquals(turned, KeptWorld.among(List.of(EYE, turned), WORLD));
		for (String other : new String[]{turned.replace("d R8 1", "d R8 2"),
				turned.replace("small", "tiny"),
				turned.replace("64x64", "64x32"), EYE,
				turned.replace("\nPond/cells.frag\nc R8 1", "")}) {
			assertFalse(KeptWorld.isSame(WORLD, other));
			assertEquals(WORLD, KeptWorld.among(List.of(other), WORLD));
		}
	}

	// A renamed pass can leave a world with two outputs of one name.
	@Test
	public void outputsOfOneNameAreCounted() {
		String a = "\nPond/a.frag\nc R8 1";
		String b = "\nPond/b.frag\nc R8 1";
		var names = new ArrayList<String>();
		for (String said : new String[]{a, a + a, a + b, a + a + b,
				a + b + b}) {
			names.add(KeptWorld.name("Pond/cells.frag", "4x4 of 64x64 1" +
					said));
		}
		for (String name : names) {
			for (String other : names) {
				assertEquals(name.equals(other), KeptWorld.isSame(name, other));
			}
			assertEquals(name, KeptWorld.among(names, name));
		}
	}

	// The one that moved is the newer, wherever it stands in the list.
	@Test
	public void aRenameOverAWorldOfAnotherOrderLeavesOne() {
		String gone = KeptWorld.name("Pond/cells.frag",
				"4x4 of 64x64 1\nPond/small.frag\nd R8 1\nPond/cells.frag" +
						"\nc R8 1");
		String moves = WORLD.replace("small", "tiny");
		for (var names : List.of(List.of(gone, moves), List.of(moves, gone))) {
			var values = new LinkedHashMap<String, Integer>();
			for (String name : names) {
				values.put(name, name.equals(moves) ? 1 : 2);
			}
			assertEquals(Map.of(WORLD, 1), KeptStore.renamed(values,
					ProjectPath.of("Pond/tiny.frag"),
					ProjectPath.of("Pond/small.frag")));
		}
	}

	@Test
	public void aRenameTakesAllFilesOfAWorldAlong() {
		assertEquals(KeptWorld.name("Pond/cells.frag",
				"4x4 of 64x64 1\nPond/cells.frag\nc R8 1\nPond/tiny.frag" +
						"\nd R8 1"), KeptStore.renamed(Map.of(WORLD, 1),
				ProjectPath.of("Pond/small.frag"),
				ProjectPath.of("Pond/tiny.frag")).keySet().iterator().next());
		assertEquals(WORLD.replace("Pond/", "Sea/"), KeptStore.renamed(
				Map.of(WORLD, 1), ProjectPath.of("Pond"),
				ProjectPath.of("Sea")).keySet().iterator().next());
	}

	// A wallpaper has the window, a copy of the shader all.
	@Test
	public void aCopyHasAllAndAWallpaperTheWindow() throws IOException {
		write(tick(1));
		for (boolean still : new boolean[]{false, true}) {
			var there = Previews.store(folder.newFolder());
			var to = new KeptStore(there.folder(), there);
			var open = to.open(POND);
			kept.copyRunning(kept.open(POND), to, open, file -> file, still);
			var world = KeptWorld.parse(to.bytes(open,
					to.read(open).values().get(WORLD)));
			assertNotNull(world);
			assertEquals(1, world.x());
			assertEquals(still ? 2 : 6, world.pages().size());
			for (var page : world.pages().entrySet()) {
				assertEquals(tick(1).pages.get(page.getKey()),
						page.getValue());
				assertNotNull(to.bytes(open, page.getValue()));
			}
		}
	}

	private File shared() throws IOException {
		return shared(kept.pin(kept.open(POND), 1, Set.of(EYE, WORLD),
				"Dunes"));
	}

	private File shared(SharedState.Outgoing state) throws IOException {
		Map<String, byte[]> files = new LinkedHashMap<>();
		for (String name : new String[]{"main", "eye", "cells", "small"}) {
			files.put("Pond/" + name + ".frag", name.getBytes());
		}
		return new Sharing(POND, files, List.of()).write(folder.newFolder(),
				"Pond", null, null, 1f, "1", 1, state, () -> true);
	}

	@Test
	public void aSharedWorldArrivesWhole() throws IOException {
		write(tick(1));
		var unzip = new Unzip(folder.newFolder());
		try (var in = new FileInputStream(shared())) {
			assertNull(unzip.read(in, "Pond.zip", "Untitled"));
		}
		var state = unzip.state();
		assertEquals(tick(1).values, state.values());
		var there = Previews.store(folder.newFolder());
		var to = new KeptStore(there.folder(), there);
		to.arrive(to.open(POND), state.values(), state::bytes, null, null,
				true);
		assertTrue(holds(to, tick(1)));
	}

	// The part of it was read before it was asked for, and is gone since.
	@Test
	public void aWorldWithoutAPageDoesNotArrive() throws IOException {
		write(tick(1));
		var next = tick(2);
		var missing = next.pages.get(0L);
		assertThrows(IOException.class, () -> kept.arrive(kept.open(POND),
				next.values, value -> value.equals(missing) ? null
						: next.bytes.get(value), null, null, false));
		assertHolds(1);
		assertEquals(1, kept.states(kept.open(POND)).size());
	}

	// All of the same bytes, so the file is small. Refused before it is kept.
	@Test
	public void aWorldOfTooManyPagesDoesNotArrive() throws IOException {
		var tick = tick(1);
		var one = tick.pages.get(0L);
		for (int i = 0; i <= 1 << 14; ++i) {
			tick.pages.put(KeptWorld.at(i * SIDE, 8), one);
		}
		tick.values.put(WORLD, tick.add(new KeptWorld(1, 0, 4, 4, SIDE,
				tick.pages).bytes()));
		write(tick(1));
		var index = tick.values.get(WORLD);
		var state = kept.pin(kept.open(POND), 1, Set.of(EYE, WORLD),
				"Dunes");
		try (var out = new DeflaterOutputStream(new FileOutputStream(
				file(index)))) {
			out.write(tick.bytes.get(index));
		}
		var unzip = new Unzip(folder.newFolder());
		try (var in = new FileInputStream(shared(new SharedState.Outgoing(
				tick.values, state.pinned(), "Dunes", null)))) {
			assertNotNull(unzip.read(in, "Pond.zip", "Untitled"));
		}
		// Nor is it sent, as nobody could open it.
		write(tick);
		assertThrows(KeptStore.TooLarge.class, this::shared);
	}

	@Test
	public void aWorldTooLargeForAFileIsNotSent() throws IOException {
		var tick = tick(1);
		var random = new Random(1);
		for (int i = 0; i < 5; ++i) {
			tick.pages.put(KeptWorld.at(i * SIDE, 8),
					claims(tick, random, 210 << 20));
		}
		tick.values.put(WORLD, tick.add(new KeptWorld(1, 0, 4, 4, SIDE,
				tick.pages).bytes()));
		write(tick);
		var large = assertThrows(KeptStore.TooLarge.class, () -> kept.pin(
				kept.open(POND), 1, Set.of(EYE, WORLD), "Dunes"));
		assertTrue(large.bytes + " B", large.bytes > 5L * (210 << 20));
		assertFalse(large.parts);
		// Another state of the shader goes as before.
		var small = tick(2);
		kept.add(kept.open(POND), 2, small.values, small.bytes::get, null,
				null);
		kept.pin(kept.open(POND), 2, Set.of(EYE, WORLD), "Dunes");
	}

	// Ordinary pictures count as a world does: else a file is sent that
	// nobody can open.
	@Test
	public void picturesTooLargeForAFileAreNotSent() throws IOException {
		var tick = tick(1);
		var random = new Random(1);
		Set<String> names = new HashSet<>();
		for (int i = 0; i < 70; ++i) {
			String name = "Pond/eye" + i + ".frag\nc 2048x2048 RGBA8";
			names.add(name);
			tick.values.put(name, claims(tick, random,
					SharedState.MOST_PASS));
		}
		write(tick);
		var large = assertThrows(KeptStore.TooLarge.class, () -> kept.pin(
				kept.open(POND), 1, names, "Dunes"));
		assertFalse(large.parts);
	}

	// Pages the storage packs once more count as they are, as who receives
	// them counts them: else a file is sent that nobody can open.
	@Test
	public void aWorldIsCountedAsWhoReceivesItCounts() throws IOException {
		var tick = tick(1);
		var flat = new byte[1 << 20];
		for (int i = 0; i < 5; ++i) {
			flat[0] = (byte) i;
			var page = new Value(Value.of(flat).content(), 210 << 20);
			tick.bytes.put(page, flat.clone());
			tick.pages.put(KeptWorld.at(i * SIDE, 8), page);
		}
		tick.values.put(WORLD, tick.add(new KeptWorld(1, 0, 4, 4, SIDE,
				tick.pages).bytes()));
		write(tick);
		assertThrows(KeptStore.TooLarge.class, this::shared);
	}

	// A file holds each page once, so that is the size said.
	@Test
	public void pagesAlikeAreSaidOnce() throws IOException {
		var tick = tick(1);
		var page = claims(tick, new Random(1), 1_100_000_000);
		for (int i = 0; i < 5; ++i) {
			tick.pages.put(KeptWorld.at(i * SIDE, 8), page);
		}
		tick.values.put(WORLD, tick.add(new KeptWorld(1, 0, 4, 4, SIDE,
				tick.pages).bytes()));
		write(tick);
		var large = assertThrows(KeptStore.TooLarge.class, this::shared);
		assertTrue(large.bytes + " B", large.bytes < 2_200_000_000L);
	}

	// Asked for by what its files take, near what the ZIP then does.
	@Test
	public void withoutRoomItSaysWhatTheZipTakes() throws IOException {
		var tick = tick(1);
		Set<String> names = new HashSet<>();
		for (int i = 0; i < 8; ++i) {
			String name = "Pond/eye" + i + ".frag\nc 2048x2048 RGBA8";
			names.add(name);
			var flat = new byte[SharedState.MOST_PASS];
			flat[0] = (byte) i;
			tick.values.put(name, tick.add(flat));
		}
		write(tick);
		boolean[] none = {true};
		var full = new KeptStore(store.folder(), store,
				(place, bytes) -> none[0]);
		var state = full.pin(full.open(POND), 1, names, "Dunes");
		long takes = new Sharing(ProjectPath.of("Pond/eye0.frag"),
				Map.of("Pond/eye0.frag", new byte[1]), List.of()).write(
				folder.newFolder(), "Pond", null, null, 1f, "1", 1, state,
				() -> true).length();
		long lacks = state.pinned().lacks();
		assertTrue(lacks + " for " + takes, lacks >= takes &&
				lacks < 20 * takes);
		none[0] = false;
		assertEquals(0, state.pinned().lacks());
		state.pinned().release();
	}

	private SharedState.Outgoing pinned() throws IOException {
		return kept.pin(kept.open(POND), 1, Set.of(EYE, WORLD), "Dunes");
	}

	private static void assertThere(SharedState.Outgoing state, Tick tick)
			throws IOException {
		for (var one : tick.bytes.entrySet()) {
			assertArrayEquals(one.getValue(),
					state.pinned().bytes(one.getKey()));
		}
	}

	private int pages() {
		return place().list((in, name) -> name.startsWith("p-")).length;
	}

	// What runs is written on over it, and nothing remembers it.
	@Test
	public void whatIsPinnedOutlivesRestartAndTheWritesAfter()
			throws IOException {
		write(tick(1));
		var state = pinned();
		kept.leave(kept.open(POND), false);
		assertThere(state, tick(1));
		assertTrue(new File(place(), "earlier").delete());
		write(tick(2));
		assertThere(state, tick(1));
		state.pinned().release();
		assertEquals(tick(2).bytes.size(), pages());
		assertHolds(2);
	}

	// Pictures between go as they get many; one that is sent stays.
	@Test
	public void whatIsPinnedOutlivesTheThinning() throws IOException {
		var name = "Pond/eye.frag\nc 1024x1024 RGBA8";
		var random = new Random(1);
		Value first = null;
		SharedState.Outgoing state = null;
		long now = System.currentTimeMillis();
		for (int i = 0; i < 40; ++i) {
			var noise = new byte[1 << 20];
			random.nextBytes(noise);
			var value = Value.of(noise);
			kept.write(kept.open(POND), Map.of(name, value), one -> noise,
					new KeptStore.Since(now + i * 1000L, 1000, 0, 0));
			if (i == 1) {
				first = value;
				state = kept.pin(kept.open(POND), 1, Set.of(name), "Pond");
			}
		}
		for (var picture : kept.earlier(kept.open(POND))) {
			assertFalse("it was thinned out",
					picture.values().containsValue(first));
		}
		assertNotNull(state.pinned().bytes(first));
		state.pinned().release();
		assertFalse(file(first).exists());
	}

	// Nor is it taken for room.
	@Test
	public void whatIsPinnedOutlivesAFullPhone() throws IOException {
		var name = "Pond/eye.frag\nc 1x1 R8";
		var full = new KeptStore(store.folder(), store,
				(place, bytes) -> true);
		var one = Value.of(new byte[]{1});
		full.write(full.open(POND), Map.of(name, one), v -> new byte[]{1});
		var state = full.pin(full.open(POND), 1, Set.of(name), "Pond");
		full.write(full.open(POND), Map.of(name, Value.of(new byte[]{2})),
				v -> new byte[]{2});
		var three = Value.of(new byte[]{3});
		var block = new File(place(), three.content() + ".tmp");
		assertTrue(new File(block, "x").mkdirs());
		assertThrows(IOException.class, () -> full.write(full.open(POND),
				Map.of(name, three), v -> new byte[]{3}));
		assertNotNull(state.pinned().bytes(one));
		state.pinned().release();
	}

	@Test
	public void ofTwoThatPinTheSecondKeepsIt() throws IOException {
		write(tick(1));
		var first = pinned();
		var second = pinned();
		kept.leave(kept.open(POND), false);
		assertTrue(new File(place(), "earlier").delete());
		first.pinned().release();
		assertThere(second, tick(1));
		second.pinned().release();
		assertEquals(0, pages());
	}

	// Given up as its last piece came: all go, some at a time.
	@Test
	public void aWorldGivenUpLeavesNoPage() throws IOException {
		write(tick(1));
		var next = tick(2);
		for (int i = 0; i < 600; ++i) {
			next.pages.put(KeptWorld.at(i * SIDE, 8), next.add(
					new byte[]{5, (byte) i, (byte) (i >> 8)}));
		}
		next.values.put(WORLD, next.add(new KeptWorld(2, 0, 4, 4, SIDE,
				next.pages).bytes()));
		int[] most = {0};
		assertThrows(IOException.class, () -> kept.arrive(kept.open(POND),
				next.values, value -> {
					most[0] = Math.max(most[0], pages());
					return value.equals(next.values.get(WORLD)) &&
							pages() > 600 ? null : next.bytes.get(value);
				}, null, null, false));
		assertTrue(most[0] + " pages", most[0] > 600);
		assertEquals(tick(1).bytes.size(), pages());
		assertHolds(1);
	}

	// What an ended process was taking in.
	@Test
	public void whatNoListNamesIsSwept() throws IOException {
		write(tick(1));
		var page = new File(place(), Value.of(new byte[]{5}).content());
		assertTrue(page.createNewFile());
		kept.sweep();
		assertFalse(page.exists());
		assertHolds(1);
	}

	// A ZIP in the making is named by its process: the next start takes one
	// that another left, not one of its own.
	@Test
	public void aHalfZipGoesAtTheNextStart() throws IOException {
		var shared = folder.newFolder();
		File[] making = new File[1];
		var sharing = new Sharing(POND, Map.of(
				"Pond/main.frag", new byte[1], "Pond/eye.frag", new byte[1],
				"Pond/cells.frag", new byte[1], "Pond/small.frag", new byte[1]),
				List.of());
		write(tick(1));
		var state = kept.pin(kept.open(POND), 1, Set.of(EYE, WORLD), "Dunes");
		var zip = sharing.write(shared, "Pond", null, null, 1f, "1", 1, state,
				() -> {
					making[0] = shared.listFiles()[0].listFiles()[0];
					Sharing.sweep(shared, 1);
					assertTrue(making[0].exists());
					return true;
				});
		state.pinned().release();
		assertNotEquals(zip, making[0]);
		assertTrue(zip.isFile());
		// Of a process that ended.
		var left = new File(shared, "2/" + (Process.myPid() + 1) + ".part");
		assertTrue(left.getParentFile().mkdirs());
		assertTrue(left.createNewFile());
		Sharing.sweep(shared, 2);
		assertFalse(left.getParentFile().exists());
		assertTrue(zip.isFile());
	}

	// Its shader deleted or renamed meanwhile, the share says that it was not.
	@Test
	public void whatIsPinnedGoesWithItsShader() throws IOException {
		write(tick(1));
		var state = pinned();
		assertTrue(store.kept().follow(new Journal.Move(POND, null)));
		assertNull(state.pinned().bytes(tick(1).bytes.keySet().iterator()
				.next()));
		state.pinned().release();
	}

	// Also what no catch is for: up to 1 GB would stay until the process ends.
	@Test
	public void outOfMemoryNoHalfZipStays() throws IOException {
		write(tick(1));
		var state = pinned();
		var into = folder.newFolder();
		assertThrows(OutOfMemoryError.class, () -> new Sharing(POND, Map.of(
				"Pond/main.frag", new byte[1], "Pond/eye.frag", new byte[1],
				"Pond/cells.frag", new byte[1], "Pond/small.frag", new byte[1]),
				List.of()).write(into, "Pond", null, null, 1f, "1", 1, state,
				() -> {
					throw new OutOfMemoryError();
				}));
		state.pinned().release();
		assertEquals(0, into.listFiles().length);
	}

	// Cancelled between two entries of the ZIP, the ZIP goes.
	@Test
	public void cancelledNoHalfZipStays() throws IOException {
		write(tick(1));
		var state = kept.pin(kept.open(POND), 1, Set.of(EYE, WORLD),
				"Dunes");
		var into = folder.newFolder();
		int[] asked = {0};
		assertThrows(IOException.class, () -> new Sharing(POND, Map.of(
				"Pond/main.frag", new byte[1], "Pond/eye.frag", new byte[1],
				"Pond/cells.frag", new byte[1], "Pond/small.frag", new byte[1]),
				List.of()).write(into, "Pond", null, null, 1f, "1", 1, state,
				() -> ++asked[0] < 4));
		state.pinned().release();
		assertTrue(asked[0] >= 4);
		assertEquals(0, into.listFiles().length);
	}

	// More than what 64 MB of heap hold goes out and comes in, every page.
	@Test
	public void aWorldOfSeventyMegabytesArrivesWhole() throws IOException {
		var tick = tick(1);
		var random = new Random(1);
		var noise = new byte[2 << 20];
		for (int i = 0; i < 35; ++i) {
			random.nextBytes(noise);
			tick.pages.put(KeptWorld.at(i * SIDE, 8), tick.add(noise.clone()));
		}
		tick.values.put(WORLD, tick.add(new KeptWorld(1, 0, 4, 4, SIDE,
				tick.pages).bytes()));
		write(tick);
		var unzip = new Unzip(folder.newFolder());
		var zip = shared();
		unzip.setSize(zip.length());
		List<Integer> done = new ArrayList<>();
		unzip.setOnDone(done::add);
		try (var in = new FileInputStream(zip)) {
			assertNull(unzip.read(in, "Pond.zip", "Untitled"));
		}
		// Every step of the first half, once.
		assertEquals(50, done.size());
		assertEquals(50, (int) done.get(49));
		unzip.kept(1, 2);
		unzip.kept(2, 2);
		assertEquals(List.of(75, 100), done.subList(50, 52));
		var state = unzip.state();
		var there = Previews.store(folder.newFolder());
		var to = new KeptStore(there.folder(), there);
		to.arrive(to.open(POND), state.values(), state::bytes, null, null,
				true);
		var values = to.values(to.open(POND), 1);
		var index = KeptWorld.parse(to.bytes(to.open(POND),
				values.get(WORLD)));
		for (var page : tick.pages.entrySet()) {
			var is = index.pages().get(page.getKey());
			assertEquals(page.getValue(), is);
			assertArrayEquals(tick.bytes.get(page.getValue()),
					to.bytes(to.open(POND), is));
		}
	}

	// A page that says it holds more than it takes on the storage.
	private static Value claims(Tick tick, Random random, int length) {
		var some = new byte[64];
		random.nextBytes(some);
		var page = new Value(Value.of(some).content(), length);
		tick.bytes.put(page, some);
		return page;
	}

	// It can come from anybody.
	@Test
	public void bytesThatAreNoWorldAreNone() {
		byte[] whole = new KeptWorld(1, 2, 4, 4, SIDE, tick(1).pages).bytes();
		assertEquals(6, KeptWorld.parse(whole).pages().size());
		for (int length = 0; length < whole.length; ++length) {
			assertNull(KeptWorld.parse(Arrays.copyOf(whole, length)));
		}
		var path = new TreeMap<Long, Value>();
		path.put(0L, new Value("../../databases/x", 1));
		assertNull(KeptWorld.parse(new KeptWorld(0, 0, 4, 4, SIDE, path)
				.bytes()));
		var world = KeptWorld.parse(whole);
		assertTrue(world.isOf(WORLD, SIDE));
		assertFalse(world.isOf(WORLD, 2 * SIDE));
		assertFalse(world.isOf(WORLD.replace("4x4 of", "8x4 of"), SIDE));
		assertFalse(world.isOf(KeptWorld.name("a", ""), SIDE));
	}

	// Without world= the list is what it was: as written by hand.
	@Test
	public void aListWithoutAWorldIsAsBefore() throws IOException {
		var eye = tick(1).values.get(EYE);
		var body = new ByteArrayOutputStream();
		var data = new DataOutputStream(body);
		data.writeInt(1);
		data.writeInt(1);
		data.writeUTF("picture");
		data.writeUTF(EYE);
		data.writeUTF(eye.content());
		data.writeInt(eye.length());
		var file = new ByteArrayOutputStream();
		new DataOutputStream(file).writeUTF(
				ProjectFiles.revision(body.toByteArray()));
		body.writeTo(file);
		assertArrayEquals(file.toByteArray(),
				KeptStore.serialize(Map.of(EYE, eye)));
	}
}
