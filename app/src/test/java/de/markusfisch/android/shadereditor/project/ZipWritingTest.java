package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** An update by a ZIP: whole or not at all, and taken back. */
public class ZipWritingTest {
	private static final String MAIN = """
			#pragma se control min=0 max=1
			const float GLOW = 0.5;
			uniform vec2 resolution;
			void main() {
				gl_FragColor = vec4(GLOW * gl_FragCoord.xy / resolution, 0, 1);
			}
			""";
	private static final String NEWER = MAIN.replace("0.5", "0.25");
	// Changed, in a new folder, gone with its folder, in another case, kept.
	private static final String[] ONE = {"main.frag", MAIN, "sky.png", "\0p",
			"old/gone.glsl", "g\n", "case.glsl", "c\n", "mine.glsl", "m\n",
			"deleted.glsl", "d\n"};
	private static final String[] TWO = {"main.frag", NEWER, "sky.png",
			"\0longer", "new/one.glsl", "n\n", "Case.glsl", "c\n",
			"mine.glsl", "m\n", "deleted.glsl", "d\n"};
	private static final long ROOM = 1L << 40;

	/** The process ends here. */
	private static final class Killed extends Error {
	}

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Runnable stepped = StateFile.stepped;
	private File root;
	private File dir;
	private ProjectStore files;
	private PictureStore store;
	// Steps until the process ends, none for a negative.
	private int left = -1;
	// What the storage refuses to change, or null.
	private String refuses;

	@Before
	public void setUp() throws IOException {
		open(temp.newFolder());
	}

	private void open(File in) {
		root = new File(in, "root");
		dir = new File(in, "updating");
		assertTrue(root.isDirectory() || root.mkdirs());
		files = changing(new DirectoryProjectFiles(root));
		store = new Library(root, new File(in, "app")).store();
		StateFile.stepped = this::step;
	}

	@After
	public void goOn() {
		StateFile.stepped = stepped;
	}

	private void step() {
		if (left == 0) {
			throw new Killed();
		}
		--left;
	}

