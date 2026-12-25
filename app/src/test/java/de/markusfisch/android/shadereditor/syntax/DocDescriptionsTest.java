package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.tree.ShaderTree;

// Which doc comments of a file describe the file: those that stand free.
public class DocDescriptionsTest {
	private static final String MAIN = "void main() {}\n";

	@Test
	public void anEmptyLineBelowMakesItFree() {
		free("/// a\n\nuniform float x;\n", "/// a");
		free("/** a\n * b\n */\r\n\r\nuniform float x;\n",
				"/** a\n * b\n */");
		free("/// a", "/// a");
		free("//! a\n \t\n" + MAIN, "//! a");
		free("/*! a */\n\n", "/*! a */");
		free("uniform float y;\n\n/// a\n\nuniform float x;\n", "/// a");
		free("/// a\n// plain\n\nuniform float x;\n", "/// a");
	}

	@Test
	public void directlyAboveWhatDeclaresNoNameItIsFree() {
		free("/// a\n#ifdef X\nuniform float x;\n#endif\n", "/// a");
		free("/// a\n#version 300 es\n" + MAIN, "/// a");
		free("/// a\n#pragma se pass scale=0.5\n" + MAIN, "/// a");
		free("/// a\n#include \"b.glsl\"\n" + MAIN, "/// a");
		free("/// a\nprecision mediump float;\n" + MAIN, "/// a");
		free("/// a\n#ifdef GL_ES\nprecision mediump float;\n#endif\n",
				"/// a");
	}

	@Test
	public void directlyAboveADeclarationItBelongsToIt() {
		belongs("/// a\nuniform float x;\n");
		belongs("/// a\nconst float x = 1.0;\n");
		belongs("/// a\nfloat f() { return 1.0; }\n");
		belongs("/// a\nstruct S { float x; };\n");
		belongs("/// a\n#define X 1.0\n");
		belongs("/** a */\n\t# define X(y) y\n");
		belongs("/// a\n// why\nuniform float x;\n");
		belongs("/// a\nlayout(location = 0) out vec4 color;\n");
		belongs("/// a\nuniform Block { vec4 v; };\n");
		belongs("/** a */ uniform float x;\n");
		belongs("/// a\n#ifdef X\nuniform float y;\n#endif\n\n" +
				"/// b\nuniform float x;\n", "/// a");
	}

	@Test
	public void behindCodeItBelongsToThat() {
		belongs("uniform float x; /// a\n\n" + MAIN);
		belongs("uniform float x; /** a\n b */\n\n" + MAIN);
		belongs("#define X 1.0 /// a\n\n");
		belongs("float y; //! a\n");
	}

	@Test
	public void pragmaControlAndInputAreSkipped() {
		belongs("/// a\n#pragma se control slider 0 1\nuniform float x;\n");
		belongs("/// a\n#pragma se input \"a.png\" // b\n" +
				"# pragma se control toggle\nuniform sampler2D x;\n");
		// No declaration follows, or an empty line decides.
		free("/// a\n#pragma se input \"a.png\"\n\nuniform float x;\n",
				"/// a");
		free("/// a\n\n#pragma se control slider\nuniform float x;\n",
				"/// a");
		free("/// a\n#pragma se control slider\n#ifdef X\n#endif\n", "/// a");
		free("/// a\n#pragma se control slider\n", "/// a");
	}

	@Test
	public void insideAFunctionOrStructItIsNeverFree() {
		belongs("void main() {\n\t/// a\n\n\tfloat x;\n}\n");
		belongs("struct S {\n\t/// a\n\n\tfloat x;\n};\n");
		belongs("void f(float a,\n\t\t/// a\n\n\t\tfloat b) {}\n");
		// Braces in a directive or comment open nothing, and of two arms
		// only one opens.
		free("#define OPEN {\n// {\n\n/// a\n\n" + MAIN, "/// a");
		free("#ifdef X\nvoid f() {\n#else\nvoid g() {\n#endif\n}\n\n" +
				"/// a\n\n", "/// a");
	}

	@Test
	public void switchedOffItIsNotRead() {
		free("#if 0\n/// a\n\n#endif\n" + MAIN);
		free("#if 0\n/// a\n#endif\n\n/// b\n\n" + MAIN, "/// b");
		free("#if 0\n#else\n/// a\n\n#endif\n", "/// a");
	}

