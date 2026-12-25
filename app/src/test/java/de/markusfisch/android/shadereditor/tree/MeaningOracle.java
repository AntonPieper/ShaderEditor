package de.markusfisch.android.shadereditor.tree;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.DirectiveCases;
import de.markusfisch.android.shadereditor.project.DirectiveOracle;
import de.markusfisch.android.shadereditor.project.RenameClasses;

/**
 * Asks Mesa's compiler whether the tree is right about what names
 * mean. In each case every declaration the tree found gets a new
 * name, at its declaration and at every place the tree says means it,
 * all at once. If the tree is right, Mesa compiles the renamed text
 * to the same program as the original, but for the names; if one
 * place is in the wrong class, it does not.
 *
 * tools/tree/oracle.sh runs this where glsl_compiler is and records
 * the verdicts; {@link MeaningsOracleTest} checks without Mesa that
 * the tree still reads every case as it did when Mesa judged it.
 *
 * Then it judges Rename the same way, as the app ticks places
 * ({@link RenameClasses}), one class at a time, linked with a vertex
 * shader where the text links, records that verdict too, and prints
 * its counts, "rename" first.
 */
public final class MeaningOracle {
	private static final String MESA = "/opt/homebrew/bin/glsl_compiler";
	private static final Pattern DECLARE = Pattern.compile(
			"\\(declare \\([^)]*\\) \\S+ ([A-Za-z_0-9@]+)\\)");
	private static final Pattern NAME = Pattern.compile(
			"[A-Za-z_][A-Za-z_0-9]*(@\\d+)?");
	private static final Pattern LOCAL = Pattern.compile("\\bL\\d+\\b");

	/** A text and what it is called. */
	record Case(String name, String text) {
	}

	private MeaningOracle() {
	}

	/**
	 * The programs the engine compiles for the examples, the bundled
	 * shaders, the ShaderToy fixtures and the directive probes, the
	 * generated texts, and the probes of the reviews of Go to
	 * definition.
	 */
	static List<Case> cases() {
		List<Case> cases = new ArrayList<>();
		for (DirectiveCases.Case c : DirectiveCases.all()) {
			cases.add(new Case(c.name(), c.text()));
		}
		File[] probes = new File(DirectiveCases.probes().getParentFile()
				.getParentFile(), "tree/probes").listFiles();
		java.util.Arrays.sort(probes);
		for (File probe : probes) {
			try {
				cases.add(new Case("definition/" + probe.getName(),
						Files.readString(probe.toPath())));
			} catch (IOException e) {
				throw new AssertionError(e);
			}
		}
		return cases;
	}

