package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.ToLibrary.Problem;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;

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
		assertTrue(cut.replace(document, cut.start(), LINE) > -1);
		return document.text().toString();
	}

	private static void needs(List<String> names, String text) {
		ToLibrary cut = cut(text);
		assertEquals(cut.toString(), Problem.NEEDS, cut.problem());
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

		needs(List.of("time"), HEAD + String.format(glow,
				"p.x * time"));
		needs(List.of("soft()", "SIZE"), HEAD +
				"const float SIZE = 2.0;\nfloat soft(float x) { return x; }\n" +
				String.format(glow, "soft(p.x) * SIZE"));
		needs(List.of("HALF()"), "#define HALF(x) ((x) * 0.5)\n" +
				HEAD + String.format(glow, "HALF(p.x)"));
		needs(List.of("Ray"), HEAD + "struct Ray { vec2 at; };\n" +
				String.format(glow, "Ray(p).at.x"));
		// Of an included file.
		needs(List.of("hash21()"), "#include <noise/noise.glsl>\n" +
				HEAD + String.format(glow, "hash21(p)"));
		// Declared above, defined below.
		needs(List.of("late()"), HEAD + "float late(float x);\n" +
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
		needs(List.of("glow()"), HEAD + other +
				"|float glow(vec2 p) { return glow(p.x); }|\n" + MAIN);
	}

	// Its text is in the piece, what it names in main() is not.
	@Test
	public void aMacroThatReadsALocalOfMainNeedsIt() {
		needs(List.of("d"), HEAD + "|float glow(vec2 p) { return p.x; }\n" +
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

	// All at once, each once, what a helper needs too.
	@Test
	public void allNeedsAreNamedAtOnce() {
		String more = "uniform float mouse;\nconst float K = 1.0;\n" +
				"struct R { float a; };\nfloat h() { return time * K; }\n";

		needs(List.of("R", "h()", "mouse", "time", "K"), HEAD + more +
				"|R b(R r) { return R(h()); }\n" +
				"float glow(vec2 p) { return mouse + h(); }|\n" + MAIN);
	}

	@Test
	public void aMemberOfAUniformBlockIsNeededAndTheBlockStays() {
		String head = "#version 300 es\nprecision highp float;\n";
		String block = "uniform B { float speed; };\n";
		String glow = "float glow(vec2 p) { return speed; }";

		needs(List.of("speed"), head + block + "|" + glow + "|\n" + MAIN);
		stays(List.of("B"), head + "|" + block + glow + "|\n" + MAIN);
		// A member of a struct is reached by what has it.
		assertEquals(LINE + "\n" + MAIN, left("|struct R { float a; };\n" +
				"float glow(R r) { return r.a; }|\n" + MAIN));
	}

	// What an included file, or who includes this one, may define.
	@Test
	public void aConditionOnAMacroFromElsewhereIsNeeded() {
		String glow = "|float glow(vec2 p) {\n#if QUALITY > 1\n\treturn p.x;\n" +
				"#else\n\treturn p.y;\n#endif\n}|\n";

		needs(List.of("QUALITY"), "#include \"c.glsl\"\n" + glow + MAIN);
		needs(List.of("QUALITY"), glow);
		assertEquals(LINE + "\n" + MAIN, left(glow + MAIN));
		assertEquals(LINE + "\n", left(glow.replace("QUALITY > 1",
				"defined(GL_ES) && __VERSION__ > 100")));
		assertEquals(LINE + "\n", left("|#define QUALITY 2\n" +
				glow.substring(1)));
	}

	@Test
	public void whatAMacroNamesFromElsewhereIsNeeded() {
		needs(List.of("hash()"), "#include \"c.glsl\"\n" +
				"|#define S(x) hash(x.y)\nfloat glow(vec2 p) { return S(p); }|\n" +
				MAIN);
	}

	// The driver says what is missing where the library is read.
	@Test
	public void anExtensionAboveIsLeftToTheDriver() {
		for (String name : new String[]{"GL_OES_standard_derivatives",
				"GL_OES_EGL_image_external_essl3", "GL_ANY_other"}) {
			String line = "#extension " + name + " : enable\n";
			assertEquals(line + LINE + "\n" + MAIN, left(line +
					"|float glow(vec2 p) { return dFdx(p.x); }|\n" + MAIN));
		}
	}

	// Read by itself in the version its file has.
	@Test
	public void wordsOfEs3Go() {
		String glow = "int glow(int x) { switch (x) { case 0: return 1; " +
				"default: return 2; } }";
		for (String above : new String[]{"", "// c\n"}) {
			String head = above + "#version 300 es\n";
			assertEquals(head + LINE + "\n" + MAIN,
					left(head + "|" + glow + "|\n" + MAIN));
		}
	}

	@Test
	public void aFunctionWithAnErrorStays() {
		String text = "float x = ;\n|float glow(vec2 p) { return p.x%s; }|\n" +
				MAIN;

		assertEquals(Problem.UNREAD, cut(String.format(text, " + "))
				.problem());
		assertEquals("float x = ;\n" + LINE + "\n" + MAIN,
				left(String.format(text, "")));
	}

	@Test
	public void theLineGoesOnlyWhereTheCodeStands() {
		String glow = "float glow(vec2 p) { return p.x; }";
		ToLibrary cut = cut(HEAD + "|" + glow + "|\n");
		Document document = new Document(Text.of("// typed\n" + glow + "\n"));

		assertEquals(-1, cut.replace(document, 0, LINE));
		assertEquals(9, cut.replace(document, 9, LINE));
		assertEquals("// typed\n" + LINE + "\n", document.text().toString());
	}

	@Test
	public void onlyAShaderOfOneFileShowsTheLibrary() {
		String glow = "|float glow(vec2 p) { return p.x; }|\n";

		assertEquals(HEAD + "#include \"glow.glsl\"\n" + MAIN,
				cut(HEAD + glow + MAIN).main("glow"));
		assertNull(cut(HEAD + glow).main("glow"));
		assertNull(cut("#include \"a.glsl\"\n" + glow + MAIN).main("glow"));
		assertNull(cut("#pragma se input \"a.png\"\n" +
				"uniform sampler2D a;\n" + glow + MAIN).main("glow"));
	}

	@Test
	public void noTwoNamesShareAGuard() {
		ToLibrary cut = cut("|float a() { return 1.0; }|");

		assertNotEquals(cut.file("свет"), cut.file("шум"));
		assertNotEquals(cut.file("my glow"), cut.file("my-glow"));
		assertFalse(cut.file("my  glow").contains("__"));
	}

	private static ToLibrary file(String text) {
		int from = text.indexOf('|');
		return ToLibrary.file(text.replace("|", ""), from,
				text.indexOf('|', from + 1) - 1, false);
	}

	// What is left of text, whose piece between the two "|" went to a file.
	private static String without(String piece, String text) {
		ToLibrary cut = file(text);
		assertEquals(cut.toString(), Problem.NONE, cut.problem());
		assertEquals(piece, cut.code());
		Document document = new Document(Text.of(text.replace("|", "")));
		assertTrue(cut.replace(document, cut.start(), LINE) > -1);
		return document.text().toString();
	}

	private static void staysInFile(List<String> names, String text) {
		ToLibrary cut = file(text);
		assertEquals(cut.toString(), Problem.STAYS, cut.problem());
		assertEquals(names, cut.names());
	}

	// It is read in the very place, so nothing has to go along.
	@Test
	public void aFileMayNeedWhatStaysBehind() {
		String glow = "// Light.\nRay glow(Ray r) { LOOP r.a += time; return r; }";
		String head = HEAD + "struct Ray { float a; };\n" +
				"#define LOOP for (int i = 0; i < 4; ++i)\n\n";

		assertEquals(head + LINE + "\n" + MAIN, without(glow,
				head + glow.replace("LOOP", "LO|OP").replace("time", "ti|me") +
						"\n" + MAIN));
		assertEquals(Problem.NEEDS, cut(head + "|" + glow + "|\n" + MAIN)
				.problem());
	}

	@Test
	public void uniformsInputsControlsAndIncludesGoToAFile() {
		String all = "#include <a/a.glsl>\n" +
				"#pragma se input \"a.png\" filter=linear\n" +
				"uniform sampler2D a;\n" +
				"// How much.\n#pragma se control min=0 max=3\n" +
				"const float A = 1.0;\nvarying vec2 uv, st;\n" +
				"float glow(vec2 p) { float d = p.x; return d * A; }";

		assertEquals(LINE + "\n" + MAIN, without(all, "|" + all + "|\n" +
				MAIN));
		ToLibrary cut = file("|" + all + "|\n" + MAIN);
		assertEquals(List.of("#include <a/a.glsl>", "a", "A", "uv", "st",
				"glow()"), cut.functions());
		assertEquals("glow", cut.name());
	}

	// It says what the declaration below it is.
	@Test
	public void aLineAboveADeclarationGoesWithIt() {
		String control = "// How much.\n#pragma se control min=0 max=3\n\n" +
				"// Of it.\nconst float A = 1.0;\n" +
				"float glow(vec2 p) { return A; }";

		assertEquals("\n" + LINE + "\n" + MAIN, without(control, "\n" +
				control.replace("float A", "float |A").replace("return", "|return") +
				"\n" + MAIN));
		staysInFile(List.of("color"), "#pragma se output format=rgba16f\nout vec4 |color;\n" +
						"float glow() {| return 1.0; }\n");
		// That of a pass is no declaration's, wherever it stands.
		assertEquals("#pragma se output format=rgba16f\n" + LINE + "\n" + MAIN,
				without("float glow() { return 1.0; }", "#pragma se output " +
						"format=rgba16f\nfloat glow() {| return 1.0;| }\n" +
						MAIN));
		// A pass's own line says nothing of what is below it.
		assertEquals("#pragma se pass fps=30\n" + LINE + "\n" + MAIN,
				without("float glow() { return 1.0; }", "#pragma se pass " +
						"fps=30\n|float glow() { return 1.0; }|\n" + MAIN));
	}

	@Test
	public void whatOnlyAShaderMayHoldStaysInIt() {
		String glow = "float glow(vec2 p) { return p.x; }\n";

		staysInFile(List.of("main()"), HEAD + "|" + glow + MAIN + "|");
		staysInFile(List.of("#version 300 es",
				"#extension GL_OES_standard_derivatives : enable"),
				"#version |300 es\n" +
						"#extension GL_OES_standard_derivatives : enable\n" +
						glow + "|" + MAIN);
		for (String line : List.of("#pragma se pass size=1/2",
				"#pragma se sound \"a.frag\"", "#pragma se loop 2 \"a.frag\"")) {
			staysInFile(List.of(line), "|" + line + "\n" + glow + "|" + MAIN);
		}
		assertEquals(Problem.UNREAD, file("#ifdef GL_ES\n|" + glow +
				"#endif\n" + glow + "|" + MAIN).problem());
	}

	@Test
	public void aBlockOfUniformsGoesWhole() {
		String head = "#version 300 es\nprecision highp float;\n";
		String block = "layout(std140) uniform B {\n\tfloat speed;\n\tfloat b;\n};";
		String glow = "\nfloat glow() { return speed; }";

		assertEquals(head + LINE + "\n" + MAIN, without(block + glow,
				head + block.replace("float b", "float |b") +
						glow.replace("return", "|return") + "\n" + MAIN));
	}

	@Test
	public void aStructAloneGoesToAFile() {
		ToLibrary cut = file(HEAD + "struct |Ray { vec2| at; };\n" + MAIN);

		assertEquals("struct Ray { vec2 at; };", cut.code());
		assertEquals(List.of("Ray"), cut.functions());
		assertEquals("Ray", cut.name());
	}

	// Every cut, also within a line, a comment or a macro over more lines.
	@Test
	public void theTextIsTheSameWhereverTheSelectionIsCut() {
		String text = "precision highp float;\n/* One\n\n   two. */\n" +
				"#define HALF(x) \\\n\t((x) * \\\n\t0.5) // half\n" +
				"const int A = 1; float soft(float x) { return x; } // s\n\n" +
				"// Light,\n// much.\n#pragma se control min=0 max=3\n" +
				"const float SIZE = 2.0;\n#ifdef GL_ES\n#define B 1\n#endif\n" +
				"float glow(vec2 p) {\n\treturn HALF(p.x); /* a\n b */ }" +
				" /* c\n d */ const int C = 2;\n" +
				"void main() {\n\tgl_FragColor = vec4(glow(vec2(1.0)));\n}";
		int moved = 0;
		for (int from = 0; from < text.length(); ++from) {
			for (int to = from + 1; to <= text.length(); ++to) {
				ToLibrary cut = ToLibrary.file(text, from, to, false);
				if (cut.problem() != Problem.NONE) {
					continue;
				}
				++moved;
				Document document = new Document(Text.of(text));
				cut.replace(document, cut.start(), LINE);
				String where = from + " to " + to;
				String left = document.text().toString();
				assertTrue(where, ("\n" + left + "\n").contains(
						"\n" + LINE + "\n"));
				assertEquals(where, text.replaceAll("\\n", ""), left
						.replace(LINE, cut.code()).replaceAll("\\n", ""));
				PreprocessorScan piece = PreprocessorScan.scan(
						List.of(cut.code().split("\n", -1)), null);
				assertEquals(where, List.of(), piece.diagnostics());
				assertFalse(where, piece.openComments().get(
						piece.openComments().size() - 1));
				assertFalse(where, cut.code().endsWith("\\"));
			}
		}
		assertTrue(moved > 1000);
	}

	@Test
	public void aTextTooLargeToReadSaysSo() {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 20000; ++i) {
			text.append("float f").append(i).append("(float x) { return x; }\n");
		}
		assertEquals(Problem.LARGE, ToLibrary.file(text.toString(), 0, 30,
				false).problem());
	}

	// It makes the file's #if a guard, in which an input may stand.
	@Test
	public void theGuardOfAFileStays() {
		String glow = "float glow() { return 1.0; }";
		String head = "// Light.\n#ifndef LIGHT\n";

		staysInFile(List.of("#define LIGHT"), head + "#def|ine LIGHT\n" +
				glow + "|\n#define B 1\n#endif\n");
		assertEquals(head + "#define LIGHT\n" + LINE + "\n#endif\n",
				without("#define B 1\n" + glow, head + "#define LIGHT\n" +
						"|#define B 1\n" + glow + "|\n#endif\n"));
		// None of the whole file.
		assertEquals(head + LINE + "\n#endif\n#define C 1\n",
				without("#define LIGHT\n" + glow, head + "|#define LIGHT\n" +
						glow + "|\n#endif\n#define C 1\n"));
	}
}
