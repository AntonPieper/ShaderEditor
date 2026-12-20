package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.project.DirectiveCases;
import de.markusfisch.android.shadereditor.project.DirectiveOracle;

public class PreprocessorTest {
	// ISO C 6.10.3.5, example 3, without the lines that paste: what
	// every C preprocessor makes of it.
	@Test
	public void expandsAsTheCStandardSays() {
		String defines = "#define x 3\n#define f(a) f(x * (a))\n#undef x\n" +
				"#define x 2\n#define g f\n#define z z[0]\n#define h g(~\n" +
				"#define m(a) a(w)\n#define w 0,1\n#define t(a) a\n";
		assertEquals("f ( 2 * ( y + 1 ) ) + f ( 2 * ( f ( 2 * ( z [ 0 ] ) ) ) ) " +
						"% f ( 2 * ( 0 ) ) + t ( 1 ) ;",
				new Compiled(defines + "f(y+1) + f(f(z)) % t(t(g)(0) + t)(1);")
						.text());
		assertEquals("f ( 2 * ( 2 + ( 3 , 4 ) - 0 , 1 ) ) | f ( 2 * ( ~ 5 ) ) & " +
						"f ( 2 * ( 0 , 1 ) ) ^ m ( 0 , 1 ) ;",
				new Compiled(defines + "g(x+(3,4)-w) | h 5) & m\n(f)^m(m);").text());
	}

	@Test
	public void everyCompiledTokenSaysWhereItIsWritten() {
		Compiled c = new Compiled("#define TEX(d) texture(S, uv + d)\n" +
				"c = TEX(off);");
		assertEquals("c = texture ( S , uv + off ) ;", c.text());
		// "off" is written in the argument: its own raw token, through TEX.
		int off = 8;
		assertEquals("off", c.symbols.name(c.raw.symbol[c.tokens.raw[off]]));
		assertEquals("TEX", c.symbols.name(c.raw.symbol[c.tokens.via[off]]));
		// "uv" is the fifth token of the macro's text.
		int uv = 6;
		int k = -1 - c.tokens.raw[uv];
		assertEquals("TEX", c.symbols.name(c.tokens.macro[k]));
		assertEquals("uv", c.symbols.name(c.raw.symbol[
				c.preprocessor.definitions.get(0).bodyAt() + c.tokens.bodyIndex[k]]));
		assertEquals(c.tokens.via[off], c.tokens.via[uv]);
		// And what is not out of a macro came through none.
		assertEquals(-1, c.tokens.via[0]);
		assertEquals("c", c.symbols.name(c.raw.symbol[c.tokens.raw[0]]));
	}

	// What Mesa does: see LexerTest.
	@Test
	public void aNameInAPreprocessingNumberIsNoMacro() {
		assertEquals("x = 0x1e + A + 0x1e + 9 ;",
				new Compiled("#define A 9\nx = 0x1e+A + 0x1e +A;").text());
		assertEquals("x = 1.0f oo + 1 ;",
				new Compiled("#define oo 1\nx = 1.0foo + oo;").text());
		assertEquals("y = 1. e ;", new Compiled("#define e 2\n" +
				"#define G(e) 1.e\ny = G(3);").text());
	}

	@Test
	public void aParenthesisRightBehindTheNameMakesAMacroTakeArguments() {
		assertEquals("a = 7. ;", new Compiled("#define F\\\n(x) x\na = F(7.);")
				.text());
		assertEquals("a = ( x ) x ( 7. ) ;",
				new Compiled("#define F  (x) x\na = F(7.);").text());
		assertEquals("a = ( x ) x ( 7. ) ;",
				new Compiled("#define F/**/(x) x\na = F(7.);").text());
	}

	@Test
	public void trimmedTokensTakeMore() {
		CompiledTokens tokens = new CompiledTokens();
		tokens.trim();
		tokens.add(Words.SEMICOLON, RawTokens.PUNCTUATOR, 0, -1);
		tokens.add(Words.SEMICOLON, RawTokens.PUNCTUATOR, Words.SE, 0, 0);
		assertEquals(2, tokens.size);
	}

