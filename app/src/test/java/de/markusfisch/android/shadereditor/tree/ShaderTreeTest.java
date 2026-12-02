package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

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
		ShaderTree tree = ShaderTree.read(PROGRAM);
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
		Random random = new Random(13);
		int pieces = 0;
		for (String text : ParserTest.programs()) {
			pieces += assertReadsAsWhole(text);
			for (int i = 0; i < 6; ++i) {
				text = TreeTexts.damaged(text, random);
				assertReadsAsWhole(text);
			}
		}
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

	// Gives how many pieces the text is read in.
	private static int assertReadsAsWhole(String text) {
		ShaderTree tree = ShaderTree.read(text);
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
		StringBuilder raw = new StringBuilder("raw");
		StringBuilder tokens = new StringBuilder("\ntokens");
		StringBuilder nodes = new StringBuilder("\nnodes");
		StringBuilder names = new StringBuilder("\nnames");
		StringBuilder items = new StringBuilder("\nitems");
		StringBuilder doubts = new StringBuilder("\ndoubts");
		StringBuilder invocations = new StringBuilder("\ninvocations");
		StringBuilder macros = new StringBuilder("\nmacros");
		int cost = 0;
		int at = 0;
		int raws = 0;
		int compiled = 0;
		int steps = 0;
		int errors = 0;
		for (Piece p : pieces) {
			Symbols s = p.symbols;
			for (int i = 0; i < p.raw.size; ++i) {
				raw.append(' ').append(p.raw.kind[i]).append(':')
						.append(p.raw.start[i] + at).append(':')
						.append(p.raw.end[i] + at).append(':').append(p.raw.flags[i])
						.append(':').append(s.name(p.raw.symbol[i]));
			}
			for (int i = 0; i < p.tokens.size; ++i) {
				int r = p.tokens.raw[i];
				tokens.append(' ').append(p.tokens.kind[i]).append(':')
						.append(p.spelling(i)).append(':').append(r >= 0
								? String.valueOf(r + raws)
								: s.name(p.tokens.macro[-1 - r].name) + "." +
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
				boolean steps2 = step == Names.OPEN || step == Names.EITHER;
				names.append(' ').append(step).append(':')
						.append(step == Names.CLOSE || step == Names.END || a < 0
								? a : a + (steps2 ? steps : compiled)).append(':')
						.append(step == Names.END || step == Names.OPEN ||
								step == Names.CLOSE || b < 0 ||
								(b == 0 && step != Names.VARIABLE && step != Names.FUNCTION
										&& step != Names.FIELD && step != Names.MEMBER
										&& step != Names.EITHER) ? b : b + steps);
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
				macros.append(' ').append(s.name(m.name)).append(m.function)
						.append(m.guess).append(m.isDefined() ? m.bodyAt + raws : -1)
						.append(m.isDefined() ? m.body.length : 0);
			}
			cost += p.cost;
			errors += p.errors * 100000 + p.missing;
			at += p.length;
			raws += p.raw.size;
			compiled += p.tokens.size;
			steps += p.names.size;
		}
		return raw.append(tokens).append(nodes).append(names).append(items)
				.append(doubts).append(invocations).append(macros).append('\n')
				.append(errors).append(' ').append(cost).append(' ').append(at)
				.toString();
	}

	@Test
	public void aKeyInAFunctionReadsOnlyThatFunctionAgain() {
		ShaderTree tree = ShaderTree.read(PROGRAM);
		int at = PROGRAM.indexOf("x * SCALE");
		String typed = PROGRAM.substring(0, at) + "y" + PROGRAM.substring(at);
		ShaderTree after = tree.edit(typed, at, at, at + 1);
		assertEquals(tree.pieces.length - 1, after.reused);
		assertEquals(describe(ShaderTree.read(typed)), describe(after));
		// A key in a #define line reads again what stands behind it.
		at = PROGRAM.indexOf("2.0");
		typed = PROGRAM.substring(0, at) + "1" + PROGRAM.substring(at);
		after = tree.edit(typed, at, at, at + 1);
		assertEquals(1, after.reused);
		assertEquals(describe(ShaderTree.read(typed)), describe(after));
		// Unless it leaves the macro as it was.
		at = PROGRAM.indexOf("SCALE 2.0") + 5;
		typed = PROGRAM.substring(0, at) + "  " + PROGRAM.substring(at);
		after = tree.edit(typed, at, at, at + 2);
		assertEquals(tree.pieces.length - 1, after.reused);
		assertEquals(describe(ShaderTree.read(typed)), describe(after));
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
			ShaderTree before = ShaderTree.read(edit[0]);
			ShaderTree after = before.edit(edited, at, at + edit[1].length(),
					at + edit[2].length());
			assertEquals(edited, describe(ShaderTree.read(edited)), describe(after));
			pieces += before.pieces.length;
			assertReadsAsWhole(edit[0]);
			assertReadsAsWhole(edited);
		}
		// The texts are read in more than one piece each.
		assertTrue(pieces > 2 * edits.length);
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
	}

	// The test of re-reading: after any edits the tree is the tree a
	// reading from nothing gives, in every token, node and step.
	@Test
	public void theTreeAfterEditsIsTheTreeReadFromNothing() {
		Random random = new Random(11);
		int reused = 0;
		int pieces = 0;
		List<String> programs = ParserTest.programs();
		for (int round = 0; round < 150; ++round) {
			String text = programs.get(random.nextInt(programs.size()));
			ShaderTree tree = ShaderTree.read(text);
			for (int k = 0; k < 40; ++k) {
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
				ShaderTree fresh = ShaderTree.read(edited);
				assertEquals(text + "\n----\n" + edited, describe(fresh),
						describe(tree));
				reused += tree.reused;
				pieces += tree.pieces.length;
				text = edited;
			}
		}
		// And it is not that nothing is ever taken over.
		assertTrue(reused + " of " + pieces, reused * 3 > pieces);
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
		ShaderTree tree = ShaderTree.read(big);
		// The ninth piece has the ninth and all that is left as written.
		assertEquals(9, tree.pieces.length);
		assertTrue(tree.pieces[7].needs <= Preprocessor.BUDGET &&
				tree.pieces[8].needs > Preprocessor.BUDGET);
		assertReadsAsWhole(big);
		int at = macros.length() + 1;
		// With less used before it, the tenth is expanded too.
		ShaderTree less = tree.edit(small, at, at + 1, at + 1);
		assertEquals(describe(ShaderTree.read(small)), describe(less));
		assertEquals(10, less.pieces.length);
		assertEquals(7, less.reused);
		// And the ninth, read with enough for the tenth behind it, is
		// not taken over when there is too little for that again.
		ShaderTree more = less.edit(big, at, at + 1, at + 1);
		assertEquals(describe(tree), describe(more));
		assertEquals(7, more.reused);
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

	// Everything a tree holds, with symbols as they are spelled.
	static String describe(ShaderTree tree) {
		StringBuilder sb = new StringBuilder();
		Symbols s = tree.symbols;
		for (Piece p : tree.pieces) {
			sb.append("piece ").append(p.length).append(' ').append(p.reach)
					.append(' ').append(p.first).append(' ').append(p.versionBefore)
					.append(Arrays.toString(p.conditionalsBefore)).append(p.versionAfter)
					.append(Arrays.toString(p.conditionalsAfter)).append(p.errors)
					.append(' ').append(p.missing).append(' ').append(p.cost)
					.append(' ').append(p.needs).append('\n');
			for (int i = 0; i < p.raw.size; ++i) {
				sb.append(p.raw.kind[i]).append(':').append(p.raw.start[i]).append(':')
						.append(p.raw.end[i]).append(':').append(p.raw.flags[i])
						.append(':').append(s.name(p.raw.symbol[i])).append(' ');
			}
			sb.append('\n');
			for (int i = 0; i < p.tokens.size; ++i) {
				int raw = p.tokens.raw[i];
				sb.append(p.tokens.kind[i]).append(':').append(p.spelling(i))
						.append(':').append(raw >= 0 ? String.valueOf(raw)
								: s.name(p.tokens.macro[-1 - raw].name) + "." +
										p.tokens.bodyIndex[-1 - raw])
						.append(':').append(p.tokens.via[i]).append(' ');
			}
			sb.append('\n');
			for (int i = 0; i < p.nodes.size; ++i) {
				sb.append(p.nodes.kind[i]).append(':').append(p.nodes.first[i])
						.append(':').append(p.nodes.end[i]).append(' ');
			}
			sb.append('\n');
			for (int i = 0; i < p.names.size; ++i) {
				sb.append(p.names.step[i]).append(':').append(p.names.a[i])
						.append(':').append(p.names.b[i]).append(' ');
			}
			sb.append('\n').append(Arrays.toString(p.items))
					.append(Arrays.toString(p.doubts))
					.append(Arrays.toString(p.invocations));
			for (Macro m : p.definitions) {
				sb.append(' ').append(s.name(m.name)).append(m.function)
						.append(m.guess).append(m.bodyAt).append('(');
				for (int i = 0; m.isDefined() && i < m.parameters.length; ++i) {
					sb.append(s.name(m.parameters[i])).append(',');
				}
				for (int i = 0; m.isDefined() && i < m.body.length; ++i) {
					sb.append(' ').append(s.name(m.body[i])).append(m.kinds[i]);
				}
			}
			sb.append('\n');
		}
		return sb.append(tree.openConditionals).toString();
	}
}
