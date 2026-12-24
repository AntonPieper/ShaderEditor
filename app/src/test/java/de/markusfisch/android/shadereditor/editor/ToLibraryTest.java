package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.ToLibrary.Problem;

public class ToLibraryTest {
	private static final String LINE = "#include <glow/glow.glsl>";
	private static final String HEAD = "precision highp float;\n" +
			"uniform vec2 resolution;\nuniform float time;\n\n";
	private static final String MAIN = "\nvoid main() {\n" +
			"\tgl_FragColor = vec4(glow(gl_FragCoord.xy / resolution));\n}\n";

	// What the selection between the two "|" of text is.
	private static ToLibrary cut(String text) {
		int from = text.indexOf('|');
		return ToLibrary.of(text.replace("|", ""), from,
				text.indexOf('|', from + 1) - 1);
	}

	private static String left(String text) {
		ToLibrary cut = cut(text);
		assertEquals(cut.toString(), Problem.NONE, cut.problem());
		Document document = new Document(Text.of(text.replace("|", "")));
		assertTrue(cut.replace(document, LINE));
		return document.text().toString();
	}

	private static void needs(String by, List<String> names, String text) {
		ToLibrary cut = cut(text);
		assertEquals(Problem.NEEDS, cut.problem());
		assertEquals(by, cut.by());
		assertEquals(names, cut.names());
	}

	private static void stays(List<String> names, String text) {
		ToLibrary cut = cut(text);
		assertEquals(cut.toString(), Problem.STAYS, cut.problem());
		assertEquals(names, cut.names());
	}

	@Test
	public void theLineStandsWhereTheFunctionsStood() {
		String glow = "float glow(vec2 p) {\n\treturn length(p);\n}\n" +
				"vec3 warm(float x) {\n\treturn vec3(x);\n}";
		String text = HEAD + "|" + glow + "|\n" + MAIN;

		assertEquals(HEAD + LINE + "\n" + MAIN, left(text));
		ToLibrary cut = cut(text);
		assertEquals(List.of("glow()", "warm()"), cut.functions());
		assertEquals("#ifndef LIB_GLOW_GLSL\n#define LIB_GLOW_GLSL\n\n" +
				glow + "\n\n#endif\n", cut.file("glow"));
	}

	@Test
	public void aSelectionCutInAFunctionTakesItWholeWithItsComments() {
		assertEquals(HEAD + "// Of nothing below.\n\n" + LINE + "\n" + MAIN,
				left(HEAD + "// Of nothing below.\n\n/* Light.\n\n   Soft. */\n" +
						"float glow(vec2 p) {\n\tfloat d| = length(p);\n" +
						"\treturn d;\n}\nfloat two() { ret|urn 2.0; } // two\n" +
						MAIN));
	}

	@Test
	public void aFunctionInTheMiddleOfALineLeavesTheRest() {
		assertEquals("const int A = 1;\n" + LINE + "\n const int B = 2;\n" +
				MAIN.replace(" / resolution", ""),
				left("const int A = 1;|float glow(vec2 p) { return p.x; }| " +
						"const int B = 2;\n" + MAIN.replace(" / resolution", "")));
	}

	@Test
	public void whatStaysBehindIsNamedWithWhatNeedsIt() {
		String glow = "|float glow(vec2 p) {\n\treturn %s;\n}|\n" + MAIN;

		needs("glow()", List.of("time"), HEAD + String.format(glow,
				"p.x * time"));
		needs("glow()", List.of("soft()", "SIZE"), HEAD +
				"const float SIZE = 2.0;\nfloat soft(float x) { return x; }\n" +
				String.format(glow, "soft(p.x) * SIZE"));
		needs("glow()", List.of("HALF()"), "#define HALF(x) ((x) * 0.5)\n" +
				HEAD + String.format(glow, "HALF(p.x)"));
		needs("glow()", List.of("Ray()"), HEAD + "struct Ray { vec2 at; };\n" +
				String.format(glow, "Ray(p).at.x"));
		// Of an included file.
		needs("glow()", List.of("hash21()"), "#include <noise/noise.glsl>\n" +
				HEAD + String.format(glow, "hash21(p)"));
		// Declared above, defined below.
		needs("glow()", List.of("late()"), HEAD + "float late(float x);\n" +
				String.format(glow, "late(p.x)") +
				"float late(float x) { return x; }\n");
	}