	@Test
	public void conditionals() {
		assertEquals("b ; d ;", new Compiled("#define A 2\n#if A > 2\na;\n" +
				"#elif A == 2 && defined(A) && !defined B\nb;\n#else\nc;\n#endif\n" +
				"#ifndef A\nx;\n#else\nd;\n#endif").text());
		assertEquals("a ; c ;", new Compiled("#if 1\na;\n#if 0\nb;\n#elif 1\nc;\n" +
				"#else\nd;\n#endif\n#else\n#if 1\ne;\n#endif\n#define X\n#endif\n" +
				"#ifdef X\nf;\n#endif").text());
		assertEquals("a ; b ;", new Compiled("#ifdef GL_ES\na;\n#endif\n" +
				"#if __VERSION__ == 100\nb;\n#endif\n" +
				"#if __VERSION__ >= 300\nc;\n#endif").text());
		assertEquals("c ;", new Compiled("#version 300 es\n" +
				"#if __VERSION__ >= 300 && defined(GL_FRAGMENT_PRECISION_HIGH)\n" +
				"c;\n#endif").text());
	}

	@Test
	public void whatIsNotCompiledIsMarkedOff() {
		Compiled c = new Compiled("#if 0\na;\n#define B\n#else\nb;\n#endif\nc;");
		assertEquals("a ; # define B", c.flagged(RawTokens.OFF));
		assertEquals("", c.flagged(RawTokens.UNDECIDED));
		// The lines of a conditional are compiled when the code around it is.
		c = new Compiled("#if 0\n#if 1\na;\n#else\n#endif\n#endif");
		assertEquals("# if 1 a ; # else # endif", c.flagged(RawTokens.OFF));
	}

	@Test
	public void aConditionThatCannotBeDecidedIsFalseAndMarked() {
		Compiled c = new Compiled("#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
				"precision highp float;\n#else\nprecision mediump float;\n#endif\nx;");
		assertEquals("precision mediump float ; x ;", c.text());
		assertTrue(c.doubts(Preprocessor.UNDECIDED_CONDITION));
		assertEquals("# ifdef GL_FRAGMENT_PRECISION_HIGH precision highp float ; " +
				"# else precision mediump float ; # endif",
				c.flagged(RawTokens.UNDECIDED));
		assertEquals("precision highp float ;", c.flagged(RawTokens.OFF));
		// A name nothing defines, an empty condition, a division by zero.
		for (String condition : new String[]{"UNKNOWN", "", "1 / 0", "1 +", "(1",
				"1.0", "defined", "__FOO__ > 1"}) {
			c = new Compiled("#if " + condition + "\na;\n#else\nb;\n#endif");
			assertEquals(condition, "b ;", c.text());
			assertTrue(condition, c.doubts(Preprocessor.UNDECIDED_CONDITION));
		}
		// A name that is not the driver's is decided: it is not defined.
		c = new Compiled("#ifdef UNKNOWN\na;\n#endif");
		assertEquals("", c.flagged(RawTokens.UNDECIDED));
	}

	@Test
	public void aNameWithTwoUnderscoresIsNotDefinedAndAGuess() {
		// As Mesa compiles it; a driver may define it.
		for (String asks : new String[]{"#ifndef __FAST__\na;\n#else\nb;",
				"#if !defined(__FAST__)\na;\n#else\nb;",
				"#ifdef __FAST__\nb;\n#else\na;"}) {
			Compiled c = new Compiled(asks + "\n#endif\nx;");
			assertEquals(asks, "a ; x ;", c.text());
			assertTrue(asks, c.doubts(Preprocessor.UNDECIDED_CONDITION));
			assertTrue(asks, c.flagged(RawTokens.UNDECIDED).matches(
					"# if.* a ;.* # endif"));
			assertEquals(asks, "b ;", c.flagged(RawTokens.OFF));
		}
		// An include guard asks nothing of a driver: its first line
		// defines the name. The second time the file is left out.
		String guarded = "#ifndef __LIB__\n#define __LIB__\nfloat lib;\n#endif\n";
		Compiled c = new Compiled(guarded + guarded + "x;");
		assertEquals("float lib ; x ;", c.text());
		assertEquals(0, c.preprocessor.doubts.size);
		assertEquals("", c.flagged(RawTokens.UNDECIDED));
	}

