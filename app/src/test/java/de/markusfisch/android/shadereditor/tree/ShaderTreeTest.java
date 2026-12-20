package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

public class ShaderTreeTest {
	private static final String PROGRAM = "#version 300 es\n" +
			"precision highp float;\n#define SCALE 2.0\nout vec4 color;\n" +
			"uniform float time;\n\nfloat wave(float x) {\n\treturn sin(x * SCALE);\n}\n\n" +
			"struct Light { vec3 at; float power; } light;\n\n" +
			"void main() {\n\tfloat w = wave(time);\n\tcolor = vec4(w);\n}\n";

	@Test
	public void thePiecesAreTheItemsAndCoverTheText() {
		ShaderTree tree = ShaderTree.read(PROGRAM, 0);
		assertEquals(7, tree.pieces.length);
		assertEquals(PROGRAM.length(), tree.starts[tree.pieces.length]);
		// The struct's declarator stands behind its closing brace.
		assertEquals("struct Light { vec3 at; float power; } light;",
				PROGRAM.substring(tree.starts[4], tree.starts[5]).trim());
		assertEquals(0, ShaderTree.read("").pieces[0].length);
		assertEquals(3, ShaderTree.read(" \n ").pieces[0].length);
	}

	// A text read piece by piece is the text read whole: every token,
	// node, step, definition and doubt, counted from the start of the
	// text. So where the pieces end changes nothing.
	@Test
	public void piecesReadAsTheWholeText() {
		// What an arm may declare is in an earlier piece than a macro's use.
		assertReadsAsWhole("#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
				"precision highp flo;\n#else\nprecision mediump float;\n" +
				"#endif\n#define A 1\nfloat x = A;\n");
		int pieces = 0;
		for (String program : ParserTest.programs()) {
			Random random = TreeTexts.drawsOf(program, 13);
			String text = program;
			pieces += assertReadsAsWhole(text);
			for (int i = 0; i < 6; ++i) {
				text = TreeTexts.damaged(text, random);
				assertReadsAsWhole(text);
			}
		}
		Random random = new Random(13);
		for (int i = 0; i < 2000; ++i) {
			assertReadsAsWhole(TreeTexts.soup(random, 1 + random.nextInt(40)));
		}
		assertTrue(pieces > 800);
	}

	// Where a piece may not end although items are whole before it.
	@Test
	public void aPieceEndsOnlyWhereTheRestReadsAsIfNothingWasRead() {
		// In each, a brace is not closed and a long function follows, so
		// that tokens are parsed in the middle of it. Whole items stand
		// before it, but: a directive behind them has been run already.
		String big = "float big() { " + "a; ".repeat(700) + "}\nfloat c = B;\n";
		assertReadsAsWhole("void g() {\nuniform float a;\n#define B 2\n" + big);
		// The last of them ends inside the arguments of an invocation.
		assertReadsAsWhole("#define ID(x) x\nvoid g() {\nuniform float u;\n" +
				"ID(float b;) " + big);
		// Behind it stands a name the preprocessor takes into a number.
		assertReadsAsWhole("void g() { x = 1.float f() { " + "a; ".repeat(600) +
				"}\nfloat c;\n");
		// A brace is not closed: the function ends before the next one,
		// and so does its piece.
		String open = "void g() {\n\tx = 1.0;\n\n" + ("float f(float a) {\n" +
				"\treturn a;\n}\n").repeat(400);
		assertTrue(assertReadsAsWhole(open) > 300);
	}

	// Gives how many pieces the text is read in with no minimum.
	private static int assertReadsAsWhole(String text) {
		assertReadsAsWhole(text, ShaderTree.MINIMUM);
		return assertReadsAsWhole(text, 0);
	}

	private static int assertReadsAsWhole(String text, int minimum) {
		ShaderTree tree = ShaderTree.read(text, minimum);
		String whole = normal(new Whole(text).piece);
		String read = normal(tree.pieces);
		if (!whole.equals(read)) {
			int at = 0;
			while (at < whole.length() && at < read.length() &&
					whole.charAt(at) == read.charAt(at)) {
				++at;
			}
			throw new AssertionError("DIFF\n" + whole.substring(Math.max(0, at - 150),
					Math.min(whole.length(), at + 100)) + "\n---\n" +
					read.substring(Math.max(0, at - 150),
							Math.min(read.length(), at + 100)) + "\n---\n" + text);
		}
		return tree.pieces.length;
	}

