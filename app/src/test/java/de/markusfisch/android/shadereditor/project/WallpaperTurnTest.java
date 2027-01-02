package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Values turned over the wallpaper make a new copy of the installed one.
public class WallpaperTurnTest {
	private static final ProjectPath ENTRY = ProjectPath.of("Pond/main.frag");
	private static final ProjectPath PART = ProjectPath.of("Pond/part.glsl");
	private static final String KEPT = "Pond/main.frag\nc 4x2 RGBA8";
	private static final Control.Key SIZE = new Control.Key(ENTRY, "SIZE");
	private static final Control.Key GLOW = new Control.Key(PART, "GLOW");
	private static final Control.Key SPEED = new Control.Key(ENTRY,
			Control.TIME);
	private static final String MAIN = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes\n" +
			"precision mediump float;\r\n" +
			"#pragma se input self frame=previous\n" +
			"uniform sampler2D self;\n" +
			"#pragma se control min=0 max=2\n" +
			"uniform float time;\n" +
			"#pragma se control min=0 max=1\n" +
			"const float SIZE = 0.5; // mine\n" +
			"#include \"part.glsl\"\n" +
			"void main() {\n" +
			"gl_FragColor = texture2D(self, vec2(SIZE * GLOW * time));\n" +
			"}\n";
	private static final String GLOWS =
			"#pragma se control choices=\"Low, High\"\n" +
					"const int GLOW_ = 0;\n" +
					"#pragma se control min=0 max=9\n" +
					"const float GLOW = 3.0;\n";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private File files;
	private File root;
	private WallpaperSnapshots snapshots;

	@Before
	public void set() throws IOException {
		files = folder.newFolder();
		root = folder.newFolder();
		snapshots = new WallpaperSnapshots(root);
		assertTrue(new File(files, "Pond").mkdir());
		write("Pond/main.frag", MAIN);
		write("Pond/part.glsl", GLOWS);
		var store = Previews.store(folder.newFolder());
		var kept = new KeptStore(store.folder(), store);
		var values = new LinkedHashMap<String, KeptStore.Value>();
		values.put(KEPT, KeptStore.Value.of(state()));
		kept.write(kept.open(ENTRY), values, value -> state());
		var preparation = prepare(new DirectoryProjectFiles(files));
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		assertNull(snapshots.install(preparation, ENTRY, .5f, 30, ENTRY,
				"Library", OwnNumbers.turned(preparation,
						Map.of(SPEED, Control.Value.of(1.5)), 1f),
				(to, entry) -> kept.copyRunning(kept.open(entry), to,
						to.open(entry), file -> file)));
	}

	@Test
	public void onlyTheNumbersChange() throws IOException {
		var before = snapshots.current();

		assertNull(turn(Map.of(SIZE, Control.Value.of(.25),
				GLOW, Control.Value.of(7))));

		var now = snapshots.current();
		assertFalse(before.folder().equals(now.folder()));
		assertEquals(MAIN.replace("0.5;", "0.25;"), text(now, ENTRY));
		assertEquals(GLOWS.replace("3.0", "7.0"), text(now, PART));
		assertEquals(before.entry(), now.entry());
		assertEquals(before.origin(), now.origin());
		assertEquals("Library", now.source());
		assertEquals(.5f, now.quality(), 0f);
		assertEquals(30, now.frameRateLimit());
		assertEquals(1.5f, now.speed(), 0f);
		var store = now.kept();
		var shader = store.open(ENTRY);
		assertArrayEquals(state(), store.bytes(shader,
				store.read(shader).values().get(KEPT)));
		// The one before is still there for who reads it.
		assertEquals(MAIN, text(before, ENTRY));
		// The files it was set from are nobody's to change here.
		assertEquals(MAIN, new String(Files.readAllBytes(
				new File(files, "Pond/main.frag").toPath()),
				StandardCharsets.UTF_8));
	}

	@Test
	public void theSpeedIsBesideTheFiles() {
		assertNull(turn(Map.of(SPEED, Control.Value.of(.5))));
		assertEquals(.5f, snapshots.current().speed(), 0f);
		assertNull(turn(Map.of(SPEED, Control.Value.of(1))));
		assertEquals(1f, snapshots.current().speed(), 0f);
	}

	@Test
	public void turnedAgainItIsStillNoDifferenceToWhatWasSet()
			throws IOException {
		assertNull(turn(Map.of(SIZE, Control.Value.of(.25))));
		assertNull(turn(Map.of(GLOW, Control.Value.of(7))));
		assertNull(turn(Map.of(SIZE, Control.Value.of(.75))));
		assertEquals(GLOWS.replace("3.0", "7.0"),
				text(snapshots.current(), PART));
		assertFalse(differs(ENTRY, PART));

		write("Pond/part.glsl", GLOWS + "// typed\n");
		assertFalse(differs(ENTRY));
		assertTrue(differs(PART));
	}

