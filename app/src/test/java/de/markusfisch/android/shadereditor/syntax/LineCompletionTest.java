package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.AnalysisScheduler;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectKnowledge;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tree.RawLine;

/**
 * {@link GlslCompletion#atColumn} against {@link GlslCompletion#atOffset}:
 * the line of the cursor and its start state complete as the whole text
 * does, the new editor as the old one.
 */
public class LineCompletionTest {
	private static final Syntax GLSL = GlslSyntax.INSTANCE;
	private static final List<String> EXTRA = List.of("resolution", "time");
	private static final String[] TRICKY = {
			"/* a\n*/ fl",
			"/* a\n*/",
			"/* a\nx*/",
			"/* a\n/*/ b */ ve",
			"/*/ x */ ti",
			"/**/fl",
			"// a \\\nb */ fl",
			"// a \\\n\nfl",
			"#define A /* c\n */ fl\n#if de",
			"#def",
			"float time2;\nvoid main() { tim",
			"x \\\nfl",
			"a 😀b",
	};

	@Test
	public void completesLikeTheWholeTextOnEveryBundledShader()
			throws IOException {
		for (Map.Entry<String, String> shader :
				BundledShaders.read().entrySet()) {
			assertEveryOffset(shader.getKey(), shader.getValue());
		}
	}

	@Test
	public void completesLikeTheWholeTextAroundCommentsAndContinuations() {
		for (String text : TRICKY) {
			assertEveryOffset(text, text);
		}
	}

	@Test
	public void leavesOutTheDeclarationBeingTyped() {
		String text = "float tim";
		assertEquals(new GlslCompletion.Completions(List.of("time"), 3),
				GlslCompletion.atColumn(LexedLine.of(GLSL, text, false,
						Syntax.TEXT_START, new LineTokens()), 9, 0,
						GlslKnowledge.NONE, read(text), Syntax.CURRENT, EXTRA,
						null));
	}

	// The caret is usually a key ahead of the text that was analysed.
	// Then the strip offers what the analysis of the text offers, but
	// names declared by the keys that are ahead, and none from the text
	// where the keys could change a scope.
	@Test
	public void anOlderAnalysisOffersNoNameFromTheWrongScope() {
		String pre = "#version 300 es\nout vec4 color;\n";
		// A word typed one key ahead: as once it is analysed.
		String two = pre + "float one() { float zzFirst; return 1.; }\n" +
				"void main() { float zzSecond; color = vec4(z); }";
		assertEquals("[zzSecond] then [zzSecond]",
				lagging(two, "vec4(z", "vec4(zz", false, "vec4(zz"));
		// And behind blanks typed before it.
		assertEquals("[zzSecond] then [zzSecond]",
				lagging(two, "vec4(z);", "vec4(z); zz", false, "; zz"));
		assertEquals("[zzSecond] then [zzSecond]",
				lagging(two, "vec4(z);", "vec4(z);\n\tz", false, "\tz"));
		assertEquals("[zzGlobal] then [zzGlobal]", lagging(pre +
						"#define WRAP(x) x\nfloat zzGlobal;\n" +
						"void main() { color = vec4(WRAP(z)); }", "WRAP(z",
				"WRAP(zz", false, "WRAP(zz"));
		// In the first line, before what it declares.
		assertEquals("[] then []", lagging("zz\nfloat zzLater;", "zz\n",
				"zzL\n", false, "zzL"));
		// Behind a "(" typed with it; with the caret before the edit.
		assertEquals("[zzSecond] then [zzSecond]",
				lagging(two, "vec4(z)", "vec4((zz)", false, "((zz"));
		assertEquals("[zzSecond] then [zzSecond]", lagging(two + "\n}",
				"\n}", "\nfloat x; }", false, "vec4(z"));
		// An edit in another function: nothing until it is analysed.
		assertEquals("[] then [zzSecond]", lagging(two, "return 1.",
				"return 2.", false, "vec4(z"));
		assertEquals("[] then [zzSecond]", lagging(two, "zzFirst;",
				"zzFirstly;", false, "vec4(z"));
		// A paste that closes a block, a "}" deleted, a declaration
		// typed just above.
		assertEquals("[] then []", lagging(pre + "void main() { " +
						"{ float zzInner; color = vec4(0.); } }",
				"color = vec4(0.); }", "} color = vec4(zz);", false,
				"vec4(zz"));
		assertEquals("[] then [zzInner]", lagging(pre + "void main() { " +
						"{ float zzInner; } color = vec4(zz); } }",
				"} color", " color", false, "vec4(zz"));
		assertEquals("[] then [zzNew]", lagging(pre +
						"void main() { color = vec4(zz); }", "{ color",
				"{ float zzNew; color", false, "vec4(zz"));
		// Undone back to the text that was analysed: it is current.
		assertEquals("[zzGlobal] then [zzGlobal]", lagging(pre +
						"float zzGlobal;\nvoid main() { color = vec4(zz); }",
				"#version", " #version", true, "vec4(zz"));
	}