	// Everything pieces hold, with offsets and indices counted from
	// the start of the first.
	private static String normal(Piece... pieces) {
		Folded raw = new Folded("raw");
		Folded tokens = new Folded("\ntokens");
		Folded nodes = new Folded("\nnodes");
		Folded names = new Folded("\nnames");
		Folded items = new Folded("\nitems");
		Folded doubts = new Folded("\ndoubts");
		Folded invocations = new Folded("\ninvocations");
		Folded uses = new Folded("\nuses");
		Folded maybe = new Folded("\nmaybe");
		Folded macros = new Folded("\nmacros");
		int cost = 0;
		int at = 0;
		int raws = 0;
		int compiled = 0;
		int steps = 0;
		int errors = 0;
		// How many raw tokens stand before each piece.
		int[] rawsBefore = new int[pieces.length];
		for (int k = 1; k < pieces.length; ++k) {
			rawsBefore[k] = rawsBefore[k - 1] + pieces[k - 1].raw.size;
		}
		for (int k = 0; k < pieces.length; ++k) {
			Piece p = pieces[k];
			Symbols s = p.symbols;
			for (int i = 0; i < p.raw.size; ++i) {
				raw.append(' ').append(p.raw.kind[i]).append(':')
						.append(p.raw.start[i] + at).append(':')
						.append(p.raw.end[i] + at).append(':').append(p.raw.flags[i])
						.append(':').append(s.name(p.raw.symbol[i]));
			}
			for (int i = 0; i < p.tokens.size; ++i) {
				// Where it is written, and for one out of a macro's
				// text also which token of which macro that is.
				int r = p.tokens.raw[i];
				int[] written = ShaderTree.written(pieces, k, i);
				tokens.append(' ').append(p.tokens.kind[i]).append(':')
						.append(p.spelling(i)).append(':')
						.append(rawsBefore[written[0]] + written[1]).append(r >= 0
								? "" : "=" + s.name(p.tokens.macro[-1 - r]) + "." +
										p.tokens.bodyIndex[-1 - r]).append(':')
						.append(p.tokens.via[i] < 0 ? -1 : p.tokens.via[i] + raws);
			}
			for (int i = 0; i < p.nodes.size; ++i) {
				nodes.append(' ').append(p.nodes.kind[i]).append(':')
						.append(p.nodes.first[i] + compiled).append(':')
						.append(p.nodes.end[i] + compiled);
			}
			for (int i = 0; i < p.names.size; ++i) {
				byte step = p.names.step[i];
				int a = p.names.a[i];
				int b = p.names.b[i];
				// Each is a step, a token or a plain number.
				boolean stepA = step == Names.OPEN || step == Names.EITHER;
				boolean plainA = step == Names.CLOSE || step == Names.END ||
						step == Names.PARAMETERS || a < 0;
				boolean tokenB = step == Names.OPEN || step == Names.CLOSE;
				boolean stepB = b >= 0 && (step == Names.VARIABLE ||
						step == Names.FUNCTION || step == Names.FIELD ||
						step == Names.MEMBER || step == Names.EITHER);
				// A type of the language is -2 - its token.
				boolean word = b < -1 && (step == Names.VARIABLE ||
						step == Names.FUNCTION || step == Names.FIELD);
				names.append(' ').append(step).append(':')
						.append(plainA ? a : a + (stepA ? steps : compiled)).append(':')
						.append(tokenB ? b + compiled : stepB ? b + steps
								: word ? b - compiled : b);
			}
			for (int i = 0; i < p.uses.length; i += 4) {
				int where = p.uses[i + 1];
				uses.append(' ').append(p.uses[i] + raws).append(':')
						.append(where >= 0 ? String.valueOf(where + raws)
								: s.name(-1 - where)).append(':').append(p.uses[i + 2])
						.append(':').append(p.uses[i + 3]);
			}
			for (int i = 0; i < p.maybe.length; i += 2) {
				int name = p.maybe[i + 1];
				maybe.append(' ').append(p.maybe[i] + compiled).append(
						Math.min(name, ~name) == Preprocessor.ANYTHING ? "*"
								: name < 0 ? "~" + s.name(~name) : "?" + s.name(name));
			}
			for (int i = 0; i < p.items.length; i += 3) {
				items.append(' ').append(p.items[i]).append(':')
						.append(p.items[i + 1] + compiled).append(':')
						.append(p.items[i + 2] + compiled);
			}
			for (int i = 0; i < p.doubts.length; i += 2) {
				doubts.append(' ').append(p.doubts[i] + raws).append(':')
						.append(p.doubts[i + 1]);
			}
			for (int i = 0; i < p.invocations.length; ++i) {
				invocations.append(' ').append(p.invocations[i] + raws);
			}
			for (Macro m : p.definitions) {
				macros.append(' ').append(s.name(m.name())).append(m.function())
						.append(m.guess()).append(m.nameAt() + raws).append(':')
						.append(m.bodyAt() < 0 ? -1 : m.bodyAt() + raws).append('(');
				for (int i = 0; m.isDefined() && i < m.parameters().length; ++i) {
					macros.append(s.name(m.parameters()[i])).append(',');
				}
				for (int i = 0; m.isDefined() && i < m.body().length; ++i) {
					macros.append(' ').append(s.name(m.body()[i])).append(m.kinds()[i]);
				}
			}
			cost += p.cost;
			errors += p.errors * 100000 + p.missing;
			at += p.length;
			raws += p.raw.size;
			compiled += p.tokens.size;
			steps += p.names.size;
		}
		return raw.append(tokens).append(nodes).append(names).append(items)
				.append(doubts).append(invocations).append(uses).append(maybe)
				.append(macros)
				.append('\n')
				.append(errors).append(' ').append(cost).append(' ').append(at)
				.toString();
	}

	@Test
	public void aKeyInAFunctionReadsOnlyThatFunctionAgain() {
		ShaderTree tree = ShaderTree.read(PROGRAM, 0);
		int at = PROGRAM.indexOf("x * SCALE");
		String typed = PROGRAM.substring(0, at) + "y" + PROGRAM.substring(at);
		ShaderTree after = tree.edit(typed, at, at, at + 1);
		assertEquals(tree.pieces.length - 1, after.reused);
		assertEquals(describe(ShaderTree.read(typed, 0)), describe(after));
		// A key in a #define line reads again what stands behind it.
		at = PROGRAM.indexOf("2.0");
		typed = PROGRAM.substring(0, at) + "1" + PROGRAM.substring(at);
		after = tree.edit(typed, at, at, at + 1);
		assertEquals(1, after.reused);
		assertEquals(describe(ShaderTree.read(typed, 0)), describe(after));
		// Unless it leaves the macro as it was.
		at = PROGRAM.indexOf("SCALE 2.0") + 5;
		typed = PROGRAM.substring(0, at) + "  " + PROGRAM.substring(at);
		after = tree.edit(typed, at, at, at + 2);
		assertEquals(tree.pieces.length - 1, after.reused);
		assertEquals(describe(ShaderTree.read(typed, 0)), describe(after));
	}

	// An item that ends by recovery has looked at what follows it: the
	// function whose brace is missing ends before the next function's
	// head, and only while that is one. A key in that head reads it
	// again, although its own text has not changed.
	@Test
	public void anItemThatEndsByRecoveryIsReadAgainWhenWhatItLookedAtChanges() {
		int pieces = 0;
		// The function behind is long, so that the one before it is a
		// piece of its own.
		String body = " { " + "a; ".repeat(700) + "}\n";
		String[][] edits = {
				{"void f() { float a = 1.0;\nvoid g()" + body, "g()", "g("},
				{"void f() { float a = 1.0;\nvoid g()" + body, "void g", "void"},
				{"void f() { float a = 1.0;\nvoid g(" + body, "g(", "g()"},
				{"x = 1;; y\nuniform float u;\nfloat c;\n", "uniform", "unifor"},
				{"x = 1;; y\nunifor float u;\nfloat c;\n", "unifor", "uniform"},
				{"struct S { float a; }\ns;\nfloat c;\n", "s;", ";"}};
		for (String[] edit : edits) {
			int at = edit[0].indexOf(edit[1]);
			String edited = edit[0].substring(0, at) + edit[2] +
					edit[0].substring(at + edit[1].length());
			ShaderTree before = ShaderTree.read(edit[0], 0);
			ShaderTree after = before.edit(edited, at, at + edit[1].length(),
					at + edit[2].length());
			assertEquals(edited, describe(ShaderTree.read(edited, 0)),
					describe(after));
			pieces += before.pieces.length;
			assertReadsAsWhole(edit[0]);
			assertReadsAsWhole(edited);
		}
		// The texts are read in more than one piece each.
		assertTrue(pieces > 2 * edits.length);
	}

	// A macro is the same only if its tokens are of the same kinds: a
	// name right behind a number is no macro and no parameter.
	@Test
	public void aNameGluedToANumberInAMacroIsReadAgainWhereItIsUsed() {
		String[][] edits = {
				{"#define oo 2.0\n#define A 1.0f oo\nfloat y;\nfloat x = A;\n",
						"1.0f oo", "1.0foo"},
				{"#define A 1.0f oo\nfloat y;\nfloat x = A;\n", "1.0f oo", "1.0foo"},
				{"#define B 5\n#define A 0x1e +B\nfloat y;\nfloat x = A;\n",
						"0x1e +B", "0x1e+B"},
				{"#define F(k) 1 k\nfloat y;\nfloat x = F(2);\n", "1 k", "1k"}};
		for (String[] edit : edits) {
			assertEditsAsRead(edit[0], edit[1], edit[2]);
			assertEditsAsRead(edit[0].replace(edit[1], edit[2]), edit[2], edit[1]);
		}
	}

