package de.markusfisch.android.shadereditor.tree;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks Mesa's compiler whether the tree is right about which texts
 * define main ({@link ShaderTree#definesMain}, Run this file): each
 * case of {@link MeaningOracle} and each file given, and each with
 * every word main renamed and each with all but its #version line in
 * an #if 0, so that it has none, is linked with a
 * plain vertex shader. Mesa says no main where it says the fragment
 * shader lacks one, and main where it compiles the text and does not
 * say so; where it refuses the text it does not say. A link may fail
 * for the vertex shader's outputs, which the plain one does not have.
 * tools/tree/main.sh runs it and prints the counts and every
 * disagreement.
 *
 * DEFINE=NAME defines NAME in each file given (libretro: FRAGMENT).
 */
public final class MainOracle {
	private static final String MESA = "/opt/homebrew/bin/glsl_compiler";
	private static final Pattern VERSION = Pattern.compile(
			"^[ \\t]*#[ \\t]*version[ \\t]+(\\d+)", Pattern.MULTILINE);

	private MainOracle() {
	}

	public static void main(String[] args) throws Exception {
		File work = Files.createTempDirectory("main").toFile();
		List<MeaningOracle.Case> cases = new ArrayList<>(MeaningOracle.cases());
		for (String arg : args) {
			for (File file : files(new File(arg), new ArrayList<>())) {
				cases.add(new MeaningOracle.Case(file.toString(),
						read(file, System.getProperty("define"))));
			}
		}
		for (int i = 0, size = cases.size(); i < size; ++i) {
			MeaningOracle.Case c = cases.get(i);
			cases.add(new MeaningOracle.Case(c.name() + " without main",
					c.text().replaceAll("\\bmain\\b", "main_")));
			int at = c.text().startsWith("#version")
					? c.text().indexOf('\n') + 1 : 0;
			cases.add(new MeaningOracle.Case(c.name() + " in #if 0",
					c.text().substring(0, at) + "#if 0\n" +
							c.text().substring(at) + "\n#endif\nint unused;\n"));
		}
		Map<String, Integer> totals = new TreeMap<>();
		for (MeaningOracle.Case c : cases) {
			Matcher m = VERSION.matcher(c.text());
			int version = m.find() ? Integer.parseInt(m.group(1)) : 100;
			if (version != 100 && version != 300) {
				totals.merge("not GLSL ES 1.00 or 3.00", 1, Integer::sum);
				continue;
			}
			boolean tree = ShaderTree.read(c.text()).definesMain();
			String mesa = mesa(work, c.text(), version);
			String verdict = (tree ? "main" : "no main") + ", Mesa: " + mesa;
			totals.merge(verdict, 1, Integer::sum);
			if (tree ? mesa.equals("no main") : mesa.equals("main")) {
				System.out.println("DISAGREES " + c.name() + ": " + verdict);
			}
		}
		System.out.println(totals);
	}

	// "no main" where Mesa says the text lacks one when it is linked
	// with a vertex shader, "refuses" where it does not compile the
	// text alone, else "main".
	static String mesa(File work, String text, int version)
			throws IOException, InterruptedException {
		File vertex = File.createTempFile("case", ".vert", work);
		File file = File.createTempFile("case", ".frag", work);
		Files.writeString(vertex.toPath(), (version == 300
				? "#version 300 es\n" : "") +
				"void main() { gl_Position = vec4(0.); }\n");
		Files.writeString(file.toPath(), text);
		String linked = run(MESA, "--version", String.valueOf(version),
				"--link", vertex.getPath(), file.getPath());
		String alone = run(MESA, "--version", String.valueOf(version),
				file.getPath());
		Files.delete(vertex.toPath());
		Files.delete(file.toPath());
		return linked.contains("lacks `main'") ? "no main"
				: alone.contains("error") ? "refuses" : "main";
	}

	private static String run(String... command)
			throws IOException, InterruptedException {
		Process process = new ProcessBuilder(command)
				.redirectErrorStream(true).start();
		String out = new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8);
		process.waitFor();
		return out;
	}

	static String read(File file, String define) throws IOException {
		String text = Files.readString(file.toPath(),
				StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
		if (define != null) {
			int at = text.startsWith("#version") ? text.indexOf('\n') + 1 : 0;
			text = text.substring(0, at) + "#define " + define + " 1\n" +
					text.substring(at);
		}
		return text;
	}

	static List<File> files(File file, List<File> files) {
		if (file.isDirectory()) {
			File[] children = file.listFiles();
			Arrays.sort(children);
			for (File child : children) {
				files(child, files);
			}
		} else if (file.getName().endsWith(".glsl") ||
				file.getName().endsWith(".frag")) {
			files.add(file);
		}
		return files;
	}
}
