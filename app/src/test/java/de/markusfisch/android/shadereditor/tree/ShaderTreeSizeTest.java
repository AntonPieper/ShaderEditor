package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// A text of more than ShaderTree.LARGEST raw tokens gets the tree of
// no text, which only says that main may be defined.
public class ShaderTreeSizeTest {
	private static final String HEAD = "struct S { float a; };\nvoid main() {}\n";

	@Test
	public void aTextOfTheLargestCountHasItsTree() {
		ShaderTree tree = ShaderTree.read(text(ShaderTree.LARGEST));
		assertEquals(ShaderTree.LARGEST, rawTokens(tree));
		assertTrue(tree.typeNames().contains("S"));
		assertEquals(1, tree.meanings(HEAD.indexOf('S')).size());
	}

	@Test
	public void aTextOfOneTokenMoreHasNone() {
		String text = text(ShaderTree.LARGEST + 1);
		ShaderTree tree = ShaderTree.read(text);
		assertTrue(tree.typeNames().isEmpty());
		assertTrue(tree.meanings(HEAD.indexOf('S')).isEmpty());
		assertTrue(tree.references("S").isEmpty());
		assertNull(tree.valueBefore(text.length()));
		assertNull(tree.firstError());
		assertTrue(ShaderTree.read("#if 0\n" + text).offLines().isEmpty());
	}

	// The compiler says whether it runs.
	@Test
	public void aTextTooLargeMayDefineMain() {
		String under = lines("float x;\n", ShaderTree.LARGEST / 3);
		assertFalse(ShaderTree.read(under).definesMain());
		assertTrue(ShaderTree.read(under + "float x;\n").definesMain());
	}

	// A run of directives is one piece, which is not read to its end.
	@Test
	public void aRunOfDirectivesCountsToo() {
		String under = lines("#define A float\n", ShaderTree.LARGEST / 4);
		assertTrue(ShaderTree.read(under).oneWordMacros().containsKey("A"));
		assertTrue(ShaderTree.read(under + "#define B float\n")
				.oneWordMacros().isEmpty());
	}

	// And the preprocessor stops in it, past the raw tokens it may read.
	@Test
	public void thePreprocessorStopsPastTheRawTokensItMayRead() {
		Symbols symbols = new Symbols();
		RawTokens raw = new RawTokens();
		Preprocessor preprocessor = new Preprocessor(new Lexer(lines(
				"#define A float\n", 100), 0, symbols, raw), raw,
				new CompiledTokens(), new Environment(), symbols);
		preprocessor.mostRaw = 10;
		assertTrue(preprocessor.run());
		assertTrue(raw.size + " raw tokens", raw.size <= 16);
	}

	// Where it grows, also what an edit takes over counts; and the next
	// edit under the count reads the tree again.
	@Test
	public void aTreeIsLostOverTheLargestAndBackUnderIt() {
		String text = text(ShaderTree.LARGEST);
		ShaderTree tree = ShaderTree.read(text);
		for (String grown : new String[]{text + ";", ";" + text,
				text.replace("void main", "; void main")}) {
			ShaderTree over = tree.edit(grown);
			assertTrue(grown.substring(0, 40), over.typeNames().isEmpty());
			assertTrue(over.edit(text).typeNames().contains("S"));
		}
		// Grown to the largest count, the rest taken over, it keeps it.
		String less = text(ShaderTree.LARGEST - 1);
		assertTrue(ShaderTree.read(less).edit(";" + less).typeNames()
				.contains("S"));
		// An edit told its range, which is in the text and not in the
		// tree of no text.
		ShaderTree back = tree.edit(text + ";").edit(text, text.length(),
				text.length() + 1, text.length());
		assertTrue(back.typeNames().contains("S"));
		assertEquals(0, back.reused);
	}

	// Without keeping a token, as Uses asks of files it has no tree of.
	@Test
	public void aTextIsFoundTooLargeAsReadFindsIt() {
		int third = ShaderTree.LARGEST / 3;
		String[] texts = {text(ShaderTree.LARGEST),
				text(ShaderTree.LARGEST + 1),
				lines("#define A float\n", ShaderTree.LARGEST / 4),
				lines("#define A float\n", ShaderTree.LARGEST / 4 + 1),
				// Comments are no tokens, and a joined name is one.
				lines("fl\\\noat x; /* a\nb */ // c\n", third),
				lines("fl\\\noat x; /* a\nb */ // c\n", third + 1)};
		for (int i = 0; i < texts.length; ++i) {
			boolean large = i % 2 == 1;
			assertEquals("text " + i, large, ShaderTree.read(texts[i]).large());
			assertEquals("text " + i, large, ShaderTree.large(texts[i]));
		}
	}

	// HEAD, and then lines to count raw tokens.
	private static String text(int count) {
		StringBuilder text = new StringBuilder(HEAD);
		int n = 14;
		for (; count - n >= 3; n += 3) {
			text.append("float x;\n");
		}
		for (; n < count; ++n) {
			text.append(";\n");
		}
		return text.toString();
	}

	private static String lines(String line, int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; ++i) {
			text.append(line);
		}
		return text.toString();
	}

	private static int rawTokens(ShaderTree tree) {
		int count = 0;
		for (Piece piece : tree.pieces) {
			count += piece.raw.size;
		}
		return count;
	}
}
