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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.editor.Text;

/** What leaves and what comes in takes libraries along (SPEC 8.1, 10). */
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
			File zip = sharing.write(temp.newFolder(), "Rain", null, 1f, "1",
					TIME);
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

		assertEquals(List.of("Rain/lib/noise/n.glsl",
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

	// One listing for each folder of a library, however many its files.
	@Test
	public void eachFolderOfALibraryIsListedOnce() throws Exception {
		for (int i = 0; i < 40; ++i) {
			put("Rain/lib/noise/f" + i + ".glsl", "");
		}
		List<ProjectPath> listed = new ArrayList<>();
		DirectoryProjectFiles files = new DirectoryProjectFiles(source);

		Sharing.of(new Listed(files, listed), null,
				path("Rain/main.frag"), BuiltinNames.ALL);

		assertEquals(List.of(path("Rain/lib/noise"),
				path("Rain/lib/noise/demo"),
				path("Rain/lib/noise/demo/tief")), sorted(listed));
	}

	@Test
	public void savingACopyRewritesOrDropsTheOwnPaths() throws Exception {
		Library library = new Library(temp.newFolder("Shaders"),
				temp.newFolder("state"));
		File shaders = new File(temp.getRoot(), "Shaders");
		// A folder of another root: the path cannot lead there.
		assertEquals(SENT, copy(library, shaders, "Rain/shader-project.json",
				"Sun/shader-project.json", false));
		// Of the library itself, where it holds the library named.
		Files.createDirectories(new File(shaders, "deep/glow").toPath());
		Files.createDirectories(new File(shaders, "mine").toPath());
		assertEquals("{\"libraries\": {\"glow\": \"../deep/glow\"}}",
				copy(library, shaders, "deep/a/shader-project.json",
						"b/shader-project.json", true,
						"{\"libraries\": {\"glow\": \"../glow\", " +
								"\"gone\": \"../gone\"}}"));
	}

	// A folder that is a project itself goes into one folder of its name.
	@Test
	public void aProjectAtTheTopIsCopiedIntoAFolder() throws Exception {
		Library library = new Library(temp.newFolder("Shaders"),
				temp.newFolder("state"));

		Map<ProjectPath, ProjectPath> places = library.places(
				path("main.frag"), List.of(path("main.frag"),
						path("lib/noise/n.glsl")), "Rain");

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
			for (String problem : problems.values()) {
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
	public void aManyThousandLibrariesAreRelinked() {
		StringBuilder manifest = new StringBuilder("{\"libraries\": {");
		for (int i = 0; i < 20000; ++i) {
			manifest.append(i > 0 ? "," : "").append("\n\"l").append(i)
					.append("\": \"../l").append(i).append('"');
		}
		manifest.append("}}");

		assertEquals("{\"libraries\": {}}", ProjectManifest.relink(
				manifest.toString(), link -> null));
	}

	private String copy(Library library, File shaders, String from,
			String to, boolean own) throws IOException {
		return copy(library, shaders, from, to, own, MANIFEST);
	}

	private String copy(Library library, File shaders, String from,
			String to, boolean own, String manifest) throws IOException {
		Library.Copy copy = library.copy(Map.of(path(from), path(to)), own);
		assertNotNull(copy.write(path(from),
				manifest.getBytes(StandardCharsets.UTF_8), null));
		return new String(Files.readAllBytes(
				new File(shaders, to).toPath()), StandardCharsets.UTF_8);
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
