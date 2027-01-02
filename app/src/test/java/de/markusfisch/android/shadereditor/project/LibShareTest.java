package de.markusfisch.android.shadereditor.project;

import android.app.Application;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.runner.RunWith;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.editor.Text;

/** What leaves and what comes in takes libraries along (SPEC 8.1, 10). */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class LibShareTest {
	private static final long TIME = 1794751402000L;
	private static final String MAIN = "#include <noise/n.glsl>\n" +
			"#include <vendor/v.glsl>\nvoid main() {}\n";
	private static final String MANIFEST = "{\n  \"libraries\": {\n" +
			"    \"glow\": \"../glow\",\n" +
			"    \"noise\": \"anna/noise@3\",\n" +
			"    \"mine\": \"../mine\"\n  }\n}\n";
	// What is left of MANIFEST without the paths to libraries of one's own.
	private static final String SENT = "{\n  \"libraries\": {\n" +
			"    \"noise\": \"anna/noise@3\"\n  }\n}\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File source;

	@Before
	public void project() throws IOException {
		source = temp.newFolder("source");
		put("Rain/main.frag", MAIN);
		put("Rain/shader-project.json", MANIFEST);
		put("Rain/lib/noise/n.glsl", "float n() { return 1.0; }\n");
		put("Rain/lib/noise/LICENSE", "MIT");
		put("Rain/lib/noise/demo/tief/Größe.frag", "void main() {}\n");
		put("Rain/lib/noise/.DS_Store", "no");
		put("Rain/lib/noise/.git/config", "no");
		put("Rain/lib/vendor/v.glsl", "float v() { return 2.0; }\n");
		put("Rain/lib/vendor/unread.glsl", "no");
		put("Rain/private.txt", "no");
		put("glow/glow.glsl", "no");
	}

	@Test
	public void aLibraryGoesWholeAndAFolderByWhatIsRead() throws Exception {
		Sharing sharing = share(source, "Rain/main.frag");

		assertEquals(List.of("Rain/lib/noise/LICENSE",
				"Rain/lib/noise/demo/tief/Größe.frag",
				"Rain/lib/noise/n.glsl", "Rain/lib/vendor/v.glsl",
				"Rain/main.frag", "Rain/shader-project.json"),
				names(sharing));
		assertEquals(List.of(), sharing.missing());
		assertEquals(SENT, text(sharing, "Rain/shader-project.json"));
		// The source is not changed.
		assertEquals(MANIFEST, stored("Rain/shader-project.json"));
	}

	// Read by a quoted path too, a library goes whole.
	@Test
	public void aLibraryReadByAQuotedPathGoesWhole() throws Exception {
		put("Rain/main.frag", "#include \"lib/noise/n.glsl\"\n" +
				"void main() {}\n");

		Sharing sharing = share(source, "Rain/main.frag");

		assertTrue(names(sharing).contains("Rain/lib/noise/LICENSE"));
		assertEquals(SENT, text(sharing, "Rain/shader-project.json"));
	}

	// At the top the project lies in a folder of its name in the ZIP, and
	// comes into an empty library as one, where it builds as before.
	@Test
	public void theZipComesInWholeAndBuildsAsBefore() throws Exception {
		File rain = new File(source, "Rain");
		put("Rain/passes/blur.frag", MAIN);
		for (String entry : new String[]{"main.frag", "passes/blur.frag"}) {
			Sharing sharing = share(rain, entry);
			// Named after the shader, the folder in it after the project.
			File zip = sharing.write(temp.newFolder(), "blur", "Rain", null,
					1f, "1", TIME);
			File library = temp.newFolder();
			Map<String, String> got = importInto(library, zip);

			for (String name : got.keySet()) {
				assertTrue(name, name.startsWith("Rain/"));
				assertFalse(name, got.get(name).contains("../glow"));
			}
			assertEquals("MIT", got.get("Rain/lib/noise/LICENSE"));
			assertEquals("{\n  \"libraries\": {\n    \"noise\": " +
					"\"anna/noise@3\"\n  }\n}\n",
					got.get("Rain/shader-project.json")
							.replace("\"entry\": \"" + entry + "\",\n  ", ""));
			assertEquals(build(rain, entry, null),
					build(library, "Rain/" + entry, "the top is no project"));
		}
	}

	// The root's manifest names what runs, also where the project's own
	// names another or none.
	@Test
	public void theRootsManifestNamesWhatIsShared() throws Exception {
		File rain = new File(source, "Rain");
		put("Rain/passes/blur.frag", MAIN);

		assertEquals(SENT.replace("{\n  \"libraries\"", "{\n  " +
				"\"entry\": \"passes/blur.frag\",\n  \"libraries\""),
				text(share(rain, "passes/blur.frag"), "shader-project.json"));
		assertEquals(SENT, text(share(rain, "main.frag"),
				"shader-project.json"));
	}

	// Below the top, as in the app's library, the manifest of the shared
	// shader's project names it, from its own folder; that of a folder
	// inside it says what it said.
	@Test
	public void theProjectsManifestNamesWhatIsSharedBelowTheTop()
			throws Exception {
		String inner = "{\"entry\": \"s.frag\", \"libraries\": " +
				"{\"dot\": \"anna/dot@1\"}}";
		put("Rain/passes/blur.frag",
				"#pragma se input \"../sub/s.frag\"\n" +
						"uniform sampler2D s;\n" + MAIN);
		put("Rain/sub/s.frag",
				"#include <dot/d.glsl>\nvoid main() {}\n");
		put("Rain/sub/main.frag", "void main() {}\n");
		put("Rain/sub/shader-project.json", inner);
		put("Rain/sub/lib/dot/d.glsl", "float d;\n");
		String named = SENT.replace("{\n  \"libraries\"",
				"{\n  \"entry\": \"passes/blur.frag\",\n  \"libraries\"");
		DirectoryProjectFiles library = DirectoryProjectFiles.own(source);
		// The project names none, then another.
		for (String manifest : new String[]{MANIFEST, MANIFEST.replace(
				"{\n  \"libraries\"",
				"{\n  \"entry\": \"main.frag\",\n  \"libraries\"")}) {
			put("Rain/shader-project.json", manifest);
			Sharing sharing = Sharing.of(library, null,
					path("Rain/passes/blur.frag"), BuiltinNames.ALL);
			assertEquals(named, text(sharing, "Rain/shader-project.json"));
			assertEquals(inner,
					text(sharing, "Rain/sub/shader-project.json"));
		}
		assertTrue(new File(source, "Rain/shader-project.json").delete());
		assertEquals("{\"entry\": \"passes/blur.frag\"}\n", text(Sharing.of(
				library, null, path("Rain/passes/blur.frag"),
				BuiltinNames.ALL), "Rain/shader-project.json"));
	}

	@Test
	public void theCopyOfAShaderBelowTheTopNamesIt() throws Exception {
		ProjectOnDisk disk = new ProjectOnDisk(temp.newFolder(),
				"Rain/passes/blur.frag",
				"#include <noise/n.glsl>\nvoid main() {}\n",
				"Rain/shader-project.json",
				"{\"entry\": \"other.frag\", \"libraries\": " +
						"{\"noise\": \"anna/noise@3\"}}",
				"Rain/lib/noise/n.glsl", "float n() { return 1.0; }\n");
		OpenProject.Moment moment = disk.project.moment();
		List<ProjectPath> paths = new ArrayList<>();
		moment.reads(BuiltinNames.ALL, path("Rain/passes/blur.frag"),
				path("Rain/passes/blur.frag"), paths::addAll);
		disk.settle();
		File copy = temp.newFolder("copy");
		moment.copyTo(new DirectoryProjectFiles(copy), paths,
				problems -> {
				});
		disk.settle();

		assertEquals("{\"entry\": \"passes/blur.frag\", \"libraries\": " +
				"{\"noise\": \"anna/noise@3\"}}", new String(
				Files.readAllBytes(new File(copy,
						"Rain/shader-project.json").toPath()),
				StandardCharsets.UTF_8));
	}

	@Test
	public void anUnreadMainFragIsReplacedByAManifest() throws Exception {
		File rain = new File(source, "Rain");
		assertTrue(new File(rain, "shader-project.json").delete());
		put("Rain/passes/blur.frag", "#include <vendor/v.glsl>\n" +
				"void main() {}\n");

		Sharing sharing = share(rain, "passes/blur.frag");

		assertEquals(List.of("lib/vendor/v.glsl", "passes/blur.frag",
				"shader-project.json"), names(sharing));
		assertEquals("{\"entry\": \"passes/blur.frag\"}\n",
				text(sharing, "shader-project.json"));
		// Where it runs itself, it marks the folder as it did.
		assertFalse(names(share(rain, "main.frag"))
				.contains("shader-project.json"));
	}

	@Test
	public void aBrokenManifestStaysAndItsFoldersGoByWhatIsRead()
			throws Exception {
		put("Rain/shader-project.json", "{\"libraries\": ");

		Sharing sharing = share(source, "Rain/main.frag");

		assertEquals(List.of("Rain/lib/noise/LICENSE",
				"Rain/lib/noise/n.glsl",
				"Rain/lib/vendor/v.glsl", "Rain/main.frag",
				"Rain/shader-project.json"), names(sharing));
		assertEquals("{\"libraries\": ",
				text(sharing, "Rain/shader-project.json"));
	}

	@Test
	public void aLibraryThatIsNotThereIsNamedAsMissing() throws Exception {
		put("Rain/main.frag", "#include <gone/g.glsl>\nvoid main() {}\n");

		Sharing sharing = share(source, "Rain/main.frag");

		assertEquals(List.of("Rain/lib/gone/g.glsl"), sharing.missing());
		assertEquals(List.of("Rain/main.frag", "Rain/shader-project.json"),
				names(sharing));
	}

	// On a SAF tree each folder of a library is listed once and no file is
	// asked for by itself over and over. The shader's folder is listed once
	// more, for what says whose shader it is a copy of.
	@Test
	public void aProviderIsAskedForEachThingOnce() throws Exception {
		FakeDocuments documents = new FakeDocuments();
		documents.put("main.frag", "#include <noise/n.glsl>\nvoid main() {}\n");
		documents.put("shader-project.json", SENT);
		documents.put("lib/noise/n.glsl", "float n() { return 1.0; }\n");
		for (int i = 0; i < 30; ++i) {
			documents.put("lib/noise/a/" + i + ".glsl", "");
		}

		Sharing sharing = Sharing.of(new SafProjectFiles(documents,
				documents.root.id), null, path("main.frag"),
				BuiltinNames.ALL);

		assertEquals(33, sharing.files().size());
		assertTrue(documents.calls.size() + " calls: " + documents.calls,
				documents.calls.size() < 33 + 11);
	}

	// A copy, of a folder or of somebody else's shader, takes no path to a
	// library of one's own along.
	@Test
	public void aCopyLeavesTheOwnPathsBehind() throws Exception {
		File shaders = temp.newFolder("Shaders");
		Library library = new Library(shaders, temp.newFolder("state"));
		Library.Copy copy = library.copy(Map.of(
				path("Rain/shader-project.json"),
				path("Sun/shader-project.json")));
		assertNotNull(copy.write(path("Rain/shader-project.json"),
				bytes(MANIFEST), null));
		assertEquals(SENT, read(new File(shaders, "Sun/shader-project.json")));

		assertNull(library.copyWhole(temp.newFolder("aside"), Map.of(
				path("main.frag"), bytes("void main() {}\n"),
				path("shader-project.json"), bytes(MANIFEST)),
				path("main.frag"), null, "Whole").problem());
		assertEquals(SENT, read(new File(shaders,
				"Whole/shader-project.json")));
	}

	// Refused halfway, a copy of somebody else's shader leaves nothing.
	@Test
	public void aCopyThatCannotBeWrittenLeavesNothing() throws Exception {
		File shaders = temp.newFolder("Shaders");
		File aside = temp.newFolder("aside");
		Map<ProjectPath, byte[]> files = new LinkedHashMap<>();
		files.put(path("a.glsl"), bytes(""));
		// A file cannot hold another, as a full disk cannot take one.
		files.put(path("a.glsl/b.glsl"), bytes(""));

		assertNotNull(new Library(shaders, temp.newFolder("state"))
				.copyWhole(aside, files, path("a.glsl"), null, "Rain")
				.problem());

		assertEquals(0, aside.list().length);
		assertEquals(0, shaders.list().length);
	}

	// What the last build read is copied for a line half typed: the library
	// it is in is whole there too.
	@Test
	public void aHalfTypedLineKeepsTheLibraryWhole() throws Exception {
		ProjectOnDisk disk = rain(temp.newFolder());
		disk.build(path("passes/blur.frag"));
		disk.project.load(path("passes/blur.frag"), ProjectStore.UNKNOWN,
				problem -> assertNull(problem));
		disk.settle();
		disk.project.document(path("passes/blur.frag"))
				.replace(0, 5, Text.of(""));

		List<ProjectPath> paths = reads(disk, "passes/blur.frag");

		assertTrue(paths.toString(), paths.containsAll(List.of(
				path("lib/noise/n.glsl"), path("lib/noise/LICENSE"),
				path("shader-project.json"))));
	}

	// A file of a library, or its manifest, that cannot be read is told:
	// Share names it, Save a copy fails and leaves nothing.
	@Test
	public void whatCannotBeReadIsToldAndNothingHalfStays()
			throws Exception {
		for (String unreadable : new String[]{"lib/noise/n.glsl",
				"lib/noise/LICENSE", "shader-project.json"}) {
			File folder = temp.newFolder();
			ProjectOnDisk disk = rain(folder);
			assertTrue(new File(folder, "project/" + unreadable)
					.setReadable(false));
			File shaders = temp.newFolder();
			Library library = new Library(shaders, temp.newFolder());

			List<ProjectPath> paths = reads(disk, "main.frag");
			Map<ProjectPath, ProjectPath> places = library.places(
					path("main.frag"), null, paths, "Rain",
				OwnNumbers.NONE);
			Library.Copy copy = library.copy(places);
			Map<ProjectPath, Said> problems = new LinkedHashMap<>();
			disk.project.moment().copyTo(copy, paths, problems::putAll);
			disk.settle();

			if (!unreadable.endsWith(".glsl")) {
				List<String> missing = new ArrayList<>();
				disk.project.share(BuiltinNames.ALL, path("passes/blur.frag"),
						(files, entry) -> OwnNumbers.NONE,
						(sharing, problem) ->
								missing.addAll(sharing.missing()));
				disk.settle();
				assertEquals(List.of(unreadable), missing);
			}
			assertNotNull(unreadable, problems.get(path(unreadable)));
			assertNull(copy.undo());
			assertEquals(unreadable, 0, shaders.list().length);
		}
	}

	// Storage that fills up is told for the file it could not take.
	@Test
	public void aFullStorageIsToldByTheCopy() throws Exception {
		ProjectOnDisk disk = rain(temp.newFolder());
		List<ProjectPath> paths = reads(disk, "main.frag");
		Map<ProjectPath, Said> problems = new LinkedHashMap<>();

		disk.project.moment().copyTo(new Counting(1), paths,
				problems::putAll);
		disk.settle();

		assertTrue(problems.toString(),
				problems.containsValue(Said.reason("no space left")));
	}

	// Libraries far larger than the heap, sparse files: Save a copy holds
	// one file at a time, Share refuses with a sentence.
	@Test
	public void aLibraryLargerThanTheHeapIsCopiedWholeAndNotShared()
			throws Exception {
		File folder = temp.newFolder();
		ProjectOnDisk disk = rain(folder);
		int count = (int) (Runtime.getRuntime().maxMemory() >> 24) + 8;
		for (int i = 0; i < count; ++i) {
			try (RandomAccessFile file = new RandomAccessFile(new File(folder,
					"project/lib/noise/" + i + ".png"), "rw")) {
				file.setLength(1 << 24);
			}
		}

		List<ProjectPath> paths = reads(disk, "main.frag");
		Counting copy = new Counting(Integer.MAX_VALUE);
		disk.project.moment().copyTo(copy, paths, problems -> {
			for (Said problem : problems.values()) {
				assertNull(problem);
			}
		});
		disk.settle();
		assertEquals(paths.size(), copy.written);
		assertTrue(paths.size() > count);

		String[] why = {null};
		disk.project.share(BuiltinNames.ALL, path("main.frag"),
				(files, entry) -> OwnNumbers.NONE,
				(sharing, problem) -> {
					assertNull(sharing);
					why[0] = problem.english();
				});
		disk.settle();
		assertEquals("its libraries hold more than 16 MiB", why[0]);
	}

	// A folder that is a project itself goes into one folder of its name.
	@Test
	public void aProjectAtTheTopIsCopiedIntoAFolder() throws Exception {
		Library library = new Library(temp.newFolder("Shaders"),
				temp.newFolder("state"));

		Map<ProjectPath, ProjectPath> places = library.places(
				path("main.frag"), null, List.of(path("main.frag"),
						path("lib/noise/n.glsl")), "Rain",
				OwnNumbers.NONE);

		assertEquals(path("Rain/main.frag"), places.get(path("main.frag")));
		assertEquals(path("Rain/lib/noise/n.glsl"),
				places.get(path("lib/noise/n.glsl")));
	}

	// Save a copy takes what Share takes, the manifest as it is in the
	// editor, unsaved; the marker goes with it.
	@Test
	public void theCopyOfAnOpenFolderTakesItsLibraries() throws Exception {
		ProjectOnDisk disk = new ProjectOnDisk(temp.newFolder(),
				"main.frag", "#include <noise/n.glsl>\nvoid main() {}\n",
				"passes/blur.frag",
				"#include <noise/n.glsl>\nvoid main() {}\n",
				"shader-project.json", MANIFEST,
				"lib/noise/n.glsl", "float n() { return 1.0; }\n",
				"lib/noise/LICENSE", "MIT");
		disk.project.load(path("shader-project.json"), ProjectStore.UNKNOWN,
				problem -> assertNull(problem));
		disk.settle();
		disk.project.document(path("shader-project.json"))
				.replace(0, 0, Text.of("\n"));
		OpenProject.Moment moment = disk.project.moment();
		List<ProjectPath> paths = new ArrayList<>();
		moment.reads(BuiltinNames.ALL, path("passes/blur.frag"),
				path("passes/blur.frag"), paths::addAll);
		disk.settle();
		assertTrue(paths.toString(), paths.containsAll(List.of(
				path("lib/noise/LICENSE"), path("shader-project.json"))));

		File copy = temp.newFolder("copy");
		moment.copyTo(new DirectoryProjectFiles(copy), paths, problems -> {
			for (Said problem : problems.values()) {
				assertNull(problem);
			}
		});
		disk.settle();

		assertEquals("\n" + MANIFEST.replace("{\n  \"libraries\"",
				"{\n  \"entry\": \"passes/blur.frag\",\n  \"libraries\""),
				new String(Files.readAllBytes(new File(copy,
						"shader-project.json").toPath()),
						StandardCharsets.UTF_8));
		assertTrue(new File(copy, "lib/noise/LICENSE").isFile());
	}

	@Test
	public void aManyThousandLibrariesAreLeftOut() {
		StringBuilder manifest = new StringBuilder("{\"libraries\": {");
		for (int i = 0; i < 20000; ++i) {
			manifest.append(i > 0 ? "," : "").append("\n\"l").append(i)
					.append("\": \"../l").append(i).append('"');
		}
		manifest.append("}}");

		assertEquals("{\"libraries\": {}}", ProjectManifest.sent(
				manifest.toString()));
	}

	// First, middle, last and only entry go; all else stays as written.
	@Test
	public void onlyTheEntriesOfOwnPathsGo() {
		String[][] rows = {
				{"{\"libraries\":{\"a\":\"../a\",\"b\":\"x/b@1\",\"c\":\"../c\"}}",
						"{\"libraries\":{\"b\":\"x/b@1\"}}"},
				{"{\"libraries\":{\"a\":\"x/a@1\" , \"b\":\"../b\" , \"c\":[1,{}]}}",
						"{\"libraries\":{\"a\":\"x/a@1\" , \"c\":[1,{}]}}"},
				{"\uFEFF{\"libraries\":{\"ü\":\"\\u002e./ü\"},\r\n\"entry\":\"ä.frag\"}",
						"\uFEFF{\"libraries\":{},\r\n\"entry\":\"ä.frag\"}"},
				{"{\"libraries\":[\"../a\"]}", "{\"libraries\":[\"../a\"]}"},
				{"{\"libraries\":{\"a\":\"../a\"", "{\"libraries\":{\"a\":\"../a\""}};
		for (String[] row : rows) {
			assertEquals(row[1], ProjectManifest.sent(row[0]));
		}
	}

	private ProjectOnDisk rain(File folder) throws IOException {
		return new ProjectOnDisk(folder,
				"main.frag", "#include <noise/n.glsl>\nvoid main() {}\n",
				"passes/blur.frag",
				"#include <noise/n.glsl>\nvoid main() {}\n",
				"shader-project.json", SENT,
				"lib/noise/n.glsl", "float n() { return 1.0; }\n",
				"lib/noise/LICENSE", "MIT");
	}

	private static List<ProjectPath> reads(ProjectOnDisk disk,
			String entry) {
		List<ProjectPath> paths = new ArrayList<>();
		disk.project.moment().reads(BuiltinNames.ALL, path(entry),
				path(entry), paths::addAll);
		disk.settle();
		return paths;
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static String read(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}

	// Takes so many writes, and keeps nothing.
	private static final class Counting implements ProjectStore {
		private final int room;
		private int written;

		private Counting(int room) {
			this.room = room;
		}

		@Override
		public Read read(ProjectPath path) {
			return null;
		}

		@Override
		public Change write(ProjectPath path, byte[] bytes,
				String expectedRevision) {
			if (written >= room) {
				return new Refused(Refusal.FAILED, "no space left");
			}
			++written;
			return new Done(null);
		}
	}

	// The lines a build assembles, without the folder they come from.
	private static List<String> build(File root, String entry,
			String noProject) {
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		SourceAssembly assembly = SourceAssembly.assemble(noProject == null
				? files : new Listed(files, new ArrayList<>(), noProject),
				path(entry), ProjectLimits.DEFAULT);
		assertEquals(List.of(), assembly.diagnostics());
		return assembly.lines();
	}

	private Map<String, String> importInto(File library, File zip)
			throws Exception {
		try (InputStream in = new FileInputStream(zip)) {
			LibraryMerge.Result result = LibraryMerge.place(
					new DirectoryProjectFiles(library),
					LibraryImport.read(in, temp.newFolder(),
							LibraryArchive.Limits.DEFAULT),
					new LibrarySettings(temp.newFile()),
					(path, time) -> {
					});
			assertNull(result.problem());
		}
		Map<String, String> files = new TreeMap<>();
		walk(library, "", files);
		return files;
	}

	private static void walk(File folder, String in,
			Map<String, String> files) throws IOException {
		for (File file : folder.listFiles()) {
			if (file.isDirectory()) {
				walk(file, in + file.getName() + "/", files);
			} else {
				files.put(in + file.getName(), new String(Files.readAllBytes(
						file.toPath()), StandardCharsets.UTF_8));
			}
		}
	}

	@Test
	public void theLicenceOfALibraryNoManifestNamesGoesAlong()
			throws Exception {
		put("Sun/lit.frag", "#include \"lib/noise/n.glsl\"\nvoid main() {}\n");
		put("Sun/lib/noise/n.glsl", "float n;\n");
		put("Sun/lib/noise/LICENSE", "MIT");
		put("Sun/lib/noise/unread.glsl", "no");
		put("Sun/lib/unused/COPYING", "no");
		File sun = new File(source, "Sun");

		for (String manifest : new String[]{null, "{}", "nonsense"}) {
			File file = new File(sun, "shader-project.json");
			if (manifest == null) {
				assertFalse(file.exists());
			} else {
				put("Sun/shader-project.json", manifest);
			}
			Sharing sharing = share(sun, "lit.frag");
			assertTrue(names(sharing).contains("lib/noise/LICENSE"));
			assertFalse(names(sharing).contains("lib/noise/unread.glsl"));
			assertFalse(names(sharing).contains("lib/unused/COPYING"));
			assertEquals("MIT", text(sharing, "lib/noise/LICENSE"));
		}
	}

	// A licence lying in lib/ itself covers the files directly in it.
	@Test
	public void theLicenceDirectlyInLibGoesAlong() throws Exception {
		put("Sun/lit.frag", "#include \"lib/noise.glsl\"\nvoid main() {}\n");
		put("Sun/lib/noise.glsl", "float n;\n");
		put("Sun/lib/LICENSE", "MIT");

		Sharing sharing = share(new File(source, "Sun"), "lit.frag");

		assertEquals("MIT", text(sharing, "lib/LICENSE"));
	}

	private Sharing share(File root, String shown) throws IOException {
		return Sharing.of(new DirectoryProjectFiles(root), null, path(shown),
				BuiltinNames.ALL);
	}

	private void put(String path, String text) throws IOException {
		File file = new File(source, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private String stored(String path) throws IOException {
		return new String(Files.readAllBytes(new File(source, path).toPath()),
				StandardCharsets.UTF_8);
	}

	private static List<String> names(Sharing sharing) {
		return new ArrayList<>(sharing.files().keySet());
	}

	private static String text(Sharing sharing, String path) {
		return new String(sharing.files().get(path), StandardCharsets.UTF_8);
	}

	private static List<ProjectPath> sorted(List<ProjectPath> paths) {
		List<ProjectPath> sorted = new ArrayList<>(paths);
		sorted.sort((a, b) -> a.toString().compareTo(b.toString()));
		return sorted;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	// Says what was listed, and may say its top is no project.
	private static final class Listed implements ProjectStore {
		private final ProjectStore files;
		private final List<ProjectPath> listed;
		private final String noProject;

		private Listed(ProjectStore files, List<ProjectPath> listed) {
			this(files, listed, null);
		}

		private Listed(ProjectStore files, List<ProjectPath> listed,
				String noProject) {
			this.files = files;
			this.listed = listed;
			this.noProject = noProject;
		}

		@Override
		public String noProject() {
			return noProject;
		}

		@Override
		public Read read(ProjectPath path) {
			return files.read(path);
		}

		@Override
		public Listing list(ProjectPath folder) {
			listed.add(folder);
			return files.list(folder);
		}
	}
}
