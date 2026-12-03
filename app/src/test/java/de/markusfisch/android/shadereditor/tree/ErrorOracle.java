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

import de.markusfisch.android.shadereditor.syntax.MissingSemicolon;

/**
 * Asks Mesa's compiler where texts it compiles fail once they are
 * broken, and compares that with where the tree places the error
 * ({@link ShaderTree#firstError}). Each valid text is broken as the
 * study of the tree broke them (ParserTest): one function's body in
 * one of five ways, and one token anywhere in one of three, twelve
 * times each with seed 7. Then every text loses one ';' at a time, up
 * to twelve of them, and the place the lexer guesses for it
 * ({@link MissingSemicolon}, given the message a driver of the
 * "'x' : syntax error" kind writes for Mesa's token) is compared with
 * the place of a MISSING ';' node, and Mesa judges each with the ';'
 * put in.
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
		int mesaLine = Integer.parseInt(m.group(1)) - 1;
		Whole whole = new Whole(b.text);
		int mesaAt = offset(b.text, mesaLine, Integer.parseInt(m.group(2)));
		int token = tokenAt(whole, mesaAt);
		String message = token < 0 ? m.group(3) : "'" + b.text.substring(
				whole.piece.raw.start[token], whole.piece.raw.end[token]) +
				"' : syntax error";
		int old = MissingSemicolon.place(b.text, mesaLine, message);
		int now = missingSemicolon(b.text, mesaLine);
		int gap = previousEnd(whole, b.from);
		// Whether the engine shows each: the trial compiles, or its
		// first error is on a later line.
		boolean[] shown = new boolean[2];
		for (String which : new String[]{"lexer guess", "MISSING ';' node"}) {
			int place = which.startsWith("lexer") ? old : now;
			String kind = "semicolon: " + which + " ";
			if (place < 0) {
				count(counts, kind + "proposes nothing");
				continue;
			}
			count(counts, kind + "proposes");
			if (place >= gap && place <= b.from) {
				count(counts, kind + "proposes the deleted place");
			}
			String trial = b.text.substring(0, place) + ";" +
					b.text.substring(place);
			String after = mesa(work, trial, b.version);
			Matcher e = after == null ? null : ERROR.matcher(after);
			if (e == null || !e.find()) {
				count(counts, kind + "Mesa compiles it so");
			} else if (Integer.parseInt(e.group(1)) - 1 > mesaLine) {
				count(counts, kind + "Mesa's first error moves to a later line");
			} else {
				count(counts, kind + "Mesa refuses it so");
				continue;
			}
			shown[which.startsWith("lexer") ? 0 : 1] = true;
		}
		count(counts, "semicolon: shown by " + (shown[0] ? shown[1] ? "both"
				: "the lexer guess only" : shown[1] ? "the node only" : "neither"));
		if (shown[0] && !shown[1]) {
			System.out.println("differ: guess " + old + " node " + now +
					" deleted " + b.from + "\n" + lines(b.text,
					line(b.text, b.from), mesaLine));
		}
	}

	// Where a MISSING ';' node stands that is the first node of the
	// tree, at or before line; -1 for none. A MISSING node is one of a
	// ';' where the tree, with a ';' put there, has no node there.
	private static int missingSemicolon(String text, int line) {
		int[] at = ShaderTree.read(text).firstError();
		if (at == null || at[0] != at[1] || line(text, at[0]) > line) {
			return -1;
		}
		int[] then = ShaderTree.read(text.substring(0, at[0]) + ";" +
				text.substring(at[0])).firstError();
		return then == null || then[0] > at[0] + 1 ? at[0] : -1;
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

	// The raw token that starts at offset, -1 for none.
	private static int tokenAt(Whole whole, int offset) {
		for (int i = 0; i < whole.piece.raw.size; ++i) {
			if (whole.piece.raw.start[i] == offset) {
				return i;
			}
		}
		return -1;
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
