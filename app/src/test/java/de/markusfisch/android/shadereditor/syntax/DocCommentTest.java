package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.Traced;
import de.markusfisch.android.shadereditor.tree.RawLine;

public class DocCommentTest {
	// One letter a character: doc words, keyword, stress (control flow),
	// string, link word, grey comment, other token; a blank stays one.
	@Test
	public void itsWordsAreMarkdown() {
		colours("/** A `b` **c** */", "ccc d sss fffff cc");
		colours("/*! a */", "ccc d cc");
		colours("/// # Head", "ccc k kkkk");
		colours("//! [go](https://a.b)", "ccc cllcccccccccccccc");
		colours("1.; ///< - of a", "ooo cccc k dd d");
	}

	@Test
	public void theStarThatLeadsALineIsAMark() {
		colours("/**\n * # A\n * - b\n *\n *c* d\n **e**\n */",
				"ccc\n c k k\n c k d\n c\n fff d\n fffff\n cc");
	}

	// In a comment of code; in a file of Markdown it is emphasis.
	@Test
	public void aStarInsideAWordMultiplies() {
		for (String code : new String[]{"2*3*4", "a*b*c", "a**b**c",
				"(a*b)*c*d", "2.*x*3."}) {
			colours("/// " + code, "ccc " + code.replaceAll(".", "d"));
			assertEquals(code, DocComment.words("/// " + code));
			assertTrue(MarkdownRender.blocks(DocComment.page("/// " + code))
					.get(0).text().marks().isEmpty());
		}
		assertEquals("a b, c d",
				DocComment.words("/// *a* **b**, *c* ***d***"));
		assertEquals("234", MarkdownRender.inline("2*3*4", null).text());
	}

	@Test
	public void tagsAreKeywordsAndTheirNamesStandApart() {
		colours("/** @param uv the *place*",
				"ccc kkkkkk ss ddd fffffff");
		colours("/// \\param[in] a b", "ccc kkkkkkkkkk s d");
		colours("/// @param", "ccc kkkkkk");
		colours("/// @return x", "ccc kkkkkkk d");
		colours("/// @brief x", "ccc kkkkkk d");
		colours("/// @params x", "ccc ddddddd d");
		colours("/// at @param", "ccc dd dddddd");
	}

	@Test
	public void aPlainCommentAndARuleStayGrey() {
		for (String plain : new String[]{"// a `b`", "/* **a** */",
				"/**/", "/***/", "/*** a ***/", "//// a", "//////",
				"/* /** a */", "// /// a", "/***\n * a\n */"}) {
			colours(plain, plain.replaceAll("\\S", "c"));
		}
	}

	@Test
	public void codeBehindItIsCode() {
		colours("/** a */ 1. /** b\n */ 1. // c",
				"ccc d cc oo ccc d\n cc oo cc c");
	}

	@Test
	public void theCodeOfAFenceIsReadAsWords() {
		colours("/**\n * ```glsl\n * a;\n * ```\n */",
				"ccc\n c ccccccc\n c dd\n c ccc\n cc");
	}

	@Test
	public void allStarsBeforeTheEndAreItsMark() {
		colours("/** a **/ 1.", "ccc d ccc oo");
		colours("/**\n * a\n **/", "ccc\n c d\n ccc");
	}

	@Test
	public void aPointBeforeItChangesNoColour() {
		colours("a.\n/// b \\\nc d", "oo\nccc d d\nd d");
	}

	@Test
	public void aLineGoesOnBehindABackslash() {
		colours("/// a \\\n - b\n1.", "ccc d d\n k d\noo");
	}

