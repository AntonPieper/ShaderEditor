package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.ToLibrary;
import de.markusfisch.android.shadereditor.editor.ToLibrary.Problem;

/** What is built after Extract is what was built before. */
public class TakeOutTest {
	private static final String GLOW =
			"float glow(float x) {\n\treturn x * 2.0;\n}\n";
	private static final String MAIN =
			"void main() {\n\tgl_FragColor = vec4(glow(0.5));\n}\n";

	private static ToLibrary cut(String text, String from, String to) {
		int start = text.indexOf(from);
		return ToLibrary.file(text, start, text.indexOf(to, start) +
				to.length(), false);
	}

	// What is built of files: errors without their places, and programs.
	private static String built(MemoryProjectFiles files, String entry) {
		Preparation p = Preparation.prepare(files, ProjectPath.of(entry),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		StringBuilder out = new StringBuilder();
		for (ProjectDiagnostic d : p.diagnostics()) {
			out.append(d.severity()).append(' ').append(d.message()
					.replaceAll("\\(?included from.*", "").trim())
					.append('\n');
		}
		if (p.plan() != null) {
			for (RenderPlan.Program program : p.plan().programs()) {
				out.append("== ").append(program.file()).append('\n');
				for (String line : program.lines()) {
					if (!line.isBlank()) {
						out.append(line.trim()).append('\n');
					}
				}
				for (PassOutputs.Output o : program.outputs()) {
					out.append(o.name()).append(o.location())
							.append(o.format()).append('\n');
				}
			}
			for (RenderPlan.Pass pass : p.plan().passes()) {
				// Where the line stands may change, what it says not.
				out.append(pass.inputs().size()).append(String.valueOf(
						pass.target()).replaceAll("[lL]ine=\\d+", ""))
						.append(pass.starts().size()).append(pass.history())
						.append('\n');
			}
		}
		return out.toString();
	}

	private static String after(MemoryProjectFiles files, String entry,
			String file, String text, ToLibrary cut) {
		Document document = new Document(Text.of(text));
		assertTrue(cut.replace(document, cut.start(),
				"#include \"taken_out.glsl\"") > -1);
		String folder = file.contains("/")
				? file.substring(0, file.lastIndexOf('/') + 1) : "";
		files.put(folder + "taken_out.glsl", cut.code() + "\n");
		files.put(file, document.text().toString());
		String built = built(files, entry);
		files.put(file, text);
		return built;
	}

	// The line is of the pass, wherever it stands (SPEC 5).
	@Test
	public void aFunctionBelowTheLineOfTheOnlyOutputCanGo() {
		String text = "#pragma se output format=rgba16f\n" + GLOW + MAIN;
		ToLibrary cut = cut(text, "return", "x");
		assertEquals(cut.toString(), Problem.NONE, cut.problem());
	}

	// The guard is what lets a control stand in an #if.
	@Test
	public void theGuardOfAnIncludeStaysOne() {
		String text = "#ifndef LIGHT\n#define LIGHT\n" + GLOW +
				"#pragma se control min=0 max=3\nconst float A = 1.0;\n" +
				"#endif\n";
		MemoryProjectFiles files = new MemoryProjectFiles();
		files.put("light.glsl", text);
		files.put("main.frag", "precision mediump float;\n" +
				"#include \"light.glsl\"\n" + MAIN);
		String before = built(files, "main.frag");
		ToLibrary cut = cut(text, "#define", "}");
		assertEquals(List.of("#define LIGHT"), cut.names());
		cut = cut(text, "float", "}");
		assertEquals(before, after(files, "main.frag", "light.glsl", text,
				cut));
	}

	// It is the pass's, as its "se output" line; output= lists only those
	// of the pass's own text (PassNames).
	@Test
	public void anOutVariableStaysInThePass() {
		String text = "#version 300 es\nprecision highp float;\n" +
				"out vec4 color;\n" + GLOW +
				"void main() { color = vec4(glow(0.5)); }\n";
		ToLibrary cut = cut(text, "out vec4", "return");
		assertEquals(cut.toString(), Problem.STAYS, cut.problem());
		assertEquals(List.of("color"), cut.names());
		// Of a vertex shader it is none of the picture.
		assertEquals(Problem.NONE, ToLibrary.file(text, text.indexOf("out"),
				text.indexOf("return"), true).problem());
	}

	// Every file of every example, from some lines, in some lengths.
	@Test
	public void everyExampleBuildsTheSame() throws IOException {
		File root = new File("src/debug/assets/examples");
		assertTrue(root.getAbsolutePath(), root.isDirectory());
		int[] built = {0};
		List<String> wrong = new ArrayList<>();
		for (File group : root.listFiles(File::isDirectory)) {
			for (File shader : group.listFiles(File::isDirectory)) {
				MemoryProjectFiles files = new MemoryProjectFiles();
				Map<String, String> texts = new TreeMap<>();
				read(shader, "", files, texts);
				if (!texts.containsKey("main.frag")) {
					continue;
				}
				String before = built(files, "main.frag");
				for (Map.Entry<String, String> file : texts.entrySet()) {
					probe(files, shader.getName(), file.getKey(),
							file.getValue(), before, built, wrong);
				}
			}
		}
		assertEquals(List.of(), wrong);
		assertTrue("built " + built[0], built[0] > 300);
	}

	private static void probe(MemoryProjectFiles files, String shader,
			String file, String text, String before,
			int[] built, List<String> wrong) {
		String[] lines = text.split("\n", -1);
		int[] starts = new int[lines.length + 1];
		for (int i = 0; i < lines.length; ++i) {
			starts[i + 1] = starts[i] + lines[i].length() + 1;
		}
		Set<String> seen = new HashSet<>();
		// A guard is what broke: around its lines from every one.
		int guard = SourceAssembly.guard(text);
		int step = Math.max(1, lines.length / 8);
		for (int i = 0; i < lines.length; i += i < guard ? 1 : step) {
			for (int n : new int[]{1, 6, 30}) {
				int to = Math.min(text.length(),
						starts[Math.min(lines.length, i + n)]);
				if (to <= starts[i]) {
					continue;
				}
				ToLibrary cut = ToLibrary.file(text, starts[i], to,
						file.endsWith(".vert"));
				if (cut.problem() != Problem.NONE ||
						!seen.add(cut.start() + "-" + cut.end())) {
					continue;
				}
				++built[0];
				String now = after(files, "main.frag", file, text, cut);
				if (!now.equals(before)) {
					wrong.add(shader + "/" + file + ":" + (i + 1) + "+" + n +
							" " + cut.functions() + "\n  " +
							difference(before, now));
				}
			}
		}
	}

	private static String difference(String a, String b) {
		String[] x = a.split("\n"), y = b.split("\n");
		int i = 0;
		while (i < x.length && i < y.length && x[i].equals(y[i])) {
			++i;
		}
		return (i < x.length ? x[i] : "-") + "\n  " +
				(i < y.length ? y[i] : "-");
	}

	private static void read(File folder, String path,
			MemoryProjectFiles files, Map<String, String> texts)
			throws IOException {
		for (File file : folder.listFiles()) {
			String name = path + file.getName();
			if (file.isDirectory()) {
				read(file, name + "/", files, texts);
				continue;
			}
			byte[] bytes = Files.readAllBytes(file.toPath());
			files.put(name, bytes);
			if (name.matches(".*\\.(frag|glsl|vert)")) {
				texts.put(name, new String(bytes, StandardCharsets.UTF_8));
			}
		}
	}
}