	// While one types "/**" above the code, all of it is one comment.
	@Test
	public void aBlockWithoutAnEndIsNoDescription() {
		free("/** a\n\nuniform float x;\n" + MAIN);
		free("/*! a");
		free("/**/ x\n/** a *");
	}

	@Test
	public void onlyDocCommentsWithWordsCount() {
		free("// a\n\n/* b */\n\n//// c\n\n/*** d */\n\n");
		free("///\n\n/** */\n\n/**/\n\n");
		// A licence is one all the same: the rule is the marks.
		free("/** Copyright 2026 */\n\n" + MAIN, "/** Copyright 2026 */");
	}

	@Test
	public void eachIsItsOwnAndSlashLinesAreOne() {
		free("/// a\n///\n/// b\n\n/** c */\n/// d\n\n" + MAIN,
				"/// a\n///\n/// b", "/** c */", "/// d");
		free("\t/// a\r\n\t/// b\r\n\r\n", "/// a\r\n\t/// b");
		free("/// a \\\n b\n\n", "/// a \\\n b");
		free("#include \"//x\"\n/// a\n\n", "/// a");
	}

	// Whatever is put together: a comment is free or a declaration's, never
	// both.
	@Test
	public void noCommentIsBoth() {
		String[] pieces = {"", "uniform float u#;", "const float c# = 1.0;",
				"float f#() { return 1.0; }", "struct S# { float x; };",
				"#define M# 1", "#pragma se control slider",
				"#ifdef X", "#endif", "precision mediump float;",
				"// plain", "/* plain */", "uniform float u#; /// W#",
				"/// W#", "/** W# */", "/// W#\n/// more"};
		Random random = new Random(1);
		for (int round = 0; round < 3000; ++round) {
			StringBuilder sb = new StringBuilder();
			int open = 0;
			for (int i = 0, n = random.nextInt(10); i < n; ++i) {
				String piece = pieces[random.nextInt(pieces.length)];
				if (piece.equals("#endif") && open-- <= 0) {
					continue;
				}
				open += piece.startsWith("#ifdef") ? 1 : 0;
				sb.append(piece.replace("W#", "W" + i + "w")
						.replaceAll("#(?![a-z])", "" + i)).append('\n');
			}
			while (open-- > 0) {
				sb.append("#endif\n");
			}
			String text = sb.toString();
			List<String> free = descriptions(text);
			for (Knowledge.Symbol symbol : GlslKnowledge.of(text).symbols()) {
				String documentation = symbol.documentation();
				for (String comment : free) {
					String word = comment.replaceAll("(?s).*?(W\\d+w).*", "$1");
					if (documentation != null && documentation.contains(word)) {
						throw new AssertionError(word + " is both in\n" + text);
					}
				}
			}
		}
	}

	// Look up, too, goes over the pragma lines.
	@Test
	public void lookUpSkipsPragmaControlAndInput() {
		assertEquals("a", documentation("/// a\n#pragma se control slider\n" +
				"uniform float x;\n"));
		assertEquals("a b", documentation("// a\n// b\n" +
				"#pragma se input \"a.png\" // c\nuniform float x;\n"));
		assertEquals(null, documentation("/// a\n\n" +
				"#pragma se control slider\nuniform float x;\n"));
		assertEquals(null, documentation("/// a\n#pragma se control slider" +
				"\n\nuniform float x;\n"));
		assertEquals(null, documentation("/// a\n#pragma se pass scale=1\n" +
				"uniform float x;\n"));
	}

	// What stands above the "#pragma se" line may describe the file.
	@Test
	public void behindTheDeclarationWinsOverAPragmaLine() {
		assertEquals("b", documentation("// a\n#pragma se control slider\n" +
				"uniform float x; // b\n"));
		assertEquals("a", documentation("#pragma se control slider\n" +
				"// a\nuniform float x; // b\n"));
	}

	private static String documentation(String text) {
		return GlslKnowledge.of(text).symbols().get(0).documentation();
	}

	private static List<String> descriptions(String text) {
		List<String> found = new ArrayList<>();
		for (int[] range : GlslKnowledge.descriptions(ShaderTree.read(text),
				text)) {
			found.add(text.substring(range[0], range[1]));
		}
		return found;
	}

	private static void free(String text, String... comments) {
		assertEquals(text, List.of(comments), descriptions(text));
	}

	// Only those listed are free.
	private static void belongs(String text, String... free) {
		free(text, free);
	}
}
