package de.markusfisch.android.shadereditor.widget;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.MemoryProjectFiles;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;

/**
 * Damages shaders that Mesa compiles in one place at a time and counts
 * how often the hint the engine would show (ErrorHint, with Mesa as the
 * driver) is right, silent or wrong. tools/tree/hints.sh runs it from
 * app/ on the repository's shaders, each program as it is compiled with
 * what it includes, and on further folders; up to EACH places of a kind
 * per text, with seed 7.
 */
public final class HintOracle {
	private static final int EACH = Integer.getInteger("each", 60);
	private static final String MESA = "/opt/homebrew/bin/glsl_compiler";
	private static final Pattern ERROR = Pattern.compile(
			"(?m)^\\d+:(\\d+)\\(\\d+\\): (?:preprocessor )?error: (.*)$");
	private static final ProjectPath FILE = ProjectPath.of("a.frag");
	// A float without a fraction; group 1 is the whole number.
	private static final Pattern WHOLE_FLOAT = Pattern.compile(
			"(?<![\\w.])((?:0|[1-9]\\d*))\\.0*(?![\\w.])");
	private static final Pattern TYPE = Pattern.compile(
			"\\b(float|int|vec2|vec3)\\b(?= \\w)");

	private final Map<String, Integer> counts = new TreeMap<>();
	private final Map<String, Integer> shown = new TreeMap<>();
	private final File work = Files.createTempDirectory("hints").toFile();

	private HintOracle() throws IOException {
	}

	private record Damage(String kind, String text, int at) {
	}

	public static void main(String[] args) throws Exception {
		new HintOracle().run(args);
	}

