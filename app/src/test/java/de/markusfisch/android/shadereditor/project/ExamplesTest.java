package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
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
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.adapter.Samples;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Readme;

public class ExamplesTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	/** The folder of the bundled examples, as the app opens it. */
	public static File folder() {
		String relative = "src/debug/assets/examples";
		for (String base : new String[]{".", "app"}) {
			File dir = new File(base, relative);
			if (dir.isDirectory()) {
				return dir;
			}
		}
		throw new AssertionError("Cannot find " + relative + " from " +
				new File(".").getAbsolutePath());
	}

	/** Every file of the examples that runs, by its path. */
	public static List<ProjectPath> shaders() {
		List<ProjectPath> shaders = new ArrayList<>();
		collect(folder(), "", shaders);
		return shaders;
	}

	// The GLSL ES version each file of an example is in where it says
	// none, as the editor reads it, by its name in BundledShaders.
	public static Map<String, Integer> includedVersions() {
		Map<String, Integer> versions = new HashMap<>();
		DirectoryProjectFiles files = new DirectoryProjectFiles(folder());
		for (ProjectPath entry : shaders()) {
			RenderPlan plan = Preparation.prepare(files, entry,
					ProjectLimits.DEFAULT, BuiltinNames.ALL).plan();
			if (plan == null) {
				continue;
			}
			BuiltTrees trees = BuiltTrees.of(plan, null);
			for (RenderPlan.Program program : plan.programs()) {
				for (SourceLocation at : program.sourceMap().lines()) {
					if (at.isGenerated() || at.includedFrom() == null) {
						continue;
					}
					versions.merge("examples/" + at.file(), IncludedNames.of(
							trees, at.file()).version(at.file()), Math::max);
				}
			}
		}
		return versions;
	}

	@Test
	public void everyExamplePreparesWithoutAWarning() {
		DirectoryProjectFiles files = new DirectoryProjectFiles(folder());
		List<ProjectPath> shaders = shaders();
		assertFalse(shaders.isEmpty());
		for (ProjectPath shader : shaders) {
			Preparation preparation = Preparation.prepare(files, shader,
					ProjectLimits.DEFAULT, BuiltinNames.ALL);
			assertEquals(shader.toString(), List.of(),
					preparation.diagnostics());
			assertNotNull(shader.toString(), preparation.plan());
		}
	}

	// GLSL ES 1.00 (Appendix A) promises only loops with a constant bound.
	@Test
	public void noLoopIsBoundByTheNumberOfFingers() throws IOException {
		Pattern loop = Pattern.compile("\\bfor\\s*\\([^)]*\\bpointerCount\\b");
		for (ProjectPath shader : shaders()) {
			assertFalse(shader.toString(), loop.matcher(text(
					new File(folder(), shader.toString()))).find());
		}
	}

	/** The libraries the examples have their copies from. */
	private static File[] libraries() {
		File[] libraries = new File(folder().getParentFile(), "libraries")
				.listFiles(File::isDirectory);
		assertNotNull(libraries);
		return libraries;
	}

	// GLSL leaves smoothstep with the larger edge first undefined. A
	// library's copy in lib/ changes with its library's next version.
	@Test
	public void noSmoothstepHasItsLargerEdgeFirst() throws IOException {
		String number = "(-?(?:\\d+\\.?\\d*|\\.\\d+))";
		Pattern call = Pattern.compile("\\bsmoothstep\\(\\s*" + number +
				"\\s*,\\s*" + number + "\\s*,");
		List<File> sources = new ArrayList<>();
		collect(folder(), sources);
		collect(new File(folder().getParentFile().getParentFile()
				.getParentFile(), "main/res/raw"), sources);
		List<String> swapped = new ArrayList<>();
		for (File source : sources) {
			Matcher found = call.matcher(new String(
					Files.readAllBytes(source.toPath()),
					StandardCharsets.UTF_8));
			while (found.find()) {
				if (Double.parseDouble(found.group(1)) >
						Double.parseDouble(found.group(2))) {
					swapped.add(source.getName() + " in " +
							source.getParentFile().getName() + ": " +
							found.group());
				}
			}
		}
		assertEquals(List.of(), swapped);
	}

	private static void collect(File folder, List<File> sources) {
		for (File file : folder.listFiles()) {
			if (file.isDirectory()) {
				if (!file.getName().equals("lib")) {
					collect(file, sources);
				}
			} else if (file.getName().matches(".*\\.(frag|vert|glsl)")) {
				sources.add(file);
			}
		}
	}

	// Each example that uses a library has a whole copy in its lib/ and
	// names it in its manifest; a picture has the same bytes everywhere.
	@Test
	public void everyCopyIsEqualToItsLibrary() throws IOException {
		Map<String, File> libraries = new HashMap<>();
		for (File library : libraries()) {
			libraries.put(library.getName(), library);
			assertTrue(new File(library, "LICENSE").isFile());
			assertTrue(new File(library, "shader-project.json").isFile());
		}
		Map<String, byte[]> pictures = new HashMap<>();
		for (ProjectPath shader : shaders()) {
			File example = new File(folder(), shader.toString())
					.getParentFile();
			Set<String> named = new HashSet<>();
			File manifest = new File(example, "shader-project.json");
			if (manifest.isFile()) {
				ProjectManifest read = ProjectManifest.parse(text(manifest))
						.value();
				assertEquals(manifest.toString(), null, read.problem());
				read.libraries().forEach((name, source) -> {
					assertEquals("shadereditor/" + name + "@" +
							BundledVersions.version(name), source);
					named.add(name);
				});
			}
			File[] copies = new File(example, "lib").listFiles();
			Set<String> there = new HashSet<>();
			for (File copy : copies != null ? copies : new File[0]) {
				there.add(copy.getName());
				File library = libraries.get(copy.getName());
				assertNotNull(copy.toString(), library);
				List<String> files = new ArrayList<>(Arrays.asList(
						library.list()));
				// As Add library copies it.
				files.removeAll(List.of("shader-project.json", "main.frag",
						"lib"));
				assertEquals(copy.toString(), new HashSet<>(files),
						new HashSet<>(Arrays.asList(copy.list())));
				for (String name : files) {
					byte[] bytes = Files.readAllBytes(
							new File(library, name).toPath());
					assertArrayEquals(copy + "/" + name, bytes,
							Files.readAllBytes(new File(copy, name)
									.toPath()));
				}
			}
			assertEquals(shader.toString(), named, there);
			File[] textures = new File(example, "textures").listFiles();
			for (File texture : textures != null ? textures : new File[0]) {
				byte[] bytes = Files.readAllBytes(texture.toPath());
				byte[] first = pictures.putIfAbsent(texture.getName(), bytes);
				if (first != null) {
					assertArrayEquals(texture.toString(), first, bytes);
				}
			}
		}
	}

	// The passes of each source differ in the source only, and so do the
	// names a shader calls.
	@Test
	public void everySourceOfSpectrumIsAsTheMicrophone() throws IOException {
		File spectrum = new File(folder().getParentFile(),
				"libraries/spectrum");
		for (String source : new String[]{"playback", "sound"}) {
			String word = source.equals("sound") ? "soundSamples" : "playbackSamples";
			for (String pass : new String[]{"fft", "notes", "beat"}) {
				assertEquals(uncommented(new File(spectrum, pass + ".frag"))
								.replace(".frag\"", "-" + source + ".frag\"")
								.replace("microphoneSamples", word),
						uncommented(new File(spectrum,
								pass + "-" + source + ".frag")));
			}
			String code = text(new File(spectrum, source + ".glsl"));
			assertTrue(code, code.contains(source + "NoteAt(float x)") &&
					code.contains(source + "BeatNow()"));
		}
	}

	private static String uncommented(File file) throws IOException {
		return text(file).replaceAll("(?m)^//.*\n", "");
	}

	// Alone or side by side, in either language: what is included is read,
	// and no other source.
	@Test
	public void aShaderReadsTheSourcesItIncludesAndNoOther()
			throws IOException {
		File project = withSpectrum();
		Files.write(new File(project, "Song.frag").toPath(),
				"void main() { gl_FragColor = vec4(0.0); }\n"
						.getBytes(StandardCharsets.UTF_8));
		String[] words = {"microphoneSamples", "playbackSamples", "soundSamples"};
		String[] files = {"spectrum", "playback", "sound"};
		for (int some = 1; some < 8; ++some) {
			for (boolean es3 : new boolean[]{false, true}) {
				StringBuilder source = new StringBuilder(es3
						? "#version 300 es\nprecision mediump float;\n" +
								"out vec4 color;\n"
						: "precision mediump float;\n");
				StringBuilder sum = new StringBuilder("vec4(0.0)");
				Set<String> wanted = new HashSet<>();
				for (int i = 0; i < 3; ++i) {
					if ((some & 1 << i) != 0) {
						source.append("#include <spectrum/")
								.append(files[i]).append(".glsl>\n");
						sum.append(HEARD[i]);
						wanted.add(words[i]);
					}
				}
				if (wanted.contains("soundSamples")) {
					source.append("#pragma se sound \"Song.frag\"\n");
				}
				source.append("void main() { ").append(es3 ? "color"
						: "gl_FragColor").append(" = ").append(sum)
						.append("; }\n");
				Files.write(new File(project, "main.frag").toPath(),
						source.toString().getBytes(StandardCharsets.UTF_8));
				Preparation preparation = Preparation.prepare(
						new DirectoryProjectFiles(project),
						ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
						BuiltinNames.ALL);
				assertEquals(source.toString(), List.of(),
						preparation.diagnostics());
				Set<String> read = new HashSet<>();
				for (RenderPlan.Pass pass : preparation.plan().passes()) {
					for (RenderPlan.Input input : pass.inputs()) {
						if (input.source().word() != null) {
							read.add(input.source().word());
						}
					}
				}
				assertEquals(source.toString(), wanted, read);
				// Three passes a source, and the picture.
				assertEquals(source.toString(), 3 * wanted.size() + 1,
						preparation.plan().passes().size());
			}
		}
	}

	private static final String[] HEARD = {
			" + noteAt(0.5) + beatNow()",
			" + playbackNoteAt(0.5) + playbackBeatNow()",
			" + soundNoteAt(0.5) + soundBeatNow()"};

	// Through a pass, and an include of an include: none is drawn twice.
	@Test
	public void sourcesIncludedInSeveralFilesAreDrawnOnce()
			throws IOException {
		for (boolean es3 : new boolean[]{false, true}) {
			File project = withSpectrum();
			String head = es3 ? "#version 300 es\n" +
					"precision mediump float;\nout vec4 color;\n"
					: "precision mediump float;\n";
			String out = es3 ? "color" : "gl_FragColor";
			assertTrue(new File(project, "deep").mkdirs());
			String[][] files = {
					{"Song.frag", "void main() { gl_FragColor = vec4(0.0); }\n"},
					{"deep/b.glsl", "#include <spectrum/playback.glsl>\n" +
							"#include <spectrum/sound.glsl>\n"},
					{"deep/a.glsl", "#include \"b.glsl\"\nvec4 both() { " +
							"return playbackBeatNow() + soundNoteAt(0.1); }\n"},
					{"Pass.frag", head + "#pragma se pass size=64x64\n" +
							"#include \"deep/a.glsl\"\n" +
							"#include <spectrum/spectrum.glsl>\n" +
							"void main() { " + out +
							" = both() + noteAt(0.2); }\n"},
					{"main.frag", head + "#pragma se sound \"Song.frag\"\n" +
							"#pragma se input \"Pass.frag\"\n" +
							"uniform sampler2D pic;\n" +
							"#include <spectrum/playback.glsl>\n" +
							"void main() { " + out +
							" = playbackNoteAt(0.3) + " +
							(es3 ? "texture" : "texture2D") +
							"(pic, vec2(0.5)); }\n"}};
			for (String[] file : files) {
				Files.write(new File(project, file[0]).toPath(),
						file[1].getBytes(StandardCharsets.UTF_8));
			}
			Preparation preparation = Preparation.prepare(
					new DirectoryProjectFiles(project),
					ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
					BuiltinNames.ALL);
			assertEquals(List.of(), preparation.diagnostics());
			// Three of each source, Pass and the picture.
			assertEquals(11, preparation.plan().passes().size());
		}
	}

	// A project with a copy of spectrum and what it needs.
	private File withSpectrum() throws IOException {
		File project = temp.newFolder();
		for (String name : new String[]{"spectrum", "fft"}) {
			File lib = new File(project, "lib/" + name);
			assertTrue(lib.mkdirs());
			for (File file : new File(folder().getParentFile(),
					"libraries/" + name).listFiles(file -> file.isFile() &&
					!file.getName().endsWith(".json") &&
					!file.getName().equals("main.frag"))) {
				Files.copy(file.toPath(),
						new File(lib, file.getName()).toPath());
			}
		}
		return project;
	}

	// Each starts as it did, by what it includes.
	@Test
	public void tunnelHearsThePhoneAndSpectrogramTheMicrophone() {
		for (String[] example : new String[][]{
				{"Tunnel", "playbackSamples"}, {"Spectrogram", "microphoneSamples"}}) {
			Preparation preparation = Preparation.prepare(
					new DirectoryProjectFiles(folder()), ProjectPath.of(
							"Touch & tilt/" + example[0] + "/main.frag"),
					ProjectLimits.DEFAULT, BuiltinNames.ALL);
			Set<String> read = new HashSet<>();
			for (RenderPlan.Pass pass : preparation.plan().passes()) {
				for (RenderPlan.Input input : pass.inputs()) {
					if (input.source().word() != null) {
						read.add(input.source().word());
					}
				}
			}
			assertEquals(example[0], Set.of(example[1]), read);
		}
	}

	// A library's own main.frag builds, and what it needs lies in its lib/
	// as an equal copy.
	@Test
	public void everyLibrarysExampleBuilds() throws IOException {
		int built = 0;
		for (File library : libraries()) {
			File[] needed = new File(library, "lib").listFiles();
			for (File copy : needed != null ? needed : new File[0]) {
				File original = new File(library.getParentFile(),
						copy.getName());
				for (File file : copy.listFiles()) {
					assertArrayEquals(file.toString(), Files.readAllBytes(
							new File(original, file.getName()).toPath()),
							Files.readAllBytes(file.toPath()));
				}
			}
			if (new File(library, "main.frag").isFile()) {
				DirectoryProjectFiles files = new DirectoryProjectFiles(library);
				for (File part : library.listFiles()) {
					// The passes of the sound need a shader with one.
					if (!part.getName().endsWith(".frag") ||
							part.getName().endsWith("-sound.frag")) {
						continue;
					}
					Preparation preparation = Preparation.prepare(files,
							ProjectPath.of(part.getName()),
							ProjectLimits.DEFAULT, BuiltinNames.ALL);
					assertEquals(part.toString(), List.of(),
							preparation.diagnostics());
					assertNotNull(part.toString(), preparation.plan());
					++built;
				}
			}
		}
		assertTrue(built > 1);
	}

	// What a user includes is pure but for reading a sampler it is given,
	// and for the input it brings, whose pass is the library's own; the
	// code of that pass may bring uniforms, and says so.
	@Test
	public void theLibrariesArePureAndUsed() throws IOException {
		List<File> files = new ArrayList<>();
		Set<File> included = new HashSet<>();
		for (File library : libraries()) {
			included.add(new File(library, library.getName() + ".glsl"));
			File[] code = library.listFiles(
					(dir, name) -> name.endsWith(".glsl"));
			assertNotNull(code);
			files.addAll(Arrays.asList(code));
		}
		StringBuilder examples = new StringBuilder();
		// Its sources, which no example reads all, are read above.
		examples.append(String.join("\n", HEARD));
		for (ProjectPath shader : shaders()) {
			// With the passes and the code beside it.
			for (File part : new File(folder(), shader.toString())
					.getParentFile().listFiles()) {
				if (part.isFile()) {
					examples.append(text(part));
				}
			}
		}
		for (File library : libraries()) {
			// A library's main.frag is an example of it, not copied.
			File main = new File(library, "main.frag");
			if (main.isFile()) {
				examples.append(text(main));
			}
			// So is its demo, with its passes and the code beside it.
			File[] demo = new File(library.getParentFile().getParentFile(),
					"library-demos/" + library.getName()).listFiles(
					(dir, name) -> name.matches(".*\\.(frag|glsl)"));
			for (File part : demo != null ? demo : new File[0]) {
				examples.append(text(part));
			}
			// And its passes call its functions.
			for (File part : library.listFiles()) {
				if (part.getName().endsWith(".frag")) {
					examples.append(text(part));
				}
			}
		}
		for (File file : files) {
			// Library functions may call each other.
			examples.append(text(file).replaceAll(
					"(?m)^(?:highp\\s+)?\\w+\\s+\\w+\\s*\\(", ""));
		}
		Pattern function = Pattern.compile(
				"^(?:highp\\s+)?\\w+\\s+(\\w+)\\s*\\(", Pattern.MULTILINE);
		Pattern impure = Pattern.compile(
				"\\buniform\\b|\\bprecision\\b|#\\s*version|#\\s*pragma|" +
						"\\btexture(2D|Cube)?\\s*\\(");
		for (File file : files) {
			String text = text(file);
			String code = text.replaceAll("//[^\\n]*", "");
			if (included.contains(file)) {
				assertFalse(file.getName(), impure.matcher(code.replaceAll(
						"#pragma se input .*\\n\\s*uniform .*;", ""))
						.find());
			}
			assertTrue(file.getName(), code.trim().startsWith("#ifndef"));
			// The old names are for old shaders, which no example is.
			Matcher m = function.matcher(file.getParentFile().getName()
					.equals("was") ? "" : code);
			while (m.find()) {
				assertTrue(m.group(1) + " of " + file.getName() +
								" is called by no example",
						Pattern.compile("\\b" + m.group(1) + "\\s*\\(")
								.matcher(examples).find());
			}
		}
	}

	// The pass no example reads, as the line of its comment reads it.
	@Test
	public void theReadyPassOfDragBuilds() throws IOException {
		File project = temp.newFolder();
		File lib = new File(project, "lib/drag");
		assertTrue(lib.mkdirs());
		for (File file : new File(folder().getParentFile(), "libraries/drag")
				.listFiles((dir, name) -> !name.endsWith(".json"))) {
			Files.copy(file.toPath(), new File(lib, file.getName()).toPath());
		}
		// The include alone, and as version 1 asked for it.
		for (String source : new String[]{
				"#include <drag/drag.glsl>\n" +
				"void main() { gl_FragColor = vec4(dragged(), 0.0, 1.0); }\n",
				"#pragma se input \"lib/drag/drag.frag\"\n" +
				"uniform sampler2D drag;\n" +
				"#include <drag/drag.glsl>\n" +
				"void main() { gl_FragColor = vec4(dragged(drag), 0.0, 1.0); }\n"}) {
			Files.write(new File(project, "main.frag").toPath(),
					("precision mediump float;\n" + source)
							.getBytes(StandardCharsets.UTF_8));
			Preparation preparation = Preparation.prepare(
					new DirectoryProjectFiles(project),
					ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
					BuiltinNames.ALL);
			assertEquals(List.of(), preparation.diagnostics());
			assertNotNull(preparation.plan());
		}
	}

	/** The folder of the pictures of the examples that exist only here. */
	private static File pictures() {
		return new File(folder().getParentFile(), "example-pictures");
	}

	// An example has its picture in the pictures' folder, at its path;
	// one that looks as in release builds has that of Samples.
	@Test
	public void everyExampleHasAPicture() {
		Set<String> shared = new HashSet<>();
		for (Samples.Sample sample : Samples.ALL) {
			shared.add(sample.path());
		}
		for (ProjectPath shader : shaders()) {
			String name = shader.toString();
			boolean own = new File(pictures(), name.substring(0,
					name.length() - ".frag".length()) + ".webp").isFile();
			assertTrue(name + " has no picture",
					own || shared.contains(name));
		}
	}

	@Test
	public void everyPictureBelongsToAnExample() {
		Set<String> examples = new HashSet<>();
		for (ProjectPath shader : shaders()) {
			examples.add(shader.toString());
		}
		List<String> found = new ArrayList<>();
		pictures(pictures(), "", found);
		assertFalse(found.isEmpty());
		for (String picture : found) {
			assertTrue(picture, examples.contains(picture.substring(0,
					picture.length() - ".webp".length()) + ".frag"));
		}
	}

	// Each subject's README lists its examples, each with a line.
	@Test
	public void everyExampleHasALineInItsSubjectsReadme() throws IOException {
		Map<String, Set<String>> linked = new HashMap<>();
		for (File subject : subjects()) {
			Set<String> names = new HashSet<>();
			for (Readme.Linked entry : Readme.linked(text(new File(
					subject, "README.md")), new HashSet<>(Arrays.asList(
					subject.list())))) {
				assertTrue(subject + "/" + entry.name(),
						entry.line() != null && entry.line().length() < 70);
				names.add(entry.name());
			}
			linked.put(subject.getName(), names);
		}
		for (ProjectPath shader : shaders()) {
			String[] parts = shader.toString().split("/");
			assertEquals(shader.toString(), 3, parts.length);
			assertTrue(shader + " is not in its README",
					linked.get(parts[0]).contains(parts[1]));
		}
	}

	// The drawer lists the six folders, each with a line, and nothing else.
	@Test
	public void theRootReadmeListsTheSixFolders()
			throws IOException {
		Set<String> top = new HashSet<>(Arrays.asList(folder().list()));
		List<String> listed = new ArrayList<>();
		for (Readme.Linked entry : Readme.linked(
				text(new File(folder(), "README.md")), top)) {
			assertTrue(entry.name(), entry.line() != null);
			listed.add(entry.name());
		}
		// The block on the first level names the same, in the same order.
		assertEquals(Explore.SUBJECTS, listed);
		top.removeIf(Readme::is);
		assertEquals(6, top.size());
	}

	// Every language of the app says a line of every folder and example,
	// with the links of the README beside it. A folder has the name its
	// readers call it by, an example its own.
	@Test
	public void everyLanguageSaysWhatEnglishSays() throws IOException {
		List<File> folders = new ArrayList<>(subjects());
		folders.add(folder());
		for (File dir : folders) {
			List<String> english = links(dir, "README.md");
			for (String language : System.getProperty("app.locales")
					.split(",")) {
				String name = "README." + language.replace("-r", "-") + ".md";
				if (language.equals("en")) {
					continue;
				}
				assertEquals(dir + " " + name, english, links(dir, name));
				for (Readme.Linked entry : Readme.linked(text(
						new File(dir, name)), Set.of(dir.list()))) {
					assertTrue(name + " " + entry.name(),
							entry.line() != null &&
									entry.line().length() < 70);
				}
				Map<String, String> called = Readme.called(bytes(
						new File(dir, name)), Set.of(dir.list()));
				for (Map.Entry<String, String> entry : called.entrySet()) {
					if (!dir.equals(folder())) {
						assertEquals(entry.getKey(), entry.getValue());
					}
				}
			}
		}
	}

	private static byte[] bytes(File file) {
		try {
			return java.nio.file.Files.readAllBytes(file.toPath());
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static List<String> links(File dir, String readme)
			throws IOException {
		List<String> links = new ArrayList<>();
		Matcher m = Pattern.compile("(?m)^- \\[[^\\]]*]\\(([^)]*)\\)")
				.matcher(text(new File(dir, readme)));
		while (m.find()) {
			links.add(m.group(1));
		}
		return links;
	}

	@Test
	public void everyReadmeLinkLeadsToAFile() throws IOException {
		List<File> readmes = new ArrayList<>(subjects());
		readmes.add(folder());
		for (File dir : readmes) {
			Matcher m = Pattern.compile("(?m)^- \\[[^\\]]*]\\(([^)]*)\\)")
					.matcher(text(new File(dir, "README.md")));
			int links = 0;
			while (m.find()) {
				++links;
				String target = java.net.URLDecoder.decode(m.group(1)
						.replace("+", "%2B"), StandardCharsets.UTF_8);
				assertTrue(dir + ": " + target,
						new File(dir, target).isDirectory());
			}
			assertTrue(dir.toString(), links > 0);
		}
	}

	private static List<File> subjects() {
		List<File> subjects = new ArrayList<>();
		for (String name : List.of("Wallpapers", "Touch & tilt",
				"First steps", "Patterns", "3D", "Simulations")) {
			subjects.add(new File(folder(), name));
		}
		return subjects;
	}

	private static void pictures(File dir, String prefix,
			List<String> into) {
		File[] files = dir.listFiles();
		assertNotNull(files);
		for (File file : files) {
			if (file.isDirectory()) {
				pictures(file, prefix + file.getName() + "/", into);
			} else {
				into.add(prefix + file.getName());
			}
		}
	}

	private static String text(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}

	// A shader that runs is a .frag file that is not only a pass of
	// another: those lie in the folder of their running shader, which is
	// named main.frag.
	private static void collect(File dir, String prefix,
			List<ProjectPath> shaders) {
		File[] files = dir.listFiles();
		assertNotNull(files);
		// In the same order on every file system, so that tests which
		// draw random numbers over the list draw the same ones.
		Arrays.sort(files);
		boolean hasMain = new File(dir, "main.frag").isFile();
		for (File file : files) {
			String name = file.getName();
			// The passes of a library are no shaders of their own.
			if (file.isDirectory() && !name.equals("lib")) {
				collect(file, prefix + name + "/", shaders);
			} else if (name.endsWith(".frag") &&
					(!hasMain || name.equals("main.frag"))) {
				shaders.add(ProjectPath.parse(prefix + name).value());
			}
		}
	}
}
