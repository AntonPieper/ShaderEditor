package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * {@link RawLine} against {@link Lexer}: a text read line by line gives
 * the tokens of the whole text cut at line ends, and its comments are
 * what lies between those tokens but white space and line
 * continuations. The one exception is a token written across a line
 * continuation, which each line has its half of: the lines it touches
 * are not compared.
 */
public class RawLineTest {
	// The places a state is given by: where a line starts and ends.
	private static final String[] AWKWARD = {
			"/*\nfloat x;\n*/ float y;",
			"/**/\n/*\n",
			"x = 1; \\\n#define A 1\n#define B 2 \\\n + 3\nB",
			"\\\n#define A 1\n",
			"#define A /* c\n\n */ 1.0\nA",
			"#define A // c \\\n d\ne",
			"#\\\ndefine A 1\n#\\\n\\\ninclude \"a\"\n",
			"# pragma \\\n se \"a\"\n#pragma\\\nse \"b\"\n",
			"#pragma parameter A \"Label (Hz)\" 1.0\n#error \"no\"\n",
			"#pragma x \"a /* b\" 1.0\ny\n#error \"x // y\"\nz",
			"#pragma \\\n/* x\ny\n#error a /\\\n/ b\nc\n#pragma /\\\n* d\ne",
			"#pragma se \"a\" /* b\n*/ c\n#include \"d\" // e\nf",
			"a\r\nb\rc\nd\n\re\\\r\n#f\\\n\r#g",
			"\uFEFF#version 300 es\n\tfloat\tx;\n",
			"float x; /* c\n\tmore\t*/ y",
			"x /\\\n/ c\ny /\\\n* c\n*/ z /\\\n\\\n= 2;",
			"/* a *\\\n/ b\n/* *\\\n\\\n/ c",
			"a.\nb /* .\n */ c.\n#define X\nd",
			"float k\\\n2 = 2.0;",
			"x \\",
			"x \\\n",
			"// c \\",
			"/* c",
			"#define S \"a\\\nb\"",
			"x = 1.0e\\\n5 + 0x1\\\nF;",
			"fooä = 1; \\ä\ny",
			"x /\\\n \\\n\\\n* y",
			"#define S \"a/*b\" x\n\"a\\\nb//c\" d \"e<\" // f\nz",
	};

	@Test
	public void awkwardPlaces() {
		for (String text : AWKWARD) {
			assertSameTokens("", text);
		}
	}

	@Test
	public void recordedCasesAndThemDamaged() {
		for (MeaningOracle.Case c : MeaningOracle.cases()) {
			Random random = TreeTexts.drawsOf(c.text(), 41);
			assertSameTokens(c.name(), c.text());
			for (int k = 0; k < 6; ++k) {
				assertSameTokens(c.name() + " damaged",
						TreeTexts.damaged(c.text(), random));
			}
		}
	}

	@Test
	public void randomTexts() {
		Random random = new Random(43);
		for (int n = 0; n < 20000; ++n) {
			assertSameTokens("soup #" + n,
					TreeTexts.soup(random, random.nextInt(40)));
		}
	}

	@Test
	public void statesAreEqualExactlyWhenTheRestIsTheSame() {
		String[] probes = {"x", "define x", "/ x", "* x", "/x", "*/x",
				"*/define", "\"a\" x", "se \"a\"", "\\\nx", "#x", "\nx",
				"*/#x", "*/\"a\" x", "*/se \"a\"", "*/define x", "// x", "<//x>", "*/<//x>"};
		// The first text to end in each state, and what each probe reads
		// as behind it.
		Map<Integer, String> prefixes = new HashMap<>();
		Map<Integer, List<List<String>>> rests = new HashMap<>();
		List<String> texts = new ArrayList<>(List.of(AWKWARD));
		Random random = new Random(47);
		for (int n = 0; n < 20000; ++n) {
			texts.add(TreeTexts.soup(random, random.nextInt(12)));
		}
		for (String text : texts) {
			int state = endState(text);
			String known = prefixes.putIfAbsent(state, text);
			if (known == null) {
				rests.put(state, rests(text, probes));
				continue;
			}
			List<List<String>> expected = rests.get(state);
			for (int i = 0; i < probes.length; ++i) {
				assertEquals(text + " | " + known + " | " + probes[i],
						expected.get(i), rest(text, probes[i]));
			}
		}
		for (Map.Entry<Integer, String> a : prefixes.entrySet()) {
			for (Map.Entry<Integer, String> b : prefixes.entrySet()) {
				if (a.getKey() < b.getKey() &&
						rests.get(a.getKey()).equals(rests.get(b.getKey()))) {
					throw new AssertionError("No probe tells apart " +
							a.getValue() + " | " + b.getValue());
				}
			}
		}
	}

	private static List<List<String>> rests(String text, String[] probes) {
		List<List<String>> rests = new ArrayList<>();
		for (String probe : probes) {
			rests.add(rest(text, probe));
		}
		return rests;
	}

	// The state the line after text and a line break starts in.
	private static int endState(String text) {
		RawLine line = new RawLine();
		int state = 0;
		for (String l : lines(text)) {
			state = line.read(l, state);
		}
		return state;
	}

	// What a probe line behind text and a line break reads as.
	private static List<String> rest(String text, String probe) {
		List<String> rest = new ArrayList<>();
		int from = text.length() + 1;
		for (String piece : linePieces(text + "\n" + probe)) {
			String[] p = piece.split(" ", 3);
			int start = Integer.parseInt(p[0]);
			if (start >= from) {
				rest.add((start - from) + " " +
						(Integer.parseInt(p[1]) - from) + " " + p[2]);
			}
		}
		return rest;
	}

