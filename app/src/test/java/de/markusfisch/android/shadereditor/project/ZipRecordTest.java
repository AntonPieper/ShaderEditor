package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A ZIP of a shader that is here already is known by what was kept of the
 * one its folder came from (FILES 5.1c), wherever that folder went since.
 */
public class ZipRecordTest {
	private static final long MONDAY = 1_798_000_000_000L;
	private static final long TUESDAY = MONDAY + 86_400_000L;
	private static final String MAIN = """
			precision highp float;
			uniform vec2 resolution;
			const float SPEED = 0.5;
			void main() {
				gl_FragColor = vec4(gl_FragCoord.xy / resolution, SPEED, 1.0);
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
	public void aZipIsTheSameNewerOrOlder() throws IOException {
		unpack(one(TUESDAY, MAIN), "One.zip", null);
		assertFound("One", ZipRecord.Age.SAME, one(TUESDAY, MAIN));
		// What is in it counts, not when it was packed.
		assertFound("One", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		assertFound("One", ZipRecord.Age.NEWER,
				one(TUESDAY + 60_000, changed()));
		assertFound("One", ZipRecord.Age.OLDER, one(MONDAY, changed()));
		// With nothing that says it is older it is taken as newer.
		assertFound("One", ZipRecord.Age.NEWER, one(TUESDAY, changed()));
	}

	@Test
	public void itFollowsARenameAMoveAndADeletionWithItsUndo()
			throws IOException {
		assertTrue(new File(root, "Mine").mkdir());
		unpack(one(MONDAY, MAIN), "One.zip", "Mine");
		assertFound("Mine/One", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		move("Mine/One", "Mine/Sky");
		assertFound("Mine/Sky", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		move("Mine/Sky", "Sky");
		assertFound("Sky", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		// The folder it is in.
		assertTrue(new File(root, "Yours").mkdir());
		move("Sky", "Yours/Sky");
		move("Yours", "Ours");
		assertFound("Ours/Sky", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		// A file within is none of its business.
		move("Ours/Sky/main.frag", "Ours/Sky/other.frag");
		assertFound("Ours/Sky", ZipRecord.Age.SAME, one(MONDAY, MAIN));

		Journal.Move aside = Asides.of(path("Ours/Sky"));
		move("Ours/Sky", aside.to().toString());
		assertNone(one(MONDAY, MAIN));
		move(aside.to().toString(), "Ours/Sky");
		assertFound("Ours/Sky", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		Library.remove(new File(root, "Ours/Sky"));
		store.kept().follow(new Journal.Move(path("Ours/Sky"), null));
		assertNone(one(MONDAY, MAIN));
		assertEquals(0, records().length);
	}

	// As after a full disk, and after a process that ended in it.
	@Test
	public void oneThatCouldNotFollowIsFoundAndFollowsLater()
			throws IOException {
		unpack(one(MONDAY, MAIN), "One.zip", null);
		File kept = new File(store.folder(), "unzipped");
		assertTrue(kept.setWritable(false));
		try {
			move("One", "Sky");
			assertFalse(store.follow());
			assertFound("Sky", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		} finally {
			assertTrue(kept.setWritable(true));
		}
		byte[] before = Files.readAllBytes(records()[0].toPath());
		String name = records()[0].getName();
		assertTrue(store.follow());
		// The new one was written, the old one not yet removed.
		Files.write(new File(kept, name).toPath(), before);
		assertTrue(ZipRecord.follower(store.folder()).follow(
				new Journal.Move(path("One"), path("Sky"))));
		assertEquals(1, records().length);
		assertFound("Sky", ZipRecord.Age.SAME, one(MONDAY, MAIN));
	}

	@Test
	public void aTornOneCountsAsNoneAndHoldsUpNoOther() throws IOException {
		unpack(one(MONDAY, MAIN), "One.zip", null);
		File record = records()[0];
		byte[] whole = Files.readAllBytes(record.toPath());
		for (int length = 0; length < whole.length; ++length) {
			Files.write(record.toPath(), Arrays.copyOf(whole, length));
			assertNone(one(MONDAY, MAIN));
		}
		assertTrue(ZipRecord.follower(store.folder()).follow(
				new Journal.Move(path("One"), path("Sky"))));
		// One that was still being written is none either.
		Files.write(new File(record.getPath() + ".tmp").toPath(), whole);
		assertNone(one(MONDAY, MAIN));
		Files.write(record.toPath(), whole);
		assertFound("One", ZipRecord.Age.SAME, one(MONDAY, MAIN));
	}

	@Test
	public void anEmptiedFolderIsNone() throws IOException {
		unpack(one(MONDAY, MAIN), "One.zip", null);
		assertTrue(new File(root, "One/main.frag").delete());
		assertFound("One", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		assertTrue(new File(root, "One/lib/a.glsl").delete());
		assertTrue(new File(root, "One/sky.png").delete());
		assertNone(one(MONDAY, MAIN));
		Files.write(new File(root, "One/mine.frag").toPath(), new byte[]{'a'});
		assertNone(one(MONDAY, MAIN));
	}

	@Test
	public void ofSeveralFoldersTheNearestIsFound() throws IOException {
		assertEquals("One", unpack(one(MONDAY, MAIN), "One.zip", null));
		assertEquals("One 2", unpack(one(TUESDAY, changed()), "One.zip",
				null));
		assertFound("One", ZipRecord.Age.SAME, one(MONDAY, MAIN));
		assertFound("One 2", ZipRecord.Age.NEWER, one(TUESDAY + 60_000,
				changed() + "// third\n"));
		// Of two of one ZIP the one unpacked last.
		for (long first : new long[]{1, 3}) {
			int i = 0;
			for (String folder : new String[]{"One", "One 2"}) {
				ZipRecord zip = record(one(MONDAY, MAIN), "One.zip");
				new ZipRecord(path(folder), zip.zip(), zip.newest(),
						i++ == 0 ? first : 2, zip.files(), zip.texts(), List.of())
						.keepAs(ZipRecord.file(store.folder(),
								path(folder)));
			}
			assertFound(first == 1 ? "One 2" : "One", ZipRecord.Age.SAME,
					one(MONDAY, MAIN));
		}
	}

	@Test
	public void theNameIsTheSameInAnotherCaseAndSavedAgain()
			throws IOException {
		unpack(one(MONDAY, MAIN), "One.zip", null);
		for (String name : new String[]{"ONE.ZIP", "one.zip", "One (1).zip",
				"One (12).zip", "One"}) {
			assertNotNull(name, record(one(TUESDAY, changed()), name)
					.find(store, files));
		}
		for (String name : new String[]{"Two.zip", "One 2.zip", "One(1).zip",
				"One.zip.zip", "", null}) {
			assertNull(name, record(one(TUESDAY, changed()), name)
					.find(store, files));
		}
	}

	@Test
	public void filesInAnotherCaseAndWithoutTheFolderAreTheSameShader()
			throws IOException {
		unpack(one(MONDAY, MAIN), "One.zip", null);
		assertFound("One", ZipRecord.Age.NEWER, zip(TUESDAY, "Main.frag",
				changed(), "LIB/A.glsl", "a", "Sky.png", "\0p"));
	}

	@Test
	public void anotherShaderOfTheSameNameIsNone() throws IOException {
		unpack(one(MONDAY, MAIN), "One.zip", null);
		assertNone(one(TUESDAY, """
				#version 300 es
				in vec2 at;
				out vec4 colour;
				void main() {
					colour = vec4(fract(at * 8.0), 0.0, 1.0);
				}
				"""));
		// The same text among other files.
		assertNone(zip(TUESDAY, "x/main.frag", MAIN, "x/b", "b",
				"x/c", "c"));
	}

	// The file the manifest names is the one that runs.
	@Test
	public void theFileThatRunsIsCompared() throws IOException {
		String manifest = "{\"projectVersion\": 1, \"entry\": \"sky.frag\"}";
		unpack(zip(MONDAY, "shader-project.json", manifest, "sky.frag", MAIN,
				"main.frag", "// one\n"), "One.zip", null);
		assertFound("One", ZipRecord.Age.NEWER, zip(TUESDAY,
				"shader-project.json", manifest, "sky.frag", changed(),
				"main.frag", "// another\n"));
		assertNone(zip(TUESDAY, "shader-project.json", manifest, "sky.frag",
				"// another\n", "main.frag", "// one\n"));
	}

	@Test
	public void textsAreKeptAndPicturesOnlyByWhatTheyHash()
			throws IOException {
		String large = "x".repeat(ZipRecord.TEXTS + 1);
		unpack(zip(MONDAY, "One/main.frag", MAIN, "One/sky.png", "text?",
				"One/data", "a\0b", "One/large.txt", large), "One.zip", null);
		ZipRecord came = record(one(MONDAY, MAIN), "One.zip")
				.find(store, files);
		assertEquals(Set.of("main.frag"), came.texts().keySet());
		assertEquals(Set.of("main.frag", "sky.png", "data", "large.txt"),
				came.files().keySet());
		assertEquals(ProjectFiles.revision(large.getBytes(
				StandardCharsets.UTF_8)), came.files().get("large.txt"));
	}

	// Nobody is told: the next ZIP goes into a folder of its own, as ever.
	@Test
	public void whereItCannotBeKeptTheZipIsUnpackedAllTheSame()
			throws IOException {
		assertEquals("Long", unpack(zip(MONDAY, "Long/main.frag", MAIN),
				"n".repeat(70_000), null));
		assertEquals(0, records().length);
		assertTrue(new File(store.folder(), "unzipped").delete());
		Files.write(new File(store.folder(), "unzipped").toPath(),
				new byte[0]);
		assertEquals("One", unpack(one(MONDAY, MAIN), "One.zip", null));
		assertEquals(MAIN, new String(Files.readAllBytes(new File(root,
				"One/main.frag").toPath()), StandardCharsets.UTF_8));
		assertNone(one(MONDAY, MAIN));
		// Whatever else goes wrong there.
		Runnable stepped = StateFile.stepped;
		StateFile.stepped = () -> {
			if (new File(store.folder(), "unzipped").isDirectory()) {
				throw new IllegalStateException("no more");
			}
		};
		try {
			assertTrue(new File(store.folder(), "unzipped").delete());
			assertEquals("One 2", unpack(one(MONDAY, MAIN), "One.zip", null));
		} finally {
			StateFile.stepped = stepped;
		}
	}

	@Test
	public void whatIsTakenBackLeavesNone() throws IOException {
		Unzip unzip = read(one(MONDAY, MAIN), "One.zip");
		assertEquals("One", write(unzip, null));
		assertEquals(1, records().length);
		assertTrue(unzip.undo() instanceof ProjectStore.Done);
		assertEquals(0, records().length);
	}

	// What the app's own new shader begins with says nothing of a shader.
	@Test
	public void smallStrangersFromTheAppsTemplateAreTwo() throws IOException {
		String template = """
				#ifdef GL_FRAGMENT_PRECISION_HIGH
				precision highp float;
				#else
				precision mediump float;
				#endif