	// Completion, folding and the build's readers see one comment.
	@Test
	public void theTokensAreThoseOfTheLexer() {
		String[] parts = {"/**", "*/", "*", "/", "///", "//!", "```", "```glsl",
				" ", "\\\n", "\n", "\n", "\n", "a", ".", "#", "#define",
				"@param x", "/*!", "\"", "1"};
		Random random = new Random(7);
		for (int n = 0; n < 20_000; ++n) {
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < 24; ++i) {
				sb.append(parts[random.nextInt(parts.length)]);
			}
			String[] lines = sb.toString().split("\n", -1);
			RawLine raw = new RawLine();
			LineTokens tokens = new LineTokens();
			int rawState = 0;
			int state = 0;
			for (String line : lines) {
				rawState = raw.read(line, rawState);
				LexedLine lexed = LexedLine.of(GlslSyntax.INSTANCE, line,
						true, state, tokens);
				state = lexed.endState();
				assertTrue(state >= 0 && state < 256);
				assertEquals(sb.toString(), rawState,
						DocComment.raw(state & ~GlslSyntax.DOT));
				int at = 0;
				for (int i = 0; i < raw.size(); ++i) {
					int end = raw.end(i);
					assertEquals(raw.start(i), lexed.start(at));
					while (lexed.end(at) < end) {
						++at;
					}
					assertEquals(raw.kind(i) == RawLine.COMMENT,
							lexed.style(at) == Style.COMMENT);
					int token = at++;
					if (GlslSyntax.INSTANCE.comment(lexed, token, tokens)) {
						int last = lexed.start(token);
						for (int j = 0; j < tokens.size(); ++j) {
							assertTrue(tokens.start(j) >= last);
							last = tokens.end(j);
						}
						assertTrue(last <= end);
						assertEquals("", line.substring(last, end).trim());
					}
				}
			}
		}
	}

	@Test
	public void anEditInALongOneColoursTheLinesBelow() {
		Document document = new Document(Text.of("/**\n" +
				" * some `words`\n".repeat(5_000) + " */\nfloat a;"));
		LineStyles styles = new LineStyles(document, GlslSyntax.INSTANCE,
				LineStyles.BUDGET);
		while (styles.continuation() != null) {
			styles.apply(styles.continuation().run(100_000));
		}
		styles.show(2_500, 2_540);
		int at = document.text().lineStart(2_500);
		document.replace(at, at, Text.of("*/ /*\n"));
		styles.show(2_500, 2_540);
		assertEquals(1, styles.runs(2_510).size());
		document.replace(at, at + 6, Text.of(""));
		styles.show(2_500, 2_540);
		assertEquals(Style.DOC, styles.runs(2_510).style(1));
		// Not one any more.
		document.replace(2, 3, Text.of(""));
		while (styles.continuation() != null) {
			styles.apply(styles.continuation().run(100_000));
		}
		styles.show(2_500, 2_540);
		assertEquals(Style.COMMENT, styles.runs(2_510).style(0));
		assertEquals(1, styles.runs(2_510).size());
	}

	@Test
	public void aLineOfAMebibyteKeepsOneColour() {
		for (String s : new String[]{"*", "`", "[", " ", "a", "\\"}) {
			Document document = new Document(Text.of("/** a" +
					s.repeat(1 << 20)));
			LineStyles styles = new LineStyles(document, GlslSyntax.INSTANCE,
					LineStyles.BUDGET);
			assertEquals(2, styles.runs(0).size());
		}
	}

	@Test
	public void completionGoesOnBehindIt() {
		LineTokens tokens = new LineTokens();
		int state = GlslSyntax.INSTANCE.lexLine("/** a", true, 0, tokens);
		String text = " */ smoo";
		LexedLine line = LexedLine.of(GlslSyntax.INSTANCE, text, false,
				state, tokens);
		GlslSyntax.INSTANCE.complete(line, text.length(), 6, Knowledge.NONE,
				true, java.util.List.of(), (words, position) ->
						assertTrue(words.contains("smoothstep")));
		// Behind its end there is no word, but it is over.
		int[] offered = {-1};
		GlslSyntax.INSTANCE.complete(line, 3, 6, Knowledge.NONE, true,
				java.util.List.of(), (words, position) ->
						offered[0] = words.size());
		int inside = offered[0];
		GlslSyntax.INSTANCE.complete(line, 1, 6, Knowledge.NONE, true,
				java.util.List.of(), (words, position) ->
						offered[0] = words.size());
		assertEquals(0, offered[0]);
		assertTrue(inside > 0);
	}

	@Test
	public void lookUpShowsWordsWithoutMarks() {
		assertEquals("A disc of radius r.\np: the place\nr: how far\n" +
						"\u2192 1 inside", documentation("/**\n" +
				" * A **disc** of\n * radius `r`.\n * @param p the place\n" +
				" * @param r how far\n * @return 1 inside\n */\n"));
		assertEquals("Head\n\u2022 a\n\u2022 b", documentation(
				"/// # Head\n/// - a\n/// - b\n"));
		assertEquals("2*pi*r, `x`", documentation("// 2*pi*r, `x`\n"));
	}

	@Test
	public void aBannerIsNoWord() {
		String bar = "/".repeat(30) + "\n";
		assertEquals("Smooth noise.", documentation(
				bar + "/// Smooth noise.\n" + bar));
		assertEquals("Smooth noise.", documentation(
				"/** Smooth noise. **/\n"));
		assertEquals("Goes on here", DocComment.words(
				"/// Goes on \\\n    here\n"));
	}

	@Test
	public void anEmptyOneDoesNotHideTheCommentBehind() {
		assertEquals("the size", GlslKnowledge.of(
				"/** */\nfloat a; // the size\n").symbols().get(0)
				.documentation());
	}

	// Its Markdown would take the square of its length.
	@Test
	public void onlyTheFirstCharactersAreRead() {
		String words = DocComment.words("/// " + "a ".repeat(30_000));
		assertTrue(words.length() > 3_900 && words.length() <= 4_000);
	}

	@Test
	public void findsThoseThatHaveTheirLinesForThemselves() {
		found("/** a */\nx;\n /**\n  * b\n  */\n", "0-0 2-4");
		found("/// a\n/// b\n\n//! c\n  /// d\nx; /// e", "0-1 3-4");
		found("/** a */ x;\nx; /** b\n */\n/** c\n*/ x;", "");
		found("// a\n/* b */\n/*** c ***/\n//// d", "");
		found("/// a \\\nb\n/// c", "0-2");
		found("/** a\n */\n/** b */\n/// c", "0-1 2-2 3-3");
	}

	@Test
	public void findsNoneWithoutAnEndOrWordsOrFarTooLong() {
		found("/** a\nb", "");
		found("/** a", "");
		found("/** */\n///\n/// ---", "");
		found("/** " + "word\n".repeat(700) + "*/\n/// a", "0-700 701-701");
		found("/** " + "word\n".repeat(900) + "*/\n/// a", "901-901");
	}

	@Test
	public void readsOnlyTheLinesAskedForAndTheEndOfTheLast() {
		Text text = Text.of("/// a\n" + "x;\n".repeat(5) +
				"/** b\n\n\n */\n/// c\n");
		assertEquals("6-9", lines(DocComment.find(text, 1, 7)));
		assertEquals("0-0", lines(DocComment.find(text, 0, 6)));
	}

	// Code taken out, longer than what is read above the screen.
	@Test
	public void findsNoneInACommentThatIsOpenWhereItStarts() {
		String out = "/*\n" + "x;\n/// a\n".repeat(300) + "*/\n/// b\n";
		assertEquals("602-602", lines(DocComment.find(Text.of(out), 400, 603)));
		assertEquals("400-400 402-402", lines(DocComment.find(Text.of(
				"/* a */\n" + out.substring(3)), 400, 403)));
		assertEquals("0-3", lines(DocComment.find(Text.of(
				"/** a\n\n\n*/\n"), 2, 4)));
	}

	@Test
	public void noPlaceOfAPageIsBeyondTheComment() {
		for (String comment : new String[]{"/// a\n/// ```\n/// b",
				"/** a\n * ```\n * b\n */", "/// a", "/// @return a"}) {
			Traced page = DocComment.page(comment);
			for (int i = 0; i <= page.length(); ++i) {
				assertTrue(comment, page.at(i) <= comment.length());
			}
		}
	}

	private static void found(String text, String expected) {
		assertEquals(expected, lines(DocComment.find(Text.of(text), 0,
				Text.of(text).lineCount())));
	}

	private static String lines(List<int[]> found) {
		StringBuilder sb = new StringBuilder();
		for (int[] f : found) {
			sb.append(sb.length() > 0 ? " " : "").append(f[0]).append('-')
					.append(f[1]);
		}
		return sb.toString();
	}

	@Test
	public void aPageMarksTheRowsOfParameters() {
		page("/** @param uv the\tplace\n * @return x\n * @brief y */",
				"\n`uv`^the\tplace\n\n`return`^x\n\ny");
		page("/// ```\n/// @param\ta\n/// ```", " ```\n @param\ta\n ```");
	}

	// What a page shows is where it says in the comment.
	@Test
	public void everyWordOfAPageKnowsItsPlace() {
		String comment = "/**\n * # A *head* #\n * a a `a` **b a** _c_\n" +
				" * goes \\* on [a](https://a.b) ![](x/a.png)\n *\n" +
				" * 1. one\n *    more\n * - two\n * > q\n * > r\n" +
				" * @param a the a\n * @return a\n * ```\n *  a = 1;\n" +
				" * ```\n * | t | u |\n */";
		int letters = 0;
		for (MarkdownRender.Block block : MarkdownRender.blocks(
				DocComment.page(comment))) {
			String text = block.text().text();
			int last = -1;
			for (int i = 0; i < text.length(); ++i) {
				int at = block.text().from().at(i);
				assertTrue(at >= last);
				last = at;
				if (Character.isLetterOrDigit(text.charAt(i)) &&
						!text.startsWith("return") &&
						!(text.contains("(a.b)") &&
								i >= text.indexOf("(a.b)") &&
								i < text.indexOf("(a.b)") + 5)) {
					assertEquals(text, text.charAt(i), comment.charAt(at));
					++letters;
				}
			}
		}
		assertTrue(letters > 40);
	}

	private static void page(String comment, String expected) {
		assertEquals(expected.replace('^', DocComment.ROW),
				DocComment.page(comment).text());
	}

	private static String documentation(String comment) {
		return GlslKnowledge.of(comment + "float f(vec2 p) { return 1.; }")
				.symbols().get(0).documentation();
	}

	private static void colours(String text, String expected) {
		Document document = new Document(Text.of(text));
		LineStyles styles = new LineStyles(document, GlslSyntax.INSTANCE,
				LineStyles.BUDGET);
		StringBuilder sb = new StringBuilder();
		for (int n = 0; n < document.text().lineCount(); ++n) {
			char[] letters = new char[document.text().line(n).length()];
			Arrays.fill(letters, '.');
			LineStyles.Runs runs = styles.runs(n);
			for (int i = 0; i < runs.size(); ++i) {
				Arrays.fill(letters, runs.start(i), runs.end(i),
						switch (runs.style(i)) {
							case DOC -> 'd';
							case KEYWORD -> 'k';
							case CONTROL_FLOW -> 'f';
							case STRING -> 's';
							case BUILTIN_FUNCTION -> 'l';
							case COMMENT -> 'c';
							case NUMBER, IDENTIFIER, OPERATOR -> 'o';
							default -> 't';
						});
			}
			for (int i = 0; i < letters.length; ++i) {
				if (document.text().line(n).charAt(i) == ' ') {
					letters[i] = ' ';
				}
			}
			sb.append(n > 0 ? "\n" : "").append(letters);
		}
		assertEquals(text, expected, sb.toString());
	}
}
