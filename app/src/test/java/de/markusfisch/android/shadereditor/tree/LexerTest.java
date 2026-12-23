package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

// One test per rule of Lexer, each as a GLSL compiler reads it.
public class LexerTest {
	@Test
	public void aBackslashAtALineEndJoinsTheNextLineFirst() {
		assertEquals("vec4 ( k2 ) ;", words("vec4(k\\\n2);"));
		assertEquals("float k2 = 2.0 ;", words("float k\\\r\n2 = 2.\\\n0;"));
		assertEquals("a += 2.0 ;", words("a +\\\n= 2.0;"));
		assertEquals("a <<= b", words("a <\\\n<\\\n= b"));
		assertEquals("a b", words("a /\\\n/ c\nb"));
		assertEquals("a b", words("a /\\\n* c *\\\n/ b"));
		RawTokens tokens = lex("a k\\\n2 b");
		assertEquals(2, tokens.start[1]);
		assertEquals(6, tokens.end[1]);
	}

	@Test
	public void aBackslashAtTheEndOfTheTextJoinsNothing() {
		RawTokens tokens = lex("}\\");
		assertEquals(2, tokens.size);
		assertEquals(RawTokens.INVALID, tokens.kind[1]);
		assertEquals("x", words("x\\\n"));
	}

	@Test
	public void oneLineEndIsALineFeedACarriageReturnOrBothInAnyOrder() {
		assertEquals("k2", words("k\\\n\r2"));
		assertEquals("k2", words("k\\\r\n2"));
		assertEquals("k 2", words("k\\\n\n2"));
		assertEquals("k 2", words("k\\\r\r2"));
	}

	@Test
	public void aBlockCommentDoesNotEndADirective() {
		RawTokens tokens = lex("#define A /* c\n */ 1.0\nx");
		assertEquals("# define A 1.0 x", words("#define A /* c\n */ 1.0\nx"));
		assertTrue(tokens.is(3, RawTokens.DIRECTIVE));
		assertFalse(tokens.is(4, RawTokens.DIRECTIVE));
		assertTrue(lex("/* a\n b */ #define X 1").is(0, RawTokens.DIRECTIVE));
	}

	@Test
	public void aLineCommentGoesOnBehindABackslash() {
		assertEquals("# define X 1.0 y",
				words("#define X 1.0 // c \\\n + 2.0\ny"));
		assertEquals("", words("// c\\\nconst int A=2;"));
	}

	@Test
	public void aDirectiveStartsAtAHashFirstOnItsLine() {
		RawTokens tokens = lex("x; # define A(b) b##b\n#\nfloat y;");
		assertFalse(tokens.is(2, RawTokens.DIRECTIVE));
		assertEquals("x ; # define A ( b ) b ## b # float y ;",
				words("x; # define A(b) b##b\n#\nfloat y;"));
		tokens = lex("  #define A \\\n 1\nfloat y;");
		assertTrue(tokens.is(3, RawTokens.DIRECTIVE));
		assertFalse(tokens.is(4, RawTokens.DIRECTIVE));
	}

	@Test
	public void aContinuedLineStartsNoDirective() {
		String text = "o \\\n#define Y 2.0\n= 1;";
		assertFalse(lex(text).is(1, RawTokens.DIRECTIVE));
		assertEquals("o # define Y 2.0 = 1 ;", words(text));
	}

	// First on a line, "##" is a "#" and a character that means nothing.
	@Test
	public void aSecondHashFirstOnItsLineIsInvalid() {
		RawTokens tokens = lex("##define A\nx ## y");
		assertEquals("# # define A x ## y", words("##define A\nx ## y"));
		assertTrue(tokens.is(0, RawTokens.DIRECTIVE));
		assertEquals(RawTokens.INVALID, tokens.kind[1]);
		assertEquals(RawTokens.PUNCTUATOR, tokens.kind[5]);
	}

