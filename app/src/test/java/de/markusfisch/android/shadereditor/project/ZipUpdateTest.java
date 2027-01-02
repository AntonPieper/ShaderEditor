package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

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

import de.markusfisch.android.shadereditor.project.LibraryUpdate.State;

/**
 * What a newer ZIP would do to the folder of an earlier one: told for each
 * file, with what was chosen for the controls, and nothing is written.
 */
public class ZipUpdateTest {
	private static final String MAIN = """
			#pragma se control min=0 max=1
			const float GLOW = 0.5;
			#pragma se control min=0 max=1
			const float HAZE = 0.5;
			uniform vec2 resolution;
			void main() {
				vec2 at = gl_FragCoord.xy / resolution;
				float sum = GLOW * at.x + HAZE * at.y;
				gl_FragColor = vec4(vec3(sum), 1.0);
			}
			""";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File root;
	private ProjectStore files;
	private PictureStore store;

	@Before
	public void setUp() throws IOException {
		root = temp.newFolder("root");
		files = new DirectoryProjectFiles(root);
		store = new Library(root, temp.newFolder("app")).store();
	}

	@Test
	public void eachFileIsTakenFromTheSideThatChangedIt() throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n", "b.glsl", "b\n",
				"c.glsl", "1\n2\n3\n4\n5\n", "gone.glsl", "g\n",
				"same.glsl", "s\n");
		write("b.glsl", "mine\n");
		write("c.glsl", "mine\n2\n3\n4\n5\n");
		ZipUpdate update = update("main.frag", MAIN, "a.glsl", "theirs\n",
				"b.glsl", "b\n", "c.glsl", "1\n2\n3\n4\ntheirs\n",
				"new.glsl", "n\n", "same.glsl", "s\n");
		assertEquals(Map.of("a.glsl", State.CHANGES, "b.glsl", State.KEPT,
				"c.glsl", State.MERGED, "gone.glsl", State.GOES,
				"new.glsl", State.NEW), update.files());
		assertEquals("theirs\n", text(update, "a.glsl"));
		assertEquals("mine\n", text(update, "b.glsl"));
		assertEquals("mine\n2\n3\n4\ntheirs\n", text(update, "c.glsl"));
		assertTrue(update.merged().clashes().isEmpty());
		assertTrue(update.merged().lost().isEmpty());
	}

	@Test
	public void theSamePlaceIsForTheUserToDecide() throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n");
		write("a.glsl", "mine\n");
		ZipUpdate update = update("main.frag", MAIN, "a.glsl", "theirs\n");
		assertEquals(Map.of("a.glsl", State.MERGED), update.files());
		HalfUpdate.Clash clash = update.merged().clashes().get(0);
		assertEquals(1, clash.open());
		assertTrue(clash.isText());
		assertEquals("mine\n", new String(clash.yours(),
				StandardCharsets.UTF_8));
	}

	@Test
	public void theSameZipChangesNothing() throws Exception {
		unpack("main.frag", MAIN, "sky.png", "\0p");
		assertEquals(Map.of(), update("main.frag", MAIN, "sky.png", "\0p")
				.files());
		// Nor do line ends that another app wrote.
		write("main.frag", MAIN.replace("\n", "\r\n"));
		assertEquals(Map.of(), update("main.frag", MAIN, "sky.png", "\0p")
				.files());
	}

	@Test
	public void whatOnlyThePhoneHasStays() throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n");
		write("mine.glsl", "m\n");
		write("sub/photo.jpg", "\0j");
		ZipUpdate update = update("main.frag", MAIN, "a.glsl", "theirs\n");
		assertEquals(Map.of("a.glsl", State.CHANGES, "mine.glsl", State.KEPT,
				"sub/photo.jpg", State.KEPT), update.files());
		assertTrue(ZipUpdate.isWhole(update.merged().files().get(
				"mine.glsl")));
		// Made by both: one's own is not written over unasked.
		write("new.glsl", "mine\n");
		update = update("main.frag", MAIN, "a.glsl", "a\n", "new.glsl",
				"theirs\n");
		assertEquals(State.MERGED, update.files().get("new.glsl"));
		assertEquals("new.glsl", update.merged().clashes().get(0).file());
	}

	@Test
	public void whatTheUserDeletedStaysSoUnlessItWasChanged()
			throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n", "b.glsl", "b\n");
		assertTrue(file("a.glsl").delete());
		assertTrue(file("b.glsl").delete());
		ZipUpdate update = update("main.frag", MAIN, "a.glsl", "a\n",
				"b.glsl", "theirs\n");
		assertEquals(Map.of("a.glsl", State.KEPT, "b.glsl", State.NEW),
				update.files());
		assertNull(update.merged().files().get("a.glsl"));
	}

	// Not every storage has room for both names.
	@Test
	public void aNameInAnotherCaseIsNotPutBesideTheOld() throws Exception {
		unpack("main.frag", MAIN, "sky.glsl", "s\n");
		ZipUpdate update = update("main.frag", MAIN, "Sky.glsl", "s\n");
		assertEquals(Map.of("sky.glsl", State.GOES, "Sky.glsl", State.NEW),
				update.files());
		// What the user changed in the old one goes, and is told.
		write("sky.glsl", "mine\n");
		assertEquals(Set.of("sky.glsl"), update("main.frag", MAIN,
				"Sky.glsl", "s\n").merged().lost());
	}

	// Else what the user changed in it would go: the ZIP gets a folder of
	// its own.
	@Test
	public void aFileTheUserRenamedByCaseIsRefused() throws Exception {
		unpack("main.frag", MAIN, "sky.glsl", "s\n");
		assertTrue(file("sky.glsl").renameTo(file("Sky.glsl")));
		write("Sky.glsl", "mine\n");
		assertEquals(Said.Kind.NAME_TAKEN_ALIKE, assertThrows(
				LibraryAdding.Refused.class, () -> update("main.frag", MAIN,
						"sky.glsl", "s\n")).said().kind());
		// The ZIP has that name too by now: both mean the same file.
		assertEquals(State.MERGED, update("main.frag", MAIN, "Sky.glsl",
				"theirs\n").files().get("Sky.glsl"));
	}

	// Unlike in a library, where it is taken for no change.
	@Test
	public void aFileTheUserEmptiedIsTheirChange() throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n", "b.glsl", "b\n",
				"c.glsl", "");
		write("a.glsl", "");
		write("b.glsl", "");
		ZipUpdate update = update("main.frag", MAIN, "a.glsl", "a\n",
				"b.glsl", "theirs\n", "c.glsl", "c\n");
		assertEquals(Map.of("a.glsl", State.KEPT, "b.glsl", State.MERGED,
				"c.glsl", State.CHANGES), update.files());
		assertEquals("b.glsl", update.merged().clashes().get(0).file());
	}

	@Test
	public void otherLineEndsAreNoChangeAndOtherEncodingsAre()
			throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\nb\n", "b.glsl", "a\n");
		write("a.glsl", "\ufeffa\r\nmine\r\n");
		Files.write(file("b.glsl").toPath(), "\u00e4\n".getBytes(
				StandardCharsets.ISO_8859_1));
		assertEquals(Map.of("a.glsl", State.KEPT, "b.glsl", State.MERGED),
				update("main.frag", MAIN, "a.glsl", "a\nb\n", "b.glsl",
						"2\n").files());
	}

	// What is in it counts, not its size and time.
	@Test
	public void aChangeOfTheSameLengthAndTimeIsSeen() throws Exception {
		unpack("main.frag", MAIN, "a.png", "\0a", "b.glsl", "a\n");
		for (String[] one : new String[][]{{"a.png", "\0m"},
				{"b.glsl", "m\n"}}) {
			long time = file(one[0]).lastModified();
			write(one[0], one[1]);
			assertTrue(file(one[0]).setLastModified(time));
		}
		assertEquals(Map.of("a.png", State.KEPT, "b.glsl", State.MERGED),
				update("main.frag", MAIN, "a.png", "\0a", "b.glsl", "b\n")
						.files());
	}

	@Test
	public void aPictureIsTakenWhole() throws Exception {
		unpack("main.frag", MAIN, "a.png", "\0a", "b.png", "\0b", "c.png",
				"\0c", "d.png", "\0d");
		write("b.png", "\0mine");
		write("c.png", "\0mine");
		ZipUpdate update = update("main.frag", MAIN, "a.png", "\0theirs",
				"b.png", "\0b", "c.png", "\0theirs", "d.png", "\0d");
		assertEquals(Map.of("a.png", State.CHANGES, "b.png", State.KEPT,
				"c.png", State.MERGED), update.files());
		assertEquals(List.of("c.png"), update.merged().clashes().stream()
				.map(HalfUpdate.Clash::file).collect(Collectors.toList()));
		assertTrue(!update.merged().clashes().get(0).isText());
		// A text that became a picture is no text to merge.
		write("main.frag", "\0mine");
		assertEquals(State.KEPT, update("main.frag", MAIN, "a.png", "\0a",
				"b.png", "\0b", "c.png", "\0c", "d.png", "\0d").files()
				.get("main.frag"));
	}

	@Test
	public void aChosenValueStaysAgainstTheAuthorsNewNumber()
			throws Exception {
		unpack("main.frag", MAIN);
		choose(MAIN, "GLOW", 0.9);
		String theirs = MAIN.replace("GLOW = 0.5", "GLOW = 0.25");
		ZipUpdate update = update("main.frag", theirs);
		assertEquals(Map.of("GLOW", 0.9), values(update));

		// Once it is written, as the next step does, it is what shows.
		write("main.frag", theirs);
		assertNull(ChosenValues.keep(store, path("One/main.frag"),
				controls(theirs), update.values().get(
						path("One/main.frag"))));
		assertEquals(Control.Value.of(0.9), ChosenValues.take(store,
				path("One/main.frag"), controls(theirs), true, Set.of())
				.get(key("GLOW")));
	}

	@Test
	public void aNumberTypedByTheUserEndsTheValue() throws Exception {
		unpack("main.frag", MAIN);
		choose(MAIN, "GLOW", 0.9);
		choose(MAIN, "HAZE", 0.1);
		write("main.frag", MAIN.replace("GLOW = 0.5", "GLOW = 0.75"));
		assertEquals(Map.of("HAZE", 0.1), values(update("main.frag",
				MAIN.replace("HAZE = 0.5", "HAZE = 0.25"))));
	}

	@Test
	public void aValueFitsTheNewRangeAndGoesWithItsConstant()
			throws Exception {
		unpack("main.frag", MAIN);
		choose(MAIN, "GLOW", 0.9);
		assertEquals(Map.of("GLOW", 0.6), values(update("main.frag",
				MAIN.replaceFirst("max=1", "max=0.6"))));
		assertEquals(Map.of(), values(update("main.frag",
				MAIN.replace("GLOW", "SHINE"))));
	}

	@Test
	public void nothingIsWritten() throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n");
		choose(MAIN, "GLOW", 0.9);
		write("a.glsl", "mine\n");
		Map<String, String> before = all();
		update("main.frag", MAIN.replace("0.5", "0.25"), "a.glsl",
				"theirs\n", "new.glsl", "n");
		assertEquals(before, all());
	}

	// Else its files would look as if the user had deleted them.
	@Test
	public void aFolderThatCannotBeReadIsRefused() throws Exception {
		unpack("main.frag", MAIN, "lib/a.glsl", "a\n", "sky.png", "\0p");
		for (String name : new String[]{"lib", "sky.png"}) {
			assertTrue(file(name).setReadable(false));
			try {
				assertEquals("Could not read One/" + name, assertThrows(
						LibraryAdding.Refused.class, () -> update("main.frag",
								MAIN, "lib/a.glsl", "a\n", "sky.png", "\0p"))
						.said().english());
			} finally {
				assertTrue(file(name).setReadable(true));
			}
		}
	}

	// A provider's file is not held whole either.
	@Test
	public void aPictureOfAProviderIsReadAsAStream() throws IOException {
		FakeDocuments documents = new FakeDocuments() {
			@Override
			public byte[] read(String id, long limit) {
				throw new AssertionError("read whole");
			}

			@Override
			public String revision(String id) {
				return "sha256:streamed";
			}
		};
		documents.put("One/sky.png", "p");
		ProjectStore provider = new SafProjectFiles(documents,
				documents.root.id, true);
		assertEquals("sha256:streamed", WaitingUpdates.in(provider, null)
				.digest(path("One/sky.png")));
		assertNull(provider.digest(path("One")));
		assertNull(provider.digest(path("One/none.png")));
	}

	@Test
	public void eachFileOfAProviderIsOpenedOnce() throws Exception {
		int[] opened = {0};
		FakeDocuments documents = new FakeDocuments() {
			@Override
			public byte[] read(String id, long limit) throws IOException {
				++opened[0];
				return super.read(id, limit);
			}

			@Override
			public String revision(String id) throws IOException {
				return ProjectFiles.revision(read(id, Long.MAX_VALUE));
			}
		};
		String[] contents = new String[42];
		for (int i = 0; i < contents.length; i += 2) {
			contents[i] = i == 0 ? "main.frag" : "p" + i + ".png";
			contents[i + 1] = i == 0 ? MAIN : "\0p" + i;
			documents.put("One/" + contents[i], contents[i + 1]);
		}
		ZipRecord zip = read(contents).record();
		assertEquals(Map.of(), ZipUpdate.of(store, new SafProjectFiles(
				documents, documents.root.id, true), zip.in(path("One")), zip,
				BuiltinNames.ALL).files());
		assertEquals(21, opened[0]);
	}

	@Test
	public void aFolderThatCannotBeListedIsRefused() throws Exception {
		ZipRecord zip = read("main.frag", MAIN).record();
		assertEquals("Could not read One", assertThrows(
				LibraryAdding.Refused.class, () -> ZipUpdate.of(store, files,
						zip.in(path("One")), zip, BuiltinNames.ALL))
				.said().english());
	}

	// From the ZIP to the plan, in a process that has no more.
	@Test
	public void sixtyFourMegabytesPassWith32Free() throws Exception {
		for (int version = 1; version < 3; ++version) {
			try (ZipOutputStream zip = new ZipOutputStream(
					new FileOutputStream(new File(temp.getRoot(),
							version + ".zip")))) {
				zip.setLevel(1);
				zip.putNextEntry(new ZipEntry("main.frag"));
				zip.write(MAIN.getBytes(StandardCharsets.UTF_8));
				for (int i = 0; i < 4; ++i) {
					zip.putNextEntry(new ZipEntry(i + ".png"));
					// The last one is another in the second.
					byte[] part = new byte[1 << 20];
					part[0] = (byte) (i == 3 ? version : 0);
					for (int j = 0; j < 16; ++j) {
						zip.write(part);
					}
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
		assertEquals("free 32, {3.png=CHANGES}\n", said);
	}

	/** In a process of its own. */
	static final class Large {
		public static void main(String[] args) throws Exception {
			ZipUpdateTest test = new ZipUpdateTest();
			File folder = new File(args[0]);
			test.root = new File(folder, "root");
			test.files = new DirectoryProjectFiles(test.root);
			test.store = new Library(test.root, new File(folder, "app"))
					.store();
			// All but 32 MB are taken.
			System.gc();
			Runtime runtime = Runtime.getRuntime();
			byte[] taken = new byte[(int) (runtime.maxMemory() -
					runtime.totalMemory() + runtime.freeMemory() -
					(32 << 20))];
			long free = runtime.maxMemory() - runtime.totalMemory() +
					runtime.freeMemory();
			test.write(test.read(folder, 1));
			String files = String.valueOf(test.of(test.read(folder, 2))
					.files());
			System.out.println("free " + Math.round(free / 1048576.0) +
					", " + files + (taken.length < 0 ? "!" : ""));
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

	private void unpack(String... contents) throws IOException {
		write(read(contents));
	}

	private void write(Unzip unzip) {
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

	private ZipUpdate update(String... contents) throws Exception {
		return of(read(contents));
	}

	private ZipUpdate of(Unzip unzip) throws Exception {
		ZipRecord came = unzip.record().find(store, files);
		assertNotNull(came);
		return ZipUpdate.of(store, files, came, unzip.record(),
				BuiltinNames.ALL);
	}

	private static String text(ZipUpdate update, String file) {
		return new String(update.merged().files().get(file),
				StandardCharsets.UTF_8);
	}

	private File file(String name) {
		return new File(root, "One/" + name);
	}

	private void write(String name, String text) throws IOException {
		file(name).getParentFile().mkdirs();
		Files.write(file(name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private void choose(String text, String constant, double value) {
		for (Control control : controls(text)) {
			if (control.constant().equals(constant)) {
				assertNull(ChosenValues.keep(store, path("One/main.frag"),
						List.of(control), Map.of(control.key(),
								Control.Value.of(value))));
			}
		}
	}

	private static List<Control> controls(String text) {
		return Preparation.prepare(path -> path.equals(path("One/main.frag"))
				? new ProjectFiles.Content(text.getBytes(
						StandardCharsets.UTF_8), "r") : null,
				path("One/main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).plan().controls();
	}

	private static Control.Key key(String constant) {
		return new Control.Key(path("One/main.frag"), constant);
	}

	private static Map<String, Double> values(ZipUpdate update) {
		Map<String, Double> values = new TreeMap<>();
		for (Map.Entry<Control.Key, Control.Value> value : update.values().get(
				path("One/main.frag")).entrySet()) {
			values.put(value.getKey().constant(), value.getValue().number());
		}
		return values;
	}

	// Every file here but those that are read from.
	private Map<String, String> all() throws IOException {
		Map<String, String> all = new TreeMap<>();
		for (File folder : new File[]{root, store.folder()}) {
			try (Stream<Path> paths = Files.walk(folder.toPath())) {
				for (Path path : paths.filter(Files::isRegularFile)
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