	// Where a macro's text is written is looked up in the tree as it
	// is now, so a line that moves leaves the pieces behind it as they
	// are, also where a guess was made of it.
	@Test
	public void aDefineLineThatMovesLeavesWhatUsesItAsItIs() {
		String guess = "#pragma x\n#define M 1\nfloat a;\n#ifdef GL_X\n" +
				"#define M 2\n#endif\nfloat b = M;\n";
		assertEquals(2, assertEditsAsRead(guess, "x", "x z"));
		String used = "#pragma x\n#define S 2.0\nfloat y;\nfloat x = S;\n";
		assertEquals(2, assertEditsAsRead(used, "x", "x z"));
		// The "2.0" of "float x = S;" is written in the line as it stands now.
		ShaderTree tree = ShaderTree.read(used, 0);
		String edited = used.replace("x\n", "x z\n");
		ShaderTree after = tree.edit(edited, 9, 9, 11);
		int[] written = ShaderTree.written(after.pieces, 1, 3);
		assertEquals(0, written[0]);
		assertEquals(edited.indexOf("2.0"), after.pieces[0].raw.start[written[1]]);
	}

	// A quote closed on its line is one token (Mesa's preprocessor):
	// opening or closing one far above, in a comment, or across a
	// continuation reads the rest again as a reading from nothing does.
	@Test
	public void aQuoteOpenedOrClosedFarAboveIsReadAgain() {
		String below = "float a;\n".repeat(60) + "*/ float z = a;\n";
		String quoted = "#define S \"a/*b\"\n" + below;
		assertEditsAsRead(quoted, "b\"", "b");
		assertEditsAsRead(quoted.replace("b\"", "b"), "b", "b\"");
		assertEditsAsRead(quoted, "#define S \"", "#define S ");
		assertEditsAsRead(quoted, "\"a", "\"a<");
		String comment = "/* a */ float x;\n" + below.replace("*/", "/* */");
		assertEditsAsRead(comment, "/* a", "/* \"a");
		assertEditsAsRead(comment, "a */", "a */ \"");
		String continued = "#define S \"a\\\nb/*c\"\n" + below;
		assertEditsAsRead(continued, "\\\n", "");
		assertEditsAsRead(continued.replace("\\\n", ""), "a", "a\\\n");
		// No name is in a quote.
		String used = "float abc;\n#define S \"abc\"\nfloat d = abc;\n";
		ShaderTree tree = ShaderTree.read(used);
		assertEquals("", meanings(tree, used.indexOf("bc\"")));
		assertEquals("DECLARED 6", meanings(tree, used.lastIndexOf("abc")));
	}

	// Replaces the first "from" in text and gives how many pieces the
	// tree read with no minimum took over; it is the tree a reading from
	// nothing gives.
	private static int assertEditsAsRead(String text, String from, String to) {
		assertEditsAsRead(text, from, to, ShaderTree.MINIMUM);
		return assertEditsAsRead(text, from, to, 0);
	}

	private static int assertEditsAsRead(String text, String from, String to,
			int minimum) {
		int at = text.indexOf(from);
		String edited = text.substring(0, at) + to + text.substring(at + from.length());
		ShaderTree after = ShaderTree.read(text, minimum).edit(edited, at,
				at + from.length(), at + to.length());
		assertEquals(edited, describe(ShaderTree.read(edited, minimum)),
				describe(after));
		return after.reused;
	}

	@Test
	public void aPieceFromTheStartOfTheTextIsReadAgainElsewhere() {
		// Behind the ";" the "#" is not first on its line any more.
		String text = "#define A 1\nfloat a = A;\n";
		ShaderTree after = ShaderTree.read(text).edit(";" + text, 0, 0, 1);
		assertEquals(describe(ShaderTree.read(";" + text)), describe(after));
		// And the other way round.
		after = ShaderTree.read(";" + text).edit(text, 0, 1, 0);
		assertEquals(describe(ShaderTree.read(text)), describe(after));
	}

	@Test
	public void aNameThatBecomesAGuessIsReadAgainWhereItIsAskedFor() {
		String text = "#ifdef GL_X\n\n#endif\nfloat a;\n#ifdef A\nfloat b;\n" +
				"#endif\nfloat c;\n";
		ShaderTree tree = ShaderTree.read(text);
		int at = text.indexOf("\n\n") + 1;
		String edited = text.substring(0, at) + "#undef A" + text.substring(at);
		ShaderTree after = tree.edit(edited, at, at, at + 8);
		assertEquals(describe(ShaderTree.read(edited)), describe(after));
		assertEquals(0, after.reused);
		// An include guard is decided by its next line: what changes
		// there reads the "#ifndef" again.
		String guarded = "float a;\n#ifndef __G__\n#define __G__\nfloat b;\n" +
				"#endif\nfloat c;\n";
		assertEditsAsRead(guarded, "#define __G__", "#define __H__");
		assertEditsAsRead(guarded, "#define __G__\n", "");
		assertEditsAsRead(guarded.replace("#define __G__\n", ""), "float b",
				"#define __G__\nfloat b");
		// Behind an #include line, what the text does not define the
		// file may.
		String included = "#pragma x\nfloat a;\n#ifdef A\nfloat b;\n" +
				"#endif\nfloat c;\n";
		assertEditsAsRead(included, "#pragma x", "#include \"a\"");
		assertEditsAsRead(included.replace("#pragma x", "#include \"a\""),
				"#include", "#pragma");
	}

	@Test
	public void aTreeFindsWhatChangedItself() {
		ShaderTree tree = ShaderTree.read(PROGRAM);
		for (String edited : new String[]{PROGRAM, "", PROGRAM + PROGRAM,
				PROGRAM.replace("wave", "w"), PROGRAM.substring(40), "x" + PROGRAM}) {
			assertEquals(describe(ShaderTree.read(edited)),
					describe(tree.edit(edited)));
		}
		// All but the last piece, which was read up to the end of the text.
		assertEquals(tree.pieces.length - 1, tree.edit(PROGRAM).reused);
	}

