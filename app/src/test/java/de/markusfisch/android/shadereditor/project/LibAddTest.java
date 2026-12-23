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
import java.util.List;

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

	private LibraryAdding.Source source(String name) {
		return new LibraryAdding.Source(
				new DirectoryProjectFiles(libraries), ProjectPath.of(name),
				name, "shadereditor/" + name + "@1");
	}

	private LibraryAdding.Added add(String file, String name)
			throws LibraryAdding.Refused {
		return LibraryAdding.add(files(), ProjectPath.of(file), path -> null,
				source(name));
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
		assertEquals("noise/noise.glsl", added.include());
		assertNull(added.edit());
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

	@Test
	public void aManifestThatIsThereGetsOneChange() throws Exception {
		String manifest = "{\n  \"entry\": \"a.frag\",\n  \"libraries\": " +
				"{\n    \"mine\": \"../mine\"\n  }\n}\n";
		project("shader-project.json", manifest, "a.frag", "");
		libraries("noise/noise.glsl", "");
		LibraryAdding.Added added = add("a.frag", "noise");
		ProjectManifest.Edit edit = added.edit();
		String changed = manifest.substring(0, edit.start()) + edit.text() +
				manifest.substring(edit.end());
		assertEquals(manifest.replace("\"../mine\"", "\"../mine\",\n    " +
				"\"noise\": \"shadereditor/noise@1\""), changed);
		// The document writes it, not the adding.
		assertEquals(manifest, read("shader-project.json"));
	}

	@Test
	public void theTextBeingEditedIsTheManifest() throws Exception {
		project("shader-project.json", "{}", "main.frag", "");
		libraries("noise/noise.glsl", "");
		LibraryAdding.Added added = LibraryAdding.add(files(),
				ProjectPath.of("main.frag"),
				path -> "{\"entry\": \"main.frag\"}",
				source("noise"));
		assertNotNull(added.edit());
		assertTrue(added.edit().text().contains("noise"));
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
		assertEquals("noise/noise.glsl", again.include());
		assertNull(again.edit());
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
			assertEquals(name + "/" + name + ".glsl",
					add("main.frag", name).include());
		}
	}
}