	@Test
	public void whatAnUndecidedConditionalDefinesIsAGuess() {
		String start = "#define A 1\n#ifdef GL_X\n#define B 1\n#undef A\n#else\n" +
				"#define C 2\n#endif\n";
		// Each of the three may or may not be defined behind it.
		for (String name : new String[]{"A", "B", "C"}) {
			Compiled c = new Compiled(start + "#ifdef " + name + "\nx;\n#endif\n" +
					"#if defined(D) || " + name + " > 0\ny;\n#endif");
			assertEquals(name, "# ifdef " + name + " x ; # endif # if defined ( D ) " +
					"|| " + name + " > 0 y ; # endif", c.flagged(RawTokens.UNDECIDED)
					.substring(c.flagged(RawTokens.UNDECIDED).indexOf("# endif") + 8));
		}
		Compiled c = new Compiled(start + "a = A + C;");
		assertEquals("a = 1 + 2 ;", c.text());
		assertTrue(c.doubts(Preprocessor.GUESSED_MACRO));
		// Also where the guess is that it is no macro, and it stays a name.
		c = new Compiled(start + "b = B;");
		assertEquals("b = B ;", c.text());
		assertTrue(c.doubts(Preprocessor.GUESSED_MACRO));
		// A definition outside settles it again.
		c = new Compiled(start + "#define B 3\n#ifdef B\nb = B;\n#endif");
		assertEquals("b = 3 ;", c.text());
		assertFalse(c.doubts(Preprocessor.GUESSED_MACRO));
	}

	@Test
	public void whatCannotBeExpandedAsWrittenIsADoubt() {
		Compiled c = new Compiled("#define F(a, b) a + b\nx = F(1, 2;\ny = 3;");
		assertEquals("x = F ( 1 , 2 ; y = 3 ;", c.text());
		assertTrue(c.doubts(Preprocessor.UNCLOSED_INVOCATION));
		c = new Compiled("#define F(a, b) a + b\nx = F(1) + F(1, 2, 3) + F;");
		assertEquals("x = 1 + + 1 + 2 + F ;", c.text());
		assertTrue(c.doubts(Preprocessor.ARGUMENT_COUNT));
		c = new Compiled("#define P(a) a##a\n#define Q() 1\nx = P(1) + Q();");
		assertEquals("x = + 1 ;", c.text());
		assertTrue(c.doubts(Preprocessor.PASTING));
		assertFalse(c.doubts(Preprocessor.ARGUMENT_COUNT));
		c = new Compiled("#else\n#endif\n#define\n#define 1\n#define G(a\n#elif 1\na;" +
				"\n#if 1\n#else\n#else\nb;");
		assertEquals("a ;", c.text());
		assertTrue(c.doubts(Preprocessor.BROKEN_DIRECTIVE));
		assertEquals(1, c.env.open);
	}

	@Test
	public void anExpansionThatWouldNotEndIsLeft() {
		StringBuilder sb = new StringBuilder("#define A0 x x x x\n");
		for (int i = 1; i < 30; ++i) {
			sb.append("#define A").append(i).append(" A").append(i - 1)
					.append(" A").append(i - 1).append(" A").append(i - 1)
					.append(" A").append(i - 1).append('\n');
		}
		Compiled c = new Compiled(sb + "A29;");
		assertTrue(c.doubts(Preprocessor.TOO_LARGE));
		assertTrue(c.tokens.size < 1 << 20);
		// What is left as written was not used as a macro.
		assertEquals(0, c.preprocessor.uses.size);
		c = new Compiled("#define A(x) x\n" + "A(".repeat(100) + "1" +
				")".repeat(100) + ";");
		assertTrue(c.doubts(Preprocessor.TOO_LARGE));
		assertEquals("a a a b ;", new Compiled("#define a a b\n#define b a\na b;")
				.text());
	}

