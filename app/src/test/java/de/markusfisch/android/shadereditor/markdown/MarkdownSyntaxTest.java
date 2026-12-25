package de.markusfisch.android.shadereditor.markdown;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.LineTokens;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

public class MarkdownSyntaxTest {
	private static final Syntax SYNTAX = MarkdownSyntax.INSTANCE;

	// One letter a character: heading, m its marks and those of strong words
	// (w), l the mark of an item, keyword (rules), stress (control flow),
	// string (code), builtin (link words), grey (comment), number, type,
	// "." none.
	@Test
	public void coloursWhatThePageRenders() {
		line("# A `b` *c* #", "mmhhsssh" + "mhmhh");
		line("a **bo** _i_ *** x", "..mmwwmm.mfm......");
		line("x `co*de` \\*no*", "..sssssss......");
		line("[go](a.md) [no](#x)", "cbbccccccc.........");
		line("![alt](p.png)", "ccbbbcccccccc");
		line("- item `c`", "l......sss");
		line("  12. *n*", "..lll.mfm");
		line("> q `c`", "ccccsss");
		line("* * *", "kkkkk");
		line("## #1 **a** b", "mmmhhhmmhmmhh");
		line("#", "m");
		line("***a***", "mmmwmmm");
		line("snake_case_name and a * b", ".........................");
		line("\uFEFF## h", ".mmmh");
		line("## h\r", "mmmh.");
		line("שלום **עולם**", ".....mmwwwwmm");
	}

	@Test
	public void aFenceGoesOnUntilItsOwnCloses() {
		int state = line("````py", "cccccc", 0);
		state = line("# not a heading", "sssssssssssssss", state);
		state = line("```", "sss", state);
		assertEquals(Syntax.TEXT_START, line("  ````", "cccccc", state));
		state = line("~~~", "ccc", 0);
		state = line("```", "sss", state);
		assertEquals(Syntax.TEXT_START, line("~~~~", "cccc", state));
	}

	@Test
	public void aGlslFenceHasGlslColours() {
		int state = line("```glsl", "ccccccc", 0);
		state = line("float a; /*", glsl("float a; /*", 0), state);
		assertTrue(state > 127);
		state = line("*/ a", "cc.t", state);
		assertEquals(Syntax.TEXT_START, line("```", "ccc", state));
	}

	@Test
	public void theStatesFitAByteAndAreKept() {
		StringBuilder fence = new StringBuilder();
		for (int i = 0; i < 300; ++i) {
			fence.append('~');
		}
		LineTokens tokens = new LineTokens();
		int state = SYNTAX.lexLine(fence, true, 0, tokens);
		assertTrue(state > 0 && state < 128);
		assertEquals(Syntax.TEXT_START,
				SYNTAX.lexLine(fence, true, state, tokens));
	}

	@Test
	public void anEditInTheMiddleKeepsTheColoursOfAll() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 2_000; ++i) {
			sb.append("# h\n\n```\ncode\n```\n");
		}
		Document document = new Document(Text.of(sb.toString()));
		LineStyles styles = new LineStyles(document, SYNTAX,
				LineStyles.BUDGET);
		int line = 5_000;
		int at = document.text().lineStart(line);
		styles.show(line, line + 40);
		document.replace(at, at, Text.of("```\n"));
		styles.show(line, line + 40);
		assertEquals(Style.STRING, styles.runs(line + 1).style(0));
		document.replace(at, at + 4, Text.of(""));
		styles.show(line, line + 40);
		assertEquals(Style.MARKUP, styles.runs(line).style(0));
	}

	@Test
	public void aLongLineKeepsItsBlocksColourOnly() {
		char[] chars = new char[1 << 20];
		Arrays.fill(chars, '*');
		String stars = new String(chars);
		LineTokens tokens = new LineTokens();
		SYNTAX.lexLine("> " + stars, false, 0, tokens);
		assertEquals(2, tokens.size());
		SYNTAX.lexLine(stars.replace('*', '['), false, 0, tokens);
		assertEquals(0, tokens.size());
	}

	@Test
	public void plainWordsBetweenTwoOfAKindStayPlain() {
		drawn("a **b** that *i* z", "**", "b", "**", "*", "i", "*");
		drawn("`a` and `b`", "`a`", "`b`");
		drawn("[a](b) or [c](d)", "[", "a", "](b)", "[", "c", "](d)");
		// Blanks alone, or nothing, still join.
		drawn("*a* *b*", "*", "a", "* *", "b", "*");
		drawn("`a``b` `c`", "`a``b` `c`");
	}

	// The bound on what a crafted line costs a key.
	@Test
	public void onlyALineOfUpTo1024CharactersIsSearched() {
		String code = "`a`" + " ".repeat(1021);
		LineTokens tokens = new LineTokens();
		SYNTAX.lexLine(code, false, 0, tokens);
		assertEquals(1, tokens.size());
		SYNTAX.lexLine(code + " ", false, 0, tokens);
		assertEquals(0, tokens.size());
	}

	// The parts of line that the view draws in a colour.
	private static void drawn(String line, String... parts) {
		LineStyles styles = new LineStyles(new Document(Text.of(line)),
				SYNTAX, LineStyles.BUDGET);
		LineStyles.Runs runs = styles.runs(0);
		String[] drawn = new String[runs.size()];
		for (int i = 0; i < drawn.length; ++i) {
			drawn[i] = line.substring(runs.start(i), runs.end(i));
		}
		assertEquals(Arrays.toString(parts), Arrays.toString(drawn));
	}

	private static String glsl(String line, int state) {
		LineTokens tokens = new LineTokens();
		de.markusfisch.android.shadereditor.syntax.GlslSyntax.INSTANCE
				.lexLine(line, true, state, tokens);
		return letters(line.length(), tokens);
	}

	private static void line(String line, String expected) {
		line(line, expected, Syntax.TEXT_START);
	}

	private static int line(String line, String expected, int state) {
		LineTokens tokens = new LineTokens();
		int next = SYNTAX.lexLine(line, true, state, tokens);
		assertEquals(line, expected, letters(line.length(), tokens));
		return next;
	}

	private static String letters(int length, LineTokens tokens) {
		char[] letters = new char[length];
		Arrays.fill(letters, '.');
		int end = 0;
		for (int i = 0; i < tokens.size(); ++i) {
			assertTrue("tokens in order", tokens.start(i) >= end);
			end = tokens.end(i);
			char letter = switch (tokens.style(i)) {
				case KEYWORD -> 'k';
				case CONTROL_FLOW -> 'f';
				case STRING -> 's';
				case BUILTIN_FUNCTION -> 'b';
				case COMMENT -> 'c';
				case NUMBER -> 'n';
				case HEADING -> 'h';
				case MARKUP -> 'm';
				case STRONG -> 'w';
				case BULLET -> 'l';
				default -> 't';
			};
			Arrays.fill(letters, tokens.start(i), end, letter);
		}
		return new String(letters);
	}
}