	@Test
	public void whatANameMeansByWhereItIsWritten() {
		String text = "#define K 3\n#define USE (a + K)\n#ifdef K\nfloat a;\n" +
				"#endif\n#line K\n#undef K\nfloat f(float a) { return USE; }\n" +
				"float g() { return USE + sin(K) + b; }\n#if 0\nfloat c;\n#endif\n";
		ShaderTree tree = ShaderTree.read(text);
		// The a of the macro's text: the parameter in f, the global in g.
		assertEquals("DECLARED " + text.indexOf("a) {") + ", DECLARED " +
				text.indexOf("a;"), meanings(tree, text.indexOf("a + K")));
		// K where it is defined, asked for, expanded in #line and
		// undefined.
		String k = "MACRO " + text.indexOf("K 3");
		assertEquals(k, meanings(tree, text.indexOf("K 3")));
		assertEquals(k, meanings(tree, text.indexOf("K\nfloat")));
		assertEquals(k, meanings(tree, text.indexOf("K\n#undef")));
		assertEquals(k, meanings(tree, text.indexOf("K\nfloat f")));
		// Behind its #undef it is a name like any other, also the K of
		// the macro's text where the macro is invoked.
		assertEquals("NOT_DECLARED", meanings(tree, text.indexOf("K) + b")));
		assertEquals("NOT_DECLARED, NOT_DECLARED",
				meanings(tree, text.indexOf("K)")));
		assertEquals("MACRO " + text.indexOf("USE ("),
				meanings(tree, text.indexOf("USE;")));
		assertEquals("LANGUAGE", meanings(tree, text.indexOf("sin")));
		assertEquals("NOT_DECLARED", meanings(tree, text.indexOf("b;")));
		assertEquals("NOT_COMPILED", meanings(tree, text.indexOf("c;")));
		// Nothing a compiler sees: a macro's name in a branch that is
		// off, and an argument its macro leaves out.
		assertEquals("NOT_COMPILED", meanings(ShaderTree.read(
				"#define K 1\n#if 0\nfloat a = K;\n#endif\n"), 28));
		assertEquals("NOT_COMPILED", meanings(ShaderTree.read(
				"#define DROP(x) 1.0\nfloat y;\nfloat a = DROP(y);\n"), 44));
		assertEquals("", meanings(tree, text.indexOf("+ K")));
		assertEquals("DECLARED " + text.indexOf("f("),
				meanings(tree, text.indexOf("f(") + 1));
		assertTrue(!tree.isBroken() && ShaderTree.read("float a = ;").isBroken());
		// Declared twice, and a call that may mean the language's function.
		assertEquals("DECLARED_TWICE", meanings(ShaderTree.read(
				"float a;\nfloat a;\nfloat b = a;\n"), 28));
		// A call that only the language's form takes means that one.
		String max = "float max(vec3 v) { return v.x; }\n" +
				"float b = max(vec3(1.0)) + max(1.0, 2.0);\n";
		tree = ShaderTree.read(max);
		ShaderTree.Meaning one = tree.meanings(max.indexOf("max(vec3(")).get(0);
		assertTrue(one.orLanguage() && one.start() == 6);
		assertEquals("LANGUAGE", meanings(tree, max.indexOf("max(1.0")));
		// Two lines that define the same: a name in the text of each is
		// compiled where that line is in force, and the name declared
		// through one is written in that one.
		String twice = "#define D float a\nvoid f() { D; a; }\n#undef D\n" +
				"#define D float a\nvoid g() { D; a; }\n";
		tree = ShaderTree.read(twice);
		assertEquals("DECLARED " + twice.indexOf("a\n"),
				meanings(tree, twice.indexOf("a;")));
		assertEquals("DECLARED " + twice.lastIndexOf("a\n"),
				meanings(tree, twice.lastIndexOf("a;")));
		assertEquals(meanings(tree, twice.indexOf("a;")),
				meanings(tree, twice.indexOf("a\n")));
	}

	@Test
	public void aNameTheDirectivesUsedMeansWhatTheyUsedItAs() {
		// A macro's name in another macro's text is the macro in force
		// where the text is expanded: here one, there another.
		String text = "#define READ PICK\n#define PICK red\nfloat a = READ;\n" +
				"#undef PICK\n#define PICK green\nfloat b = READ;\n";
		ShaderTree tree = ShaderTree.read(text);
		assertEquals("MACRO " + text.indexOf("PICK red") + ", MACRO " +
				text.indexOf("PICK green"), meanings(tree, text.indexOf("PICK\n")));
		// And a variable where no macro has the name.
		text = "#define READ pick\nfloat pick, blue;\nfloat a = READ;\n" +
				"#define pick blue\nfloat b = READ;\n";
		assertEquals("DECLARED " + text.indexOf("pick,") + ", MACRO " +
				text.indexOf("pick blue"), meanings(ShaderTree.read(text), 13));
		// What is written and never read is not compiled: the text of
		// a macro nothing invokes, a parameter. A name asked for
		// before anything defines it is not declared.
		text = "#define M 0.5\n#define UNUSED M\n#define TAKE(M) 1.0\n" +
				"#if defined(LATER) || defined(GL_ES) && __VERSION__ > 1\n" +
				"float a = TAKE(M);\n#endif\n#define LATER\n";
		tree = ShaderTree.read(text);
		assertEquals("NOT_COMPILED", meanings(tree, text.indexOf("M\n#define T")));
		assertEquals("NOT_COMPILED", meanings(tree, text.indexOf("M) 1.0")));
		assertEquals("NOT_COMPILED", meanings(tree, text.indexOf("M);")));
		assertEquals("NOT_DECLARED", meanings(tree, text.indexOf("LATER)")));
		// A condition reads the names of the language as such, and
		// that it does is no guess.
		assertEquals("LANGUAGE", meanings(tree, text.indexOf("GL_ES")));
		assertEquals("LANGUAGE", meanings(tree, text.indexOf("__VERSION__")));
		text = "#if __FILE__ == 4\n#endif\n";
		ShaderTree.Meaning file = ShaderTree.read(text).meanings(5).get(0);
		assertTrue(file.kind() == ShaderTree.Meaning.Kind.LANGUAGE && !file.guess());
	}

	@Test
	public void aCallMeansTheHeadsThatTakeAsManyArguments() {
		String text = "float pick(float);\nfloat early = pick(1.0);\n" +
				"float pick(vec2 a) { return a.y; }\n" +
				"float pick(float x, float y) { return x; }\n" +
				"float pick(float x) { return x; }\n" +
				"float a = pick(1.0) + pick(1.0, 2.0) + pick();\n";
		ShaderTree tree = ShaderTree.read(text);
		int first = text.indexOf("pick");
		int vector = text.indexOf("pick(vec2");
		int two = text.indexOf("pick(float x, float y)");
		int last = text.indexOf("pick(float x) {");
		// The name in a head is that head; a prototype and the
		// definition with its parameters, names apart, are one function:
		// the prototype's name and a call mean the definition, also one
		// that comes later.
		assertEquals("DECLARED " + last, meanings(tree, first));
		assertEquals("DECLARED " + vector, meanings(tree, vector));
		assertEquals("DECLARED " + last, meanings(tree, last));
		assertEquals("DECLARED " + last, meanings(tree, text.indexOf("pick(1.0);")));
		// Which of the forms with one parameter is meant, the types
		// would say: all of them. With no form that fits, every one.
		assertEquals("DECLARED " + last + ", DECLARED " + vector,
				meanings(tree, text.indexOf("pick(1.0) +")));
		assertEquals("DECLARED " + two, meanings(tree, text.indexOf("pick(1.0, ")));
		assertEquals(3, tree.meanings(text.indexOf("pick();")).size());
	}