	// The budget stops the work: Mesa takes 52 s for the second of
	// these, and 216 bytes of the first ran out of memory here.
	@Test
	public void anExpansionBeyondTheBudgetCostsNoMoreThanTheBudget() {
		String sq = "#define SQ(x) ((x)*(x))\n";
		// Each argument is expanded once: ten deep is 8,185 tokens.
		Compiled c = new Compiled(sq + "vec4(" + "SQ(".repeat(10) + "a" +
				")".repeat(10) + ");");
		assertEquals(8185 + 4, c.tokens.size);
		assertEquals(0, c.preprocessor.doubts.size);
		c = new Compiled(sq + "vec4(" + "SQ(".repeat(12) + "a" + ")".repeat(12) +
				");");
		assertEquals(0, c.preprocessor.doubts.size);
		for (String deep : new String[]{
				sq + "vec4(" + "SQ(".repeat(24) + "a" + ")".repeat(24) + ");",
				"#define T(x) x x x x\n#define I(x) x\n" + "T(".repeat(12) +
						"I(1.)" + ")".repeat(12) + ";"}) {
			c = new Compiled(deep);
			assertTrue(c.doubts(Preprocessor.TOO_LARGE));
			assertTrue(c.preprocessor.doubts.size < 100);
			assertTrue(c.tokens.size < Preprocessor.BUDGET * 2);
			assertTrue(c.preprocessor.charged < Preprocessor.BUDGET * 2);
			// What is left as written keeps its arguments, and what is
			// in them is expanded by itself.
			assertTrue(c.text().startsWith("vec4 ( SQ ( SQ (") ||
					c.text().startsWith("T ( T ("));
			assertTrue(c.text().contains(" a ") || c.text().contains(" 1. "));
		}
		// One budget for the whole reading, however many invocations.
		StringBuilder many = new StringBuilder("#define A0 x x x x\n");
		for (int i = 1; i < 30; ++i) {
			many.append("#define A").append(i).append(" A").append(i - 1)
					.append(" A").append(i - 1).append(" A").append(i - 1)
					.append(" A").append(i - 1).append('\n');
		}
		c = new Compiled(many + "A29;\n".repeat(400));
		assertTrue(c.tokens.size < Preprocessor.BUDGET * 2);
		assertTrue(c.text().endsWith("A29 ; A29 ;"));
		long charged = c.preprocessor.charged;
		assertTrue(charged < Preprocessor.BUDGET * 2);
		assertEquals(charged, new Compiled(many + "A29;\n".repeat(40))
				.preprocessor.charged);
	}

	// The engine defines SHADER_EDITOR in every program it compiles.
	@Test
	public void whatTheLanguageAndTheAppDefineIsDefined() {
		Compiled c = new Compiled("#ifdef SHADER_EDITOR\nfloat x = 1.;\n#else\n" +
				"float x = 2.;\n#endif\n#if SHADER_EDITOR == 1 && defined(GL_ES)\n" +
				"y;\n#endif");
		assertEquals("float x = 1. ; y ;", c.text());
		assertEquals("", c.flagged(RawTokens.UNDECIDED));
		// And in code they are their numbers, as Mesa compiles them.
		assertEquals("vec4 ( 300 , 1 , 1 , 1 ) ;", new Compiled("#version 300 es\n" +
				"vec4(__VERSION__, GL_ES, GL_FRAGMENT_PRECISION_HIGH, SHADER_EDITOR);")
				.text());
		assertEquals("vec3 ( 100 , GL_FRAGMENT_PRECISION_HIGH , 7 ) ;",
				new Compiled("#define GL_ES 7\n" +
						"vec3(__VERSION__, GL_FRAGMENT_PRECISION_HIGH, GL_ES);").text());
	}

	// What Mesa makes of them: "A" and "2. * 9. * g".
	@Test
	public void aMacroIsHiddenOnlyAsFarAsItsExpansionReaches() {
		assertEquals("A ;", new Compiled("#define A() B\n#define B() A\n" +
				"A()()()();").text());
		assertEquals("2. * 9. * g ;", new Compiled("#define f(a) a*g\n" +
				"#define g(a) f(a)\nf(2.)(9.);").text());
	}