	private void run(String[] args) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(1);
		List<String> texts = new ArrayList<>();
		List<Future<Boolean>> valid = new ArrayList<>();
		for (String text : texts(args)) {
			texts.add(text);
			valid.add(pool.submit(() -> mesa(text) == null));
		}
		List<Future<Void>> done = new ArrayList<>();
		Random random = new Random(7);
		for (int i = 0; i < texts.size(); ++i) {
			if (valid.get(i).get()) {
				count("texts Mesa compiles");
				for (Damage damage : damages(texts.get(i), random)) {
					done.add(pool.submit(() -> {
						judge(damage);
						return null;
					}));
				}
			}
		}
		for (Future<Void> f : done) {
			f.get();
		}
		pool.shutdown();
		counts.forEach((what, n) -> System.out.println(what + ": " + n));
	}

	private static List<Damage> damages(String text, Random random) {
		List<Damage> all = new ArrayList<>();
		List<Damage> some = new ArrayList<>();
		for (Matcher m = WHOLE_FLOAT.matcher(text); m.find(); ) {
			some.add(new Damage("number", text.substring(0, m.end(1)) +
					text.substring(m.end()), m.start()));
		}
		pick(some, random, all);
		for (Matcher m = TYPE.matcher(text); m.find(); ) {
			String type = m.group(1).equals("float") ? "int"
					: m.group(1).equals("vec2") ? "vec3" : "float";
			some.add(new Damage("type", text.substring(0, m.start()) + type +
					text.substring(m.end()), m.start()));
		}
		pick(some, random, all);
		for (Matcher m = Pattern.compile("\\}").matcher(text); m.find(); ) {
			some.add(new Damage("brace", text.substring(0, m.start()) +
					text.substring(m.end()), opening(text, m.start())));
		}
		pick(some, random, all);
		for (Matcher m = Pattern.compile("[-+*/=,.;()<>]").matcher(text);
				m.find(); ) {
			some.add(new Damage("sign", text.substring(0, m.start()) +
					text.substring(m.end()), m.start()));
		}
		pick(some, random, all);
		for (String line : text.split("(?<=\n)")) {
			// All numbers of a line at once: "line" is where it starts.
			Matcher m = WHOLE_FLOAT.matcher(line);
			if (m.find() && m.find()) {
				int at = text.indexOf(line);
				some.add(new Damage("line", text.substring(0, at) +
						WHOLE_FLOAT.matcher(line).replaceAll("$1") +
						text.substring(at + line.length()), at));
			}
		}
		pick(some, random, all);
		String kinds = System.getProperty("kinds", "");
		all.removeIf(d -> !kinds.isEmpty() && !kinds.contains(d.kind));
		return all;
	}

	// Where the '{' of the '}' at close is, past any in a comment.
	private static int opening(String text, int close) {
		int level = 1;
		while (level > 0 && --close > 0) {
			level += text.charAt(close) == '}' ? 1
					: text.charAt(close) == '{' ? -1 : 0;
		}
		return close;
	}

	private static void pick(List<Damage> from, Random random,
			List<Damage> into) {
		Collections.shuffle(from, random);
		into.addAll(from.subList(0, Math.min(EACH, from.size())));
		from.clear();
	}

	private void judge(Damage damage) throws Exception {
		String log = mesa(damage.text);
		if (log == null) {
			count(damage.kind + ": still compiles");
			return;
		}
		count(damage.kind + ": refused");
		List<SourceLocation> lines = new ArrayList<>();
		int count = damage.text.split("\n", -1).length;
		for (int n = 1; n <= count; ++n) {
			lines.add(new SourceLocation(FILE, n, null));
		}
		int[] trials = new int[1];
		ProjectDiagnostic hint = new ErrorHint().explain(damage.text,
				new SourceMap(lines), firstLine(log), text -> {
					++trials[0];
					String again = mesa(text);
					return again == null ? Integer.MAX_VALUE
							: firstLine(again);
				});
		int line = damage.text.substring(0, damage.at).split("\n", -1).length;
		String written = damage.text.split("\n", -1)[line - 1];
		if (trials[0] > 1) {
			count(damage.kind + ": MORE THAN ONE TRIAL");
		}
		if (hint == null) {
			String why = trials[0] > 0 ? "the trial refuses it"
					: written.trim().startsWith("#") ? "in a macro"
					: "nothing proposed";
			tell(damage.kind + ": silent, " + why, log, written);
			return;
		}
		int column = damage.at - damage.text.lastIndexOf('\n',
				damage.at - 1) - 1;
		boolean right = damage.kind.equals("brace") ? hint.isOpenBrace() &&
				hint.line() == line : damage.kind.equals("number") && hint.line() == line &&
				hint.wholeNumberColumns().equals(List.of(column));
		tell(damage.kind + ": " + (right ? "right" : "other hint, " +
				hint.said().kind()), log, hint.line() + " " +
				hint.message() + " | " + line + " " + written);
	}

	private synchronized void tell(String what, String log, String line) {
		count(what);
		if (!what.endsWith("right") && shown.merge(what, 1, Integer::sum) <=
				Integer.getInteger("show", 12)) {
			Matcher m = ERROR.matcher(log);
			m.find();
			System.out.println("[" + what + "] " + m.group(1) + " " +
					m.group(2) + "\n    " + line.trim());
		}
	}

	private synchronized void count(String what) {
		counts.merge(what, 1, Integer::sum);
	}

	private static int firstLine(String log) {
		Matcher m = ERROR.matcher(log);
		return m.find() ? Integer.parseInt(m.group(1)) : 0;
	}

	// The texts of args and the repository's: of a folder with projects,
	// each fragment shader as it is compiled; any other as it is.
	private static Iterable<String> texts(String[] args) throws IOException {
		Map<String, Boolean> texts = new LinkedHashMap<>();
		for (String dir : new String[]{"src/main/res/raw",
				"src/debug/assets/driver-probes",
				"src/test/resources/tree/probes"}) {
			for (Path file : files(Path.of(dir))) {
				texts.put(read(file), true);
			}
		}
		List<String> roots = new ArrayList<>(List.of(args));
		roots.addAll(0, List.of("src/debug/assets/examples",
				"src/debug/assets/library-demos",
				"src/debug/assets/libraries",
				"../docs/project-mode/examples"));
		for (String root : roots) {
			MemoryProjectFiles files = new MemoryProjectFiles();
			for (Path file : files(Path.of(root))) {
				files.put(Path.of(root).relativize(file).toString(), read(file));
			}
			for (Path file : files(Path.of(root))) {
				var plan = !file.toString().endsWith(".frag") ? null
						: Preparation.prepare(files, ProjectPath.of(Path.of(root)
								.relativize(file).toString()),
								ProjectLimits.DEFAULT, BuiltinNames.ALL).plan();
				if (plan != null) {
					for (var program : plan.allPrograms()) {
						texts.put(CompiledSource.of(program.lines(),
								program.head(), program.sourceMap()).text(), true);
					}
				}
			}
		}
		return texts.keySet();
	}

	private static List<Path> files(Path root) throws IOException {
		try (Stream<Path> files = Files.walk(root)) {
			return files.filter(f -> f.toString().matches(
					".*\\.(frag|glsl|vert)")).sorted().toList();
		}
	}

	private static String read(Path file) throws IOException {
		return Files.readString(file, StandardCharsets.UTF_8)
				.replace("\r\n", "\n");
	}

	// Mesa's log of a fragment shader, or null if it compiles.
	private String mesa(String text) {
		try {
			Matcher version = Pattern.compile("^#version (\\d+)")
					.matcher(text);
			File file = File.createTempFile("case", ".frag", work);
			Files.writeString(file.toPath(), text);
			Process process = new ProcessBuilder(MESA, "--version",
					version.find() ? version.group(1) : "100",
					file.getPath()).redirectErrorStream(true).start();
			String out = new String(process.getInputStream().readAllBytes(),
					StandardCharsets.UTF_8);
			process.waitFor();
			Files.delete(file.toPath());
			return ERROR.matcher(out).find() ? out : null;
		} catch (IOException | InterruptedException e) {
			throw new AssertionError(e);
		}
	}
}