	@Test
	public void whatADriverMayDeclareMakesAUseAGuess() {
		// The arm is off here; a driver that compiles it has a local
		// shade from there to the end of f, and nowhere else.
		String text = "uniform float shade;\nfloat f() {\n" +
				"#ifdef GL_OES_standard_derivatives\nfloat shade = 0.5;\n#endif\n" +
				"return shade;\n}\nfloat g() { return shade; }\n";
		ShaderTree tree = ShaderTree.read(text);
		ShaderTree.Meaning in = tree.meanings(text.indexOf("shade;\n}")).get(0);
		assertTrue(in.guess() && in.start() == text.indexOf("shade"));
		assertFalse(tree.meanings(text.indexOf("shade; }")).get(0).guess());
		// An arm whose braces do not match may declare for all that follows.
		tree = ShaderTree.read(text.replace("float shade = 0.5;",
				"float shade = 0.5; }\nfloat h() {"));
		assertTrue(tree.meanings(text.indexOf("shade; }") + 14).get(0).guess());
		// What a macro in a guessed line gives is a guess where it is used.
		text = "#define PICK red\n#ifdef GL_X\n#undef PICK\n#define PICK green\n" +
				"#endif\nfloat red, green, a = PICK;\n";
		ShaderTree.Meaning pick = ShaderTree.read(text).meanings(
				text.indexOf("PICK;")).get(0);
		assertTrue(pick.guess() && pick.start() == text.indexOf("PICK red"));
		// And so is what its text means there.
		ShaderTree.Meaning red = ShaderTree.read(text).meanings(
				text.indexOf("red\n")).get(0);
		assertTrue(red.guess() && red.start() == text.indexOf("red,"));
		// An arm that is compiled for a guess ends a macro: behind it
		// the name may be the macro or not, and its text may be
		// compiled or not.
		text = "float M, a;\n#define M a\n#ifdef GL_X\n#else\n#undef M\n" +
				"#endif\nfloat b = M;\n";
		ShaderTree.Meaning m = ShaderTree.read(text).meanings(
				text.indexOf("M;")).get(0);
		assertTrue(m.guess() && m.start() == text.indexOf("M,"));
		m = ShaderTree.read(text).meanings(text.indexOf("a\n")).get(0);
		assertTrue(m.guess() && m.kind() == ShaderTree.Meaning.Kind.NOT_COMPILED);
		// A driver may define a name with two underscores: what hangs
		// on it is a guess. What an include guard guards is none.
		text = "#ifndef __FAST__\nfloat slow;\n#endif\nfloat a = slow;\n";
		ShaderTree.Meaning slow = ShaderTree.read(text).meanings(
				text.indexOf("slow;\n", 30)).get(0);
		assertTrue(slow.guess() && slow.start() == text.indexOf("slow"));
		text = text.replace("__\n", "__\n#define __FAST__\n");
		slow = ShaderTree.read(text).meanings(text.indexOf("slow;\n", 50)).get(0);
		assertTrue(!slow.guess() && slow.start() == text.indexOf("slow"));
		assertEquals("NOT_DECLARED", meanings(ShaderTree.read(text), 10));
		assertEquals("MACRO " + text.indexOf("__FAST__", 12), meanings(
				ShaderTree.read(text + "#ifdef __FAST__\n"), text.length() + 8));
	}

	private static String meanings(ShaderTree tree, int offset) {
		StringBuilder sb = new StringBuilder();
		for (ShaderTree.Meaning meaning : tree.meanings(offset)) {
			sb.append(sb.length() > 0 ? ", " : "").append(meaning.kind());
			if (meaning.end() > 0) {
				sb.append(' ').append(meaning.start());
			}
		}
		return sb.toString();
	}

	// The test of re-reading: after any edits the tree is the tree a
	// reading from nothing gives, in every token, node and step.
	@Test
	public void theTreeAfterEditsIsTheTreeReadFromNothing() {
		// A small minimum cuts these short programs elsewhere after an
		// edit than a reading from nothing does.
		for (int minimum : new int[]{0, 4, ShaderTree.MINIMUM}) {
			assertRandomEditsAsRead(minimum);
		}
	}

	private static void assertRandomEditsAsRead(int minimum) {
		int reused = 0;
		int pieces = 0;
		for (String program : ParserTest.programs()) {
			Random random = TreeTexts.drawsOf(program, 11);
			// Two runs of edits, one after the other from the program.
			for (int run = 0; run < 2; ++run) {
				String text = program;
				ShaderTree tree = ShaderTree.read(text, minimum);
				for (int k = 0; k < 30; ++k) {
					int start = random.nextInt(text.length() + 1);
					int oldEnd = Math.min(text.length(), start + (random.nextInt(4) == 0
							? random.nextInt(40) : random.nextInt(2)));
					String with = random.nextInt(3) == 0 ? ""
							: random.nextInt(8) == 0
							? text.substring(start, Math.min(text.length(),
									start + random.nextInt(300)))
							: TreeTexts.soup(random, 1);
					String edited = text.substring(0, start) + with +
							text.substring(oldEnd);
					tree = tree.edit(edited, start, oldEnd, start + with.length());
					ShaderTree fresh = ShaderTree.read(edited, minimum);
					assertEquals(text + "\n----\n" + edited, describe(fresh),
							describe(tree));
					reused += tree.reused;
					pieces += tree.pieces.length;
					text = edited;
				}
			}
		}
		// And it is not that nothing is ever taken over.
		assertTrue(minimum + ": " + reused + " of " + pieces,
				reused * 3 > pieces);
	}

	// Short items share a piece until it holds the minimum.
	@Test
	public void shortItemsShareAPiece() {
		String text = "float x;\n".repeat(100);
		ShaderTree tree = ShaderTree.read(text);
		// 22 items of 3 tokens make the first 66.
		assertEquals(5, tree.pieces.length);
		assertEquals(66, tree.pieces[0].tokens.size);
		// With none, one each and the last line's end.
		assertEquals(101, ShaderTree.read(text, 0).pieces.length);
	}

	// A key that adds or takes tokens in text of equal items reads one
	// piece again, and the pieces keep between half and twice the
	// minimum.
	@Test
	public void aKeyInEqualItemsReadsOnePieceAgain() {
		Random random = new Random(5);
		String text = "float x;\n".repeat(2000);
		ShaderTree tree = ShaderTree.read(text);
		for (int k = 0; k < 300; ++k) {
			int at = random.nextInt(text.length());
			boolean add = random.nextBoolean() ||
					!Character.isLetter(text.charAt(at));
			String edited = add
					? text.substring(0, at) + " " + text.substring(at)
					: text.substring(0, at) + text.substring(at + 1);
			tree = tree.edit(edited, at, add ? at : at + 1, add ? at + 1 : at);
			assertEquals(1, tree.pieces.length - tree.reused);
			for (int i = 0; i < tree.pieces.length - 1; ++i) {
				int size = tree.pieces[i].tokens.size;
				assertTrue(size + " at " + i, size >= ShaderTree.MINIMUM / 2 &&
						size <= 2 * ShaderTree.MINIMUM + 3);
			}
			text = edited;
		}
		assertEquals(describe(ShaderTree.read(text)), describe(tree));
	}