	// Mesa reads no arguments behind the end of a line for a name that
	// came out of a macro; the C preprocessor does. Read as Mesa, and
	// say so.
	@Test
	public void theArgumentsOfANameOutOfAMacroEndWithTheLine() {
		String f = "#define f(a) a+1.\n";
		Compiled c = new Compiled(f + "#define g f\nx = g\n(2.);");
		assertEquals("x = f ( 2. ) ;", c.text());
		assertTrue(c.doubts(Preprocessor.UNCLOSED_INVOCATION));
		c = new Compiled(f + "#define h() f\nx = h()\n(2.);");
		assertEquals("x = f ( 2. ) ;", c.text());
		c = new Compiled("#define T(a, b) a + b\n#define TT T\nx = TT(1.,\n2.);");
		assertEquals("x = T ( 1. , 2. ) ;", c.text());
		assertTrue(c.doubts(Preprocessor.UNCLOSED_INVOCATION));
		// On one line, and behind a name written in the text, they are read.
		assertEquals("x = 2. + 1. ;", new Compiled(f + "#define g f\nx = g (2.);")
				.text());
		c = new Compiled(f + "x = f\n(\n2.\n);");
		assertEquals("x = 2. + 1. ;", c.text());
		assertEquals(0, c.preprocessor.doubts.size);
		// Mesa joins the lines from the name of a macro that takes
		// arguments to where its parentheses close: there the line of
		// a name out of a macro does not end.
		f += "#define h(a) f\n#define ID(a) a\n#define OPEN f(\n";
		for (String joined : new String[]{"h(1)(ID\n(2.))", "h(1)(ID(\n2.))",
				"OPEN ID\n(2.))", "h(1)(ID(ID(2.)\n))"}) {
			c = new Compiled(f + "x = " + joined + ";");
			assertEquals(joined, "x = 2. + 1. ;", c.text());
			assertEquals(joined, 0, c.preprocessor.doubts.size);
		}
		// And nowhere else: Mesa refuses this.
		assertTrue(new Compiled(f + "x = OPEN\n2.);").doubts(
				Preprocessor.UNCLOSED_INVOCATION));
	}

	@Test
	public void anInvocationThatExpandsToNothingIsWrittenDown() {
		Compiled c = new Compiled("#define UNUSED(a)\n#define E\n" +
				"UNUSED(k); x E; UNUSED\n(k);");
		assertEquals("; x ; ;", c.text());
		StringBuilder invocations = new StringBuilder();
		for (int i = 0; i < c.preprocessor.invocations.size; i += 2) {
			invocations.append(c.symbols.name(c.raw.symbol[
							c.preprocessor.invocations.at[i]])).append("..")
					.append(c.symbols.name(c.raw.symbol[
							c.preprocessor.invocations.at[i + 1]])).append(' ');
		}
		assertEquals("UNUSED..) E..E UNUSED..) ", invocations.toString());
		// One that forwards to another ends where that one's arguments end.
		c = new Compiled("#define LOG(x)\n#define DEBUG LOG\nDEBUG(k); y;");
		assertEquals(")", c.symbols.name(c.raw.symbol[
				c.preprocessor.invocations.at[1]]));
	}

	// As Mesa decides them: a side that "&&" or "||" does not evaluate
	// may have anything in it.
	@Test
	public void conditionsDoNotEvaluateWhatTheyDoNotNeed() {
		for (String decided : new String[]{"!(defined(N) && N > 2)", "1 || M",
				"!(0 && GL_X)", "1 || 1 / 0", "defined(GL_ES) || GL_X == 2",
				"(1 || M) && !(0 && M)"}) {
			Compiled c = new Compiled("#if " + decided + "\na;\n#else\nb;\n#endif");
			assertEquals(decided, "a ;", c.text());
			assertEquals(decided, "", c.flagged(RawTokens.UNDECIDED));
		}
		for (String undecided : new String[]{"0 || M", "M || 1", "1 && GL_X",
				"defined(GL_X) || 1", "1 || (", "F(1, 2)", "D"}) {
			Compiled c = new Compiled("#define F(a) a\n#define D defined(X)\n" +
					"#if " + undecided + "\na;\n#else\nb;\n#endif");
			assertEquals(undecided, "b ;", c.text());
			assertTrue(undecided, c.doubts(Preprocessor.UNDECIDED_CONDITION));
		}
	}

	@Test
	public void manyInvocationsThatAreNotClosedAreReadInTimeForTheirNumber() {
		Compiled c = new Compiled("#define F(a) a\n" + "F( ".repeat(40000));
		assertTrue(c.doubts(Preprocessor.UNCLOSED_INVOCATION));
		assertEquals(80000, c.tokens.size);
		// More than 4,096 tokens are no arguments: each invocation
		// looks no further for its parenthesis.
		c = new Compiled("#define F(a) 1\nx = F(" + "a ".repeat(5000) + ");");
		assertTrue(c.doubts(Preprocessor.UNCLOSED_INVOCATION));
		assertEquals("x = 1 ;", new Compiled("#define F(a) 1\nx = F(" +
				"a ".repeat(4000) + ");").text());
	}

