package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class LibAddTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private File project;
	private File libraries;

	private void put(File root, String... files) throws IOException {
		for (int i = 0; i < files.length; i += 2) {
			File file = new File(root, files[i]);
			file.getParentFile().mkdirs();
			Files.write(file.toPath(),
					files[i + 1].getBytes(StandardCharsets.UTF_8));
		}
	}

	private void project(String... files) throws IOException {
		project = folder.newFolder();
		put(project, files);
	}

	private void libraries(String... files) throws IOException {
		libraries = folder.newFolder();
		put(libraries, files);
	}

	private DirectoryProjectFiles files() {
		return new DirectoryProjectFiles(project);
	}

	private DirectoryProjectFiles store() {
		return new DirectoryProjectFiles(libraries);
	}

	private LibraryAdding.Source source(String name) {
		return LibraryAdding.Source.bundled(store(), name);
	}

	// A folder of one's own, in the project's files.
	private LibraryAdding.Source own(String path, String... unsaved) {
		Set<ProjectPath> edited = new HashSet<>();
		for (String one : unsaved) {
			edited.add(ProjectPath.of(one));
		}
		ProjectPath at = ProjectPath.of(path);
		return new LibraryAdding.Source(files(), at, at.getFileName(), null,
				true, edited);
	}

	private LibraryAdding.Added add(String file, LibraryAdding.Source source)
			throws LibraryAdding.Refused {
		return LibraryAdding.add(files(), ProjectPath.of(file), path -> null,
				source, store(), List.of());
	}

	private LibraryAdding.Added add(String file, String name)
			throws LibraryAdding.Refused {
		return add(file, source(name));
	}

	private String refusal(String file, String name) throws IOException {
		List<String> before = all(project, "");
		try {
			add(file, name);
			fail("added");
		} catch (LibraryAdding.Refused e) {
			assertEquals(before, all(project, ""));
			return e.getMessage();
		}
		return null;
	}

	private String read(String path) throws IOException {
		return new String(Files.readAllBytes(
				new File(project, path).toPath()), StandardCharsets.UTF_8);
	}

	// Every file and folder, sorted.
	private static List<String> all(File at, String prefix) {
		List<String> all = new ArrayList<>();
		File[] files = at.listFiles();
		java.util.Arrays.sort(files);
		for (File file : files) {
			all.add(prefix + file.getName());
			if (file.isDirectory()) {
				all.addAll(all(file, prefix + file.getName() + "/"));
			}
		}
		return all;
	}

	@Test
	public void theFilesTheLicenceAndTheManifestLineAreWritten()
			throws Exception {
		project("Sunset/main.frag", "void main() {}\n");
		libraries("noise/LICENSE", "MIT", "noise/noise.glsl", "float n;\n",
				"noise/demo/try.frag", "void main() {}\n",
				"noise/main.frag", "no", "noise/lib/x/x.glsl", "no",
				"noise/shader-project.json", "{}", "noise/.git", "no");
		LibraryAdding.Added added = add("Sunset/main.frag", "noise");
		assertTrue(added.copied());
		assertEquals(List.of("noise/noise.glsl"), added.includes());
		assertTrue(added.names().isEmpty());
		assertEquals(List.of("Sunset", "Sunset/lib", "Sunset/lib/noise",
				"Sunset/lib/noise/LICENSE", "Sunset/lib/noise/demo",
				"Sunset/lib/noise/demo/try.frag",
				"Sunset/lib/noise/noise.glsl", "Sunset/main.frag",
				"Sunset/shader-project.json"), all(project, ""));
		assertEquals("{\"libraries\": {\"noise\": " +
				"\"shadereditor/noise@1\"}}\n",
				read("Sunset/shader-project.json"));
		assertNull(added.takeBack(files()));
		assertEquals(List.of("Sunset", "Sunset/main.frag"),
				all(project, ""));
	}

	// What the manifest reads after the adding, checked to be one that is
	// read and names the library.
	private String named(String manifest) throws Exception {
		project("shader-project.json", manifest, "main.frag", "");
		libraries("noise/noise.glsl", "");
		LibraryAdding.Added added = add("main.frag", "noise");
		// The document writes it, not the adding.
		assertEquals(manifest, read("shader-project.json"));
		String text = LibraryAdding.named(manifest, added.manifest(),
				added.names());
		ProjectManifest read = ProjectManifest.parse(text).value();
		assertNull(text, read.problem());
		assertEquals(text, "shadereditor/noise@1",
				read.libraries().get("noise"));
		return text;
	}

	@Test
	public void aManifestThatIsThereGetsOneEntry() throws Exception {
		String manifest = "{\n  \"entry\": \"a.frag\",\n  \"libraries\": " +
				"{\n    \"mine\": \"../mine\"\n  }\n}\n";
		assertEquals(manifest.replace("\"../mine\"", "\"../mine\",\n    " +
				"\"noise\": \"shadereditor/noise@1\""), named(manifest));
		for (String odd : new String[]{" { } ", "{\"libraries\" : { } }",
				"{\r\n\t\"entry\":\"main.frag\"\r\n}\r\n"}) {
			named(odd);
		}
	}

	@Test
	public void anEntryWhoseFolderIsGoneIsReplaced() throws Exception {
		for (String there : new String[]{"noise", "Noise"}) {
			assertEquals("{\"libraries\": {\"noise\": " +
							"\"shadereditor/noise@1\"}}",
					named("{\"libraries\": {\"" + there +
							"\": \"anna/noise@2\"}}"));
		}
	}

	@Test
	public void librariesThatAreNoObjectAreRefusedWithTheirLine()
			throws Exception {
		libraries("noise/noise.glsl", "");
		project("main.frag", "", "shader-project.json",
				"{\n\"libraries\": []}");
		String why = refusal("main.frag", "noise");
		assertTrue(why, why.startsWith("shader-project.json line 2:"));
	}

	@Test
	public void theTopOfTheOwnStorageIsNoProject() throws Exception {
		project("main.frag", "");
		libraries("noise/noise.glsl", "");
		try {
			LibraryAdding.add(DirectoryProjectFiles.own(project),
					ProjectPath.of("main.frag"), path -> null,
					source("noise"), store(), List.of());
			fail("added");
		} catch (LibraryAdding.Refused e) {
			assertEquals(ProjectManifest.NONE, e.getMessage());
		}
	}

	@Test
	public void aLibraryWithAManifestBelowCanBeTakenBack() throws Exception {
		project("main.frag", "");
		libraries("noise/noise.glsl", "", "noise/demo/shader-project.json",
				"{\"libraries\": {\"noise\": \"../noise\"}}\n");
		assertNull(add("main.frag", "noise").takeBack(files()));
		assertEquals(List.of("main.frag"), all(project, ""));
	}

	@Test
	public void oneThatIsThereStaysAndOnlyItsIncludeIsSaid()
			throws Exception {
		project("main.frag", "");
		libraries("noise/noise.glsl", "float n;\n");
		add("main.frag", "noise");
		put(project, "lib/noise/noise.glsl", "edited\n");
		LibraryAdding.Added again = add("main.frag", "noise");
		assertFalse(again.copied());
		assertEquals(List.of("noise/noise.glsl"), again.includes());
		assertTrue(again.names().isEmpty());
		assertEquals("edited\n", read("lib/noise/noise.glsl"));
	}

	@Test
	public void aTakenNameIsNotAddedAndBothAreNamed() throws Exception {
		libraries("noise/noise.glsl", "");
		project("main.frag", "", "lib/Noise/own.glsl", "",
				"shader-project.json",
				"{\"libraries\": {\"Noise\": \"anna/noise@3\"}}");
		String why = refusal("main.frag", "noise");
		assertTrue(why, why.contains("anna/noise@3") &&
				why.contains("shadereditor/noise@1"));
		project("main.frag", "", "lib/noise/noise.glsl", "");
		why = refusal("main.frag", "noise");
		assertTrue(why, why.contains("lib/noise is there already"));
	}

	@Test
	public void whatCannotBeAddedLeavesNothing() throws Exception {
		libraries("noise/noise.glsl", "", "empty/readme.md", "");
		// In no project.
		project("Sunset.frag", "");
		assertEquals(ProjectManifest.NONE, refusal("Sunset.frag", "noise"));
		project("main.frag", "", "README.md", "");
		assertEquals("README.md is no shader",
				refusal("README.md", "noise"));
		project("main.frag", "", "shader-project.json", "{broken");
		assertTrue(refusal("main.frag", "noise")
				.startsWith("shader-project.json line 1:"));
		project("main.frag", "");
		assertTrue(refusal("main.frag", "empty").contains("no .glsl"));
		// The folder went away.
		assertNotNull(refusal("main.frag", "gone"));
	}

	@Test
	public void aWriteThatFailsHalfwayLeavesNothing() throws Exception {
		project("main.frag", "", "lib", "a file where a folder goes");
		libraries("a/a.glsl", "");
		assertNotNull(refusal("main.frag", "a"));
	}

	@Test
	public void aChangedCopyIsNotTakenBack() throws Exception {
		project("main.frag", "");
		libraries("noise/noise.glsl", "", "noise/more.glsl", "");
		LibraryAdding.Added added = add("main.frag", "noise");
		put(project, "lib/noise/more.glsl", "typed");
		assertEquals("lib/noise/more.glsl",
				added.takeBack(files()));
		assertTrue(new File(project, "lib/noise/noise.glsl").isFile());
	}

	@Test
	public void everyBundledLibraryCanBeAdded() throws Exception {
		libraries = new File("src/debug/assets/libraries");
		for (String name : libraries.list()) {
			project("main.frag", "");
			assertEquals(List.of(name + "/" + name + ".glsl"),
					add("main.frag", name).includes());
		}
	}

	// A new library of the app's templates, added to a shader as it is.
	@Test
	public void aNewLibraryCanBeAdded() throws Exception {
		libraries("noise/noise.glsl", "");
		project("Sunset/main.frag", "");
		File raw = new File("src/main/res/raw");
		LibraryAdding.create(files(), ProjectPath.of("glow"),
				new String(Files.readAllBytes(new File(raw,
						"new_library.glsl").toPath()), StandardCharsets.UTF_8),
				new String(Files.readAllBytes(new File(raw,
						"new_library_main.glsl").toPath()),
						StandardCharsets.UTF_8));
		assertTrue(read("glow/main.frag")
				.contains("#include \"glow.glsl\""));
		assertEquals(List.of("glow/glow.glsl"),
				add("Sunset/main.frag", own("glow")).includes());
		assertFalse(new File(project, "Sunset/lib/glow/main.frag").exists());
	}

	private String why(String file, LibraryAdding.Source source)
			throws IOException {
		List<String> before = all(project, "");
		try {
			add(file, source);
			fail("added");
		} catch (LibraryAdding.Refused e) {
			assertEquals(before, all(project, ""));
			return e.getMessage();
		}
		return null;
	}

	@Test
	public void anOwnFolderIsNamedByItsPathWithWhatItNeeds()
			throws Exception {
		libraries("noise/noise.glsl", "float n;\n");
		project("Sunset/main.frag", "", "LICENSE", "top", "mine/NOTICE", "near",
				"mine/glow/lights.glsl", "#include <sdf/sdf.glsl>\n" +
						"#include <noise/noise.glsl>\n",
				"mine/glow/main.frag", "", "mine/glow/shader-project.json",
				"{\"libraries\": {\"sdf\": \"../sdf\", " +
						"\"noise\": \"shadereditor/noise@1\"}}",
				"mine/sdf/sdf.glsl", "// Shapes.\nfloat disc(vec2 p) " +
						"{ return 1.0; }\n");
		LibraryAdding.Look look = LibraryAdding.look(own("mine/glow"), store());
		assertEquals("lights.glsl", look.entry());
		assertEquals(List.of("sdf", "noise"), look.needed());
		assertNull(look.comment());
		assertEquals("Shapes.", LibraryAdding.look(own("mine/sdf"), store())
				.comment());
		assertEquals(List.of("disc"), LibraryAdding.look(own("mine/sdf"),
				store()).files().get(0).functions());
		LibraryAdding.Added added = add("Sunset/main.frag", own("mine/glow"));
		assertEquals(List.of("glow/lights.glsl"), added.includes());
		assertEquals("near", read("Sunset/lib/glow/NOTICE"));
		assertFalse(new File(project, "Sunset/lib/glow/LICENSE").exists());
		assertEquals("{\"libraries\": {\"glow\": \"../mine/glow\", " +
				"\"sdf\": \"../mine/sdf\", \"noise\": " +
				"\"shadereditor/noise@1\"}}\n",
				read("Sunset/shader-project.json"));
		assertNull(added.takeBack(files()));
		assertFalse(new File(project, "Sunset/lib").exists());
	}

	@Test
	public void aFileNamedOutsideRefusesWithItsLine() throws Exception {
		libraries("noise/noise.glsl", "");
		for (String line : new String[]{"#include \"../other.glsl\"",
				"#include \"../../../up.glsl\"", "#include <color/color.glsl>",
				"#include \"main.frag\"",
				"#pragma se input \"../p.png\"\nuniform sampler2D p;"}) {
			project("main.frag", "", "bad/bad.glsl",
					"float a;\n" + line + "\n", "bad/main.frag", "");
			String why = why("main.frag", own("bad"));
			assertTrue(line + ": " + why, why.contains("bad/bad.glsl line 2"));
		}
	}

	@Test
	public void whatAnOwnFolderCannotBringLeavesNothing() throws Exception {
		libraries("noise/noise.glsl", "");
		project("main.frag", "", "a/a.glsl", "", "a/shader-project.json",
				"{\"libraries\": {\"far\": \"anna/far@1\"}}");
		assertTrue(why("main.frag", own("a")).contains("anna/far@1"));
		// Gone while the page was open.
		assertEquals("gone cannot be read", why("main.frag", own("gone")));
		assertEquals("a/a.glsl has unsaved changes",
				why("main.frag", own("a", "a/a.glsl")));
		put(project, "a/shader-project.json", "{broken");
		assertTrue(why("main.frag", own("a"))
				.startsWith("a/shader-project.json line 1:"));
		// Another library of the name is there.
		put(project, "a/shader-project.json", "{}", "lib/a/a.glsl", "",
				"shader-project.json",
				"{\"libraries\": {\"a\": \"anna/a@2\"}}");
		assertTrue(why("main.frag", own("a")).contains("anna/a@2"));
		for (int i = 0; i <= ZipProjectFiles.LIMITS.entries(); ++i) {
			put(project, "many/f" + i + ".glsl", "");
		}
		assertTrue(why("main.frag", own("many")).contains("more than"));
	}

	@Test
	public void aProjectAtTheTopHasNoPathToItsOwnFolders() throws Exception {
		libraries("noise/noise.glsl", "");
		project("main.frag", "", "glow/glow.glsl", "");
		add("main.frag", own("glow"));
		assertTrue(new File(project, "lib/glow/glow.glsl").exists());
		assertFalse(new File(project, "shader-project.json").exists());
	}
}