	// Expansions may make so many tokens in the whole text. Here nine
	// invocations fit and the tenth does not; what the first uses
	// decides how the tenth is read, far behind it.
	@Test
	public void aPieceIsReadWithWhatThePiecesBeforeItLeftOfTheBudget() {
		StringBuilder macros = new StringBuilder("#define A0 x x x x\n");
		for (int i = 1; i < 8; ++i) {
			macros.append("#define A").append(i).append(" A").append(i - 1)
					.append(" A").append(i - 1).append(" A").append(i - 1)
					.append(" A").append(i - 1).append('\n');
		}
		String big = macros + "A7;\n" + "A7;\n".repeat(11);
		String small = macros + "A6;\n" + "A7;\n".repeat(11);
		ShaderTree tree = ShaderTree.read(big, 0);
		// The ninth piece has the ninth and all that is left as written.
		assertEquals(9, tree.pieces.length);
		assertTrue(tree.pieces[7].needs <= Preprocessor.BUDGET &&
				tree.pieces[8].needs > Preprocessor.BUDGET);
		assertReadsAsWhole(big);
		// A macro left as written is the name only for a guess.
		String left = big + "float v, w;\n#define v w\nfloat b = v;\n";
		ShaderTree.Meaning v = ShaderTree.read(left).meanings(
				left.indexOf("v;\n")).get(0);
		assertTrue(v.guess() && v.start() == left.indexOf("v,"));
		int at = macros.length() + 1;
		// With less used before it, the tenth is expanded too.
		ShaderTree less = tree.edit(small, at, at + 1, at + 1);
		assertEquals(describe(ShaderTree.read(small, 0)), describe(less));
		assertEquals(10, less.pieces.length);
		assertEquals(7, less.reused);
		// And the ninth, read with enough for the tenth behind it, is
		// not taken over when there is too little for that again.
		ShaderTree more = less.edit(big, at, at + 1, at + 1);
		assertEquals(describe(tree), describe(more));
		assertEquals(7, more.reused);
		// With exactly what it had, a piece that had too little is
		// what it was: a key before it that uses as much as was used
		// lets it be taken over.
		at = macros.length() + 2;
		String typed = big.substring(0, at) + " " + big.substring(at);
		ShaderTree spaced = tree.edit(typed, at, at, at + 1);
		assertEquals(describe(ShaderTree.read(typed, 0)), describe(spaced));
		assertEquals(8, spaced.reused);
	}

	@Test
	public void aTableOfSymbolsDoesNotOutgrowTheText() {
		String head = "float ";
		StringBuilder name = new StringBuilder("a");
		ShaderTree tree = ShaderTree.read(head + name + ";");
		for (int i = 0; i < 3000; ++i) {
			name.append((char) ('a' + i % 26));
			int at = head.length() + name.length() - 1;
			tree = tree.edit(head + name + ";", at, at, at + 1);
		}
		assertTrue(tree.symbols.characters() < 4 * name.length() + (1 << 17));
		assertEquals(describe(ShaderTree.read(head + name + ";")), describe(tree));
	}

	// The first ERROR node is its first token; a MISSING node stands
	// right behind the token before it, as [] there. A token through a
	// macro, or a #line, which renumbers the lines a compiler reports,
	// places nothing.
	@Test
	public void theFirstErrorIsWhereItsNodeIsWritten() {
		String head = "#version 300 es\nprecision highp float;\nout vec4 color;\n";
		assertEquals("\tcolor = vec4(1.0)[)];", error(head +
				"void main() {\n\tcolor = vec4(1.0));\n\tcolor.x = ;\n}\n"));
		assertEquals("\tcolor = vec4(1.0[] 2.0);", error(head +
				"void main() {\n\tcolor = vec4(1.0 2.0);\n}\n"));
		assertEquals("\tfloat a = 1.0[]", error(head +
				"void main() {\n\tfloat a = 1.0\n\tcolor = vec4(a);\n}\n"));
		// In a later piece, with CRLF, at the end of a text without a
		// line feed.
		assertEquals("\tfloat a = 1.0[]\r", error(head +
				"float f() { return 1.0; }\r\nvoid main() {\r\n\tfloat a = 1.0\r\n" +
				"\tcolor = vec4(a);\r\n}\r\n"));
		assertEquals("void main() { color = vec4(1.0);[]", error(head +
				"void main() { color = vec4(1.0);"));
		assertEquals("none", error(head + "void main() { color = vec4(1.0); }\n"));
		assertEquals("none", error(head + "#define TWO 1.0 2.0\n" +
				"void main() { color = vec4(TWO); }\n"));
		assertEquals("none", error(head + "#define F(x) x\n" +
				"void main() { color = vec4(F(1.0 2.0)); }\n"));
		assertEquals("none", error(head + "#define F(x) vec4(x)\n" +
				"void main() {\n\tcolor = F(1.0)\n}\n"));
		String broken = "void main() { color = vec4(1.0)); }\n";
		assertEquals("none", error(head + "#line 20\n" + broken));
		assertEquals("none", error(head + "#ifdef GL_EXT_x\n#line 20\n#endif\n" +
				broken));
		assertEquals("void main() { color = vec4(1.0)[)]; }", error(head +
				"#if 0\n#line 20\n#endif\n" + broken));
		// A condition only the driver decides, or the parser's limit of
		// depth, which valid text may reach, places nothing either.
		assertEquals("none", error(head + "#ifdef GL_EXT_x\nfloat e;\n#endif\n" +
				broken));
		// But for the template's choice of a precision before any code.
		String high = "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n";
		String main = "void main() { gl_FragColor = vec4(1.0)); }\n";
		assertEquals("void main() { gl_FragColor = vec4(1.0)[)]; }", error(high +
				"#else\nprecision mediump float;\n#endif\n" + main));
		assertEquals("none", error(high + "float e;\n#endif\n" + main));
		// An arm that goes on after its first precision statement.
		assertEquals("none", error(high + "#else\nprecision mediump float;\n" +
				"float e = );\n#endif\n" + main));
		assertEquals("none", error("void main() {\n" + high +
				"#endif\n\tgl_FragColor = vec4(1.0));\n}\n"));
		assertEquals("none", error(head + "void main() { color = vec4(" +
				"(".repeat(60) + "1.0" + ")".repeat(60) + "); color = ; }\n"));
		// Nor GLSL ES 3.10, whose image qualifiers the parser does not read.
		assertEquals("none", error(head.replace("300", "310") +
				"uniform highp readonly image2D im;\nvoid main() { color = ; }\n"));
		// Declarations of nothing that a compiler takes have no node.
		assertEquals("none", error(head + "struct S { float x; };\nS[2];\n" +
				"void main() { float[2]; }\n"));
		assertEquals("none", error("#extension GL_OES_texture_3D : require\n" +
				"precision lowp sampler3D;\nvoid main() {}\n"));
	}