	@Test
	public void macrosAreTheSameOnlyIfTheirTokensAreOfTheSameKinds() {
		Macro glued = new Compiled("#define X 1A").preprocessor.definitions.get(0);
		Macro apart = new Compiled("#define X 1 A").preprocessor.definitions.get(0);
		Compiled c = new Compiled("#define X 1 A");
		assertTrue(apart.expandsAs(apart));
		// Compared by symbols, each in its own table: only the kinds differ.
		assertEquals(c.symbols.name(apart.body()[1]), "A");
		assertFalse(java.util.Arrays.equals(glued.kinds(), apart.kinds()));
	}

	@Test
	public void itStopsWhereAnItemMayEnd() {
		Compiled c = new Compiled("#define END }\n#define S ;\n" +
				"void f() { a; { b; } }\nint x[2] = int[2](1, 2);\n" +
				"struct T { int i; } t S\nvoid g() { c; END\n d");
		assertEquals(5, c.stops);
		// A parenthesis left open does not reach past its function.
		assertEquals(2, new Compiled("void f() { x = g(1, 2; }\ny = 3;\nz = (4;\nw;")
				.stops);
	}

	@Test
	public void neverThrowsAndEnds() {
		for (String own : TreeTexts.own()) {
			Random random = TreeTexts.drawsOf(own, 4);
			String text = own;
			for (int i = 0; i < 40; ++i) {
				text = TreeTexts.damaged(text, random);
				Compiled c = new Compiled(text);
				assertTrue(c.tokens.size <= c.raw.size * 64 + (1 << 18));
			}
		}
		Random random = new Random(4);
		for (int i = 0; i < 3000; ++i) {
			new Compiled(TreeTexts.soup(random, 1 + random.nextInt(40)));
		}
	}

	// The programs the engine compiles for the examples, the bundled
	// shaders, the ShaderToy fixtures, the directive probes and 600
	// generated texts, and what Mesa's compiler did with each line
	// (recorded by tools/directives/oracle.sh): a line Mesa compiles
	// has no token that is off, and a line Mesa does not compile has
	// none that is on. What is marked undecided is not judged: there
	// the layer says itself that it guesses.
	@Test
	public void compilesTheLinesMesaCompiles() throws IOException {
		Map<String, List<String>> records = DirectiveOracle.read(
				new File(DirectiveCases.probes().getParentFile(), "mesa.txt"));
		int judged = 0;
		int skipped = 0;
		for (DirectiveCases.Case c : DirectiveCases.all()) {
			List<String> record = records.get(c.name());
			assertNotNull(c.name(), record);
			TreeSet<Integer> active = new TreeSet<>();
			TreeSet<Integer> inactive = new TreeSet<>();
			for (String line : record) {
				if (line.startsWith("active ")) {
					active = DirectiveOracle.lines(line.substring(7));
				} else if (line.startsWith("inactive ") && record.contains("clean")) {
					// Of a program with an error Mesa compiles nothing more.
					inactive = DirectiveOracle.lines(line.substring(9));
				}
			}
			Compiled compiled = new Compiled(c.text());
			assertEquals(c.name(), c.version(), compiled.env.version);
			int line = 0;
			int at = 0;
			for (int i = 0; i < compiled.raw.size; ++i) {
				for (; at < compiled.raw.start[i]; ++at) {
					line += c.text().charAt(at) == '\n' ? 1 : 0;
				}
				if (compiled.raw.is(i, RawTokens.UNDECIDED)) {
					++skipped;
					continue;
				}
				boolean off = compiled.raw.is(i, RawTokens.OFF);
				assertFalse(c.name() + ": line " + line + " is off, Mesa compiles it",
						off && active.contains(line));
				assertFalse(c.name() + ": line " + line + " is on, Mesa skips it",
						!off && inactive.contains(line));
				judged += active.contains(line) || inactive.contains(line) ? 1 : 0;
			}
		}
		// The undecided ones are mostly in the generated texts, which
		// are made to be hard: conditions with errors in them.
		assertTrue("judged " + judged + ", undecided " + skipped,
				judged > 90000 && skipped < judged);
	}
}