	/**
	 * What the tree says every name of a text means, as one line: the
	 * place of each name and the place of what it means, or ? where
	 * it says it cannot tell.
	 */
	static String reading(Whole whole) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < whole.means.length; ++i) {
			Meanings.Declared d = whole.means[i];
			if (d != null && d != Meanings.LANGUAGE) {
				sb.append(whole.at(i)).append(isDeclared(d)
						? (whole.orLanguage[i] ? "~" : ">") + whole.at(d.token) : "?")
						.append(' ');
			}
		}
		return sb.append(whole.piece.errors).append(' ')
				.append(whole.piece.missing).toString();
	}

	private static boolean isDeclared(Meanings.Declared d) {
		return d != null && d.piece != null;
	}

	public static void main(String[] args) throws Exception {
		File work = Files.createTempDirectory("meanings").toFile();
		Map<String, Integer> totals = new TreeMap<>();
		try (PrintWriter writer = new PrintWriter(new File(args[0]),
				StandardCharsets.UTF_8)) {
			writer.println("# Written by tools/tree/oracle.sh from Mesa's " +
					"glsl_compiler; do not edit.");
			for (Case c : cases()) {
				Whole whole = new Whole(c.text());
				String verdict = judge(whole, work, totals);
				totals.merge(verdict.split(":")[0], 1, Integer::sum);
				String renames = renames(c.name(), c.text(),
						whole.compiled.env.version, work, totals);
				totals.merge("rename " + renames.split(":")[0], 1, Integer::sum);
				if (renames.startsWith("WRONG")) {
					System.out.println(c.name() + ": rename " + renames);
				}
				writer.println("case " + c.name() + " " +
						DirectiveOracle.sha(c.text()) + " " +
						DirectiveOracle.sha(reading(whole)) + " " + verdict);
				writer.println("rename " + renames);
				if (verdict.startsWith("WRONG")) {
					System.out.println(c.name() + ": " + verdict);
				}
			}
		}
		// Other texts, judged and not recorded: files and folders.
		for (int i = 1; i < args.length; ++i) {
			for (File file : files(new File(args[i]), new ArrayList<>())) {
				String text = Files.readString(file.toPath(),
						StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
				if (System.getProperty("define") != null) {
					int at = text.startsWith("#version")
							? text.indexOf('\n') + 1 : 0;
					text = text.substring(0, at) + "#define " +
							System.getProperty("define") + " 1\n" +
							text.substring(at);
				}
				Whole whole = new Whole(text);
				int version = whole.compiled.env.version;
				if (version != 100 && version != 300) {
					totals.merge("other not GLSL ES 1.00 or 3.00", 1, Integer::sum);
					continue;
				}
				String verdict = judge(whole, work, totals);
				totals.merge("other " + verdict.split(":")[0], 1, Integer::sum);
				if (verdict.startsWith("WRONG")) {
					System.out.println(file + ": " + verdict);
				}
				String renames = renames(file.toString(), text, version, work,
						totals);
				totals.merge("rename other " + renames.split(":")[0], 1,
						Integer::sum);
				if (renames.startsWith("WRONG")) {
					System.out.println(file + ": rename " + renames);
				}
			}
		}
		System.out.println(totals);
	}

	private static List<File> files(File file, List<File> files) {
		if (file.isDirectory()) {
			for (File child : file.listFiles()) {
				files(child, files);
			}
		} else if (file.getName().endsWith(".glsl") ||
				file.getName().endsWith(".frag")) {
			files.add(file);
		}
		return files;
	}

	// "agrees", "refused" if Mesa does not compile the text as it is,
	// or "WRONG" and why.
	private static String judge(Whole whole, File work,
			Map<String, Integer> totals) throws Exception {
		int version = whole.compiled.env.version;
		String before = mesa(work, whole.text, version);
		if (before == null) {
			return "refused";
		}
		if (whole.piece.errors + whole.piece.missing > 0) {
			return "WRONG: an ERROR or MISSING node in a text Mesa compiles";
		}
		// A class is what must be renamed together: a declaration and
		// what means it. Where one writing in a macro's text means two
		// declarations, the two are one class.
		Map<Integer, Meanings.Declared> places = new TreeMap<>();
		Map<Integer, Integer> ends = new HashMap<>();
		IdentityHashMap<Meanings.Declared, Meanings.Declared> same =
				new IdentityHashMap<>();
		// Places that are not renamed: one writing in a macro's text
		// that means the language where it is compiled once and a
		// declaration where it is compiled again; and a call that
		// means a function of the shader or one of the language.
		java.util.Set<Integer> fixed = new java.util.HashSet<>();
		Map<String, Meanings.Declared> functions = new HashMap<>();
		for (int i = 0; i < whole.means.length; ++i) {
			Meanings.Declared d = whole.means[i];
			String spelling = whole.piece.spelling(i);
			if (d == null) {
				continue;
			} else if (!isDeclared(d)) {
				if (d != Meanings.LANGUAGE) {
					return "WRONG: " + spelling + " on line " +
							whole.line(whole.at(i)) + " has no declaration, " +
							"and Mesa compiles the text";
				}
				fixed.add(whole.at(i));
				continue;
			} else if (whole.orLanguage[i]) {
				fixed.add(whole.at(i));
				fixed.add(whole.at(d.token));
			}
			// Every head of a function's name is renamed with it: which
			// of them a call means, the tree does not say.
			Meanings.Declared head = d.kind != Meanings.Declared.FUNCTION ? null
					: functions.putIfAbsent(spelling, d);
			if (head != null && root(same, head) != root(same, d)) {
				same.put(root(same, d), root(same, head));
			}
			ends.put(whole.at(i), whole.end(i));
			Meanings.Declared other = places.put(whole.at(i), d);
			if (other != null && root(same, other) != root(same, d)) {
				same.put(root(same, other), root(same, d));
			}
		}
		// A class with a place that is not renamed is not renamed.
		java.util.Set<Meanings.Declared> kept = java.util.Collections.newSetFromMap(
				new IdentityHashMap<>());
		for (Map.Entry<Integer, Meanings.Declared> place : places.entrySet()) {
			Meanings.Declared d = place.getValue();
			if (fixed.contains(place.getKey()) || fixed.contains(whole.at(
					d.token))) {
				kept.add(root(same, d));
			}
		}
		Map<Meanings.Declared, String> names = new IdentityHashMap<>();
		Map<String, String> back = new HashMap<>();
		Map<Integer, String> edits = new TreeMap<>();
		for (Map.Entry<Integer, Meanings.Declared> place : places.entrySet()) {
			Meanings.Declared d = root(same, place.getValue());
			String old = whole.piece.symbols.name(whole.piece.symbols.of(
					whole.text, place.getKey(), ends.get(place.getKey())))
					.replaceAll("\\\\\\s+", "");
			if (old.equals("main") || kept.contains(d)) {
				continue;
			}
			String name = names.get(d);
			if (name == null) {
				name = old + "_Q" + names.size();
				names.put(d, name);
				back.put(name, old);
			}
			edits.put(place.getKey(), name);
		}
		totals.merge("classes renamed", names.size(), Integer::sum);
		totals.merge("names renamed", edits.size(), Integer::sum);
		String renamed = mesa(work, replace(whole.text, edits, ends), version);
		String original = canon(before, Map.of());
		if (renamed == null) {
			return "WRONG: the renamed text does not compile";
		} else if (!canon(renamed, back).equals(original)) {
			String[] a = original.split("\n");
			String[] b = canon(renamed, back).split("\n");
			for (int i = 0; i < Math.min(a.length, b.length); ++i) {
				if (!a[i].equals(b[i])) {
					return "WRONG: the renamed text is another program: " +
							a[i].trim() + " | " + b[i].trim();
				}
			}
			return "WRONG: the renamed text is another program";
		}
		// The judge must see a wrong class: leave one name of a class
		// of several as it was, in up to three classes.
		Map<String, Integer> sizes = new LinkedHashMap<>();
		for (String name : edits.values()) {
			sizes.merge(name, 1, Integer::sum);
		}
		int tried = 0;
		for (Map.Entry<Integer, String> edit : edits.entrySet()) {
			if (sizes.get(edit.getValue()) < 2 || tried == 3) {
				continue;
			}
			sizes.put(edit.getValue(), 0);
			++tried;
			Map<Integer, String> wrong = new TreeMap<>(edits);
			wrong.remove(edit.getKey());
			String mutant = mesa(work, replace(whole.text, wrong, ends), version);
			totals.merge("wrong renames tried", 1, Integer::sum);
			totals.merge(mutant == null || !canon(mutant, back).equals(original)
					? "wrong renames Mesa saw" : "wrong renames Mesa did not see",
					1, Integer::sum);
		}
		return "agrees";
	}

	// What Rename does to a text: each class it ticks gets a new name,
	// one at a time; "agrees" if Mesa compiles each to the same program
	// and links it where the text links, "refused" if Mesa does not
	// compile the text, else "WRONG" and the class.
	private static String renames(String name, String text, int version,
			File work, Map<String, Integer> totals) throws Exception {
		String before = mesa(work, text, version);
		if (before == null) {
			return "refused";
		}
		boolean links = links(work, text, version);
		List<int[]> classes = RenameClasses.of(text, totals);
		totals.merge("rename classes", classes.size(), Integer::sum);
		String original = judged(before, Map.of());
		int tried = 0;
		for (int[] one : classes) {
			String old = text.substring(one[0], one[1]);
			Map<String, String> back = Map.of(old + "_R", old);
			Map<Integer, String> edits = new TreeMap<>();
			Map<Integer, Integer> ends = new HashMap<>();
			for (int i = 0; i < one.length; i += 2) {
				edits.put(one[i], old + "_R");
				ends.put(one[i], one[i + 1]);
			}
			totals.merge("rename names", edits.size(), Integer::sum);
			String renamed = replace(text, edits, ends);
			if (!original.equals(judged(mesa(work, renamed, version), back)) ||
					(links && !links(work, renamed, version))) {
				return "WRONG: " + old + " on line " + line(text, one[0]);
			}
			// The judge must see a wrong rename: leave one place of a
			// class of several as it was, in up to three classes.
			if (one.length < 4 || tried == 3) {
				continue;
			}
			++tried;
			edits.remove(one[one.length - 2]);
			String mutant = replace(text, edits, ends);
			totals.merge("rename wrong tried", 1, Integer::sum);
			boolean seen = !original.equals(judged(mesa(work, mutant, version),
					back)) || (links && !links(work, mutant, version));
			totals.merge(seen ? "rename wrong Mesa saw"
					: "rename wrong Mesa did not see", 1, Integer::sum);
			if (!seen) {
				System.out.println(name + ": not seen: " + old +
						" left on line " + line(text, one[one.length - 2]));
			}
		}
		return "agrees";
	}

	// The IR as canon gives it, null for none, but with a function of
	// its own for each signature, the functions in an order of their
	// own and their variables numbered in each: Mesa puts the signatures
	// of a name together where the name is first declared, and renaming
	// one overload, as Rename may, takes it out of them.
	private static String judged(String dump, Map<String, String> back) {
		if (dump == null) {
			return null;
		}
		List<String> functions = new ArrayList<>();
		StringBuilder rest = new StringBuilder();
		StringBuilder function = null;
		for (String line : canon(bySignature(dump), back).split("\n")) {
			if (line.startsWith("( function ")) {
				function = new StringBuilder();
				functions.add(null);
			} else if (line.startsWith("(")) {
				function = null;
			}
			(function != null && !line.equals(")") ? function : rest)
					.append(line).append('\n');
			if (function != null) {
				functions.set(functions.size() - 1, function.toString());
			}
		}
		for (int i = 0; i < functions.size(); ++i) {
			Map<String, String> own = new HashMap<>();
			Matcher m = LOCAL.matcher(functions.get(i));
			StringBuilder sb = new StringBuilder();
			while (m.find()) {
				if (!own.containsKey(m.group())) {
					own.put(m.group(), "L" + own.size());
				}
				m.appendReplacement(sb, own.get(m.group()));
			}
			functions.set(i, m.appendTail(sb).toString());
		}
		java.util.Collections.sort(functions);
		return rest + String.join("", functions);
	}

	// The IR with a function of its own for each signature, without the
	// blank lines between them.
	private static String bySignature(String dump) {
		StringBuilder split = new StringBuilder();
		String function = null;
		for (String line : dump.split("\n")) {
			if (line.isBlank()) {
				continue;
			} else if (line.startsWith("( function ")) {
				function = line;
				continue;
			} else if (function != null && line.equals(")")) {
				function = null;
				continue;
			} else if (function != null && line.startsWith("  (signature")) {
				split.append(function).append('\n');
			}
			split.append(line).append('\n');
		}
		return split.toString();
	}

	private static int line(String text, int offset) {
		return text.substring(0, offset).split("\n", -1).length;
	}

	private static Meanings.Declared root(
			IdentityHashMap<Meanings.Declared, Meanings.Declared> same,
			Meanings.Declared d) {
		while (same.containsKey(d)) {
			d = same.get(d);
		}
		return d;
	}

	private static String replace(String text, Map<Integer, String> edits,
			Map<Integer, Integer> ends) {
		StringBuilder sb = new StringBuilder();
		int last = 0;
		for (Map.Entry<Integer, String> edit : edits.entrySet()) {
			sb.append(text, last, edit.getKey()).append(edit.getValue());
			last = ends.get(edit.getKey());
		}
		return sb.append(text.substring(last)).toString();
	}

	// Whether Mesa links a shader with one of the other stage.
	private static boolean links(File work, String text, int version)
			throws IOException, InterruptedException {
		boolean isVertex = DirectiveCases.ending(text).equals(".vert");
		File other = File.createTempFile("case", isVertex ? ".frag" : ".vert",
				work);
		File file = File.createTempFile("case", isVertex ? ".vert" : ".frag",
				work);
		Files.writeString(other.toPath(), (version == 300
				? "#version 300 es\n" : "") + (isVertex ? "void main() {}\n"
				: "void main() { gl_Position = vec4(0.); }\n"));
		Files.writeString(file.toPath(), text);
		Process process = new ProcessBuilder(MESA, "--version",
				String.valueOf(version), "--link", other.getPath(),
				file.getPath()).redirectErrorStream(true).start();
		String out = new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8);
		process.waitFor();
		Files.delete(other.toPath());
		Files.delete(file.toPath());
		return !out.contains("error");
	}

	// Mesa's IR of a shader, or null if it does not compile.
	private static String mesa(File work, String text, int version)
			throws IOException, InterruptedException {
		File file = File.createTempFile("case",
				DirectiveCases.ending(text), work);
		Files.writeString(file.toPath(), text);
		Process process = new ProcessBuilder(MESA, "--version",
				String.valueOf(version), "--dump-hir", file.getPath())
				.redirectError(new File("/dev/null")).start();
		String out = new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8);
		process.waitFor();
		Files.delete(file.toPath());
		return out.contains("error:") || !out.contains("( function main")
				? null : out;
	}

	// The IR with the names put back and every variable of a function
	// numbered by its declaration, so that two variables of one name
	// stay two and their names do not matter.
	private static String canon(String dump, Map<String, String> back) {
		StringBuilder sb = new StringBuilder();
		Map<String, String> local = null;
		int locals = 0;
		// Around the program Mesa prints its warnings, with the file's name.
		int log = dump.indexOf("Info log for ");
		int program = dump.indexOf("\n(", Math.max(0, log));
		if (log >= 0) {
			dump = dump.substring(0, log) + (program < 0 ? ""
					: dump.substring(program));
		}
		for (String line : dump.split("\n")) {
			// The name Mesa prints for a struct ends in its address.
			line = line.replaceAll("(?<=[A-Za-z_0-9])x[0-9a-f]{8,16}\\b", "");
			if (line.startsWith("(")) {
				local = line.startsWith("( function") ? new HashMap<>() : null;
			}
			if (local != null && line.trim().startsWith("(signature")) {
				// Mesa names the variables of each form anew.
				local = new HashMap<>();
			}
			if (local != null) {
				Matcher d = DECLARE.matcher(line);
				while (d.find()) {
					local.put(d.group(1), "L" + locals++);
				}
			}
			Matcher m = NAME.matcher(line);
			int last = 0;
			while (m.find()) {
				String name = m.group();
				// A variable is named behind var_ref and where it is
				// declared; the same letters elsewhere are a mask.
				boolean variable = line.startsWith("(var_ref ", m.start() - 9) ||
						line.startsWith(")", m.end()) &&
								line.lastIndexOf("(declare ", m.start()) >= 0 &&
								line.indexOf('(', line.lastIndexOf("(declare ",
										m.start()) + 10) < m.start() &&
								line.charAt(m.start() - 1) == ' ' &&
								DECLARE.matcher(line).find();
				String to = local != null && variable ? local.get(name) : null;
				if (to == null) {
					to = name.replaceAll("@\\d+$", "");
					to = back.getOrDefault(to, to);
				}
				sb.append(line, last, m.start()).append(to);
				last = m.end();
			}
			sb.append(line.substring(last)).append('\n');
		}
		return sb.toString();
	}
}
