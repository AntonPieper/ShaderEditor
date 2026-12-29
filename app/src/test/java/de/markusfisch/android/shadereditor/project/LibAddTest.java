package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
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
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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

	private LibraryAdding.Look look(String file, LibraryAdding.Source source)
			throws LibraryAdding.Refused {
		return LibraryAdding.look(files(), ProjectPath.of(file), path -> null,
				source);
	}

	// As the sheet does when nothing else is ticked.
	private LibraryAdding.Added add(String file, LibraryAdding.Source source)
			throws LibraryAdding.Refused {
		return LibraryAdding.add(files(), ProjectPath.of(file), path -> null,
				source, List.of(look(file, source).entry()));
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

	// What a person meets has words in their language, not only English.
	@Test
	public void whyNothingIsAddedIsWordedForTheReader() throws Exception {
		project("Sunset/main.frag", "void main() {}\n",
				"Sunset/util.glsl", "float u;\n", "loose.glsl", "float l;\n",
				"bad/bad.glsl", "#include \"../x.glsl\"\n",
				"needs/needs.glsl", "#include <rain/rain.glsl>\n",
				"empty/readme.txt", "x", "typo/typo.glsl", "float t;\n",
				"typo/shader-project.json", "{",
				"Sunset/lib/noise/noise.glsl", "float mine;\n");
		libraries("noise/noise.glsl", "float n;\n");
		List<LibraryAdding.Source> sources = List.of(own("bad"), own("needs"),
				own("empty"), own("typo"),
				own("needs", "needs/needs.glsl"), source("noise"));
		for (LibraryAdding.Source source : sources) {
			try {
				add("Sunset/main.frag", source);
				fail("added " + source.name());
			} catch (LibraryAdding.Refused e) {
				assertNotEquals(e.getMessage(), Said.Kind.REASON,
						e.said().kind());
			}
		}
		try {
			add("loose.glsl", "noise");
			fail("added to an include");
		} catch (LibraryAdding.Refused e) {
			assertNotEquals(e.getMessage(), Said.Kind.REASON,
					e.said().kind());
		}
	}

	@Test
	public void onlyTheLibraryItselfIsThereToBeRemoved() throws Exception {
		project("Sunset/main.frag", "void main() {}\n");
		libraries("noise/noise.glsl", "float n;\n");
		assertNull(look("Sunset/main.frag", source("noise")).there());
		add("Sunset/main.frag", "noise");
		assertEquals(ProjectPath.of("Sunset/lib/noise"),
				look("Sunset/main.frag", source("noise")).there());

		// One's own folder that has the name.
		project("Sunset/main.frag", "void main() {}\n",
				"Sunset/lib/noise/noise.glsl", "float mine;\n");
		LibraryAdding.Look foreign = look("Sunset/main.frag", source("noise"));
		assertNotNull(foreign.taken());
		assertNull(foreign.there());
	}

	@Test
	public void aPassItsIncludeBringsIsNotOffered() throws Exception {
		project("Sunset/main.frag", "void main() {}\n");
		libraries("noise/noise.glsl", "#ifndef N\n#define N\n" +
						"#pragma se input \"soft.frag\"\n" +
						"uniform sampler2D soft;\n#endif\n",
				"noise/soft.frag", "void main() {}\n",
				"noise/other.frag", "void main() {}\n");
		assertEquals(List.of(
				new LibraryAdding.Include("noise.glsl", List.of()),
				new LibraryAdding.Include("other.frag", List.of())),
				look("Sunset/main.frag", source("noise")).files());
	}

	@Test
	public void itsPassesAreOfferedToWhatRunsAndNotToAnInclude()
			throws Exception {
		project("Sunset/main.frag", "void main() {}\n",
				"Sunset/light.glsl", "float l;\n");
		libraries("noise/noise.glsl", "float n;\n",
				"noise/soft.frag", "void main() {}\n",
				"noise/main.frag", "void main() {}\n",
				"noise/demo/try.frag", "void main() {}\n");
		assertEquals(List.of(
				new LibraryAdding.Include("noise.glsl", List.of()),
				new LibraryAdding.Include("soft.frag", List.of())),
				look("Sunset/main.frag", source("noise")).files());
		assertEquals(List.of(
				new LibraryAdding.Include("noise.glsl", List.of())),
				look("Sunset/light.glsl", source("noise")).files());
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
				"\"shadereditor/noise@2\"}}\n",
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
		assertEquals(text, "shadereditor/noise@2",
				read.libraries().get("noise"));
		return text;
	}

	@Test
	public void aManifestThatIsThereGetsOneEntry() throws Exception {
		String manifest = "{\n  \"entry\": \"a.frag\",\n  \"libraries\": " +
				"{\n    \"mine\": \"../mine\"\n  }\n}\n";
		assertEquals(manifest.replace("\"../mine\"", "\"../mine\",\n    " +
				"\"noise\": \"shadereditor/noise@2\""), named(manifest));
		for (String odd : new String[]{" { } ", "{\"libraries\" : { } }",
				"{\r\n\t\"entry\":\"main.frag\"\r\n}\r\n"}) {
			named(odd);
		}
	}

	@Test
	public void anEntryWhoseFolderIsGoneIsReplaced() throws Exception {
		for (String there : new String[]{"noise", "Noise"}) {
			assertEquals("{\"libraries\": {\"noise\": " +
							"\"shadereditor/noise@2\"}}",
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
					source("noise"), List.of("noise.glsl"));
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
				why.contains("shadereditor/noise@2"));
		project("main.frag", "", "lib/noise/noise.glsl", "other");
		why = refusal("main.frag", "noise");
		assertTrue(why, why.contains("lib/noise was there already"));
		// It may be the user's own work.
		assertTrue(why, why.endsWith("rename it to add this one"));
	}

	@Test
	public void aShaderInNoProjectIsToldWhereItWouldMove() throws Exception {
		libraries("noise/noise.glsl", "");
		project("Sunset.frag", "", "part.glsl", "", "Sunset.vert", "");
		assertEquals(new LibraryAdding.Home(
				ProjectPath.of("Sunset/main.frag"), true),
				look("Sunset.frag", source("noise")).home());
		for (String file : new String[]{"part.glsl", "Sunset.vert"}) {
			try {
				look(file, source("noise"));
				fail(file);
			} catch (LibraryAdding.Refused e) {
				assertEquals("add noise to the shader that uses this file",
						e.getMessage());
			}
		}
		// A storage that cannot move refuses before anything changes.
		DirectoryProjectFiles files = files();
		ProjectStore stuck = (ProjectStore) Proxy.newProxyInstance(
				ProjectStore.class.getClassLoader(),
				new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> method.getName().equals("offers")
						? ProjectStore.Offers.NONE
						: method.invoke(files, args));
		try {
			LibraryAdding.look(stuck, ProjectPath.of("Sunset.frag"),
					path -> null, source("noise"));
			fail("moves");
		} catch (LibraryAdding.Refused e) {
			assertEquals("this storage cannot move files: put the shader " +
					"into a folder of its own as main.frag", e.getMessage());
		}
		assertEquals(List.of("Sunset.frag", "Sunset.vert", "part.glsl"),
				all(project, ""));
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
		assertEquals("lib/noise/more.glsl was changed since",
				added.takeBack(files()).english());
		assertTrue(new File(project, "lib/noise/noise.glsl").isFile());
	}

	@Test
	public void everyBundledLibraryCanBeAdded() throws Exception {
		libraries = new File("src/debug/assets/libraries");
		for (String name : libraries.list((folder, file) ->
				new File(folder, file).isDirectory())) {
			project("main.frag", "");
			// Two have no file of their own name: the first is written.
			String entry = name.equals("sense") ? "attitude"
					: name.equals("was") ? "touch" : name;
			assertEquals(List.of(name + "/" + entry + ".glsl"),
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
						"new_library.txt").toPath()), StandardCharsets.UTF_8),
				new String(Files.readAllBytes(new File(raw,
						"new_library_main.txt").toPath()),
						StandardCharsets.UTF_8).replace("%s", "glow"));
		assertTrue(read("glow/main.frag")
				.contains("#include \"glow.glsl\""));
		assertEquals(List.of("glow/glow.glsl"),
				add("Sunset/main.frag", own("glow")).includes());
		assertFalse(new File(project, "Sunset/lib/glow/main.frag").exists());
	}

	@Test
	public void aNewLibraryThatFailsHalfwayLeavesNothing() throws Exception {
		project("main.frag", "");
		DirectoryProjectFiles disk = files();
		ProjectStore full = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return disk.read(path);
			}

			@Override
			public Listing list(ProjectPath folder) {
				return disk.list(folder);
			}

			@Override
			public Change createFolder(ProjectPath folder) {
				return disk.createFolder(folder);
			}

			@Override
			public Change delete(ProjectPath path) {
				return disk.delete(path);
			}

			@Override
			public Change write(ProjectPath path, byte[] bytes, String at) {
				return path.getFileName().equals("main.frag")
						? new Refused(Refusal.FAILED, "no space left")
						: disk.write(path, bytes, at);
			}
		};
		assertTrue(LibraryAdding.create(full, ProjectPath.of("glow"), "", "")
				instanceof ProjectStore.Refused);
		assertFalse(new File(project, "glow").exists());
	}

	// Copied from elsewhere, a needed one has no line in the manifest.
	@Test
	public void whatItsLibHoldsAndItsFilesNameComesAlong() throws Exception {
		project("Sunset/main.frag", "", "glow/glow.glsl",
				"#include <sdf/sdf.glsl>\n", "glow/lib/sdf/sdf.glsl",
				"#include <ease/ease.glsl>\n", "glow/lib/ease/ease.glsl", "",
				"glow/lib/unused/unused.glsl", "");
		assertEquals(List.of("sdf", "ease"),
				look("Sunset/main.frag", own("glow")).needed());
		add("Sunset/main.frag", own("glow"));
		assertTrue(new File(project, "Sunset/lib/ease/ease.glsl").exists());
		assertFalse(new File(project, "Sunset/lib/unused").exists());
		assertEquals("{\"libraries\": {\"glow\": \"../glow\"}}\n",
				read("Sunset/shader-project.json"));
	}

	@Test
	public void aNameAnIncludeCannotSayIsRefused() throws Exception {
		project("main.frag", "", "a>b/x.glsl", "", "c/c>d.glsl", "");
		assertEquals("an include cannot say \"a>b\"; rename it",
				why("main.frag", own("a>b")));
		assertEquals("an include cannot say \"c>d.glsl\"; rename it",
				why("main.frag", own("c")));
	}

	// Its own lib/ is what comes along, not part of its 512 files.
	@Test
	public void theFilesOfItsLibDoNotCount() throws Exception {
		project("Sunset/main.frag", "", "glow/glow.glsl", "");
		for (int i = 0; i <= ZipProjectFiles.LIMITS.entries(); ++i) {
			put(project, "glow/lib/other/f" + i + ".glsl", "");
		}
		assertTrue(add("Sunset/main.frag", own("glow")).copied());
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
	public void anOwnFolderBringsWhatItsLibHoldsAsItsManifestNamesIt()
			throws Exception {
		libraries("noise/noise.glsl", "float n;\n");
		project("Sunset/main.frag", "", "LICENSE", "top", "mine/NOTICE", "near",
				"mine/glow/lights.glsl", "#include <sdf/sdf.glsl>\n" +
						"#include <noise/noise.glsl>\n",
				"mine/glow/main.frag", "", "mine/glow/shader-project.json",
				"{\"libraries\": {\"sdf\": \"../sdf\", " +
						"\"noise\": \"shadereditor/noise@2\"}}",
				"mine/glow/lib/sdf/sdf.glsl", "// Shapes.\nfloat disc(vec2 p) " +
						"{ return 1.0; }\n",
				"mine/glow/lib/noise/noise.glsl", "float n;\n");
		LibraryAdding.Look look = look("Sunset/main.frag", own("mine/glow"));
		assertEquals("lights.glsl", look.entry());
		assertEquals(List.of("sdf", "noise"), look.needed());
		assertNull(look.comment());
		assertNull(look.taken());
		LibraryAdding.Look sdf = look("Sunset/main.frag",
				own("mine/glow/lib/sdf"));
		assertEquals("Shapes.", sdf.comment());
		assertEquals(List.of("disc"), sdf.files().get(0).functions());
		LibraryAdding.Added added = add("Sunset/main.frag", own("mine/glow"));
		assertEquals(List.of("glow/lights.glsl"), added.includes());
		assertEquals("near", read("Sunset/lib/glow/NOTICE"));
		assertFalse(new File(project, "Sunset/lib/glow/LICENSE").exists());
		assertFalse(new File(project, "Sunset/lib/sdf/NOTICE").exists());
		assertFalse(new File(project, "Sunset/lib/glow/lib").exists());
		assertEquals("{\"libraries\": {\"glow\": \"../mine/glow\", " +
				"\"sdf\": \"../mine/sdf\", \"noise\": " +
				"\"shadereditor/noise@2\"}}\n",
				read("Sunset/shader-project.json"));
		assertNull(added.takeBack(files()));
		assertFalse(new File(project, "Sunset/lib").exists());
	}

	@Test
	public void theCodeExampleOfALibrarysCommentStaysLinesOfCode()
			throws Exception {
		libraries();
		project("Sunset.frag", "", "mine/noiselib/noise.glsl",
				"// Noise for pictures.\n// Use it like this:\n" +
						"//   float n = noise(uv * 8.0);\n" +
						"//   color = vec4(vec3(n), 1.0);\n" +
						"float noise(vec2 p) { return 0.0; }\n");
		String comment = look("Sunset.frag", own("mine/noiselib")).comment();
		assertTrue(comment, comment.contains("\nfloat n = noise(uv * 8.0);\n" +
				"color = vec4(vec3(n), 1.0);\n"));
	}

	private static String said(String... lines) {
		return IncludedNames.commentWithCode(List.of(lines));
	}

	// What is indented and no code: as LYGIA, licences and tables have it.
	@Test
	public void indentedWordsOfACommentAreNoCode() {
		for (String[] words : new String[][]{
				{"/*", "contributors: Ann", "description: |",
						"    Gamma, as in Photoshop.",
						"    From Bo (http://b.org/?p=94)",
						"use: gamma(<vec3> color)", "*/"},
				{"/** Noise.", " * @param p the place, in units, that",
						" *          is asked for", " */"},
				{"// MIT License", "//   Copyright (c) 2020 Ann; all rights",
						"//   reserved"},
				{"// Kinds:", "//   0  sky, far (never near)",
						"//   1  sea"},
				{"// - one;", "//   goes on", "//   1. two;"},
				{"// +----+", "//   |  |", "//   +--+"}}) {
			assertEquals(IncludedNames.comment(List.of(words)), said(words));
		}
	}

	@Test
	public void codeOfACommentKeepsItsLinesAndTheWordsTheirs() {
		assertEquals("Use:\n```\nif (a) {\n    b = 1.0;\n}\n```\nThat is all.",
				said("/* Use:", "     if (a) {", "         b = 1.0;",
						"     }", "   That is all. */"));
		assertEquals("Use:\n```\nx = f(p,\n  q)\n```", said("/** Use:",
				" *   x = f(p,", " *     q)", " */"));
		assertEquals("Use:\n```\nany words\n\nmore\n```\nEnd.", said("// Use:",
				"// ```glsl", "// any words", "//", "// more", "// ```",
				"// End."));
		// The tags of a doc comment read as they do without code.
		assertEquals("Noise.\n```\nn = noise(p);\n```\np: the place",
				said("/**", " * Noise.", " *   n = noise(p);",
						" * @param p the place", " */"));
		assertEquals("```\nx\n```", said("// ```", "// x", "// ```", "",
				"// Another."));
		// One that never ends.
		assertEquals("Use:\n```\nx\n```", said("// Use:", "// ```", "// x"));
	}

	@Test
	public void aNeededNameTakenIsSaidBeforeAdding() throws Exception {
		libraries("noise/noise.glsl", "");
		project("Sunset/main.frag", "", "Sunset/lib/far/far.glsl", "",
				"Sunset/shader-project.json",
				"{\"libraries\": {\"far\": \"bob/far@7\"}}",
				"a/a.glsl", "#include <far/far.glsl>\n", "a/lib/far/far.glsl", "",
				"a/shader-project.json",
				"{\"libraries\": {\"far\": \"anna/far@1\"}}");
		LibraryAdding.Look look = look("Sunset/main.frag", own("a"));
		assertTrue(look.taken().english(),
				look.taken().english().contains("bob/far@7"));
		assertTrue(look.needed().isEmpty());
		assertTrue(why("Sunset/main.frag", own("a")).contains("bob/far@7"));
		// The very library that is needed is neither taken nor comes along.
		put(project, "Sunset/shader-project.json",
				"{\"libraries\": {\"far\": \"anna/far@1\"}}");
		look = look("Sunset/main.frag", own("a"));
		assertNull(look.taken());
		assertTrue(look.needed().isEmpty());
	}

	// It stays, and is said: SPEC 8.1.
	@Test
	public void oneThatIsThereInAnOlderVersionIsSaid() throws Exception {
		libraries("noise/noise.glsl", "");
		project("main.frag", "", "shader-project.json",
				"{\"libraries\": {\"mist\": \"tim/mist@2\"}}",
				"lib/mist/mist.glsl", "float old;\n");
		put(libraries, "clouds/clouds.glsl", "#include <mist/mist.glsl>\n",
				"clouds/shader-project.json",
				"{\"libraries\": {\"mist\": \"tim/mist@3\"}}",
				"clouds/lib/mist/mist.glsl", "float mist;\n");
		ProjectPath at = ProjectPath.of("clouds");
		LibraryAdding.Source clouds = new LibraryAdding.Source(store(), at,
				"clouds", "mira/clouds@1", false, Set.of());
		LibraryAdding.Look look = look("main.frag", clouds);
		assertNull(look.taken());
		assertEquals(List.of(new LibraryAdding.Older("mist", 2, 3)),
				look.older());
		add("main.frag", clouds);
		assertEquals("float old;\n", read("lib/mist/mist.glsl"));
		put(project, "shader-project.json",
				"{\"libraries\": {\"mist\": \"tim/mist@3\"}}");
		assertEquals(List.of(), look("main.frag", clouds).older());
	}

	// Its files were deleted one by one, and the folders stayed.
	@Test
	public void anEmptyFolderIsFilledWhateverTheManifestSaysOfIt()
			throws Exception {
		libraries("clouds/clouds.glsl", "#include <mist/mist.glsl>\n",
				"clouds/shader-project.json",
				"{\"libraries\": {\"mist\": \"tim/mist@3\"}}",
				"clouds/lib/mist/mist.glsl", "float mist;\n");
		LibraryAdding.Source clouds = new LibraryAdding.Source(store(),
				ProjectPath.of("clouds"), "clouds", "mira/clouds@3", false,
				Set.of());
		project("main.frag", "", "shader-project.json",
				"{\"libraries\": {\"clouds\": \"mira/clouds@1\"," +
						"\"mist\": \"tim/mist@1\"}}");
		assertTrue(new File(project, "lib/clouds/more").mkdirs());
		assertTrue(new File(project, "lib/mist").mkdirs());
		LibraryAdding.Look look = look("main.frag", clouds);
		assertNull(look.there());
		assertEquals(List.of("mist"), look.needed());
		LibraryAdding.Added added = add("main.frag", clouds);
		assertTrue(added.copied());
		assertEquals("float mist;\n", read("lib/mist/mist.glsl"));
		assertEquals(Map.of("clouds", "mira/clouds@3", "mist", "tim/mist@3"),
				added.names());
		assertNull(added.takeBack(files()));
		assertFalse(new File(project, "lib/clouds/clouds.glsl").exists());
	}

	// It may be a whole older version: only the sheet of an update may put
	// other files there, which names them.
	@Test
	public void aPartOfAnotherVersionStaysAsItIs() throws Exception {
		libraries("clouds/clouds.glsl", "float c;\n", "clouds/more.glsl",
				"float m;\n");
		project("main.frag", "", "lib/clouds/clouds.glsl", "float c;\n",
				"shader-project.json",
				"{\"libraries\": {\"clouds\": \"mira/clouds@1\"}}");
		assertFalse(add("main.frag", new LibraryAdding.Source(store(),
				ProjectPath.of("clouds"), "clouds", "mira/clouds@3", false,
				Set.of())).copied());
		assertFalse(new File(project, "lib/clouds/more.glsl").exists());
	}

	// Where no path can say where it came from: at the top of the folder
	// opened, as here, or in another folder.
	@Test
	public void theSameFilesAreTheLibraryWhereTheManifestNamesNone()
			throws Exception {
		libraries("noise/noise.glsl", "");
		project("main.frag", "", "blur.frag", "", "glow/glow.glsl",
				"#include <sdf/sdf.glsl>\n", "glow/shader-project.json",
				"{\"libraries\": {\"sdf\": \"../sdf\"}}",
				"glow/lib/sdf/sdf.glsl", "float s;\n",
				"sdf/sdf.glsl", "float s;\n");
		add("main.frag", own("sdf"));
		add("main.frag", own("glow"));
		assertEquals(List.of("glow/glow.glsl"),
				add("blur.frag", own("glow")).includes());
		put(project, "lib/glow/glow.glsl", "edited");
		assertTrue(why("blur.frag", own("glow")).contains("there already"));
	}

	@Test
	public void aFileTheCopyThereLacksIsNotIncluded() throws Exception {
		libraries("noise/noise.glsl", "");
		project("Sunset/main.frag", "", "glow/glow.glsl", "");
		add("Sunset/main.frag", own("glow"));
		put(project, "glow/soft.glsl", "");
		try {
			LibraryAdding.add(files(), ProjectPath.of("Sunset/main.frag"),
					path -> null, own("glow"), List.of("soft.glsl"));
			fail("included");
		} catch (LibraryAdding.Refused e) {
			assertEquals("Sunset/lib/glow/soft.glsl is not there; lib/glow " +
					"stayed as it is; rename lib/glow, then add the library " +
					"again",
					e.getMessage());
		}
	}

	// A folder opened that is itself the library, not the project's.
	@Test
	public void theTopOfAnotherFolderIsALibraryOfItsName() throws Exception {
		libraries("glow.glsl", "float g;\n", "shader-project.json", "{}");
		project("main.frag", "");
		LibraryAdding.Source top = new LibraryAdding.Source(store(), null,
				"glow", null, false, Set.of());
		assertEquals(List.of("glow/glow.glsl"),
				add("main.frag", top).includes());
		assertEquals("float g;\n", read("lib/glow/glow.glsl"));
	}

	@Test
	public void aFileNamedOutsideRefusesWithItsLine() throws Exception {
		libraries("noise/noise.glsl", "");
		for (String line : new String[]{"#include \"../other.glsl\"",
				"#include \"../../../up.glsl\"", "#include <../color.glsl>",
				"#include \"main.frag\"",
				"#pragma se input \"../p.png\"\nuniform sampler2D p;",
				"#pragma se loop 2 \"bad.glsl\" \"../b.frag\""}) {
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
		assertEquals("a needs far. Open a, add far to it, then add a",
				why("main.frag", own("a")));
		// Gone while the page was open.
		assertEquals("Could not read gone", why("main.frag", own("gone")));
		assertEquals("a/shader-project.json has unsaved changes; save it first",
				why("main.frag", own("a", "a/shader-project.json")));
		assertEquals("a/a.glsl has unsaved changes; save it first",
				why("main.frag", own("a", "a/a.glsl")));
		put(project, "a/shader-project.json", "{broken");
		assertTrue(why("main.frag", own("a"))
				.startsWith("a/shader-project.json line 1:"));
		// Another library of the name is there.
		put(project, "a/shader-project.json", "{}", "lib/a/a.glsl", "",
				"shader-project.json",
				"{\"libraries\": {\"a\": \"anna/a@2\"}}");
		assertTrue(why("main.frag", own("a")).contains("anna/a@2"));
	}

	// Listing stops at the limit, on the queue that also saves.
	@Test
	public void aFolderTooLargeIsNotListedToItsEnd() throws Exception {
		project("main.frag", "");
		for (int i = 0; i < 100; ++i) {
			for (int j = 0; j < 10; ++j) {
				put(project, "many/d" + i + "/f" + j + ".glsl", "");
			}
		}
		int[] lists = {0};
		DirectoryProjectFiles disk = files();
		ProjectStore counting = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return disk.read(path);
			}

			@Override
			public Listing list(ProjectPath folder) {
				++lists[0];
				return disk.list(folder);
			}
		};
		try {
			look("main.frag", new LibraryAdding.Source(counting,
					ProjectPath.of("many"), "many", null, true, Set.of()));
			fail("looked");
		} catch (LibraryAdding.Refused e) {
			assertTrue(e.getMessage(), e.getMessage().contains("more than"));
		}
		// Ten files a folder, and the folders above them.
		assertTrue("listed " + lists[0],
				lists[0] < ZipProjectFiles.LIMITS.entries() / 10 + 5);
	}

	@Test
	public void aShaderNamedNoticeIsNoNotice() throws Exception {
		project("Sunset/main.frag", "", "notice.frag", "", "NOTICE.md", "n",
				"glow/glow.glsl", "");
		add("Sunset/main.frag", own("glow"));
		assertFalse(new File(project, "Sunset/lib/glow/notice.frag").exists());
		assertTrue(new File(project, "Sunset/lib/glow/NOTICE.md").exists());
	}

	@Test
	public void aProjectAtTheTopHasNoPathToItsOwnFolders() throws Exception {
		libraries("noise/noise.glsl", "");
		project("main.frag", "", "glow/glow.glsl", "");
		add("main.frag", own("glow"));
		assertTrue(new File(project, "lib/glow/glow.glsl").exists());
		assertFalse(new File(project, "shader-project.json").exists());
	}

	// Two libraries of others that need one of the app's, each with its own
	// copy: the one that is there stays, whichever is older, and is told.
	@Test
	public void aLibraryTwoNeedStaysInTheVersionThatIsThere()
			throws Exception {
		String[] versions = {"@1", "@2"};
		for (String first : versions) {
			project("Sunset/main.frag", "void main() {}\n");
			libraries("glow/glow.glsl", "#include <noise/noise.glsl>\n",
					"glow/lib/noise/noise.glsl", "float first;\n",
					"glow/shader-project.json", "{\"libraries\": " +
							"{\"noise\": \"shadereditor/noise" + first + "\"}}",
					"fog/fog.glsl", "#include <noise/noise.glsl>\n",
					"fog/lib/noise/noise.glsl", "float second;\n",
					"fog/shader-project.json", "{\"libraries\": " +
							"{\"noise\": \"shadereditor/noise" + (first.equals(
							"@1") ? "@2" : "@1") + "\"}}");
			add("Sunset/main.frag", published("glow"));
			LibraryAdding.Look look = look("Sunset/main.frag",
					published("fog"));
			assertNull(look.taken());
			assertEquals(first.equals("@1") ? List.of(
					new LibraryAdding.Older("noise", 1, 2)) : List.of(),
					look.older());
			add("Sunset/main.frag", published("fog"));
			assertEquals("float first;\n",
					read("Sunset/lib/noise/noise.glsl"));
			assertEquals("shadereditor/noise" + first, ProjectManifest.parse(
					read("Sunset/shader-project.json")).value().libraries()
					.get("noise"));
		}
	}

	private LibraryAdding.Source published(String name) {
		return new LibraryAdding.Source(store(), ProjectPath.of(name), name,
				"mira/" + name + "@1", false, Set.of());
	}
}