				uniform vec2 resolution;
				uniform float time;

				void main(void) {
					vec2 uv = gl_FragCoord.xy / resolution.xy;

				""";
		byte[] stripes = zip(TUESDAY, "main.frag", template + """
					float x = fract(uv.x * 8. + time);
					vec3 c = mix(vec3(1., 0., 0.), vec3(0., 0., 1.), step(.5, x));
					gl_FragColor = vec4(c, 1.0);
				}
				""");
		for (String name : new String[]{"One.zip", null}) {
			unpack(zip(MONDAY, "main.frag", template + """
						float d = length(uv - .5);
						float ring = sin(40. * d - time);
						gl_FragColor = vec4(vec3(ring), 1.0);
					}
					"""), name, null);
			assertNull(record(stripes, name).find(store, files));
		}
	}

	// The release's own are small: the lines left of these are half alike.
	@Test
	public void ofTheReleasesOwnThreePairsAreTakenForOne() throws IOException {
		File raw = new File(ExamplesTest.folder(), "../../../main/res/raw");
		File[] samples = raw.listFiles((in, name) -> name.endsWith(".glsl"));
		assertEquals(23, samples.length);
		Arrays.sort(samples);
		List<String> alike = new ArrayList<>();
		for (int i = 0; i < samples.length; ++i) {
			for (int j = 0; j < i; ++j) {
				if (sample(samples[i]).isOf(sample(samples[j]))) {
					alike.add(samples[j].getName() + " " +
							samples[i].getName());
				}
			}
		}
		assertEquals(List.of("new_shader.glsl sample_camera_back.glsl",
				"sample_electric_fade.glsl sample_game_of_life.glsl",
				"default_shader.glsl sample_touch.glsl"), alike);
	}

	private static ZipRecord sample(File file) throws IOException {
		return ZipRecord.of("One.zip", List.of(new LibraryImport.Staged(
				path("main.frag"), file, 0)), 0);
	}

	// Each alone: together they are more than the process may have.
	@Test
	public void manyLargeRecordsFollowIn64Megabytes() throws Exception {
		ProcessBuilder java = new ProcessBuilder(new File(System.getProperty(
				"java.home"), "bin/java").getPath(), "-Xmx64m",
				"-XX:+UseSerialGC", Many.class.getName(),
				temp.newFolder().getPath());
		java.environment().put("CLASSPATH",
				System.getProperty("java.class.path"));
		Process process = java.redirectErrorStream(true).start();
		String said = new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8);
		assertEquals(said, 0, process.waitFor());
		assertEquals("Sky 7\n", said);
	}

	/** In a process of its own. */
	static final class Many {
		public static void main(String[] args) throws IOException {
			File root = new File(args[0], "root");
			assertTrue(new File(root, "One 7").mkdirs());
			assertTrue(new File(root, "One 7/main.frag").createNewFile());
			PictureStore store = new Library(root, new File(args[0], "app"))
					.store();
			byte[] text = new byte[ZipRecord.TEXTS];
			Arrays.fill(text, (byte) 'a');
			ZipRecord zip = null;
			for (int i = 0; i < 40; ++i) {
				zip = new ZipRecord(path("One " + i), "One.zip", 1, 1,
						Map.of("main.frag", "sha256:" + i),
						Map.of("main.frag", text), List.of());
				assertTrue(zip.keep(store.folder()));
			}
			assertTrue(new File(root, "One 7").renameTo(
					new File(root, "Sky 7")));
			store.kept().follow(new Journal.Move(path("One 7"),
					path("Sky 7")));
			assertTrue(store.follow());
			System.out.println(zip.find(store, new DirectoryProjectFiles(
					root)).folder());
		}
	}

	// As in a linked folder, where nothing else stops an unpack.
	@Test
	public void noneIsKeptWhileAMoveOfTheSameNameWaits() throws IOException {
		unpack(one(MONDAY, MAIN), "One.zip", null);
		File controls = new File(store.folder(), "controls");
		assertTrue(controls.mkdirs());
		move("One", "Sky");
		assertFalse(store.follow());
		unpack(one(TUESDAY, changed()), "One.zip", null);
		assertTrue(controls.delete());
		assertTrue(store.follow());
		assertEquals(1, records().length);
		assertFound("Sky", ZipRecord.Age.SAME, one(MONDAY, MAIN));
	}

	@Test
	public void aLargeTextLeavesRoomForTheShader() throws IOException {
		String table = "1.0 2.0\n".repeat(ZipRecord.TEXTS / 8 - 10);
		unpack(zip(MONDAY, "One/a.txt", table, "One/main.frag", MAIN),
				"One.zip", null);
		assertFound("One", ZipRecord.Age.NEWER, zip(TUESDAY, "One/a.txt",
				table, "One/main.frag", changed()));
	}

	@Test
	public void aNameInAnotherUnicodeFormIsTheSame() throws IOException {
		unpack(one(MONDAY, MAIN), "Bl\u00e4tter.zip", null);
		assertNotNull(record(one(TUESDAY, changed()), "Bla\u0308tter.zip")
				.find(store, files));
	}

	// Every two of the app's examples, packed under one name.
	@Test
	public void noTwoExamplesAreTakenForOne() throws IOException {
		Path examples = ExamplesTest.folder().toPath();
		List<ZipRecord> records = new ArrayList<>();
		List<Path> shaders;
		try (Stream<Path> all = Files.walk(examples)) {
			shaders = all.filter(file -> file.endsWith("main.frag"))
					.map(Path::getParent).sorted()
					.collect(Collectors.toList());
		}
		for (Path shader : shaders) {
			List<LibraryImport.Staged> staged = new ArrayList<>();
			try (Stream<Path> all = Files.walk(shader)) {
				for (Path file : all.filter(Files::isRegularFile)
						.collect(Collectors.toList())) {
					staged.add(new LibraryImport.Staged(path(shader
							.relativize(file).toString()), file.toFile(), 0));
				}
			}
			records.add(ZipRecord.of("One.zip", staged, 0));
		}
		assertTrue(records.size() > 30);
		for (int i = 0; i < records.size(); ++i) {
			for (int j = 0; j < records.size(); ++j) {
				assertEquals(shaders.get(i) + " and " + shaders.get(j),
						i == j, records.get(i).isOf(records.get(j)));
			}
		}
	}

	private static String changed() {
		return MAIN.replace("0.5", "0.75");
	}

	private static byte[] one(long time, String main) throws IOException {
		return zip(time, "One/main.frag", main, "One/lib/a.glsl", "a",
				"One/sky.png", "\0p");
	}

	static byte[] zip(long time, String... files)
			throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (int i = 0; i < files.length; i += 2) {
				ZipEntry entry = new ZipEntry(files[i]);
				entry.setTime(time);
				zip.putNextEntry(entry);
				zip.write(files[i + 1].getBytes(StandardCharsets.UTF_8));
			}
		}
		return bytes.toByteArray();
	}

	private Unzip read(byte[] zip, String name) throws IOException {
		Unzip unzip = new Unzip(temp.newFolder());
		assertNull(unzip.read(new ByteArrayInputStream(zip), name,
				"Untitled"));
		return unzip;
	}

	private ZipRecord record(byte[] zip, String name) throws IOException {
		return read(zip, name).record();
	}

	private String unpack(byte[] zip, String name, String in)
			throws IOException {
		return write(read(zip, name), in);
	}

	private String write(Unzip unzip, String in) {
		unzip.recordIn(store);
		Unzip.Writing writing = unzip.into(files, in != null ? path(in) : null,
				List.of(), () -> null, null, new Unzip.Unfinished(
						new File(temp.getRoot(), "notes"), "key"));
		Unzip.Result result = null;
		while (result == null && !writing.isFailed()) {
			result = writing.step();
		}
		assertNotNull(result);
		assertNull(result.problem());
		return result.folder().toString();
	}

	private void move(String from, String to) {
		assertTrue(new File(root, from).renameTo(new File(root, to)));
		store.kept().follow(new Journal.Move(path(from), path(to)));
	}

	private File[] records() {
		File[] records = new File(store.folder(), "unzipped").listFiles();
		return records != null ? records : new File[0];
	}

	private void assertFound(String folder, ZipRecord.Age age, byte[] zip)
			throws IOException {
		ZipRecord record = record(zip, "One.zip");
		ZipRecord found = record.find(store, files);
		assertNotNull(folder, found);
		assertEquals(Map.of(folder, age), Map.of(found.folder().toString(),
				record.age(found)));
	}

	private void assertNone(byte[] zip) throws IOException {
		assertNull(record(zip, "One.zip").find(store, files));
	}

	private static ProjectPath path(String path) {
		return ProjectPath.of(path);
	}
}