	// In a project, a condition on a name an included file may define
	// is not decided: what its arms declare is offered.
	@Test
	public void offersWhatAnArmOnAFlagOfAnIncludeDeclares() {
		String text = "#version 300 es\nout vec4 color;\n" +
				"#include \"lib.glsl\"\n#if ENABLE_FOG\nfloat zzFog;\n" +
				"#endif\nvoid main() { color = vec4(zz); }\n";
		ProjectPath main = ProjectPath.parse("main.frag").value();
		List<String> extra = ProjectKnowledge.of(Map.of(main,
				text.getBytes(StandardCharsets.UTF_8),
				ProjectPath.parse("lib.glsl").value(),
				"#define ENABLE_FOG 1\nfloat zzImported;\n".getBytes(
						StandardCharsets.UTF_8)), ProjectKnowledge.NONE).names(
				main);
		int caret = text.indexOf("zz)") + 2;
		assertEquals(List.of("zzFog", "zzImported"), strip(text, caret,
				read(text), Syntax.CURRENT, extra));
	}

	// What the new editor offers behind caret, the end of the first
	// one in the text that replacing at from with to (then undone if
	// undo) makes of before: while before's analysis is the latest,
	// and once the text is analysed.
	private static String lagging(String before, String from, String to,
			boolean undo, String caret) {
		Document document = new Document(Text.of(before));
		List<Runnable> tasks = new ArrayList<>();
		AnalysisScheduler scheduler = new AnalysisScheduler(document, GLSL,
				50, Runnable::run, new AnalysisScheduler.MainThread() {
			@Override
			public void post(Runnable task, long delayMillis) {
				tasks.add(task);
			}

			@Override
			public void cancel(Runnable task) {
				tasks.remove(task);
			}
		}, analysis -> {
		});
		Runnable drain = () -> {
			while (!tasks.isEmpty()) {
				tasks.remove(0).run();
			}
		};
		drain.run();
		// As a key does: what from and to begin and end with stays.
		int at = before.indexOf(from);
		int head = 0;
		int tail = 0;
		for (int n = Math.min(from.length(), to.length()); head < n &&
				from.charAt(head) == to.charAt(head); ++head) {
		}
		for (int n = Math.min(from.length(), to.length()) - head; tail < n &&
				from.charAt(from.length() - 1 - tail) ==
						to.charAt(to.length() - 1 - tail); ++tail) {
		}
		document.replace(at + head, at + from.length() - tail,
				Text.of(to.substring(head, to.length() - tail)));
		if (undo) {
			document.undo();
		}
		String text = document.text().toString();
		int offset = text.indexOf(caret) + caret.length();
		document.select(offset, offset);
		List<String> older = new ArrayList<>(strip(text, offset, scheduler.latest().reading(),
				scheduler.alike(), List.of()));
		drain.run();
		assertEquals(Syntax.CURRENT, scheduler.alike());
		List<String> analysed = new ArrayList<>(strip(text, offset,
				scheduler.latest().reading(), Syntax.CURRENT, List.of()));
		scheduler.close();
		older.removeAll(GlslCompletion.KEYS);
		analysed.removeAll(GlslCompletion.KEYS);
		return older + " then " + analysed;
	}