	// The engine's semicolon fix: the token a ';' is missing behind, as
	// [token], where the parser is sure of it (Parser.end), whatever the
	// directives elsewhere, as a compile decides; and nothing where a ';'
	// there may mean something else than the one that is missing.
	@Test
	public void aSemicolonIsMissingBehindTheTokenItsNodeFollows() {
		String head = "#version 300 es\nprecision highp float;\nout vec4 color;\n" +
				"#define F(x) vec4(x)\n#define ONE vec4(1.0)\n#define E\n";
		String main = "void main() {\n";
		assertEquals("\tfloat a = [1.0]", semicolon(head + main +
				"\tfloat a = 1.0\n\tfloat b = a;\n}\n"));
		assertEquals("\tcolor = vec4(1.0[)]", semicolon(head + main +
				"\tcolor = vec4(1.0)\n}\n"));
		assertEquals("\tvec4 c = vec4(1.0[)]", semicolon(head + main +
				"\tvec4 c = vec4(1.0)\n\tc.x *= 0.5;\n\tcolor = c;\n}\n"));
		assertEquals("\tcolor.x = a * [2.0]\r", semicolon(head + "void main() {\r\n" +
				"\tfloat a = 0.5;\r\n\tcolor.x = a * 2.0\r\n\tcolor.y = a;\r\n}\r\n"));
		assertEquals("float f(float a[)]", semicolon(head +
				"float f(float a)\nvoid main() { color = vec4(f(1.0)); }\n"));
		// Of two on one line, the first; also where the driver decides a
		// condition.
		assertEquals("\tfloat a = [1.0] float b = 2.0 float c = a;", semicolon(head +
				"#ifdef GL_EXT_x\nfloat e;\n#endif\n" + main +
				"\tfloat a = 1.0 float b = 2.0 float c = a;\n}\n"));
		// Not where an operator or a ')' is missing, nor inside an
		// invocation.
		assertEquals("none", semicolon(head + main +
				"\tfloat t = 1.0 2.0;\n\tcolor = vec4(t);\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tvec4 c = color vec4(0.5);\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tcolor = vec4(1.0;\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tcolor = vec4(1.0\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tif (color.x < 0.5 {\n\t\tcolor = ONE;\n\t}\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tcolor = F(1.0 2.0);\n}\n"));
		// 1. Not where the tokens on both sides are not written next to
		// each other: a directive between; an invocation before, after,
		// or empty; the #endif of two arms, also behind an empty
		// invocation.
		assertEquals("none", semicolon(head + main +
				"\tfloat a = 1.0\n#define B 2.0\n\tfloat b = B;\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tcolor = F(1.0)\n}\n"));
		assertEquals("none", semicolon(head + "#define P() color.g = 1.0;\n" + main +
				"\tcolor = vec4(0.0) P()\n\tcolor.g = 0.0;\n\tif (false) P()\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tcolor = vec4(1.0) E\n}\n"));
		assertEquals("none", semicolon(head + main + "\tcolor =\n#ifdef NIGHT\n" +
				"\tvec4(0.0)\n#else\n\tvec4(1.0)\n#endif\n}\n"));
		assertEquals("none", semicolon(head + main + "\tcolor =\n#ifdef NIGHT\n" +
				"\tvec4(0.0)\n#else\n\tvec4(1.0) E\n#endif\n}\n"));
		// 2. Not where a statement on either side would do nothing, as
		// where an operator, a '=' or a '.' is missing, or while one is
		// typed.
		assertEquals("none", semicolon(head + main +
				"\tcolor.r\n\tfloat b = 1.0;\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tbool b = false true;\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tfloat x = 1.0 float[2](2.0, 3.0)[0];\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tvec2 v = vec2(0.0);\n\tcolor.r v.x = 1.0;\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tfloat x = 0.0;\n\tcolor.xy x = 1.0;\n}\n"));
		// 3. Not where a ',' or a '=' in its place would join both: in
		// the body of an if, between declarators, and in a chain of
		// assignments. Between expressions in a block a ',' means what
		// a ';' does, and a declarator cannot declare a name again.
		assertEquals("none", semicolon(head + main +
				"\tif (false) color.x = 1.0 color.y = 2.0;\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tfloat a = 1.0\n\tcolor = vec4(a);\n}\n"));
		assertEquals("none", semicolon(head + main +
				"\tfloat x = 0.0;\n\tcolor.r = color.g x = 1.0;\n}\n"));
		// Nor before an assignment that no ';' of its own ends: the
		// arm of a "?:" whose '?' is missing.
		assertEquals("none", semicolon(head + main + "\tbool hit = true;\n" +
				"\tany(bvec2(hit))\n\t\tcolor.r = 1.0\n\t\t: color.g = 1.0;\n}\n"));
		assertEquals("\tcolor.x = [1.0]", semicolon(head + main +
				"\tcolor.x = 1.0\n\tcolor.y = 2.0;\n}\n"));
		assertEquals("\tvec2 v = vec2(0.0[)]", semicolon(head + main +
				"\tvec2 v = vec2(0.0)\n\tv = vec2(1.0);\n\tcolor = vec4(v, v);\n}\n"));
		// A name a backslash goes on in, and GLSL ES 3.10.
		assertEquals("none", semicolon(head + main +
				"\tfloat value = 1.0;\n\tfloat a = val\\\nue\n\tfloat b = a;\n}\n"));
		assertEquals("none", semicolon(head.replace("300", "310") + main +
				"\tfloat a = 1.0\n\tfloat b = a;\n}\n"));
	}

	private static String semicolon(String text) {
		int[] at = ShaderTree.read(text).missingSemicolon();
		return at == null ? "none" : mark(text, at);
	}

	private static String error(String text) {
		int[] at = ShaderTree.read(text).firstError();
		return at == null ? "none" : mark(text, at);
	}

	// The line of at, with what is at in brackets.
	private static String mark(String text, int[] at) {
		String marked = text.substring(0, at[0]) + "[" +
				text.substring(at[0], at[1]) + "]" + text.substring(at[1]);
		int start = marked.lastIndexOf('\n', at[0]) + 1;
		int end = marked.indexOf('\n', at[1] + 2);
		return marked.substring(start, end < 0 ? marked.length() : end);
	}

	// The lines of the branches that are off, which the editor dims.
	// A line without a token is in the branch of what follows it. A
	// condition only the driver decides is off nowhere, and nothing is
	// from a broken directive on. A comment that a directive line
	// leaves open goes on with the directive, as Mesa reads it.
	@Test
	public void offLinesAreTheBranchesThatAreOff() {
		assertOff("""
				#version 300 es
				#define AA 1
				#if AA > 1
				X aa
				X
				#else
				one
				#endif
				#ifdef GL_EXT_x
				ext
				#else
				no
				#endif
				#if 0
				X #if 1
				X dead
				X #endif
				X
				#endif
				#if 0 /* why,
				and why not */ || 1
				on
				#endif
				#ifdef GL_FRAGMENT_PRECISION_HIGH
				high
				#else
				X medium
				#endif
				#if 0
				X a
				#endif
				#endif
				#if 0
				b
				#endif
				""");
		// The gap before an #elif only the device decides is in the arm
		// before it, which is decided.
		assertOff("""
				#if 0
				X a
				X
				X // for devices with derivatives
				#elif defined(GL_OES_standard_derivatives)
				b
				#endif
				""");
		assertOff("""
				#ifdef GL_FRAGMENT_PRECISION_HIGH
				high
				#else
				medium
				#endif
				#if 0
				X left open
				""");
	}