	// GLSL ES has no quote: it is a character, and a comment starts behind
	// it, in "#pragma" and "#error" lines too.
	@Test
	public void aQuoteIsOneCharacterAndHidesNoComment() {
		assertEquals("x = \" a x", words("x = \"a//b\";\nx"));
		assertEquals("# pragma x \" y", words("#pragma x \"// c\ny"));
		assertEquals("# error \" x y", words("#error \"x // y\"\ny"));
		assertEquals("# pragma x y", words("#pragma x /* c */ y"));
		assertEquals(RawTokens.INVALID, lex("x = \"a\";").kind[2]);
	}

	@Test
	public void numbersAreThoseOfTheLanguage() {
		assertEquals("1.0f oo", words("1.0foo"));
		assertEquals("1.e5 .5 1e-3F 0x1Fu 1u 1 f",
				words("1.e5 .5 1e-3F 0x1Fu 1u 1f"));
		assertEquals("a . x 1. xx", words("a.x 1.xx"));
		// What is no whole number ends where it stops being one.
		assertEquals("09 0778 0x 0x g 1e+ 2 1.e 08.5",
				words("09 0778 0x 0xg 1e+ 2 1.e 08.5"));
		// Only ASCII digits are digits.
		assertEquals("0xA １ u", words("0xA１u"));
	}

	// Letters that are not ASCII are part of names; a compiler refuses them
	// there. What else no token starts with is invalid, each character by
	// itself.
	@Test
	public void whatNoTokenStartsWithIsInvalid() {
		RawTokens tokens = lex("kär 😀$");
		assertEquals("kär 😀 $", words("kär 😀$"));
		assertEquals(RawTokens.NAME, tokens.kind[0]);
		assertEquals(RawTokens.INVALID, tokens.kind[1]);
		assertEquals(RawTokens.INVALID, tokens.kind[2]);
		assertEquals("@ $ \\ x", words("@$\\ x"));
		assertEquals("a b", words("a\u000b\fb"));
		assertEquals("const int A = 2 ;", words("// c\\ä\nconst int A=2;"));
		assertEquals("b", words("/* *\\ä\n/ a */ b"));
	}

	@Test
	public void aBufferTakesTokensAgain() {
		RawTokens tokens = new RawTokens();
		assertTrue(new Lexer("x", new Symbols(), tokens).next());
		tokens.size = 0;
		assertTrue(new Lexer("y", new Symbols(), tokens).next());
		assertEquals(1, tokens.size);
	}

	@Test
	public void tokensLieInOrderInsideAnyText() {
		Random random = new Random(1);
		for (String text : TreeTexts.own()) {
			assertInOrder(text);
			for (int i = 0; i < 40; ++i) {
				assertInOrder(text = TreeTexts.damaged(text, random));
			}
		}
		for (int i = 0; i < 2000; ++i) {
			assertInOrder(TreeTexts.soup(random, 1 + random.nextInt(30)));
		}
	}

	private static RawTokens lex(String text) {
		RawTokens tokens = new RawTokens();
		Lexer lexer = new Lexer(text, new Symbols(), tokens);
		while (lexer.next()) {
			// Read on.
		}
		return tokens;
	}

	private static String words(String text) {
		RawTokens tokens = lex(text);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < tokens.size; ++i) {
			sb.append(i > 0 ? " " : "")
					.append(joined(text, tokens.start[i], tokens.end[i]));
		}
		return sb.toString();
	}

	private static void assertInOrder(String text) {
		RawTokens tokens = lex(text);
		int last = 0;
		for (int i = 0; i < tokens.size; ++i) {
			assertTrue(text, tokens.start[i] >= last);
			assertTrue(text, tokens.end[i] > tokens.start[i]);
			last = tokens.end[i];
		}
		assertTrue(text, last <= text.length());
	}

	// A token as it reads with its line continuations taken out.
	private static String joined(String text, int start, int end) {
		return text.substring(start, end)
				.replaceAll("\\\\(\n\r?|\r\n?)", "");
	}
}
