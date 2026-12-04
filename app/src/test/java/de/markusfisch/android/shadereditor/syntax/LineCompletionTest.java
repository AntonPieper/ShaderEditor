package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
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

	// The caret is usually a key ahead of the text that was read.
	@Test
	public void anOlderReadingIsAskedWhereTheTextsStopBeingAlike() {
		String main = "void main() {\n\tfloat target;\n";
		// "t" was read, "ta" is typed: asked where the word starts.
		assertEquals(List.of("target", "tan", "tanh"),
				older(main + "\tt\n}\n", main + "\tta", main.length() + 2));
		// A statement typed since: asked where it starts.
		String typed = main + "\tfloat x = 1.0 + 2.0 + ta";
		assertEquals(List.of("target", "tan", "tanh"),
				older(main + "}\n", typed, main.length()));
		// The text that was read ends in the function: it goes on.
		assertEquals(List.of("target", "tan", "tanh"),
				older(main, main + "\tta", main.length()));
		// Typed behind the function: what the reading closed is gone.
		assertEquals(List.of("tan", "tanh"),
				older(main + "}\n", main + "}\nfloat y = ta",
						main.length() + 2));
	}

	// What the line of now offers at its end with the reading of was,
	// which begins with the first alike characters of now.
	private static List<String> older(String was, String now, int alike) {
		assertEquals(was.substring(0, alike), now.substring(0, alike));
		int lineStart = now.lastIndexOf('\n') + 1;
		String line = now.substring(lineStart);
		return GlslCompletion.atColumn(LexedLine.of(GLSL, line, false,
						Syntax.TEXT_START, new LineTokens()), line.length(),
				lineStart, GlslKnowledge.NONE, read(was), alike, List.of(),
				null).words();
	}

	@Test
	public void offersAtMostFiftyWords() {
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
