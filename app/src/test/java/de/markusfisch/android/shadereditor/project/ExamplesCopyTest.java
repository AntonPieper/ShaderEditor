package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

	// A copy is a whole project: all of the example's folder, none of it
	// reaching above.
	@Test
	public void everyExampleBuildsAfterACopyAndAfterASecond()
			throws IOException {
		DirectoryProjectFiles examples = new DirectoryProjectFiles(
				ExamplesTest.folder());
		Library library = library();
		List<ProjectPath> shaders = ExamplesTest.shaders();
		assertEquals(39, shaders.size());
		for (ProjectPath shader : shaders) {
			Preparation lying = prepare(examples, shader);
			assertBuilds(shader.toString(), lying);
			for (int time = 0; time < 2; ++time) {
				Set<String> there = files(library.folder());
				Made copy = copy(library, examples, shader);
				String example = shader.toString().substring(0,
						shader.toString().lastIndexOf('/'));
				assertEquals(shader.toString(), files(new File(
						ExamplesTest.folder(), example)).size(),
						copy.places().size());
				for (ProjectPath place : copy.places().values()) {
					if (!place.getFileName().endsWith(".png")) {
						assertFalse(place + " leaves its folder",
								text(library, place.toString())
										.contains("\"../"));
					}
				}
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
		assertEquals(path("Ink/main.frag"),
				copy(library, examples, ink).places().get(ink));
		assertEquals(path("Ink 2/main.frag"),
				copy(library, examples, ink).places().get(ink));
		Set<String> expected = new HashSet<>();
		for (String folder : List.of("Ink/", "Ink 2/")) {
			for (String file : List.of("main.frag", "ink.frag", "flow.frag",
					"seed.frag",
					"shader-project.json", "textures/noise.png",
					"lib/noise/noise.glsl", "lib/noise/LICENSE",
					"lib/color/color.glsl", "lib/color/LICENSE")) {
				expected.add(folder + file);
			}
		}
		assertEquals(expected, files(library.folder()));
	}

	@Test
	public void aShaderOfOneFileStaysOneFile() throws IOException {
		DirectoryProjectFiles examples = new DirectoryProjectFiles(
				ExamplesTest.folder());
		Library library = library();
		ProjectPath horizon = path("Wallpapers/Horizon/main.frag");
		assertEquals(path("Horizon.frag"),
				copy(library, examples, horizon).places().get(horizon));
		assertEquals(path("Horizon 2.frag"),
				copy(library, examples, horizon).places().get(horizon));
	}

	// As one with a main.frag: its folder goes along and names it there.
	@Test
	public void aMainShaderTheManifestNamesTakesItsFolder()
			throws IOException {
		File from = temp.newFolder("from");
		for (String[] file : new String[][]{
				{"Pond/wide.frag", "#include \"noise.glsl\"\nvoid main() {}\n"},
				{"Pond/noise.glsl", ""},
				{"Pond/shader-project.json", "{\"entry\": \"wide.frag\"}"},
				{"Dot/dot.frag", "void main() {}\n"},
				{"Dot/shader-project.json", "{\"entry\": \"dot.frag\"}"}}) {
			File at = new File(from, "Sea/" + file[0]);
			at.getParentFile().mkdirs();
			Files.write(at.toPath(), file[1].getBytes(
					StandardCharsets.UTF_8));
		}
		DirectoryProjectFiles source = new DirectoryProjectFiles(from);
		Library library = library();
		copy(library, source, path("Sea/Pond/wide.frag"));
		copy(library, source, path("Sea/Dot/dot.frag"));
		assertEquals(Set.of("Pond/wide.frag", "Pond/noise.glsl",
				"Pond/shader-project.json", "Dot.frag"),
				files(library.folder()));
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

	private static Made copy(Library library, ProjectStore source,
			ProjectPath shader) throws IOException {
		List<ProjectPath> paths = new ArrayList<>();
		for (String path : Sharing.of(source, shader, shader,
				BuiltinNames.ALL).files().keySet()) {
			paths.add(path(path));
		}
		Map<ProjectPath, ProjectPath> places = library.places(shader,
				shader.getFolder(), paths, null, OwnNumbers.NONE);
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
