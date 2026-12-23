package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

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
import java.util.Map;
import java.util.Set;

/**
 * The examples lie in folders by subject. Each builds where it lies, and
 * after Save a copy, and after a second one; a copy reads only files that
 * came along or were there.
 */
public class ExamplesCopyTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void everyExampleBuildsAfterACopyAndAfterASecond()
			throws IOException {
		DirectoryProjectFiles examples = new DirectoryProjectFiles(
				ExamplesTest.folder());
		Library library = library();
		List<ProjectPath> shaders = ExamplesTest.shaders();
		assertEquals(32, shaders.size());
		for (ProjectPath shader : shaders) {
			Preparation lying = prepare(examples, shader);
			assertBuilds(shader.toString(), lying);
			for (int time = 0; time < 2; ++time) {
				Set<String> there = files(library.folder());
				Made copy = copy(library, examples, shader, lying);
				ProjectPath copied = copy.places().get(shader);
				Preparation made = prepare(new DirectoryProjectFiles(
						library.folder()), copied);
				assertBuilds(copied + " of " + shader, made);
				assertEquals(shader.toString(), lying.files().size(),
						made.files().size());
				assertEquals(shader.toString(), List.of(), copy.kept());
				Set<String> came = new HashSet<>();
				for (ProjectPath place : copy.places().values()) {
					came.add(place.toString());
				}
				for (ProjectPath read : made.files().keySet()) {
					assertTrue(copied + " reads " + read,
							came.contains(read.toString()) ||
									there.contains(read.toString()));
				}
			}
		}
	}

	@Test
	public void aFolderTakesItsNameBelowTheSubject() throws IOException {
		DirectoryProjectFiles examples = new DirectoryProjectFiles(
				ExamplesTest.folder());
		Library library = library();
		ProjectPath ink = path("Wallpapers/Ink/main.frag");
		Preparation lying = prepare(examples, ink);
		assertEquals(path("Ink/main.frag"),
				copy(library, examples, ink, lying).places().get(ink));
		assertEquals(path("Ink 2/main.frag"),
				copy(library, examples, ink, lying).places().get(ink));
		// Where it lay, the lines reached lib/ and textures/ two levels up.
		assertTrue(text(examples, "Wallpapers/Ink/ink.frag")
				.contains("#include \"../../lib/noise.glsl\""));
		assertTrue(text(library, "Ink 2/ink.frag")
				.contains("#include \"../lib/noise.glsl\""));
		assertTrue(text(library, "Ink 2/main.frag")
				.contains("#pragma se input \"../textures/noise.png\""));
		// Never more than the folder and what it reads.
		assertEquals(Set.of("Ink/main.frag", "Ink/ink.frag", "Ink/seed.frag",
						"Ink 2/main.frag", "Ink 2/ink.frag", "Ink 2/seed.frag",
						"lib/noise.glsl", "lib/color.glsl",
						"textures/noise.png"),
				files(library.folder()));
	}

	@Test
	public void aShaderOfOneFileStaysOneFile() throws IOException {
		DirectoryProjectFiles examples = new DirectoryProjectFiles(
				ExamplesTest.folder());
		Library library = library();
		ProjectPath horizon = path("Wallpapers/Horizon/main.frag");
		Preparation lying = prepare(examples, horizon);
		assertEquals(path("Horizon.frag"),
				copy(library, examples, horizon, lying).places()
						.get(horizon));
		assertEquals(path("Horizon 2.frag"),
				copy(library, examples, horizon, lying).places()
						.get(horizon));
		ProjectPath swirl = path("Patterns/Swirl/main.frag");
		Preparation turning = prepare(examples, swirl);
		assertEquals(path("Swirl.frag"),
				copy(library, examples, swirl, turning).places().get(swirl));
		assertTrue(text(examples, "Patterns/Swirl/main.frag")
				.contains("\"../../textures/noise.png\""));
		assertTrue(text(library, "Swirl.frag")
				.contains("\"textures/noise.png\""));
	}

	private static void assertBuilds(String name, Preparation preparation) {
		assertEquals(name, List.of(), preparation.diagnostics());
		assertNotNull(name, preparation.plan());
	}

	private static Preparation prepare(ProjectFiles files,
			ProjectPath shader) {
		return Preparation.prepare(files, shader, ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	// What Save a copy does: the shader and what it reads, as the app
	// asks for them, written where Library.places says.
	private record Made(Map<ProjectPath, ProjectPath> places,
			List<ProjectPath> kept) {
	}

	private static Made copy(Library library, ProjectFiles source,
			ProjectPath shader, Preparation lying) {
		List<ProjectPath> paths = new ArrayList<>();
		paths.add(shader);
		for (ProjectPath read : lying.files().keySet()) {
			if (!paths.contains(read)) {
				paths.add(read);
			}
		}
		Map<ProjectPath, ProjectPath> places = library.places(shader, paths, null);
		assertNotNull(places);
		Library.Copy copy = library.copy(places);
		for (ProjectPath path : paths) {
			ProjectFiles.Content content =
					(ProjectFiles.Content) source.read(path);
			assertTrue(path.toString(), copy.write(path, content.bytes(),
					null) instanceof ProjectStore.Done);
		}
		return new Made(places, copy.kept());
	}

	private Library library() throws IOException {
		File userFiles = temp.newFolder("user-files");
		return new Library(userFiles, temp.newFolder("files"));
	}

	private static String text(ProjectFiles files, String path) {
		return new String(((ProjectFiles.Content) files.read(
				path(path))).bytes(), StandardCharsets.UTF_8);
	}

	private static String text(Library library, String path)
			throws IOException {
		return new String(Files.readAllBytes(new File(library.folder(),
				path).toPath()), StandardCharsets.UTF_8);
	}

	private static Set<String> files(File folder) {
		Set<String> names = new HashSet<>();
		collect(folder, "", names);
		return names;
	}

	private static void collect(File dir, String prefix, Set<String> into) {
		File[] files = dir.listFiles();
		if (files == null) {
			return;
		}
		for (File file : files) {
			if (file.isDirectory()) {
				collect(file, prefix + file.getName() + "/", into);
			} else {
				into.add(prefix + file.getName());
			}
		}
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