	// Lines of a text; the first character of a line that is off is X.
	private static void assertOff(String marked) {
		StringBuilder text = new StringBuilder();
		StringBuilder off = new StringBuilder();
		for (String line : marked.split("\n")) {
			boolean x = line.startsWith("X");
			text.append(x ? line.substring(1).trim() : line).append('\n');
			off.append(x ? 'X' : '_');
		}
		java.util.BitSet lines = ShaderTree.read(text).offLines();
		StringBuilder read = new StringBuilder();
		for (int n = 0; n < off.length(); ++n) {
			read.append(lines.get(n) ? 'X' : '_');
		}
		assertEquals(text.toString(), off.toString(), read.toString());
	}

	// The value before a ".", also at the top of a long function; none
	// where the "." follows an argument a macro drops, as nothing
	// compiled is in front of it there, or where the value has more
	// than 400 compiled tokens or the call more than 2,000.
	@Test
	public void theValueBeforeADot() {
		StringBuilder text = new StringBuilder("#define KEEP(x, y) x\n" +
				"#define ID(x) x\nvoid main() {\n\tvec4 v = vec4(1.);\n" +
				"\tKEEP(v, w.x); ID(w.x); v.x;\n");
		// Values of 399 and 401 compiled tokens, calls of 2,000 and 2,002.
		for (int terms = 199; terms <= 200; ++terms) {
			text.append("\t(v");
			for (int i = 1; i < terms; ++i) {
				text.append(" + v");
			}
			text.append(").x;\n\tmax(v");
			for (int i = 1; i < terms + 800; ++i) {
				text.append(", v");
			}
			text.append(");\n");
		}
		for (int i = 0; i < 3000; ++i) {
			text.append("\tv.xy = normalize(v.xy);\n");
		}
		String s = text.append("}\n").toString();
		ShaderTree tree = ShaderTree.read(s);
		assertEquals(null, tree.valueBefore(s.indexOf("w.x);") + 1));
		assertEquals("w", shape(tree.valueBefore(s.indexOf("w.x); v") + 1)));
		assertEquals("v", shape(tree.valueBefore(s.indexOf("v.x;") + 1)));
		String sum = shape(tree.valueBefore(s.indexOf(").x;") + 1));
		assertEquals(199, sum.split("v", -1).length - 1);
		assertTrue(sum.startsWith("( ) [+ [+ [+ ") &&
				sum.contains("[+ [+ [v] [v]] [v]] [v]]"));
		assertEquals(999, shape(tree.callAt(s.indexOf("max("))).split("v",
				-1).length - 1);
		assertEquals(null, tree.valueBefore(s.lastIndexOf(").x;") + 1));
		assertEquals(null, tree.callAt(s.lastIndexOf("max(")));
		assertEquals("normalize ( ) [. xy [v]]", shape(tree.callAt(
				s.lastIndexOf("normalize"))));
	}

	// An expression: its own tokens, then its parts in brackets.
	private static String shape(ShaderTree.Expression e) {
		if (e == null) {
			return null;
		}
		StringBuilder sb = new StringBuilder(String.join(" ", e.tokens()));
		for (ShaderTree.Expression part : e.parts()) {
			sb.append(" [").append(shape(part)).append(']');
		}
		return sb.toString();
	}

	// A head tells how many parameters it has, behind those that have a
	// name.
	@Test
	public void declarationsTellTheParametersOfAHead() {
		List<String> told = new java.util.ArrayList<>();
		ShaderTree.read("vec2 f(float, float y);\nvec4 g(int a) { float b; " +
				"return vec4(a); }\nvoid h(void) {}\n").declarations(
				new ShaderTree.Declarations() {
					@Override
					public void declare(String name, int at, int from, int to,
							boolean function, String type) {
						told.add(name);
					}

					@Override
					public void parameters(int count) {
						told.add(String.valueOf(count));
					}
				});
		assertEquals("[f, y, 2, g, a, 1, b, h, 0]", told.toString());
	}

	// Everything a tree holds: where its pieces end and what each was
	// read with, and all that is in them. With a minimum an edit may cut
	// the pieces elsewhere than a reading from nothing, so only what
	// they hold.
	static String describe(ShaderTree tree) {
		StringBuilder sb = new StringBuilder();
		for (Piece p : tree.minimum == 0 ? tree.pieces : new Piece[0]) {
			sb.append("piece ").append(p.length).append(' ').append(p.reach)
					.append(' ').append(p.first).append(' ').append(p.versionBefore)
					.append(Arrays.toString(p.conditionalsBefore)).append(p.versionAfter)
					.append(Arrays.toString(p.conditionalsAfter)).append(p.errors)
					.append(' ').append(p.missing).append(' ').append(p.cost)
					.append(' ').append(p.needs).append(' ').append(p.raw.size)
					.append(' ').append(p.tokens.size).append(' ')
					.append(p.nodes.size).append(' ').append(p.names.size)
					.append(' ').append(p.items.length).append(' ')
					.append(p.doubts.length).append(' ')
					.append(p.invocations.length).append(' ')
					.append(p.definitions.length).append('\n');
		}
		return sb.append(tree.openConditionals).append('\n')
				.append(normal(tree.pieces)).toString();
	}

	// Text that past 64K characters goes on as a SHA-256 of what it had:
	// trees of a budget's worth of tokens then compare in kilobytes, not
	// in strings of 40 MB.
	private static final class Folded {
		private final StringBuilder text;
		private MessageDigest folded;

		Folded(String start) {
			text = new StringBuilder(start);
		}

		Folded append(Object o) {
			text.append(o);
			return fold();
		}

		Folded append(int i) {
			text.append(i);
			return fold();
		}

		Folded append(char c) {
			text.append(c);
			return fold();
		}

		private Folded fold() {
			if (text.length() < 1 << 16) {
				return this;
			}
			if (folded == null) {
				try {
					folded = MessageDigest.getInstance("SHA-256");
				} catch (NoSuchAlgorithmException e) {
					throw new AssertionError(e);
				}
			}
			folded.update(text.toString().getBytes(StandardCharsets.UTF_8));
			text.setLength(0);
			return this;
		}

		@Override
		public String toString() {
			if (folded != null) {
				text.insert(0, "sha256:" +
						new BigInteger(1, folded.digest()).toString(16) + " ");
				folded = null;
			}
			return text.toString();
		}
	}
}