	private static void assertSameTokens(String where, String text) {
		where += ": " + text.replace("\n", "\\n").replace("\r", "\\r");
		List<String> whole = new ArrayList<>();
		RawTokens raw = new RawTokens();
		Lexer lexer = new Lexer(text, 0, new Symbols(), raw);
		while (lexer.next()) {
			// One piece per line of the token.
		}
		boolean[] gap = new boolean[text.length()];
		java.util.Arrays.fill(gap, true);
		boolean[] skip = new boolean[text.length() + 1];
		int[] lineStarts = lineStarts(text);
		for (int t = 0; t < raw.size; ++t) {
			java.util.Arrays.fill(gap, raw.start[t], raw.end[t], false);
			int first = lineOf(lineStarts, raw.start[t]);
			int last = lineOf(lineStarts, raw.end[t] - 1);
			for (int l = first; l <= last && last > first; ++l) {
				skip[l] = true;
			}
		}
		// So are those of a number the preprocessor reads across a
		// continuation, which glues a name to it in the next line.
		for (int t = 1; t < raw.size; ++t) {
			int number = t - 1;
			while (number > 0 && raw.kind[number] != RawTokens.NUMBER) {
				--number;
			}
			int first = lineOf(lineStarts, raw.start[number]);
			for (int l = first; raw.kind[t] == RawTokens.GLUED_NAME &&
					l <= lineOf(lineStarts, raw.start[t]); ++l) {
				skip[l] = true;
			}
		}
		// So are the lines a "/" that starts a comment ends.
		for (int i = 0; i + 1 < text.length(); ++i) {
			if (gap[i] && text.charAt(i) == '/' && text.charAt(i + 1) == '\\') {
				skip[lineOf(lineStarts, i)] = true;
			}
		}
		for (int t = 0; t < raw.size; ++t) {
			if (!skip[lineOf(lineStarts, raw.start[t])]) {
				whole.add(raw.start[t] + " " + raw.end[t] + " " +
						raw.kind[t] + " " + raw.is(t, RawTokens.DIRECTIVE));
			}
		}
		List<String> lines = new ArrayList<>();
		for (String piece : linePieces(text)) {
			String[] p = piece.split(" ");
			int start = Integer.parseInt(p[0]);
			int end = Integer.parseInt(p[1]);
			assertTrue(where, start < end);
			if (skip[lineOf(lineStarts, start)]) {
				continue;
			}
			if (Integer.parseInt(p[2]) != RawLine.COMMENT) {
				lines.add(piece.substring(0, piece.lastIndexOf(' ')));
				continue;
			}
			for (int i = start; i < end; ++i) {
				assertTrue(where + " comment at " + i, gap[i]);
				gap[i] = false;
			}
		}
		assertEquals(where, whole, lines);
		// What is left between the tokens is white space and line
		// continuations.
		for (int i = 0; i < text.length(); ++i) {
			char c = text.charAt(i);
			assertTrue(where + " left at " + i, !gap[i] ||
					skip[lineOf(lineStarts, i)] || c == ' ' || c == '\t' ||
					c == '\n' || c == '\r' || c == '\\' || c < 0x20 ||
					c > 0x7e);
		}
	}

	// The tokens of RawLine for each line, at offsets into text: start,
	// end, kind, whether in a directive, which token of it.
	private static List<String> linePieces(String text) {
		List<String> pieces = new ArrayList<>();
		RawLine line = new RawLine();
		int state = 0;
		int[] starts = lineStarts(text);
		List<String> lines = lines(text);
		for (int l = 0; l < lines.size(); ++l) {
			state = line.read(lines.get(l), state);
			for (int t = 0; t < line.size(); ++t) {
				pieces.add((starts[l] + line.start(t)) + " " +
						(starts[l] + line.end(t)) + " " + line.kind(t) + " " +
						(line.kind(t) != RawLine.COMMENT && line.inDirective(t)) +
						" " + line.place(t));
				assertTrue(line.end(t) <= lines.get(l).length());
			}
			if (l == lines.size() - 1) {
				state = 0;
			}
		}
		return pieces;
	}

	// As GlslSyntax.lex splits: at "\r" or "\n", both together one end.
	private static List<String> lines(String text) {
		List<String> lines = new ArrayList<>();
		int[] starts = lineStarts(text);
		for (int l = 0; l < starts.length; ++l) {
			int end = text.length();
			if (l + 1 < starts.length) {
				end = starts[l + 1] - 1;
				char c = end > starts[l] ? text.charAt(end - 1) : 0;
				if ((c == '\n' || c == '\r') && c != text.charAt(end)) {
					--end;
				}
			}
			lines.add(text.substring(starts[l], end));
		}
		return lines;
	}

	private static int[] lineStarts(String text) {
		List<Integer> starts = new ArrayList<>(List.of(0));
		for (int i = 0; i < text.length(); ++i) {
			char c = text.charAt(i);
			if (c == '\n' || c == '\r') {
				char other = c == '\r' ? '\n' : '\r';
				if (i + 1 < text.length() && text.charAt(i + 1) == other) {
					++i;
				}
				starts.add(i + 1);
			}
		}
		return starts.stream().mapToInt(Integer::intValue).toArray();
	}

	private static int lineOf(int[] starts, int offset) {
		int i = java.util.Arrays.binarySearch(starts, offset);
		return i >= 0 ? i : -i - 2;
	}
}