	// A step is before and after each change.
	private ProjectStore changing(ProjectStore stored) {
		return (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> {
					boolean changes = method.getName().matches("write|delete");
					if (changes && args[0].toString().equals(refuses)) {
						return new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, "no");
					}
					try {
						if (changes) {
							step();
						}
						Object done = method.invoke(stored, args);
						if (changes) {
							step();
						}
						return done;
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}

	@Test
	public void itWritesWhatTheZipBringsAndTakesItBack() throws Exception {
		begin();
		Map<String, String> before = all();
		ZipWriting writing = ready(TWO);
		assertEquals("only its own folder changed", before, all());
		assertNull(writing.write(files, store));
		assertFalse(writing.isHalf());
		assertUpdated();
		assertFalse(new File(root, "One/old").exists());

		assertNull(writing.undo(files, store));
		assertEquals(before, all());
		assertFalse(new File(root, "One/new").exists());
		writing.discard();
		assertFalse(dir.exists());
	}

	@Test
	public void theNextZipGoesFromTheOneWritten() throws Exception {
		begin();
		assertNull(ready(TWO).write(files, store));
		Unzip same = read(TWO);
		ZipRecord now = same.record().find(store, files);
		assertEquals(ZipRecord.Age.SAME, same.record().age(now));
		assertEquals(Set.of("mine.glsl", "deleted.glsl", "only.glsl"),
				ZipUpdate.of(store, files, now, same.record(),
						BuiltinNames.ALL).files().keySet());
	}

	// After every single step, and what goes on may be cut off as well.
	@Test
	public void aProcessThatEndsAnywhereLeavesAllOrNothing()
			throws Exception {
		int whole = 0;
		int nothing = 0;
		for (int steps = 0; ; ++steps) {
			open(temp.newFolder());
			begin();
			Map<String, String> before = all();
			left = steps;
			try {
				ready(TWO).write(files, store);
				left = -1;
				break;
			} catch (Killed e) {
				left = steps % 7;
				resumeKilled();
				left = -1;
				assertNull(ZipWriting.resume(dir, stores()));
			}
			assertFalse(dir.exists());
			if (all().equals(before)) {
				++nothing;
				assertEquals("nothing comes after all", 0, whole);
			} else {
				++whole;
				assertUpdated();
			}
		}
		assertTrue(nothing + ", " + whole, nothing > 10 && whole > 20);
	}

	@Test
	public void anUndoThatIsCutOffAnywhereGoesOn() throws Exception {
		for (int steps = 0; ; ++steps) {
			open(temp.newFolder());
			begin();
			Map<String, String> before = all();
			ZipWriting writing = ready(TWO);
			assertNull(writing.write(files, store));
			Map<String, String> after = all();
			left = steps;
			try {
				writing.undo(files, store);
				left = -1;
				assertEquals(before, all());
				break;
			} catch (Killed e) {
				left = -1;
				assertNull(ZipWriting.resume(dir, stores()));
			}
			Map<String, String> is = all();
			assertTrue("step " + steps, is.equals(before) ||
					is.equals(after));
		}
	}

	private void resumeKilled() {
		try {
			ZipWriting.resume(dir, stores());
		} catch (Killed e) {
			// Another one goes on.
		}
	}

	@Test
	public void aFileTheStorageRefusesPutsAllBack() throws Exception {
		for (String file : new String[]{"main.frag", "sky.png",
				"old/gone.glsl", "new/one.glsl", "case.glsl", "Case.glsl"}) {
			open(temp.newFolder());
			begin();
			Map<String, String> before = all();
			ZipWriting writing = ready(TWO);
			refuses = "One/" + file;
			Said why = writing.write(files, store);
			refuses = null;
			assertEquals(Said.Kind.NOT_WRITTEN, why.kind());
			assertFalse(writing.isHalf());
			assertEquals(file, before, all());
		}
	}

	// As where the disk is full in both directions.
	@Test
	public void whatCannotBePutBackIsAtTheNextStart() throws Exception {
		begin();
		Map<String, String> before = all();
		ZipWriting writing = ready(TWO);
		ProjectStore full = changing(files);
		int[] changes = {0};
		ProjectStore fails = (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> method.getName().matches(
						"write|delete") && ++changes[0] > 3
						? new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, "full")
						: method.invoke(full, args));
		assertEquals(Said.Kind.ALSO, writing.write(fails, store).kind());
		assertTrue(writing.isHalf());
		assertNotEquals(before, all());
		assertNull(ZipWriting.resume(dir, stores()));
		assertEquals(before, all());
	}

	@Test
	public void whatIsTypedAfterTheUpdateIsNotLostByUndo() throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		assertNull(writing.write(files, store));
		for (String file : new String[]{"main.frag", "new/one.glsl"}) {
			String was = Files.readString(file(file).toPath());
			write(file, was + "// typed\n");
			Map<String, String> typed = all();
			assertEquals("One/" + file + " was changed since",
					writing.undo(files, store).english());
			assertEquals(typed, all());
			write(file, was);
		}
		// A file of one's own is none of the update's.
		write("new/own.glsl", "own\n");
		assertNull(writing.undo(files, store));
		assertEquals("own\n", Files.readString(file("new/own.glsl").toPath()));
		assertEquals(MAIN, Files.readString(file("main.frag").toPath()));
	}

