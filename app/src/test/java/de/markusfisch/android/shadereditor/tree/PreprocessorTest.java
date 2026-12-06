package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class PreprocessorTest {
	@Test
	public void conditionals() {
		assertEquals("b ; d ;", new Read("#define A 2\n#if A > 2\na;\n" +
				"#elif A == 2 && defined(A) && !defined B\nb;\n#else\nc;\n" +
				"#endif\n#ifndef A\nx;\n#else\nd;\n#endif").code());
		assertEquals("a ; c ;", new Read("#if 1\na;\n#if 0\nb;\n#elif 1\nc;\n" +
				"#else\nd;\n#endif\n#else\n#if 1\ne;\n#endif\n#define X\n" +
				"#endif\n#ifdef X\nf;\n#endif").code());
		assertEquals("a ; b ;", new Read("#ifdef GL_ES\na;\n#endif\n" +
				"#if __VERSION__ == 100\nb;\n#endif\n" +
				"#if __VERSION__ >= 300\nc;\n#endif").code());
		assertEquals("c ;", new Read("#version 300 es\n" +
				"#if __VERSION__ >= 300 && defined(GL_FRAGMENT_PRECISION_HIGH)\n" +
				"c;\n#endif").code());
		assertEquals("a ; c ;", new Read("#define V(a, b) a * 100 + b\n" +
				"#if V(1, 2) == 102\na;\n#else\nb;\n#endif\n#undef V\n" +
				"#ifdef V\nb;\n#else\nc;\n#endif").code());
	}

	@Test
	public void whatIsNotCompiledIsMarkedOff() {
		Read r = new Read("#if 0\na;\n#define B\n#else\nb;\n#endif\nc;");
		assertEquals("a ; # define B", r.flagged(RawTokens.OFF));
		assertEquals("", r.flagged(RawTokens.UNDECIDED));
		// The lines of a conditional are compiled when the code around it
		// is.
		r = new Read("#if 0\n#if 1\na;\n#else\n#endif\n#endif");
		assertEquals("# if 1 a ; # else # endif", r.flagged(RawTokens.OFF));
	}

	@Test
	public void aConditionThatCannotBeDecidedIsFalseAndMarked() {
		Read r = new Read("#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
				"precision highp float;\n#else\nprecision mediump float;\n" +
				"#endif\nx;");
		assertEquals("precision mediump float ; x ;", r.code());
		assertTrue(r.doubts(Preprocessor.UNDECIDED_CONDITION));
		assertEquals("# ifdef GL_FRAGMENT_PRECISION_HIGH precision highp " +
						"float ; # else precision mediump float ; # endif",
				r.flagged(RawTokens.UNDECIDED));
		assertEquals("precision highp float ;", r.flagged(RawTokens.OFF));
		// A name nothing defines, an empty condition, a division by zero.
		for (String condition : new String[]{"UNKNOWN", "", "1 / 0", "1 +",
				"(1", "1.0", "defined", "__FOO__ > 1", "__LINE__ > 1"}) {
			r = new Read("#if " + condition + "\na;\n#else\nb;\n#endif");
			assertEquals(condition, "b ;", r.code());
			assertTrue(condition, r.doubts(Preprocessor.UNDECIDED_CONDITION));
		}
		// A name that is not the driver's is decided: it is not defined.
		r = new Read("#ifdef UNKNOWN\na;\n#endif");
		assertEquals("", r.flagged(RawTokens.UNDECIDED));
	}

	@Test
	public void aNameWithTwoUnderscoresIsNotDefinedAndAGuess() {
		// As Mesa compiles it; a driver may define it.
		for (String asks : new String[]{"#ifndef __FAST__\na;\n#else\nb;",
				"#if !defined(__FAST__)\na;\n#else\nb;",
				"#ifdef __FAST__\nb;\n#else\na;"}) {
			Read r = new Read(asks + "\n#endif\nx;");
			assertEquals(asks, "a ; x ;", r.code());
			assertTrue(asks, r.doubts(Preprocessor.UNDECIDED_CONDITION));
			assertTrue(asks, r.flagged(RawTokens.UNDECIDED).matches(
					"# if.* a ;.* # endif"));
			assertEquals(asks, "b ;", r.flagged(RawTokens.OFF));
		}
		// An include guard asks nothing of a driver: its first line
		// defines the name. The second time the code is left out.
		String guarded = "#ifndef __LIB__\n#define __LIB__\nfloat lib;\n" +
				"#endif\n";
		Read r = new Read(guarded + guarded + "x;");
		assertEquals("float lib ; x ;", r.code());
		assertEquals(0, r.preprocessor.doubts.size);
		assertEquals("", r.flagged(RawTokens.UNDECIDED));
	}

	@Test
	public void whatAnUndecidedConditionalDefinesIsAGuess() {
		String start = "#define A 1\n#ifdef GL_X\n#define B 1\n#undef A\n" +
				"#else\n#define C 2\n#endif\n";
		// Each of the three may or may not be defined behind it.
		for (String name : new String[]{"A", "B", "C"}) {
			Read r = new Read(start + "#ifdef " + name + "\nx;\n#endif\n" +
					"#if defined(D) || " + name + " > 0\ny;\n#endif");
			String undecided = r.flagged(RawTokens.UNDECIDED);
			assertEquals(name, "# ifdef " + name + " x ; # endif # if " +
							"defined ( D ) || " + name + " > 0 y ; # endif",
					undecided.substring(undecided.indexOf("# endif") + 8));
			assertTrue(r.doubts(Preprocessor.GUESSED_MACRO) ||
					r.doubts(Preprocessor.UNDECIDED_CONDITION));
		}
		// A definition outside settles it again.
		Read r = new Read(start + "#define B 3\n#if B == 3\nb;\n#endif");
		assertEquals("b ;", r.code());
		assertFalse(r.doubts(Preprocessor.GUESSED_MACRO));
	}

	@Test
	public void whatCannotBeExpandedAsWrittenIsADoubt() {
		String f = "#define F(a, b) a + b\n";
		Read r = new Read(f + "#if F(1, 2\na;\n#endif");
		assertTrue(r.doubts(Preprocessor.UNCLOSED_INVOCATION));
		assertEquals("", r.dimmed());
		r = new Read(f + "#if F(1) + F(1, 2, 3)\na;\n#endif");
		assertTrue(r.doubts(Preprocessor.ARGUMENT_COUNT));
		assertTrue(r.doubts(Preprocessor.UNDECIDED_CONDITION));
		r = new Read("#define P(a) a##a\n#define Q() 1\n#if P(1) + Q()\na;\n" +
				"#endif");
		assertTrue(r.doubts(Preprocessor.PASTING));
		assertFalse(r.doubts(Preprocessor.ARGUMENT_COUNT));
		r = new Read("#else\n#endif\n#define\n#define 1\n#define G(a\n" +
				"#elif 1\na;\n#if 1\n#else\n#else\nb;");
		assertEquals("a ;", r.code());
		assertTrue(r.doubts(Preprocessor.BROKEN_DIRECTIVE));
	}

	@Test
	public void aParenthesisRightBehindTheNameMakesAMacroTakeArguments() {
		assertEquals("a ;", new Read("#define F\\\n(x) x\n#if F(1)\na;\n" +
				"#endif").code());
		for (String spaced : new String[]{"#define F  (x) x",
				"#define F/**/(x) x"}) {
			Read r = new Read(spaced + "\n#if F(1)\na;\n#endif");
			assertEquals(spaced, "", r.code());
			assertTrue(spaced, r.doubts(Preprocessor.UNDECIDED_CONDITION));
		}
	}

	// The budget stops the work: Mesa takes 52 s for the like of these.
	@Test
	public void anExpansionBeyondTheBudgetIsUndecided() {
		String sq = "#define SQ(x) ((x)*(x))\n";
		Read r = new Read(sq + "#if " + "SQ(".repeat(10) + "1" +
				")".repeat(10) + "\na;\n#endif");
		assertEquals("a ;", r.code());
		assertEquals(0, r.preprocessor.doubts.size);
		for (String deep : new String[]{
				sq + "#if " + "SQ(".repeat(24) + "1" + ")".repeat(24),
				"#define T(x) x x x x\n#define I(x) x\n#if " +
						"T(".repeat(12) + "I(1)" + ")".repeat(12),
				"#define A(x) x\n#if " + "A(".repeat(100) + "1" +
						")".repeat(100)}) {
			r = new Read(deep + "\na;\n#endif");
			assertTrue(r.doubts(Preprocessor.TOO_LARGE));
			assertTrue(r.doubts(Preprocessor.UNDECIDED_CONDITION));
			assertEquals("", r.dimmed());
		}
		// One budget for the whole text, however many conditions.
		StringBuilder many = new StringBuilder("#define A0 x x x x\n");
		for (int i = 1; i < 30; ++i) {
			many.append("#define A").append(i).append(" A").append(i - 1)
					.append(" A").append(i - 1).append(" A").append(i - 1)
					.append(" A").append(i - 1).append('\n');
		}
		r = new Read(many + "#if A29\na;\n#endif\n".repeat(400));
		assertTrue(r.doubts(Preprocessor.TOO_LARGE));
		assertEquals("", r.dimmed());
	}

	// The engine defines SHADER_EDITOR in every shader it compiles.
	@Test
	public void whatTheLanguageAndTheAppDefineIsDefined() {
		Read r = new Read("#ifdef SHADER_EDITOR\nfloat x = 1.;\n#else\n" +
				"float x = 2.;\n#endif\n" +
				"#if SHADER_EDITOR == 1 && defined(GL_ES)\ny;\n#endif");
		assertEquals("float x = 1. ; y ;", r.code());
		assertEquals("", r.flagged(RawTokens.UNDECIDED));
		assertEquals("a ;", new Read("#define GL_ES 7\n#if GL_ES == 7\na;\n" +
				"#endif").code());
	}

	// What Mesa makes of them: "A" and "2 * 9 * g", names nothing defines.
	@Test
	public void aMacroIsHiddenOnlyAsFarAsItsExpansionReaches() {
		for (String condition : new String[]{
				"#define A() B\n#define B() A\n#if A()()()()",
				"#define f(a) a*g\n#define g(a) f(a)\n#if f(2)(9) == 18"}) {
			Read r = new Read(condition + "\na;\n#endif");
			assertTrue(condition, r.doubts(Preprocessor.UNDECIDED_CONDITION));
			assertFalse(condition, r.doubts(Preprocessor.TOO_LARGE));
		}
		assertEquals("a ;", new Read("#define f(a) a*g\n#define g 2\n" +
				"#if f(9) == 18\na;\n#endif").code());
	}

	// As Mesa decides them: a side that "&&" or "||" does not evaluate may
	// have anything in it.
	@Test
	public void conditionsDoNotEvaluateWhatTheyDoNotNeed() {
		for (String decided : new String[]{"!(defined(N) && N > 2)", "1 || M",
				"!(0 && GL_X)", "1 || 1 / 0", "defined(GL_ES) || GL_X == 2",
				"(1 || M) && !(0 && M)"}) {
			Read r = new Read("#if " + decided + "\na;\n#else\nb;\n#endif");
			assertEquals(decided, "a ;", r.code());
			assertEquals(decided, "", r.flagged(RawTokens.UNDECIDED));
		}
		for (String undecided : new String[]{"0 || M", "M || 1", "1 && GL_X",
				"defined(GL_X) || 1", "1 || (", "F(1, 2)", "D"}) {
			Read r = new Read("#define F(a) a\n#define D defined(X)\n" +
					"#if " + undecided + "\na;\n#else\nb;\n#endif");
			assertEquals(undecided, "b ;", r.code());
			assertTrue(undecided, r.doubts(Preprocessor.UNDECIDED_CONDITION));
		}
	}

	@Test
	public void neverThrowsAndEnds() {
		Random random = new Random(4);
		for (String text : TreeTexts.own()) {
			for (int i = 0; i < 40; ++i) {
				new Read(text = TreeTexts.damaged(text, random));
			}
		}
		for (int i = 0; i < 3000; ++i) {
			new Read(TreeTexts.soup(random, 1 + random.nextInt(40)));
		}
	}

	// A whole text through the lexer and the preprocessor.
	private static final class Read {
		private final Symbols symbols = new Symbols();
		private final RawTokens raw = new RawTokens();
		private final Preprocessor preprocessor;

		private Read(String text) {
			preprocessor = new Preprocessor(new Lexer(text, symbols, raw),
					raw, symbols);
			preprocessor.run();
		}

		// The tokens of code that are compiled, a space between them.
		private String code() {
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < raw.size; ++i) {
				if (!raw.is(i, RawTokens.OFF) &&
						!raw.is(i, RawTokens.DIRECTIVE)) {
					sb.append(sb.length() > 0 ? " " : "")
							.append(symbols.name(raw.symbol[i]));
				}
			}
			return sb.toString();
		}

		// The tokens surely not compiled.
		private String dimmed() {
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < raw.size; ++i) {
				if (raw.is(i, RawTokens.OFF) &&
						!raw.is(i, RawTokens.UNDECIDED)) {
					sb.append(sb.length() > 0 ? " " : "")
							.append(symbols.name(raw.symbol[i]));
				}
			}
			return sb.toString();
		}

		// The raw tokens with a flag, as they are spelled.
		private String flagged(int flag) {
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < raw.size; ++i) {
				if (raw.is(i, flag)) {
					sb.append(sb.length() > 0 ? " " : "")
							.append(symbols.name(raw.symbol[i]));
				}
			}
			return sb.toString();
		}

		private boolean doubts(int why) {
			for (int i = 1; i < preprocessor.doubts.size; i += 2) {
				if (preprocessor.doubts.at[i] == why) {
					return true;
				}
			}
			return false;
		}
	}
}
