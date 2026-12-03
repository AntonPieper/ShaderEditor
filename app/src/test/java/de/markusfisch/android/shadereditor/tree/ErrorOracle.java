package de.markusfisch.android.shadereditor.tree;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks Mesa's compiler where texts it compiles fail once they are
 * broken, and compares that with where the tree places the error
 * ({@link ShaderTree#firstError}). Each valid text is broken as the
 * study of the tree broke them (ParserTest): one function's body in
 * one of five ways, and one token anywhere in one of three, twelve
 * times each with seed 7. Then every text loses one ';' at a time, up
 * to twelve of them, the engine's semicolon fix proposes a place for
 * it ({@link ShaderTree#missingSemicolon}, at or before Mesa's line),
 * and Mesa judges it with the ';' put in.
 *
 * Then texts lose a token where a ';' put in may compile but mean
 * something else, so that each proposal the engine would show is
 * wrong: a binary operator between two operands, up to twelve per
 * text; and, in variants of the text that Mesa compiles, a statement
 * put in whose operator goes before a literal or a constructor, the
 * ',' of an expression statement doubled in the body of an if or an
 * else, the ';' in the text of a macro that takes the place of an
 * expression statement and is invoked twice, the ';' of an
 * assignment whose value is in both arms of an #ifdef and the ';'
 * behind the #endif, also with a macro that makes no token before the
 * #endif, the ';' that starts the text of a macro invoked behind a
 * statement and in the body of an if, and a '=' of a chain of
 * assignments or a '.' before a field; up to four of each per text.
 *
 * tools/tree/errors.sh runs it on the recorded cases that Mesa
 * compiles and on any further files or folders it is given; it prints
 * the counts.
 */
public final class ErrorOracle {
	private static final String MESA = "/opt/homebrew/bin/glsl_compiler";
	private static final Pattern ERROR = Pattern.compile(
			"(?m)^\\d+:(\\d+)\\((\\d+)\\): (?:preprocessor )?error: (.*)$");

	private ErrorOracle() {
	}

	/** A broken text, where it was changed, and how it was broken. */
	private record Broken(String text, int from, int to, int version,
			String kind) {
	}

	/** A text broken where no ';' is missing; valid, if not null, must compile. */
	private record Wrong(String valid, String text, int version, String kind) {
	}

	public static void main(String[] args) throws Exception {
		List<String> texts = new ArrayList<>();
		for (MeaningOracle.Case c : MeaningOracle.cases()) {
			texts.add(c.text());
		}
		for (int i = 0; i < args.length; ++i) {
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
				texts.add(text);
			}
		}
		ExecutorService pool = Executors.newFixedThreadPool(8);
		File work = Files.createTempDirectory("errors").toFile();
		// The texts Mesa compiles, of GLSL ES 1.00 and 3.00.
		List<Future<String>> judged = new ArrayList<>();
		for (String text : texts) {
			int version = new Whole(text).compiled.env.version;
			judged.add(pool.submit(() -> version != 100 && version != 300
					? "other" : mesa(work, text, version)));
		}
		List<String> valid = new ArrayList<>();
		for (int i = 0; i < texts.size(); ++i) {
			if (judged.get(i).get() == null) {
				valid.add(texts.get(i));
			}
		}
		Map<String, Integer> counts = new TreeMap<>();
		counts.put("texts Mesa compiles", valid.size());
		List<Broken> broken = new ArrayList<>();
		Random random = new Random(7);
		for (String text : valid) {
			Whole whole = new Whole(text);
			breakText(whole, false, random, broken);
			breakText(whole, true, random, broken);
		}
		List<Future<String>> logs = new ArrayList<>();
		for (Broken b : broken) {
			logs.add(pool.submit(() -> mesa(work, b.text, b.version)));
		}
		for (int i = 0; i < broken.size(); ++i) {
			errors(broken.get(i), logs.get(i).get(), counts);
		}
		List<Broken> deleted = new ArrayList<>();
		random = new Random(7);
		for (String text : valid) {
			deleteSemicolons(new Whole(text), random, deleted);
		}
		List<Future<Void>> done = new ArrayList<>();
		Map<String, Integer> semicolons = new TreeMap<>();
		for (Broken b : deleted) {
			done.add(pool.submit(() -> {
				semicolon(b, work, semicolons);
				return null;
			}));
		}
		for (Future<Void> f : done) {
			f.get();
		}
		List<Wrong> wrong = new ArrayList<>();
		random = new Random(7);
		for (String text : valid) {
			Whole whole = new Whole(text);
			deleteOperators(whole, random, wrong);
			variants(whole, random, wrong);
		}
		done.clear();
		for (Wrong w : wrong) {
			done.add(pool.submit(() -> {
				wrong(w, work, semicolons);
				return null;
			}));
		}
		for (Future<Void> f : done) {
			f.get();
		}
		pool.shutdown();
		counts.putAll(semicolons);
		for (Map.Entry<String, Integer> count : counts.entrySet()) {
			System.out.println(count.getKey() + ": " + count.getValue());
		}
	}

	// Twelve broken texts of whole: a body in one of five ways, or a
	// token anywhere in one of three.
	private static void breakText(Whole whole, boolean anywhere,
			Random random, List<Broken> broken) {
		List<int[]> items = ParserTest.items(whole, anywhere);
		if (items.isEmpty()) {
			return;
		}
		for (int k = 0; k < 12; ++k) {
			int[] item = items.get(random.nextInt(items.size()));
			int[] cut = new int[1];
			String mutant = ParserTest.broken(whole, item, random,
					anywhere ? 3 : 5, cut);
			if (mutant != null) {
				broken.add(new Broken(mutant, cut[0], changedEnd(whole.text,
						mutant, cut[0]), whole.compiled.env.version,
						anywhere ? "anywhere" : "body"));
			}
		}
	}

	// Up to twelve texts of whole, each without one of its ';'.
	private static void deleteSemicolons(Whole whole, Random random,
			List<Broken> deleted) {
		List<Integer> places = new ArrayList<>();
		CompiledTokens tokens = whole.piece.tokens;
		for (int i = 0; i < tokens.size; ++i) {
			if (tokens.symbol[i] == Words.SEMICOLON && tokens.raw[i] >= 0 &&
					tokens.via[i] < 0) {
				places.add(whole.at(i));
			}
		}
		for (int k = 0; k < 12 && !places.isEmpty(); ++k) {
			int at = places.remove(random.nextInt(places.size()));
			deleted.add(new Broken(whole.text.substring(0, at) +
					whole.text.substring(at + 1), at, at,
					whole.compiled.env.version, "semicolon"));
		}
	}

	// Up to twelve texts of whole, each without one binary operator
	// between two operands.
	private static void deleteOperators(Whole whole, Random random,
			List<Wrong> wrong) {
		CompiledTokens tokens = whole.piece.tokens;
		List<Integer> places = new ArrayList<>();
		for (int i = 1; i + 1 < tokens.size; ++i) {
			int s = tokens.symbol[i - 1];
			int next = tokens.symbol[i + 1];
			int cls = Words.cls(next, whole.compiled.env.version);
			if (Words.precedence(tokens.symbol[i]) > 0 && tokens.raw[i] >= 0 &&
					tokens.via[i] < 0 && (tokens.kind[i - 1] == RawTokens.NUMBER ||
					s == Words.RIGHT_PAREN || s == Words.RIGHT_BRACKET ||
					(tokens.kind[i - 1] == RawTokens.NAME &&
							Words.cls(s, whole.compiled.env.version) == 0)) &&
					(tokens.kind[i + 1] == RawTokens.NUMBER ||
							next == Words.LEFT_PAREN || (tokens.kind[i + 1] ==
							RawTokens.NAME && (cls == 0 || cls == Words.TYPE ||
							next == Words.TRUE || next == Words.FALSE)))) {
				places.add(i);
			}
		}
		for (int k = 0; k < 12 && !places.isEmpty(); ++k) {
			int i = places.remove(random.nextInt(places.size()));
			int next = tokens.symbol[i + 1];
			boolean literal = next == Words.TRUE || next == Words.FALSE ||
					Words.cls(next, whole.compiled.env.version) == Words.TYPE;
			wrong.add(new Wrong(null, whole.text.substring(0, whole.at(i)) + " " +
					whole.text.substring(whole.end(i)), whole.compiled.env.version,
					literal ? "operator before a literal or a type"
							: "operator before another operand"));
		}
	}

	// Variants of whole, each broken where a ';' put in means otherwise.
	private static void variants(Whole whole, Random random,
			List<Wrong> wrong) {
		int version = whole.compiled.env.version;
		Nodes nodes = whole.piece.nodes;
		CompiledTokens tokens = whole.piece.tokens;
		String text = whole.text;
		// Expression statements written in one line, without macros.
		List<int[]> statements = new ArrayList<>();
		for (int n = 0; n < nodes.size; ++n) {
			boolean plain = nodes.kind[n] == Nodes.EXPRESSION_STATEMENT &&
					nodes.end[n] > nodes.first[n] + 1 &&
					tokens.symbol[nodes.end[n] - 1] == Words.SEMICOLON;
			for (int i = nodes.first[n]; plain && i < nodes.end[n]; ++i) {
				plain = tokens.raw[i] >= 0 && tokens.via[i] < 0;
			}
			if (plain && text.substring(whole.at(nodes.first[n]),
					whole.end(nodes.end[n] - 1)).indexOf('\n') < 0) {
				statements.add(new int[]{nodes.first[n], nodes.end[n] - 1});
			}
		}
		String[][] inserted = {
				{"bool oracleB = false || true; ", "||", "100"},
				{"float oracleF = 1.0 + float(2.0); ", "+", "100"},
				{"float oracleA = 1.0 + float[2](2.0, 3.0)[0]; ", "+", "300"}};
		for (int k = 0; k < 4 && !statements.isEmpty(); ++k) {
			int[] st = statements.get(random.nextInt(statements.size()));
			int at = whole.at(st[0]);
			int semi = whole.at(st[1]);
			String e = text.substring(at, semi);
			String before = text.substring(0, at);
			String after = text.substring(semi + 1);
			for (String[] row : inserted) {
				if (version >= Integer.parseInt(row[2])) {
					String v = before + row[0] + e + ";" + after;
					int op = at + row[0].indexOf(" " + row[1] + " ") + 1;
					wrong.add(new Wrong(v, v.substring(0, op) + " " +
							v.substring(op + row[1].length()), version,
							"operator before a literal or a constructor, put in"));
				}
			}
			String head = k % 2 == 0 ? "if (true) " : "if (false) {} else ";
			String v = before + head + e + ", " + e + ";" + after;
			int comma = at + head.length() + e.length();
			wrong.add(new Wrong(v, v.substring(0, comma) + " " +
					v.substring(comma + 1), version, "',' in the body of an if"));
			int line = text.lastIndexOf('\n', at) + 1;
			String define = "#define ORACLE_M() " + e + ";\n";
			v = text.substring(0, line) + define + text.substring(line, at) +
					"ORACLE_M() ORACLE_M()" + after;
			int in = line + define.length() - 2;
			wrong.add(new Wrong(v, v.substring(0, in) + v.substring(in + 1),
					version, "';' in a macro's text, invoked twice"));
			int assign = -1;
			for (int i = st[0], depth = 0; i < st[1] && assign < 0; ++i) {
				int s = tokens.symbol[i];
				depth += s == Words.LEFT_PAREN || s == Words.LEFT_BRACKET ? 1
						: s == Words.RIGHT_PAREN || s == Words.RIGHT_BRACKET ? -1 : 0;
				assign = depth == 0 && Words.assigns(s) ? i : -1;
			}
			if (assign >= 0) {
				String value = text.substring(whole.end(assign), semi);
				v = text.substring(0, whole.end(assign)) +
						"\n#ifdef ORACLE_NIGHT\n" + value + "\n#else\n" + value +
						"\n#endif\n;" + after;
				int last = v.length() - after.length() - 1;
				wrong.add(new Wrong(v, v.substring(0, last) + v.substring(last + 1),
						version, "';' behind an #endif"));
				// The same with a macro that makes no token at the
				// end of the arm.
				String empty = k % 2 == 0 ? "ORACLE_E" : "ORACLE_E()";
				v = text.substring(0, line) + "#define " + empty + "\n" +
						text.substring(line, whole.end(assign)) +
						"\n#ifdef ORACLE_NIGHT\n" + value + "\n#else\n" + value +
						" " + empty + "\n#endif\n;" + after;
				last = v.length() - after.length() - 1;
				wrong.add(new Wrong(v, v.substring(0, last) + v.substring(last + 1),
						version, "';' behind an #endif, an empty macro before it"));
			}
			// The ';' that starts a macro's text and ends the statement
			// before its invocation; another invocation needs it.
			String lead = "#define ORACLE_P() ; " + e + ";\n";
			v = text.substring(0, line) + lead + text.substring(line, at) + e +
					" ORACLE_P() if (false) ORACLE_P()" + after;
			in = line + lead.indexOf(';');
			wrong.add(new Wrong(v, v.substring(0, in) + v.substring(in + 1),
					version, "';' leading a macro's text, behind a statement"));
			// A '=' deleted in a chain of assignments or in a
			// declaration, and a '.' before a field ('|' marks it), in
			// a block of their own.
			for (String chain : new String[]{"oracleC.x |= oracleX = 1.0;",
					"oracleX = oracleC.y |= oracleC.z = 2.0;",
					"oracleC.xy|.s = 3.0;", "float oracleD |= oracleC.w = 4.0;",
					"float oracleD = oracleX |= oracleC.w = 5.0;"}) {
				String block = "{ float oracleX = 0.0; vec4 oracleC = " +
						"vec4(0.0); float s = 0.0; " + chain + " } ";
				v = before + block.replace("|", "") + e + ";" + after;
				int cut = at + block.indexOf('|');
				wrong.add(new Wrong(v, v.substring(0, cut) + " " +
						v.substring(cut + 1), version,
						"'=' or '.' in a chain of assignments"));
			}
		}
	}

	// Where the change ends in mutant: behind what it has of its own
	// before the end both texts share.
	private static int changedEnd(String text, String mutant, int from) {
		int same = 0;
		while (same < text.length() - from && same < mutant.length() - from &&
				text.charAt(text.length() - 1 - same) ==
						mutant.charAt(mutant.length() - 1 - same)) {
			++same;
		}
		return mutant.length() - same;
	}

	private static void errors(Broken b, String log,
			Map<String, Integer> counts) {
		String kind = b.kind + " ";
		Matcher m = log == null ? null : ERROR.matcher(log);
		if (m == null || !m.find()) {
			count(counts, kind + "still compiles");
			return;
		}
		count(counts, kind + "broken");
		int mesaLine = Integer.parseInt(m.group(1)) - 1;
		int mesaAt = offset(b.text, mesaLine, Integer.parseInt(m.group(2)));
		ShaderTree tree = ShaderTree.read(b.text);
		int[] at = tree.firstError();
		if (at == null) {
			boolean nodes = false;
			for (Piece piece : tree.pieces) {
				nodes |= piece.errors + piece.missing > 0;
			}
			count(counts, kind + (nodes ? "a node, not placed" : "no node"));
			return;
		}
		int line = line(b.text, at[0]);
		String where = line == mesaLine ? "on Mesa's line" : line < mesaLine
				? "before Mesa's line" : "AFTER Mesa's line";
		count(counts, kind + where);
		if (line > mesaLine || (line < mesaLine && counts.get(kind + where) <= 8)) {
			System.out.println(where + ": " + b.kind + " line " + (line + 1) +
					" Mesa " + (mesaLine + 1) + ": " + m.group(3) + "\n" +
					lines(b.text, line, mesaLine));
		}
		// The token Mesa names: an ERROR's first, or the one a MISSING
		// node stands before.
		Whole whole = new Whole(b.text);
		int next = nextToken(whole, at[0]);
		count(counts, kind + ((at[0] < at[1] ? at[0] : next) == mesaAt
				? "at Mesa's token" : "not at Mesa's token"));
		// The break: from the end of the token before the change to the
		// start of the token after it.
		boolean atBreak = at[0] >= previousEnd(whole, b.from) &&
				at[0] <= nextToken(whole, b.to);
		count(counts, kind + (atBreak ? "at the break" : "not at the break"));
	}

	private static void semicolon(Broken b, File work,
			Map<String, Integer> counts) throws Exception {
		String log = mesa(work, b.text, b.version);
		Matcher m = log == null ? null : ERROR.matcher(log);
		if (m == null || !m.find()) {
			count(counts, "semicolon: still compiles");
			return;
		}
		count(counts, "semicolon: deleted");
		// As the engine asks: the lines a line feed starts.
		int mesaLine = Integer.parseInt(m.group(1));
		int[] token = ShaderTree.read(b.text).missingSemicolon();
		int place = token == null ? -1 : token[1];
		if (place < 0 || b.text.substring(0, place).split("\n", -1).length >
				mesaLine) {
			count(counts, "semicolon: proposes nothing");
			return;
		}
		boolean deleted = place >= previousEnd(new Whole(b.text), b.from) &&
				place <= b.from;
		String kind = "semicolon: proposes " + (deleted ? "the deleted place"
				: "another place") + ", ";
		String after = mesa(work, b.text.substring(0, place) + ";" +
				b.text.substring(place), b.version);
		Matcher e = after == null ? null : ERROR.matcher(after);
		if (e == null || !e.find()) {
			count(counts, kind + "Mesa compiles it so");
		} else if (Integer.parseInt(e.group(1)) > mesaLine) {
			count(counts, kind + "Mesa's first error moves to a later line");
		} else {
			count(counts, kind + "Mesa refuses it so");
			return;
		}
		if (!deleted) {
			System.out.println("shown elsewhere: " + place + ", deleted " +
					b.from + "\n" + lines(b.text, line(b.text, b.from),
					mesaLine - 1));
		}
	}

	// Whether the engine would show a ';' for w, which is wrong, as no
	// ';' is missing there.
	private static void wrong(Wrong w, File work, Map<String, Integer> counts)
			throws Exception {
		String kind = "wrong, " + w.kind + ": ";
		if (w.valid != null && mesa(work, w.valid, w.version) != null) {
			count(counts, kind + "variant Mesa refuses");
			return;
		}
		String log = mesa(work, w.text, w.version);
		Matcher m = log == null ? null : ERROR.matcher(log);
		if (m == null || !m.find()) {
			count(counts, kind + "still compiles");
			return;
		}
		count(counts, kind + "broken");
		int mesaLine = Integer.parseInt(m.group(1));
		int[] token = ShaderTree.read(w.text).missingSemicolon();
		int place = token == null ? -1 : token[1];
		if (place < 0 || w.text.substring(0, place).split("\n", -1).length >
				mesaLine) {
			count(counts, kind + "proposes nothing");
			return;
		}
		String after = mesa(work, w.text.substring(0, place) + ";" +
				w.text.substring(place), w.version);
		Matcher e = after == null ? null : ERROR.matcher(after);
		if (e != null && e.find() && Integer.parseInt(e.group(1)) <= mesaLine) {
			count(counts, kind + "proposes, Mesa refuses it so");
			return;
		}
		count(counts, kind + "SHOWN");
		int line = line(w.text, place);
		System.out.println("wrong, shown: " + w.kind + "\n" +
				lines(w.text, line, line + 1));
	}

	private static synchronized void count(Map<String, Integer> counts,
			String what) {
		counts.merge(what, 1, Integer::sum);
	}

	// The offset of 1-based column of 0-based line, as Mesa counts:
	// a character is one column, along the lines a backslash joins.
	private static int offset(String text, int line, int column) {
		int at = 0;
		for (int n = 0; n < line && at >= 0; ++n) {
			at = text.indexOf('\n', at) + 1;
			at = at == 0 ? -1 : at;
		}
		for (int c = 1; at >= 0 && c < column && at < text.length(); ++c) {
			at += text.startsWith("\\\n", at) ? 3 : 1;
		}
		return at < 0 ? text.length() : Math.min(text.length(), at);
	}

	// The 0-based line of offset; a line that a backslash continues
	// counts as the line it continues, as Mesa counts it.
	private static int line(String text, int offset) {
		int line = 0;
		int start = 0;
		for (int i = 0; i < offset; ++i) {
			if (text.charAt(i) == '\n') {
				++line;
				start = i + 1;
			}
		}
		while (start > 1 && text.startsWith("\\\n", start - 2)) {
			--line;
			start = text.lastIndexOf('\n', start - 2) + 1;
		}
		return line;
	}

	// Where the first raw token at or behind offset starts, or the end.
	private static int nextToken(Whole whole, int offset) {
		for (int i = 0; i < whole.piece.raw.size; ++i) {
			if (whole.piece.raw.start[i] >= offset) {
				return whole.piece.raw.start[i];
			}
		}
		return whole.text.length();
	}

	// Where the last raw token before offset ends, or 0.
	private static int previousEnd(Whole whole, int offset) {
		int end = 0;
		for (int i = 0; i < whole.piece.raw.size &&
				whole.piece.raw.end[i] <= offset; ++i) {
			end = whole.piece.raw.end[i];
		}
		return end;
	}

	private static String lines(String text, int a, int b) {
		String[] lines = text.split("\n", -1);
		StringBuilder sb = new StringBuilder();
		for (int n = Math.max(0, Math.min(a, b) - 1);
				n <= Math.min(lines.length - 1, Math.max(a, b)); ++n) {
			sb.append(n + 1).append(": ").append(lines[n]).append('\n');
		}
		return sb.toString();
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

	// Mesa's info log of a fragment shader, null if it compiles.
	private static String mesa(File work, String text, int version)
			throws Exception {
		File file = File.createTempFile("case", ".frag", work);
		Files.writeString(file.toPath(), text);
		Process process = new ProcessBuilder(MESA, "--version",
				String.valueOf(version), file.getPath())
				.redirectErrorStream(true).start();
		String out = new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8);
		process.waitFor();
		Files.delete(file.toPath());
		return out.contains("error:") ? out : null;
	}
}