	@Test
	public void aValueChosenAfterTheUpdateStaysWithUndo() throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		assertNull(writing.write(files, store));
		choose(NEWER, 0.7);
		assertNull(writing.undo(files, store));
		assertTrue(ChosenValues.held(store, path("One")).contains("\t0.7\t"));
	}

	@Test
	public void withoutRoomNothingIsBegun() throws Exception {
		begin();
		Map<String, String> before = all();
		Unzip zip = read(TWO);
		ZipRecord came = zip.record().find(store, files);
		ZipUpdate update = ZipUpdate.of(store, files, came, zip.record(),
				BuiltinNames.ALL);
		assertEquals(Said.Kind.NEEDS_ROOM, assertThrows(
				LibraryAdding.Refused.class, () -> ZipWriting.of(dir, "key",
						store, files, update, came, zip, 100)).said().kind());
		assertFalse(dir.exists());
		assertEquals(before, all());
	}

	@Test
	public void whatBothChangedIsNotWritten() throws Exception {
		begin();
		write("sky.png", "\0mine");
		Map<String, String> before = all();
		assertEquals(Said.Kind.CHANGED_SINCE, assertThrows(
				LibraryAdding.Refused.class, () -> ready(TWO)).said().kind());
		assertEquals(before, all());
	}

	// Another app wrote, after the sheet was made and before the tap.
	@Test
	public void aFileChangedMeanwhileStaysAndAllIsPutBack()
			throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		write("main.frag", "other\n");
		Map<String, String> before = all();
		assertEquals(Said.Kind.CHANGED_SINCE,
				writing.write(files, store).kind());
		assertEquals(before, all());
	}

	@Test
	public void aFolderDeletedMeanwhileDoesNotComeBack() throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		Library.remove(new File(root, "One"));
		assertNotNull(writing.write(files, store));
		assertFalse(new File(root, "One").exists());

		// Also where the process ended within.
		open(temp.newFolder());
		begin();
		ZipWriting cut = ready(TWO);
		left = 8;
		assertThrows(Killed.class, () -> cut.write(files, store));
		left = -1;
		Library.remove(new File(root, "One"));
		assertNull(ZipWriting.resume(dir, stores()));
		assertFalse(new File(root, "One").exists());
		assertFalse(dir.exists());
	}

	// Of the folders the update empties and of those its Undo does: what is in
	// no list as well, and a folder with nothing in it.
	@Test
	public void aFolderWithAnythingOfTheUsersInItStays() throws Exception {
		for (String own : new String[]{".hidden", "photo.raw", "empty/"}) {
			open(temp.newFolder());
			begin();
			make("old/" + own);
			ZipWriting writing = ready(TWO);
			assertNull(writing.write(files, store));
			assertFalse(file("old/gone.glsl").exists());
			assertTrue(own, file("old/" + own).exists());

			make("new/" + own);
			assertNull(writing.undo(files, store));
			assertTrue(file("old/gone.glsl").exists());
			assertFalse(file("new/one.glsl").exists());
			assertTrue(own, file("old/" + own).exists());
			assertTrue(own, file("new/" + own).exists());
		}
	}

	private void make(String own) throws IOException {
		assertTrue(own.endsWith("/") ? file(own).mkdir()
				: file(own).createNewFile());
	}

	// It deletes a folder with all in it and cannot tell whether it is empty:
	// so the folder stays, also where it is.
	@Test
	public void aProviderIsNeverAskedToDeleteAFolder() throws Exception {
		FakeDocuments documents = new FakeDocuments();
		files = new SafProjectFiles(documents, documents.root.id, true);
		begin();
		assertNull(ready(TWO).write(files, store));
		assertFalse(files.exists(path("One/old/gone.glsl")));
		assertNotNull(files.list(path("One/old")));
		assertEquals(ProjectStore.Refusal.UNSUPPORTED, ((ProjectStore.Refused)
				files.delete(path("One/old"), null)).refusal());
	}

	// A provider writes in place: the process may end within a file.
	@Test
	public void aFileOfAProviderCutInTheMiddleIsWrittenWhole()
			throws Exception {
		boolean[] cuts = {false};
		FakeDocuments documents = new FakeDocuments() {
			@Override
			public void write(String id, byte[] bytes) throws IOException {
				if (cuts[0] && bytes.length == 7) {
					super.write(id, java.util.Arrays.copyOf(bytes, 3));
					throw new Killed();
				}
				super.write(id, bytes);
			}
		};
		files = new SafProjectFiles(documents, documents.root.id, true);
		begin();
		ZipWriting writing = ready(TWO);
		cuts[0] = true;
		assertThrows(Killed.class, () -> writing.write(files, store));
		assertEquals("\0lo", read(files, "sky.png"));
		cuts[0] = false;
		assertNull(ZipWriting.resume(dir, stores()));
		assertEquals("\0longer", read(files, "sky.png"));
		assertEquals(NEWER, read(files, "main.frag"));
	}

	// From the ZIP to the update and back, in a process that has no more.
	@Test
	public void sixtyFourMegabytesPassWith32Free() throws Exception {
		for (int version = 1; version < 3; ++version) {
			try (ZipOutputStream zip = new ZipOutputStream(
					new FileOutputStream(new File(temp.getRoot(),
							version + ".zip")))) {
				zip.setLevel(1);
				zip.putNextEntry(new ZipEntry("main.frag"));
				zip.write(MAIN.getBytes(StandardCharsets.UTF_8));
				zip.putNextEntry(new ZipEntry("sky.png"));
				byte[] part = new byte[1 << 20];
				part[0] = (byte) version;
				for (int j = 0; j < 64; ++j) {
					zip.write(part);
				}
			}
		}
		ProcessBuilder java = new ProcessBuilder(new File(System.getProperty(
				"java.home"), "bin/java").getPath(), "-Xmx40m",
				"-XX:+UseSerialGC", Large.class.getName(),
				temp.getRoot().getPath());
		java.environment().put("CLASSPATH",
				System.getProperty("java.class.path"));
		Process process = java.redirectErrorStream(true).start();
		String said = new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8);
		assertEquals(said, 0, process.waitFor());
		assertEquals("free 32, 2, 1\n", said);
	}

	/** In a process of its own. */
	static final class Large {
		public static void main(String[] args) throws Exception {
			ZipWritingTest test = new ZipWritingTest();
			File folder = new File(args[0]);
			test.open(folder);
			System.gc();
			Runtime runtime = Runtime.getRuntime();
			byte[] taken = new byte[(int) (runtime.maxMemory() -
					runtime.totalMemory() + runtime.freeMemory() -
					(32 << 20))];
			long free = runtime.maxMemory() - runtime.totalMemory() +
					runtime.freeMemory();
			test.unpack(test.read(folder, 1));
			ZipWriting writing = test.ready(test.read(folder, 2));
			String said = "free " + Math.round(free / 1048576.0);
			said += writing.write(test.files, test.store) != null ? "!"
					: ", " + test.first();
			said += writing.undo(test.files, test.store) != null ? "!"
					: ", " + test.first();
			System.out.println(said + (taken.length < 0 ? "!" : ""));
		}
	}

	private int first() throws IOException {
		try (InputStream in = new FileInputStream(file("sky.png"))) {
			return in.read();
		}
	}

	private Unzip read(File folder, int version) throws IOException {
		try (InputStream in = new FileInputStream(new File(folder,
				version + ".zip"))) {
			return read(new File(folder, "staging" + version), in);
		}
	}

	private static Unzip read(File staging, InputStream zip) {
		Unzip unzip = new Unzip(staging);
		assertNull(unzip.read(zip, "One.zip", "Untitled"));
		return unzip;
	}

	private Unzip read(String... contents) throws IOException {
		return read(temp.newFolder(), new ByteArrayInputStream(
				ZipRecordTest.zip(0, contents)));
	}

	// Unpacked, then a file changed, one added, one deleted, one value chosen.
	private void begin() throws IOException {
		unpack(read(ONE));
		put("mine.glsl", "changed\n");
		put("only.glsl", "only\n");
		assertTrue(files.delete(path("One/deleted.glsl"), files.digest(
				path("One/deleted.glsl"))) instanceof ProjectStore.Done);
		choose(MAIN, 0.9);
	}

	private void put(String file, String text) {
		ProjectPath path = path("One/" + file);
		assertTrue(files.write(path, text.getBytes(StandardCharsets.UTF_8),
				files.digest(path)) instanceof ProjectStore.Done);
	}

	private void unpack(Unzip unzip) {
		unzip.recordIn(store);
		Unzip.Writing writing = unzip.into(files, null, List.of(),
				() -> null, null, new Unzip.Unfinished(new File(
						root.getParentFile(), "notes"), "key"));
		Unzip.Result result = null;
		while (result == null && !writing.isFailed()) {
			result = writing.step();
		}
		assertNotNull(result);
		assertEquals(path("One"), result.folder());
	}

	private ZipWriting ready(String... contents) throws Exception {
		return ready(read(contents));
	}

	private ZipWriting ready(Unzip unzip) throws Exception {
		ZipRecord came = unzip.record().find(store, files);
		assertNotNull(came);
		return ZipWriting.of(dir, "key", store, files, ZipUpdate.of(store,
				files, came, unzip.record(), BuiltinNames.ALL), came, unzip,
				ROOM);
	}

	private ZipWriting.Stores stores() {
		return new ZipWriting.Stores() {
			@Override
			public ProjectStore files(String key) {
				return key.equals("key") ? files : null;
			}

			@Override
			public PictureStore store(String key) {
				return key.equals("key") ? store : null;
			}
		};
	}

	private void assertUpdated() throws IOException {
		Map<String, String> is = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(new File(root, "One").toPath())) {
			for (Path path : paths.filter(Files::isRegularFile)
					.collect(Collectors.toList())) {
				is.put(new File(root, "One").toPath().relativize(path)
						.toString(), Files.readString(path));
			}
		}
		assertEquals(new TreeMap<>(Map.of("main.frag", NEWER, "sky.png",
				"\0longer", "new/one.glsl", "n\n", "Case.glsl", "c\n",
				"mine.glsl", "changed\n", "only.glsl", "only\n")), is);
		assertArrayEquals(new double[]{0.9}, ChosenValues.take(store,
				path("One/main.frag"), controls(NEWER), true, Set.of())
				.values().iterator().next(), 0);
		assertEquals(ZipRecord.Age.SAME, read(TWO).record().age(
				read(TWO).record().find(store, files)));
	}

	private void choose(String text, double value) {
		Control control = controls(text).get(0);
		assertNull(ChosenValues.keep(store, path("One/main.frag"),
				List.of(control), Map.of(control.key(),
						new double[]{value})));
	}

	private static List<Control> controls(String text) {
		return Preparation.prepare(path -> path.equals(path("One/main.frag"))
				? new ProjectFiles.Content(text.getBytes(
						StandardCharsets.UTF_8), "r") : null,
				path("One/main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).plan().controls();
	}

	private static String read(ProjectStore files, String file) {
		return new String(((ProjectFiles.Content) files.read(
				path("One/" + file))).bytes(), StandardCharsets.UTF_8);
	}

	private File file(String name) {
		return new File(root, "One/" + name);
	}

	private void write(String name, String text) throws IOException {
		Files.writeString(file(name).toPath(), text);
	}

	// Every file of the folder and of what is kept beside it.
	private Map<String, String> all() throws IOException {
		Map<String, String> all = new TreeMap<>();
		for (File folder : new File[]{root, store.folder()}) {
			try (Stream<Path> paths = Files.walk(folder.toPath())) {
				for (Path path : paths.filter(Files::isRegularFile)
						.filter(path -> !path.toString().endsWith(".tmp"))
						.collect(Collectors.toList())) {
					all.put(path.toString(), new String(Files.readAllBytes(
							path), StandardCharsets.ISO_8859_1));
				}
			}
		}
		return all;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.of(path);
	}
}