	// What the new editor offers at offset of text from reading.
	public static List<String> strip(String text, int offset,
			Syntax.Names reading, int alike, List<String> extraWords) {
		int lineStart = text.lastIndexOf('\n', offset - 1) + 1;
		int lineEnd = text.indexOf('\n', offset);
		LineTokens tokens = new LineTokens();
		int state = Syntax.TEXT_START;
		for (int p = 0; p < lineStart; ) {
			int end = text.indexOf('\n', p);
			state = GLSL.lexLine(text.substring(p, end), true, state, tokens);
			p = end + 1;
		}
		String line = text.substring(lineStart, lineEnd < 0 ? text.length()
				: lineEnd);
		return GlslCompletion.atColumn(LexedLine.of(GLSL, line, lineEnd >= 0,
						state, tokens), offset - lineStart, lineStart,
				GlslKnowledge.NONE, reading, alike, extraWords, null).words();
	}

	@Test
	public void theNewEditorOffersAtMostFiftyWords() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 1000; ++i) {
			sb.append("float v").append(i).append(";\n");
		}
		String text = sb.toString();
		List<String> words = GlslCompletion.atColumn(LexedLine.of(GLSL, "v",
				false, Syntax.TEXT_START, new LineTokens()), 1, text.length(),
				GlslKnowledge.NONE, read(text), Syntax.CURRENT, List.of(),
				null).words();
		assertEquals(50, words.size());
		assertEquals("v0", words.get(0));
		assertEquals("v1", words.get(1));
		assertEquals("v10", words.get(2));
		// The old editor's strip scrolls to every one.
		String typed = text + "v";
		List<String> all = GlslCompletion.atOffset(GlslSyntax.lex(typed),
				typed, typed.length(), read(text), List.of()).words();
		assertEquals(1000, all.stream().filter(word ->
				word.matches("v[0-9]+")).count());
	}

	@Test
	public void completesFromTheLinesOfADocument() {
		String text = "/* a\nb */ fl";
		Tokens tokens = GlslSyntax.lex(text);
		LexedLine line = new LineStyles(new Document(Text.of(text)), GLSL, 10)
				.runs(1).line();
		assertEquals(RawLine.BLOCK_COMMENT,
				line.state() & RawLine.BLOCK_COMMENT);
		assertEquals(GlslCompletion.atOffset(tokens, text, 12, read(text),
						EXTRA),
				GlslCompletion.atColumn(line, 7, 5, GlslKnowledge.NONE,
						read(text), Syntax.CURRENT, EXTRA, null));
	}

	private static Syntax.Names read(String text) {
		return GLSL.names(text, Syntax.Names.NONE);
	}

	private static void assertEveryOffset(String name, String source) {
		String text = source.replace("\r\n", "\n").replace('\r', '\n');
		Tokens tokens = GlslSyntax.lex(text);
		Syntax.Names reading = read(text);
		String[] lines = text.split("\n", -1);
		LineTokens lineTokens = new LineTokens();
		int state = Syntax.TEXT_START;
		int lineStart = 0;
		for (int n = 0; n < lines.length; ++n) {
			String line = lines[n];
			boolean breakFollows = n + 1 < lines.length;
			LexedLine lexed = LexedLine.of(GLSL, line, breakFollows, state,
					lineTokens);
			for (int column = 0; column <= line.length(); ++column) {
				int offset = lineStart + column;
				assertEquals(name + " at " + offset,
						GlslCompletion.atOffset(tokens, text, offset, reading,
								EXTRA),
						GlslCompletion.atColumn(lexed, column, lineStart,
								GlslKnowledge.NONE, reading, Syntax.CURRENT,
								EXTRA, null));
			}
			state = lexed.endState();
			lineStart += line.length() + 1;
		}
	}
}
