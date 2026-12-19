package de.markusfisch.android.shadereditor.tree;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.LexedLine;
import de.markusfisch.android.shadereditor.syntax.LineTokens;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * Times the reading of texts and the re-reading after one key, on
 * this machine's JVM. Not a test: tools/tree/times.sh runs it with
 * the files to read.
 */
public final class TreeTimes {
	private TreeTimes() {
	}

	public static void main(String[] args) throws Exception {
		stripKeys();
		for (String arg : args) {
			String text = Files.readString(Path.of(arg),
					StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
			int runs = text.length() > 300_000 ? 20 : 300;
			for (int i = 0; i < runs; ++i) {
				ShaderTree.read(text);
			}
			long[] whole = new long[runs];
			ShaderTree tree = null;
			for (int i = 0; i < runs; ++i) {
				long start = System.nanoTime();
				tree = ShaderTree.read(text);
				whole[i] = System.nanoTime() - start;
			}
			Arrays.sort(whole);
			int tokens = 0;
			int largest = 0;
			for (Piece piece : tree.pieces) {
				tokens += piece.raw.size;
				largest = Math.max(largest, piece.length);
			}
			System.out.printf(Locale.ROOT, "%s: %d chars, %d tokens, %d pieces " +
							"(largest %d chars)%n  read whole: %.3f ms%n",
					Path.of(arg).getFileName(), text.length(), tokens,
					tree.pieces.length, largest, whole[runs / 2] / 1e6);
			keys("one key anywhere", text, tree);
			analysis(text);
			// A block that is being typed: a closing brace is missing
			// from a tenth of the text on.
			int brace = text.indexOf('}', text.length() / 10);
			if (brace >= 0) {
				String open = text.substring(0, brace) + text.substring(brace + 1);
				keys("one key while a brace is open", open, ShaderTree.read(open));
			}
		}
	}

	// One key in the strip, at the end of a long line of a text of 5,000
	// lines: a word behind a name, behind a type, and behind a "," that
	// a declaration may own.
	private static void stripKeys() {
		StringBuilder sb = new StringBuilder("float d;\n");
		for (int i = 0; i < 5000; ++i) {
			sb.append("float f").append(i).append("(vec2 p) { return length(p) * d; }\n");
		}
		String head = sb.toString();
		String run = "float v = " + "f1(vec2(1.)) + ".repeat(150);
		Syntax.Names reading = null;
		for (String line : new String[] {run + "d", run + "float d",
				run + ", d", "float " + run.substring(6) + ", d"}) {
			String text = head + line;
			reading = GlslSyntax.INSTANCE.names(text, Syntax.Names.NONE);
			LexedLine lexed = LexedLine.of(GlslSyntax.INSTANCE, line, false,
					Syntax.TEXT_START, new LineTokens());
			long[] times = new long[2000];
			for (int i = 0; i < times.length; ++i) {
				long start = System.nanoTime();
				GlslSyntax.INSTANCE.complete(lexed, line.length(), head.length(),
						Knowledge.NONE, reading, Syntax.CURRENT, List.of(),
						Knowledge.Scope.NONE, (words, position) -> {
						});
				times[i] = System.nanoTime() - start;
			}
			print("strip at the end of \"..." + line.substring(Math.max(0,
					line.length() - 12)) + "\"", times);
		}
	}

	// The editor's analysis after one key: what the syntax reads of the
	// text (the tree edited, its type set and its declarations for
	// completion), the declarations alone, and the whole analysis, which
	// also reads the outline from the tree (GlslKnowledge).
	private static void analysis(String text) {
		Random random = new Random(2);
		int keys = text.length() > 300_000 ? 60 : 200;
		long[] names = new long[keys];
		long[] scopes = new long[keys];
		long[] whole = new long[keys];
		Syntax.Names reading = GlslSyntax.INSTANCE.names(text,
				Syntax.Names.NONE);
		Analysis analysis = Analysis.of(GlslSyntax.INSTANCE, Text.of(text), 0,
				null);
		for (int round = 0; round < 3; ++round) {
			for (int i = 0; i < keys; ++i) {
				int at = random.nextInt(text.length());
				String typed = text.substring(0, at) + "x" + text.substring(at);
				long start = System.nanoTime();
				Syntax.Names after = GlslSyntax.INSTANCE.names(typed, reading);
				names[i] = System.nanoTime() - start;
				ShaderTree tree = ShaderTree.read(typed);
				start = System.nanoTime();
				GlslCompletion.Scopes.of(tree);
				scopes[i] = System.nanoTime() - start;
				Text now = Text.of(typed);
				start = System.nanoTime();
				Analysis.of(GlslSyntax.INSTANCE, now, i + 1, analysis);
				whole[i] = System.nanoTime() - start;
				reading = GlslSyntax.INSTANCE.names(text, after);
			}
		}
		// The main thread: completing a word of one letter, cut out of a
		// line, at the start of a word of the text.
		long[] complete = new long[keys];
		for (int round = 0; round < 3; ++round) {
			for (int i = 0; i < keys; ++i) {
				int at = random.nextInt(text.length());
				while (at > 0 && Character.isLetter(text.charAt(at - 1))) {
					--at;
				}
				int lineStart = text.lastIndexOf('\n', at - 1) + 1;
				String line = text.substring(lineStart, at) + "c";
				LexedLine lexed = LexedLine.of(GlslSyntax.INSTANCE, line, true,
						Syntax.TEXT_START, new LineTokens());
				long start = System.nanoTime();
				GlslSyntax.INSTANCE.complete(lexed, line.length(), lineStart,
						Knowledge.NONE, reading, Syntax.CURRENT, List.of(),
						Knowledge.Scope.NONE, (words, position) -> {
						});
				complete[i] = System.nanoTime() - start;
			}
		}
		print("completing \"c\" at a word", complete);
		// Opening the strip behind a "." of the text, cut behind it, and
		// the argument types of a call before its first "," or ")".
		long[] members = new long[keys];
		long[] arguments = new long[keys];
		for (int round = 0; round < 3; ++round) {
			for (int i = 0; i < keys; ++i) {
				int dot = text.indexOf('.', random.nextInt(text.length()));
				while (dot > 0 && !Character.isLetter(text.charAt(dot - 1))) {
					dot = text.indexOf('.', dot + 1);
				}
				if (dot < 0) {
					dot = text.indexOf('.');
				}
				int lineStart = text.lastIndexOf('\n', dot) + 1;
				String line = text.substring(lineStart, dot + 1);
				LexedLine lexed = LexedLine.of(GlslSyntax.INSTANCE, line, true,
						Syntax.TEXT_START, new LineTokens());
				long start = System.nanoTime();
				GlslSyntax.INSTANCE.complete(lexed, line.length(), lineStart,
						Knowledge.NONE, reading, Syntax.CURRENT, List.of(),
						Knowledge.Scope.NONE, (words, position) -> {
						});
				members[i] = System.nanoTime() - start;
				int open = text.indexOf('(', random.nextInt(text.length()));
				int name = open;
				while (name > 0 && Character.isLetterOrDigit(text.charAt(name - 1))) {
					--name;
				}
				int caret = open < 0 ? 0 : open + 1;
				while (caret < text.length() && ",)".indexOf(text.charAt(caret)) < 0) {
					++caret;
				}
				start = System.nanoTime();
				GlslSyntax.INSTANCE.argumentTypes(Math.max(0, name), caret,
						reading, Syntax.CURRENT, Knowledge.Scope.NONE);
				arguments[i] = System.nanoTime() - start;
			}
		}
		print("the strip behind a \".\"", members);
		print("argument types of a call", arguments);
		Arrays.sort(names);
		Arrays.sort(scopes);
		Arrays.sort(whole);
		System.out.printf(Locale.ROOT, "  analysis after one key: names " +
						"(edit, type set, declarations) median %.3f ms, 90%% " +
						"%.3f ms; declarations alone %.3f ms; whole analysis " +
						"%.3f ms%n", names[keys / 2] / 1e6,
				names[keys * 9 / 10] / 1e6, scopes[keys / 2] / 1e6,
				whole[keys / 2] / 1e6);
	}

	private static void print(String what, long[] times) {
		Arrays.sort(times);
		System.out.printf(Locale.ROOT, "  %s: median %.3f ms, 99%% %.3f ms, " +
						"largest %.3f ms%n", what, times[times.length / 2] / 1e6,
				times[times.length * 99 / 100] / 1e6,
				times[times.length - 1] / 1e6);
	}

	private static void keys(String what, String text, ShaderTree tree) {
		Random random = new Random(1);
		int keys = 400;
		long[] times = new long[keys];
		long reused = 0;
		long pieces = 0;
		for (int round = 0; round < 3; ++round) {
			for (int i = 0; i < keys; ++i) {
				int at = random.nextInt(text.length());
				String typed = text.substring(0, at) + "x" + text.substring(at);
				long start = System.nanoTime();
				ShaderTree after = tree.edit(typed, at, at, at + 1);
				times[i] = System.nanoTime() - start;
				reused += after.reused;
				pieces += after.pieces.length;
			}
		}
		Arrays.sort(times);
		System.out.printf(Locale.ROOT, "  %s: median %.3f ms, 90%% %.3f ms, 99%% " +
						"%.3f ms, largest %.3f ms; %.1f%% of the pieces taken over%n",
				what, times[keys / 2] / 1e6, times[keys * 9 / 10] / 1e6,
				times[keys * 99 / 100] / 1e6, times[keys - 1] / 1e6,
				100.0 * reused / pieces);
	}
}
