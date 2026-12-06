package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

// One test per rule of Lexer, each as Mesa's glsl_compiler 26.3.1 reads it.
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

	// Mesa takes "##define A 9" for the pasting operator.
	@Test
	public void twoHashesAreOneOperatorAndStartNoDirective() {
		String text = "##define A 9\n#\\\n#define B\n# #x";
		RawTokens tokens = lex(text);
		assertEquals("## define A 9 ## define B # # x", words(text));
		assertFalse(tokens.is(0, RawTokens.DIRECTIVE));
		assertFalse(tokens.is(4, RawTokens.DIRECTIVE));
		assertTrue(tokens.is(7, RawTokens.DIRECTIVE));
	}

	// GLSL has no strings, but Mesa's preprocessor reads a quote that holds
	// only what its PATH token may as one token, in any line.
	@Test
	public void aQuoteClosedOnItsLineIsOneToken() {
		assertEquals("# define S \"a/*b\" x", words("#define S \"a/*b\"\nx"));
		assertEquals("# define S \"a//b\" x",
				words("#define S \"a//b\" // c\nx"));
		assertEquals("# include \"a//b/*c.glsl\" x",
				words("#include \"a//b/*c.glsl\" // n\nx"));
		assertEquals("x \"a/*b\" y", words("x \"a/*b\" y"));
		assertEquals("# define S \"\" x", words("#define S \"\"/* c */ x"));
		assertEquals("\"a\" b \"c/*d\"", words("\"a\" b \"c/*d\""));
		RawTokens tokens = lex("x = \"a//b\";");
		assertEquals(RawTokens.QUOTE, tokens.kind[2]);
		assertEquals(4, tokens.size);
		// A quote holding anything else, or not closed on its line, is no
		// token, and a comment starts in it.
		for (String c : new String[]{"#", "$", "'", "<", ">", "@", "\\",
				"`", "\t", "é"}) {
			String w = words("x \"a" + c + "/*b\"\n*/ y");
			assertTrue(w, w.startsWith("x \" a") && w.endsWith(" y") &&
					!w.contains("b"));
		}
		assertEquals("\" a x", words("\"a /* b\n*/ x"));
		assertEquals("\" a b \" x", words("\"a\nb\" x"));
		assertEquals("# define Q \" const int A = 2 ;",
				words("#define Q \"/*\n#define A 9\n*/\nconst int A=2;"));
		// In a comment a quote is comment.
		assertEquals("x y", words("/* \"a */ x /* \" */ y"));
		assertEquals("\"b\"", words("// \"a\n\"b\""));
		assertEquals("' a", words("'a/*b'"));
		// Mesa joins the lines of "a\, b/*c" first and reads one token.
		// Here a quote is read on one line only, since a quote over a
		// continuation would need a state no line has room for.
		assertEquals("# define S \" ab x",
				words("#define S \"a\\\nb/*c\"\n*/ x"));
	}

	// Mesa takes the rest of these lines raw, as glcpp-lex.l says.
	@Test
	public void noCommentStartsInAPragmaOrErrorLine() {
		assertEquals("# pragma x \" / / c y", words("#pragma x \"// c\ny"));
		assertEquals("# pragma / * x y", words("#pragma/* x\ny"));
		assertEquals("# pragma x / * c * / y", words("#pragma x /* c */ y"));
		assertEquals("# error \"x // y\" z", words("#error \"x // y\"\nz"));
		assertEquals("# error a / * b c", words("# /**/ error a \\\n/* b\nc"));
		assertEquals("# pragma se \"a\" / * b * / x",
				words("#pragma se \"a\" /* b\n*/ x"));
		assertEquals("# pragma x # define A y",
				words("#pragma x\n#define A /* c */ y"));
		// Mesa reads no directive in a pragma a macro makes.
		assertEquals("# define P pragma # P y",
				words("#define P pragma\n#P /* c\n*/ y"));
	}

	@Test
	public void numbersAreThoseOfTheLanguage() {
		assertEquals("1.0f oo", words("1.0foo"));
		assertEquals("1.e5 .5 1e-3F 0x1Fu 1u 1 f",
				words("1.e5 .5 1e-3F 0x1Fu 1u 1f"));
		assertEquals("a . x 1. xx", words("a.x 1.xx"));
		// What is no whole number ends where it stops being one.
		assertEquals("0 9 077 8 0 x 0 xg 1 e + 2 1. e 08.5",
				words("09 0778 0x 0xg 1e+ 2 1.e 08.5"));
		// Only ASCII digits are digits.
		assertEquals("0xA １ u", words("0xA１u"));
	}

	// That is anything but printable ASCII and white space. In a comment it
	// is comment, and a backslash before it continues no line.
	@Test
	public void whatACompilerCannotReadIsInvalidInCode() {
		RawTokens tokens = lex("kär 😀\u0000");
		assertEquals("k ä r 😀 \u0000",
				words("kär 😀\u0000"));
		assertEquals(RawTokens.INVALID, tokens.kind[1]);
		assertEquals(RawTokens.INVALID, tokens.kind[3]);
		assertEquals(RawTokens.INVALID, tokens.kind[4]);
		assertEquals("@ $ \\ x", words("@$\\ x"));
		assertEquals("a b", words("a\u000b\fb"));
		assertEquals("k \\ ä 2", words("k\\ä\n2"));
		assertEquals("const int A = 2 ;", words("// c\\ä\nconst int A=2;"));
		assertEquals("b", words("/* *\\ä\n/ a */ b"));
	}

	@Test
	public void aBufferTakesTokensAgain() {
		RawTokens tokens = new RawTokens();
		assertTrue(new Lexer("x", null, tokens).next());
		tokens.size = 0;
		assertTrue(new Lexer("y", null, tokens).next());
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
