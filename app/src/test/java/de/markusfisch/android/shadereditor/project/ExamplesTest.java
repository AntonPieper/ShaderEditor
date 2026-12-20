package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.adapter.Samples;

public class ExamplesTest {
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

	@Test
	public void theIncludeLibraryIsPureAndUsed() throws IOException {
		File[] files = new File(folder(), "lib").listFiles();
		assertNotNull(files);
		StringBuilder examples = new StringBuilder();
		for (ProjectPath shader : shaders()) {
			// With the passes and the code beside it.
			File file = new File(folder(), shader.toString());
			for (File part : shader.toString().contains("/")
					? file.getParentFile().listFiles()
					: new File[]{file}) {
				examples.append(text(part));
			}
		}
		for (File file : files) {
			// Library functions may call each other.
			examples.append(text(file).replaceAll(
					"(?m)^\\w+\\s+\\w+\\s*\\(", ""));
		}
		Pattern function = Pattern.compile(
				"^\\w+\\s+(\\w+)\\s*\\(", Pattern.MULTILINE);
		Pattern impure = Pattern.compile(
				"\\buniform\\b|\\bprecision\\b|#\\s*version|#\\s*pragma|" +
						"\\btexture(2D|Cube)?\\s*\\(");
		for (File file : files) {
			String text = text(file);
			String code = text.replaceAll("//[^\\n]*", "");
			assertFalse(file.getName(), impure.matcher(code).find());
			assertTrue(file.getName(), code.trim().startsWith("#ifndef"));
			Matcher m = function.matcher(code);
			while (m.find()) {
				assertTrue(m.group(1) + " of " + file.getName() +
								" is called by no example",
						Pattern.compile("\\b" + m.group(1) + "\\s*\\(")
								.matcher(examples).find());
			}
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

	@Test
	public void everyExampleHasALineInTheReadme() throws IOException {
		Set<String> linked = new HashSet<>();
		for (String target : readmeLinks()) {
			linked.add(target.endsWith("/")
					? target.substring(0, target.length() - 1)
					: target);
		}
		for (ProjectPath shader : shaders()) {
			String name = shader.toString();
			assertTrue(name + " is not in the README", linked.contains(
					name.contains("/") ? name.split("/")[0] : name));
		}
	}

	@Test
	public void everyReadmeLinkLeadsToAFile() throws IOException {
		List<String> links = readmeLinks();
		assertFalse(links.isEmpty());
		for (String target : links) {
			assertTrue(target, new File(folder(), target).exists());
		}
	}

	private static List<String> readmeLinks() throws IOException {
		List<String> links = new ArrayList<>();
		Matcher m = Pattern.compile("(?m)^- \\[[^\\]]*]\\(([^)]*)\\)")
				.matcher(text(new File(folder(), "README.md")));
		while (m.find()) {
			links.add(java.net.URLDecoder.decode(m.group(1).replace("+",
					"%2B"), StandardCharsets.UTF_8));
		}
		return links;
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
			if (file.isDirectory()) {
				collect(file, prefix + name + "/", shaders);
			} else if (name.endsWith(".frag") &&
					(!hasMain || name.equals("main.frag"))) {
				shaders.add(ProjectPath.parse(prefix + name).value());
			}
		}
	}
}