	@Test
	public void whatIsNoLongerInstalledGoes() {
		for (double size : new double[]{.1, .2, .3}) {
			assertNull(turn(Map.of(SIZE, Control.Value.of(size))));
		}
		var names = root.list((dir, name) -> name.matches("[0-9].*"));
		Arrays.sort(names);
		assertEquals(List.of("3", "3.kept", "3.set", "4", "4.kept", "4.set"),
				Arrays.asList(names));
	}

	// Set in the app while the panel was open.
	@Test
	public void anotherSetMeanwhileStays() {
		var opened = snapshots.current();
		assertNull(turn(Map.of(SIZE, Control.Value.of(.25))));
		var other = snapshots.current();
		assertNotNull(snapshots.turn(opened,
				Map.of(SIZE, Control.Value.of(.75)), BuiltinNames.ALL));
		assertEquals(other, snapshots.current());
	}

	// Set takes the window of a world however little is free.
	@Test
	public void aWorldIsTurnedWithLittleRoom() throws IOException {
		var store = Previews.store(folder.newFolder());
		var kept = new KeptStore(store.folder(), store);
		var values = new LinkedHashMap<String, KeptStore.Value>();
		var bytes = new LinkedHashMap<KeptStore.Value, byte[]>();
		Worlds.put(values, bytes, ENTRY.toString(), 2, 16);
		kept.write(kept.open(ENTRY), values, bytes::get);
		root = folder.newFolder();
		// 500 MB free.
		snapshots = new WallpaperSnapshots(root,
				(place, need) -> 500L << 20 < need);
		assertNull(snapshots.install(prepare(new DirectoryProjectFiles(
				files)), ENTRY, 1f, 0, ENTRY, null, OwnNumbers.NONE,
				(to, entry) -> kept.copyRunning(kept.open(entry), to,
						to.open(entry), file -> file, true)));
		var before = kept(snapshots.current());
		assertFalse(before.isEmpty());

		assertNull(turn(Map.of(SIZE, Control.Value.of(.25))));
		assertEquals("2", snapshots.current().folder().getName());
		assertEquals(before, kept(snapshots.current()));
	}

	private static Map<String, KeptStore.Value> kept(
			WallpaperSnapshots.Snapshot snapshot) throws IOException {
		var store = snapshot.kept();
		return store.read(store.open(ENTRY)).values();
	}

	@Test
	public void theSameChosenInTheAppIsNoDifference() {
		assertNull(turn(Map.of(SIZE, Control.Value.of(.25))));
		assertFalse(differs(Map.of(SIZE, Control.Value.of(.25))));
		assertTrue(differs(Map.of(SIZE, Control.Value.of(.75))));
	}

	// A process ended while it took a copy away.
	@Test
	public void whatWasLeftOfACopyIsNotTakenForANewOne() {
		assertTrue(new File(root, "2.set/Pond").mkdirs());
		assertTrue(new File(root, "3.kept").mkdirs());
		assertNull(turn(Map.of(SIZE, Control.Value.of(.25))));
		assertFalse(differs(ENTRY, PART));
		var names = root.list((dir, name) -> name.matches("[0-9].*"));
		Arrays.sort(names);
		assertEquals(List.of("1", "1.kept", "4", "4.kept", "4.set"),
				Arrays.asList(names));
	}

	private boolean differs(Map<Control.Key, Control.Value> chosen) {
		var preparation = prepare(new DirectoryProjectFiles(files));
		return snapshots.differs(preparation, Set.of(ENTRY, PART), ENTRY,
				(read, entry) -> OwnNumbers.turned(preparation, chosen, 1f))
				.reads();
	}

	private Said turn(Map<Control.Key, Control.Value> values) {
		return snapshots.turn(snapshots.current(), values, BuiltinNames.ALL);
	}

	private boolean differs(ProjectPath... paths) {
		return snapshots.differs(prepare(new DirectoryProjectFiles(files)),
				Set.of(paths), ENTRY, (read, entry) -> OwnNumbers.NONE)
				.reads();
	}

	private static Preparation prepare(ProjectFiles files) {
		return Preparation.prepare(files, ENTRY, ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	private static byte[] state() {
		var bytes = new byte[32];
		Arrays.fill(bytes, (byte) 7);
		return bytes;
	}

	private void write(String path, String text) throws IOException {
		Files.write(new File(files, path).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private static String text(WallpaperSnapshots.Snapshot snapshot,
			ProjectPath path) throws IOException {
		return new String(Files.readAllBytes(new File(snapshot.folder(),
				path.toString()).toPath()), StandardCharsets.UTF_8);
	}
}
