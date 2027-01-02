package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class OpenBraceTest {
	private static final String BEFORE = "struct S {\n\tfloat a;\n};\n" +
			"float f() {\n\treturn 1.0;\n}\n";
	private static final String AFTER = "void main() {\n\tint i = 0;\n}\n";

	@Test
	public void theBlockThatStaysOpenIsNamedAndNotItsFunction() {
		assertEquals("for (;;) {", open("void g() {\n\tfor (;;) {\n" +
				"\t\tint a;\n\t|int b;\n}\n"));
		assertEquals("if (b) {", open("void g() {\n\tfor (;;) {\n" +
				"\t\tif (b) {\n\t\t\tint a;\n\t|}\n}\n"));
		assertEquals("if (b) {", open("void g() {\n\tif (b) {\n\t\tint a;\n" +
				"\t|else {\n\t\tint c;\n\t}\n}\n"));
		assertEquals("for (;;) {", open("void g() {\n\tfor (;;) {\n" +
				"\t\tif (b) { int a; }\n\t\tif (c) {\n\t\t\tint a;\n\t\t}\n" +
				"|}\n"));
		// On a line of its own.
		assertEquals("{", open("void g()\n{\n\tif (b)\n\t{\n\t\tint a;\n" +
				"\t|int c;\n}\n"));
	}

	// A head over several lines is indented as its first.
	@Test
	public void whatGoesOnInParenthesesIsOfItsFirstLine() {
		assertEquals("b) {", open("void g(int a,\n\t\tint b) {\n" +
				"\tif (a &&\n\t\t\tb) {\n\t\tint a;\n\t|int b;\n}\n"));
	}

	@Test
	public void aFunctionWhoseBlocksAreAllClosedIsTheOpenOne() {
		assertEquals("void g() {", open("void g() {\n\tif (b) {\n" +
				"\t\tint a;\n\t}\n|"));
		String text = BEFORE + "void main() {\n\tint a;";
		int[] at = ShaderTree.read(text).openBrace();
		assertEquals(text.length(), at[1]);
	}

	@Test
	public void whereTheLinesDoNotTellNothingIsSaid() {
		// Not indented, indented otherwise, or with tabs here and spaces
		// there.
		assertEquals("none", open("void g() {\nfor (;;) {\nint a;\n}\n"));
		assertEquals("none", open("void g() {\n\tfor (;;) {\n" +
				"\t\tint a;\n\t\t}\n"));
		assertEquals("none", open("void g() {\n\tfor (;;) {\n" +
				"        int a;\n}\n"));
		// An empty block, two in a line, two that are open, one too many.
		assertEquals("none", open("void g() {\n\tfor (;;) {\n\tint a;\n}\n"));
		assertEquals("none", open("void g() {\n\tif (a) { if (b) {\n" +
				"\t\tint a;\n\t}\n}\n"));
		assertEquals("none", open("void g() {\n\tif (a) {\n\t\tif (b) {\n" +
				"\t\t\tint a;\n}\n"));
		assertEquals("none", open("void g() {\n\tint a;\n}\n"));
		assertEquals("none", open("void g() {\n\tint a;\n}\n}\n"));
	}

	@Test
	public void whatADriverOrAMacroDecidesIsInDoubt() {
		assertEquals("none", open("#define BEGIN {\nvoid g() BEGIN\n" +
				"\tfor (;;) {\n\t\tint a;\n\tint b;\n}\n"));
		assertEquals("none", open("void g() {\n#ifdef GL_X\n" +
				"\tfor (;;) {\n#endif\n\t\tint a;\n\tint b;\n}\n"));
		// An arm that is off is not compiled.
		assertEquals("for (;;) {", open("void g() {\n#if 0\n{{{\n#endif\n" +
				"\tfor (;;) {\n\t\tint a;\n\t|int b;\n}\n"));
	}

	// The line of the '{'; "|" in the function is where its '}' belongs.
	private static String open(String function) {
		int close = function.indexOf('|');
		String text = BEFORE + function.replace("|", "") + AFTER;
		int[] at = ShaderTree.read(text).openBrace();
		if (close < 0 && at != null) {
			return text.substring(at[0]) + "|" + text.substring(at[1]);
		}
		if (at == null) {
			return "none";
		}
		int line = text.lastIndexOf('\n', at[0]) + 1;
		int expected = BEFORE.length() + close;
		while (Character.isWhitespace(text.charAt(expected))) {
			++expected;
		}
		assertEquals(expected, at[1]);
		return text.substring(line, text.indexOf('\n', line)).trim();
	}
}