	@Test
	public void whatIsSelectedTooGoesAlong() {
		String all = "#define HALF(x) ((x) * 0.5)\nconst float SIZE = 2.0;\n" +
				"struct Ray { vec2 at; };\nfloat soft(float x) { return x; }\n" +
				"float soft(vec2 x) { return soft(x.x) * SIZE; }\n" +
				"float glow(vec2 p) { return HALF(soft(Ray(p).at)); }";

		assertEquals(HEAD + LINE + "\n" + MAIN, left(HEAD + "|" + all + "|\n" +
				MAIN));
		assertEquals(List.of("soft()", "glow()"),
				cut(HEAD + "|" + all + "|\n" + MAIN).functions());
	}

	@Test
	public void anOverloadThatStaysIsNoNeedUnlessItIsCalled() {
		String other = "float glow(float x) { return x; }\n";

		assertEquals(HEAD + other + LINE + "\n" + MAIN, left(HEAD + other +
				"|float glow(vec2 p) { return length(p); }|\n" + MAIN));
		needs("glow()", List.of("glow()"), HEAD + other +
				"|float glow(vec2 p) { return glow(p.x); }|\n" + MAIN);
	}

	// Its text is in the piece, what it names in main() is not.
	@Test
	public void aMacroThatReadsALocalOfMainNeedsIt() {
		needs("D", List.of("d"), HEAD + "|float glow(vec2 p) { return p.x; }\n" +
				"#define D (d * 2.0)|\nvoid main() {\n\tfloat d = 1.0;\n" +
				"\tgl_FragColor = vec4(glow(vec2(D)));\n}\n");
	}

	@Test
	public void whatOnlyTheShaderHasStays() {
		String glow = "float glow(vec2 p) { return p.x; }";

		stays(List.of("main()"), HEAD + "|" + glow + "\n" + MAIN + "|");
		stays(List.of("resolution", "time"), "|" + HEAD + glow + "|\n" + MAIN);
		stays(List.of("uv"), "|varying vec2 uv;\n" + glow + "|\n" + MAIN);
		stays(List.of("#include <a/a.glsl>"), "const int A = 1;\n|" + glow +
				"\n#include <a/a.glsl>\nfloat b() { return 1.0; }|\n" + MAIN);
		stays(List.of("#pragma se control min=0 max=3"),
				"#pragma se control min=0 max=3\n|const float A = 1.0;\n" + glow +
						"|\n" + MAIN);
	}

	@Test
	public void aConditionalGoesWholeOrNotAtAll() {
		String two = "#ifdef GL_ES\n|float glow(vec2 p) { return p.x; }\n" +
				"#endif\nfloat b() { return 1.0; }|\n" + MAIN;

		assertEquals(Problem.UNREAD, cut(two).problem());
		String inside = "|float glow(vec2 p) {\n#ifdef FAST\n\treturn p.x;\n" +
				"#else\n\treturn p.y;\n#endif\n}|\n" + MAIN;
		assertEquals(LINE + "\n" + MAIN, left(inside));
	}

	@Test
	public void withoutAFunctionThereIsNothingToMove() {
		assertEquals(Problem.NO_FUNCTION, cut("const int |A = 1;\n|" + MAIN)
				.problem());
		assertEquals(Problem.NO_FUNCTION, cut("|  \n|" + MAIN).problem());
		assertEquals(Problem.NO_FUNCTION, cut("||").problem());
	}

	@Test
	public void theCodeIsFoundWhereItStandsNow() {
		ToLibrary cut = cut(HEAD + "|float glow(vec2 p) { return p.x; }|\n");
		Document document = new Document(Text.of(
				"// typed\nfloat glow(vec2 p) { return p.x; }\n"));

		assertTrue(cut.replace(document, LINE));
		assertEquals("// typed\n" + LINE + "\n", document.text().toString());
		assertFalse(cut.replace(document, LINE));
	}

	@Test
	public void noTwoNamesShareAGuard() {
		ToLibrary cut = cut("|float a() { return 1.0; }|");

		assertNotEquals(cut.file("свет"), cut.file("шум"));
		assertNotEquals(cut.file("my glow"), cut.file("my-glow"));
		assertFalse(cut.file("my  glow").contains("__"));
	}
}
