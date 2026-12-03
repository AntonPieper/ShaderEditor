package de.markusfisch.android.shadereditor.tree;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks Mesa's compiler whether the tree is right about where GLSL needs
 * a constant ({@link ShaderTree#placeOf}, tuning): a number of a text
 * is replaced by a uniform of its type, declared as the engine declares
 * it, and Mesa says whether it takes the text so. Each case of
 * {@link MeaningOracle} and each file given is read; of their numbers a
 * sample, the same on every run, is judged, in texts that Mesa compiles
 * with the uniform declared and not used. tools/tree/constants.sh runs
 * it and prints the counts and examples where the two differ.
 *
 * In GLSL ES 1.00 an index and a for loop's header need constants by
 * Appendix A, which Mesa does not ask: there the tree says constant
 * and Mesa takes a uniform, by design.
 *
 * DEFINE=NAME defines NAME in each file given (libretro: FRAGMENT);
 * SAMPLE=n judges n numbers (3,000).
 */
public final class ConstantOracle {
	static final String NAME = "se_tune0";
	static final Set<String> HOST = Set.of("FTIME_PERIOD");
	private static final String MESA = "/opt/homebrew/bin/glsl_compiler";
	private static final Pattern VERSION = Pattern.compile(
			"^[ \\t]*#[ \\t]*version[ \\t]+(\\d+).*\\n?", Pattern.MULTILINE);

	/** A number of a text: where it is written, and what the tree says. */
	record Number(int text, int start, int end, ShaderTree.Place place) {
	}

	private ConstantOracle() {
	}

	public static void main(String[] args) throws Exception {
		File work = Files.createTempDirectory("constants").toFile();
		List<MeaningOracle.Case> texts = texts(args);
		List<Number> numbers = new ArrayList<>();
		Map<String, Integer> totals = new TreeMap<>();
		for (int t = 0; t < texts.size(); ++t) {
			String text = texts.get(t).text();
			if (version(text) < 0) {
				totals.merge("texts not GLSL ES 1.00 or 3.00", 1, Integer::sum);
				continue;
			}
			for (int[] number : numbers(text)) {
				ShaderTree.Place place = place(text, number[0], number[1]);
				numbers.add(new Number(t, number[0], number[1], place));
				totals.merge("numbers, the tree says " + place, 1, Integer::sum);
			}
		}
		Collections.shuffle(numbers, new Random(1));
		int sample = Integer.getInteger("sample", 3000);
		Map<Integer, Boolean> compiles = new HashMap<>();
		List<String> examples = new ArrayList<>();
		for (Number n : numbers) {
			if (sample == 0) {
				break;
			}
			String text = texts.get(n.text).text();
			if (!compiles.containsKey(n.text)) {
				compiles.put(n.text, mesa(work, text, -1, -1));
			}
			if (!compiles.get(n.text)) {
				continue;
			}
			--sample;
			boolean takes = mesa(work, text, n.start, n.end);
			boolean constant = n.place == ShaderTree.Place.CONSTANT;
			String verdict = "judged, the tree says " + n.place + ", Mesa " +
					(takes ? "takes a uniform" : "refuses a uniform");
			totals.merge(verdict, 1, Integer::sum);
			if (constant == takes && examples.size() < 60) {
				examples.add(verdict + ": " + texts.get(n.text).name() + " " +
						line(text, n.start));
			}
		}
		for (String example : examples) {
			System.out.println(example);
		}
		for (Map.Entry<String, Integer> total : totals.entrySet()) {
			System.out.println(total.getKey() + ": " + total.getValue());
		}
	}

	static List<MeaningOracle.Case> texts(String[] args) throws IOException {
		List<MeaningOracle.Case> texts = new ArrayList<>(MeaningOracle.cases());
		for (String arg : args) {
			for (File file : files(new File(arg), new ArrayList<>())) {
				String text = Files.readString(file.toPath(),
						StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
				String define = System.getProperty("define");
				if (define != null) {
					int at = text.startsWith("#version")
							? text.indexOf('\n') + 1 : 0;
					text = text.substring(0, at) + "#define " + define +
							" 1\n" + text.substring(at);
				}
				texts.add(new MeaningOracle.Case(file.toString(), text));
			}
		}
		return texts;
	}

	private static List<File> files(File file, List<File> files) {
		if (file.isDirectory()) {
			File[] children = file.listFiles();
			java.util.Arrays.sort(children);
			for (File child : children) {
				files(child, files);
			}
		} else if (file.getName().endsWith(".glsl") ||
				file.getName().endsWith(".frag")) {
			files.add(file);
		}
		return files;
	}

	/** 100 or 300, or -1 for a text of another version. */
	static int version(String text) {
		Matcher m = VERSION.matcher(text);
		int version = m.find() ? Integer.parseInt(m.group(1)) : 100;
		return version == 100 || version == 300 ? version : -1;
	}

	/** Where each number of the text is written, start and end. */
	static List<int[]> numbers(String text) {
		Compiled compiled = new Compiled(text);
		List<int[]> numbers = new ArrayList<>();
		for (int r = 0; r < compiled.raw.size; ++r) {
			if (compiled.raw.kind[r] == RawTokens.NUMBER) {
				numbers.add(new int[]{compiled.raw.start[r], compiled.raw.end[r]});
			}
		}
		return numbers;
	}

	/** What the tree says of the number from start to end as a uniform. */
	static ShaderTree.Place place(String text, int start, int end) {
		return ShaderTree.read(text.substring(0, start) + "(" + NAME + ")" +
				text.substring(end)).placeOf(NAME, HOST);
	}

	/**
	 * Whether Mesa compiles the text with the number from start to end
	 * replaced by a uniform of its type, declared behind #version as
	 * the engine declares it; the text as it is for a start of -1.
	 */
	static boolean mesa(File work, String text, int start, int end) {
		String type = "float";
		if (start >= 0) {
			String number = text.substring(start, end).toLowerCase();
			boolean hex = number.startsWith("0x");
			type = number.endsWith("u") ? "uint" : !hex &&
					(number.contains(".") || number.contains("e") ||
							number.endsWith("f")) ? "float" : "int";
			text = text.substring(0, start) + "(" + NAME + ")" +
					text.substring(end);
		}
		Matcher m = VERSION.matcher(text);
		int at = m.find() ? m.end() : 0;
		int version = version(text);
		text = text.substring(0, at) + "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
				"uniform highp " + type + " " + NAME + ";\n#else\n" +
				"uniform mediump " + type + " " + NAME + ";\n#endif\n" +
				text.substring(at);
		try {
			File file = File.createTempFile("case", ".frag", work);
			Files.writeString(file.toPath(), text);
			Process process = new ProcessBuilder(MESA, "--version",
					String.valueOf(version), file.getPath())
					.redirectErrorStream(true).start();
			String out = new String(process.getInputStream().readAllBytes(),
					StandardCharsets.UTF_8);
			process.waitFor();
			Files.delete(file.toPath());
			return !out.contains("error");
		} catch (IOException | InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	static String line(String text, int at) {
		int from = text.lastIndexOf('\n', at - 1) + 1;
		int to = text.indexOf('\n', at);
		return (text.substring(from, at) + "@" + text.substring(at,
				to < 0 ? text.length() : to)).trim();
	}
}
