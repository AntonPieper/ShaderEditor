package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;

public class BuiltTreesTest {
	private static final String MAIN = "#version 300 es\n" +
			"precision highp float;\n" +
			"#include \"lib/shapes.glsl\"\n" +
			"uniform vec2 resolution;\n" +
			"out vec4 color;\n" +
			"#define TWICE(v) (v + v)\n" +
			"#ifdef SOFT\n" +
			"float extra = 1.0;\n" +
			"#endif\n" +
			"void main() {\n" +
			"\tfloat d = circle(gl_FragCoord.xy / resolution, radius);\n" +
			"\tcolor = vec4(TWICE(d));\n" +
			"}\n";
	private static final String SHAPES = "const float radius = 0.5;\n" +
			"float circle(vec2 p, float r) {\n" +
			"\treturn length(p) - r;\n" +
			"}\n";

	@Test
	public void aNameMeansItsDeclarationInWhateverFileThatIs() {
		BuiltTrees trees = build(MAIN, SHAPES, null);
		assertEquals("lib/shapes.glsl:1:6-12", at(trees, "main.frag", MAIN, "circle("));
		assertEquals("lib/shapes.glsl:0:12-18", at(trees, "main.frag", MAIN, "radius)"));
		assertEquals("main.frag:3:13-23", at(trees, "main.frag", MAIN, "resolution,"));
		assertEquals("main.frag:10:7-8", at(trees, "main.frag", MAIN, "d));"));
		assertEquals("main.frag:4:9-14", at(trees, "main.frag", MAIN, "color ="));
		// In the included file, as the program that includes it reads it.
		assertEquals("lib/shapes.glsl:1:27-28",
				at(trees, "lib/shapes.glsl", SHAPES, "r;"));
		assertEquals("lib/shapes.glsl:1:18-19",
				at(trees, "lib/shapes.glsl", SHAPES, "p) -"));
		// A declaration is its own.
		assertEquals("lib/shapes.glsl:1:6-12",
				at(trees, "lib/shapes.glsl", SHAPES, "circle("));
	}

	@Test
	public void aMacrosNameMeansItsDefine() {
		BuiltTrees trees = build(MAIN, SHAPES, null);
		assertEquals("main.frag:5:8-13", at(trees, "main.frag", MAIN, "TWICE(d)"));
		assertEquals("main.frag:5:8-13", at(trees, "main.frag", MAIN, "TWICE(v)"));
	}

	@Test
	public void withoutAPlaceItSaysWhy() {
		BuiltTrees trees = build(MAIN, SHAPES, null);
		assertEquals("LANGUAGE", at(trees, "main.frag", MAIN, "gl_FragCoord"));
		assertEquals("LANGUAGE", at(trees, "main.frag", MAIN, "vec4(TWICE"));
		assertEquals("LANGUAGE", at(trees, "lib/shapes.glsl", SHAPES, "length("));
		assertEquals("NO_NAME", at(trees, "main.frag", MAIN, "= circle"));
		assertEquals("NOT_COMPILED", at(trees, "main.frag", MAIN, "extra"));
		assertEquals("NOT_COMPILED", at(trees, "other.glsl", "float a;\n", "a;"));
		assertEquals("NOT_DECLARED", at(build(MAIN.replace("radius)", "radios)"),
				SHAPES, null), "main.frag", MAIN, "radius)"));
		// A condition only the driver decides is no error in the text.
		String undecided = MAIN.replace("out vec4", "#ifdef GL_OES_standard_derivatives\n" +
				"float fine = 1.0;\n#endif\nout vec4").replace("radius)", "radios)");
		assertEquals("NOT_DECLARED", at(build(undecided, SHAPES, null),
				"main.frag", undecided, "radios)"));
		// With an error in the text it may only not have been read.
		String broken = MAIN.replace("float d =", "float d = = (");
		assertEquals("BROKEN", at(build(broken.replace("vec4(TWICE", "vec4(zz + TWICE"),
				SHAPES, null), "main.frag",
				broken.replace("vec4(TWICE", "vec4(zz + TWICE"), "zz +"));
	}

	@Test
	public void aDeclarationAMacroMayWriteMakesNotDeclaredAGuess() {
		String head = "#version 100\nprecision mediump float;\n";
		String tail = "void main() { gl_FragColor = vec4(f); }\n";
		String derivatives = "#ifdef GL_OES_standard_derivatives\n";
		for (String text : new String[]{
				derivatives + "#define DECLARE float f = 1.0;\n#else\n" +
						"#define DECLARE\n#endif\nDECLARE\n",
				derivatives + "#define D(n) float n = 1.0;\n#else\n" +
						"#define D(n)\n#endif\nD(f)\n",
				"#define F float f = 1.0;\n" + derivatives + "F\n#endif\n"}) {
			String main = head + text + tail;
			BuiltTrees.Definition f = definition(build(main, SHAPES, null),
					main, "f);");
			assertEquals(BuiltTrees.Why.NOT_DECLARED, f.why());
			assertTrue(f.guess());
		}
		// Not so where no macro is a guess.
		String main = head + "#define F float g = 1.0;\nF\n" + tail;
		assertFalse(definition(build(main, SHAPES, null), main, "f);").guess());
	}

	@Test
	public void aNameInAMacrosTextMeansWhatItMeansWhereItIsInvoked() {
		String main = "#version 300 es\nprecision highp float;\nout vec4 color;\n" +
				"#define SCALED (x * scale)\nconst float scale = 2.0;\n" +
				"float a(float x) { return SCALED; }\n" +
				"float b() { float x = 1.0; return SCALED; }\n" +
				"void main() { color = vec4(a(1.0) + b()); }\n";
		BuiltTrees trees = build(main, SHAPES, null);
		// One meaning for all uses, and two.
		assertEquals("main.frag:4:12-17", at(trees, "main.frag", main, "scale)"));
		BuiltTrees.Definition x = trees.definition(path("main.frag"), 3, 16);
		assertEquals(List.of(new BuiltTrees.Place(path("main.frag"), 5, 14, 15,
						"float a(float x) { return SCALED; }"),
				new BuiltTrees.Place(path("main.frag"), 6, 18, 19,
						"float b() { float x = 1.0; return SCALED; }")),
				x.places());
		assertNull(x.why());
	}

	@Test
	public void theTreesOfAnEarlierBuildAreReadAgain() {
		BuiltTrees before = build(MAIN, SHAPES, null);
		String edited = MAIN.replace("float d =", "float e = 2.0;\n\tfloat d = e *");
		BuiltTrees trees = build(edited, SHAPES, before);
		assertEquals("main.frag:10:7-8", at(trees, "main.frag", edited, "e *"));
		assertEquals("main.frag:11:7-8", at(trees, "main.frag", edited, "d));"));
		assertEquals("lib/shapes.glsl:1:6-12",
				at(trees, "main.frag", edited, "circle("));
		// A condition only the driver decides makes the answer a guess.
		String guess = MAIN.replace("#ifdef SOFT", "#ifdef GL_SOFT");
		BuiltTrees.Definition extra = build(guess, SHAPES, trees).definition(
				path("main.frag"), 7, 6);
		assertTrue(extra.guess());
	}

	@Test
	public void columnsAreThoseOfTheFileNotOfTheCompiledText() {
		// The compiled text has one space where the editor counts two
		// characters, and a name may go on in the next line.
		String shapes = "/*\uD83D\uDE00\uD83D\uDE00*/uniform float x;\n" +
				"uniform float amo\\\nunt;\n";
		String main = "#version 300 es\nprecision highp float;\nout vec4 color;\n" +
				"#include \"lib/shapes.glsl\"\n" +
				"void main() { color = vec4(/*\uD83D\uDE00*/x + amount); }\n";
		BuiltTrees trees = build(main, shapes, null);
		assertEquals("lib/shapes.glsl:0:22-23", at(trees, "main.frag", main, "x +"));
		assertEquals("lib/shapes.glsl:0:22-23",
				at(trees, "lib/shapes.glsl", shapes, "x;"));
		assertEquals("lib/shapes.glsl:1:14-17", at(trees, "main.frag", main, "amount"));
		assertEquals("lib/shapes.glsl:1:14-17",
				at(trees, "lib/shapes.glsl", shapes, "unt;"));
		// No column before a line is a place in the line before it.
		assertEquals(BuiltTrees.Why.NOT_COMPILED,
				trees.definition(path("main.frag"), 4, -2).why());
	}

	@Test
	public void aNameOfTheLanguageInOneProgramStaysOneInTheAnswer() {
		// Two passes compile the file: sin is the language's in one and
		// a macro in the other.
		MemoryProjectFiles files = new MemoryProjectFiles();
		String head = "#version 300 es\nprecision highp float;\nout vec4 color;\n";
		String tail = "#include \"lib.glsl\"\nvoid main() { color = vec4(wave(1.0)); }\n";
		files.put("main.frag", head + "#pragma se input \"pass.frag\"\n" +
				"uniform sampler2D previous;\nfloat own(float v) { return -v; }\n" +
				"#define sin own\n" + tail);
		files.put("pass.frag", head + tail);
		files.put("lib.glsl", "float wave(float v) { return sin(v); }\n");
		BuiltTrees.Definition sin = BuiltTrees.of(Preparation.prepare(files,
				path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(),
				null).definition(path("lib.glsl"), 0, 29);
		assertEquals(List.of(new BuiltTrees.Place(path("main.frag"), 6, 8, 11,
				"#define sin own")), sin.places());
		assertTrue(sin.orLanguage());
	}

	@Test
	public void aShaderOfTheDatabaseIsAskedInItsLinesAsItsBuildConvertsIt() {
		// The conversion writes a line for the library's texture before
		// its sampler, and makes the author's #pragma a comment. It drops
		// what is not ASCII, and hoists a sampler out of an #if.
		String text = "precision mediump float;\n" +
				"#pragma se clear\n" +
				"uniform sampler2D noise;\n" +
				"float shade(vec2 p) { return texture2D(noise, p).r; }\n" +
				"/* \u00e4 */ float h = 1.0;\n" +
				"#ifdef GL_ES\n\tuniform sampler2D grain;\n#endif\n" +
				"void main() { gl_FragColor = vec4(shade(gl_FragCoord.xy)) *\n" +
				"\t\ttexture2D(grain, vec2(h)); }\n";
		LegacyShaderConverter.Result conversion = LegacyShaderConverter.convert(
				text, name -> name.equals("noise")
						? new LegacyShaderConverter.LibraryTexture(false, 4, 4)
						: null, BuiltinNames.ALL.names());
		MemoryProjectFiles files = new MemoryProjectFiles();
		conversion.files().forEach((path, t) -> files.put(path.toString(), t));
		// Built as a question builds it: no image is read.
		BuiltTrees trees = BuiltTrees.of(Preparation.prepare(
				DatabaseProjectFiles.texts(path -> {
					assertFalse(path.toString(), path.toString().endsWith(".png"));
					return files.read(path);
				}, conversion), LegacyShaderConverter.SHADER,
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), null);
		List<String> lines = SourceText.lines(text);
		assertEquals(List.of(new BuiltTrees.Place(LegacyShaderConverter.SHADER,
						3, 6, 11, lines.get(3))),
				trees.definition(conversion, lines, 8, 34).places());
		assertEquals(List.of(new BuiltTrees.Place(LegacyShaderConverter.SHADER,
						2, 18, 23, lines.get(2))),
				trees.definition(conversion, lines, 3, 39).places());
		// The column is the one of the line as written.
		assertEquals(List.of(new BuiltTrees.Place(LegacyShaderConverter.SHADER,
						4, 14, 15, lines.get(4))),
				trees.definition(conversion, lines, 9, 24).places());
		assertEquals(List.of(new BuiltTrees.Place(LegacyShaderConverter.SHADER,
						6, 19, 24, lines.get(6))),
				trees.definition(conversion, lines, 9, 13).places());
		// Not in a line the conversion changed before the name.
		assertEquals(BuiltTrees.Why.CONVERTED,
				trees.definition(conversion, lines, 1, 11).why());
		assertEquals(BuiltTrees.Why.CONVERTED,
				trees.definition(conversion, lines, 4, 14).why());
	}

	// Uses asks for every place a word is written: two loops' own i are
	// two meanings, a place in an #if that is off is not compiled, a
	// name in an included file means what the program reads there. A
	// place where the tree reads another name, as one that goes on
	// behind a backslash, or another line than the one asked of, cannot
	// be told.
	@Test
	public void eachPlaceOfAWordMeansWhatItsNameMeansThere() {
		String main = """
				#version 300 es
				precision highp float;
				#include "lib/shapes.glsl"
				out vec4 color;
				void main() {
					float s = radius + rad\\
				ius;
					for (int i = 0; i < 2; ++i) { s += float(i); }
					for (int i = 0; i < 3; ++i) { s -= float(i); }
				#if 0
					s = float(i);
				#endif
					color = vec4(s);
				}
				""";
		BuiltTrees trees = build(main, SHAPES, null);
		assertEquals("""
				7:10 main.frag:7:10-11
				7:17 main.frag:7:10-11
				7:26 main.frag:7:10-11
				7:42 main.frag:7:10-11
				8:10 main.frag:8:10-11
				8:17 main.frag:8:10-11
				8:26 main.frag:8:10-11
				8:42 main.frag:8:10-11
				10:11 NOT_COMPILED
				""", uses(trees, "main.frag", main, "i"));
		assertEquals("5:11 lib/shapes.glsl:0:12-18\n",
				uses(trees, "main.frag", main, "radius"));
		assertEquals("0:12 lib/shapes.glsl:0:12-18\n",
				uses(trees, "lib/shapes.glsl", SHAPES, "radius"));
		assertEquals("5:20 NO_NAME\n", uses(trees, "main.frag", main, "rad"));
		// A line the build has otherwise cannot be told.
		assertEquals(BuiltTrees.Why.NO_NAME, BuiltTrees.uses(List.of(trees),
				List.of(new BuiltTrees.Place(path("main.frag"), 5, 11, 17,
						"\tfloat s = radius;")), -1, Set.of()).meanings().get(0)
				.why());
		// A name the old lexer reads as a comment, behind a closer split
		// by a continuation, is told; a word of #extension tells nothing.
		String other = """
				#version 300 es
				#extension GL_OES_standard_derivatives : enable
				precision highp float;
				#include "lib/shapes.glsl"
				out vec4 color;
				void main() { /* split *\\
				/ color = vec4(radius); } // */
				""";
		BuiltTrees split = build(other, SHAPES, null);
		assertEquals("6:15 lib/shapes.glsl:0:12-18\n",
				uses(split, "main.frag", other, "radius"));
		assertEquals("1:11 null\n", uses(split, "main.frag", other,
				"GL_OES_standard_derivatives"));
		// A name of a condition that is not read is not compiled there.
		String elif = "#if 1\n#elif radius\n#endif\nvoid main() {}\n";
		assertEquals("1:6 NOT_COMPILED\n", uses(build(elif, "", null),
				"main.frag", elif, "radius"));
	}

	@Test
	public void aRenameChangesWhatMeansTheSameAndNothingWhereItCannotTell() {
		String main = "#version 300 es\n" +
				"precision mediump float;\n" +
				"out vec4 color;\n" +
				"#define R radius\n" +
				"float shade(float x);\n" +
				"float f() { float radius = 1.0; return R; }\n" +
				"float g() { float radius = 2.0; return R; }\n" +
				"float h() { float radius = 3.0; return radius; }\n" +
				"float r = 1.0;\n" +
				"#ifdef GL_EXT_shader_texture_lod\n" +
				"float s = r;\n" +
				"#endif\n" +
				"#if 0\n" +
				"float t = shade(r);\n" +
				"#endif\n" +
				"void main() { color = vec4(shade(f() + g() + h())); }\n" +
				"float shade(float x) { return x; }\n";
		BuiltTrees trees = build(main, "", null);
		// Two locals of one name are two; a macro's text that means two
		// makes them one rename, with the text.
		assertEquals("7:18 7:39", renamed(trees, "radius", "radius = 3.0",
				"main.frag", main));
		assertEquals("3:10 5:18 6:18", renamed(trees, "radius",
				"radius = 1.0", "main.frag", main));
		// A prototype goes with its function; a call that is not
		// compiled is not changed.
		assertEquals("4:6 15:27 16:6", renamed(trees, "shade",
				"shade(float x);", "main.frag", main));
		// None where a place means it only by a guess, or where the
		// name asked is not compiled: the line says why.
		assertEquals("UNTOLD 10", renamed(trees, "r", "r = 1.0",
				"main.frag", main));
		assertEquals("NOT_COMPILED 13", renamed(trees, "r", "r);",
				"main.frag", main));
		// Across the files of a build.
		assertEquals("10:48 lib/shapes.glsl:0:12", renamed(build(MAIN, SHAPES,
				null), "radius", "radius);", "main.frag", MAIN,
				"lib/shapes.glsl", SHAPES));
		// None for a call that may be the built-in function, nor for a
		// declaration or a use not written as one name.
		String old = "precision mediump float;\n" +
				"float mix(float a) { return a; }\n" +
				"float rad\\\nius = 1.0;\n" +
				"float size = 1.0;\n" +
				"void main() { gl_FragColor = vec4(mix(radius) + si\\\nze); }\n";
		BuiltTrees es1 = build(old, "", null);
		assertEquals("BUILT_IN 5", renamed(es1, "mix", "mix(float a)",
				"main.frag", old));
		assertEquals("UNWRITTEN 2", renamed(es1, "radius", "radius)",
				"main.frag", old));
		assertEquals("UNWRITTEN 5", renamed(es1, "size", "size",
				"main.frag", old));
	}

	// Each a case a review found Rename wrong in, with Mesa.
	@Test
	public void aRenameKeepsValidTextValid() {
		String head = "#version 300 es\nprecision highp float;\nout vec4 color;\n";
		// A use the editor's lexer reads as a comment is changed.
		String split = head + "#include \"lib/shapes.glsl\"\n" +
				"void main() { /* split *\\\n/ color = vec4(radius); } // */\n";
		assertEquals("lib/shapes.glsl:0:12 5:15", renamed(build(split, SHAPES,
				null), "radius", "radius", "lib/shapes.glsl", SHAPES, "main.frag",
				split));
		// "in" and a precision change nothing of a function.
		String prototype = head + "float shade(in highp float x);\n" +
				"float f() { return shade(1.); }\n" +
				"float shade(float x) { return x; }\n" +
				"void main() { color = vec4(f()); }\n";
		assertEquals("3:6 4:19 5:6", renamed(build(prototype, "", null),
				"shade", "shade(float", "main.frag", prototype));
		// Forms of one function with as many parameters are one rename.
		String forms = head + "float pick(float x) { return x; }\n" +
				"vec2 pick(vec2 x) { return -x; }\n" +
				"void main() { color = vec4(pick(1.), pick(vec2(1.)), 1.); }\n";
		assertEquals("3:6 4:5 5:27 5:37", renamed(build(forms, "", null),
				"pick", "pick", "main.frag", forms));
		// A #define like the one before it goes on with its macro.
		String again = head + "#define LEVEL 1\n#define LEVEL 1\n" +
				"const int one = LEVEL;\n#undef LEVEL\n#define LEVEL 2\n" +
				"void main() { color = vec4(float(one + LEVEL)); }\n";
		assertEquals("3:8 4:8 5:16 6:7", renamed(build(again, "", null),
				"LEVEL", "LEVEL 1\nconst", "main.frag", again));
		// A #line its macros are left in for the budget is a guess, and
		// the macros of a #line declare nothing.
		String line = head + "#define ID(x) x\n#define N 20\n#line " +
				"ID(".repeat(35) + "N" + ")".repeat(35) + "\n" +
				"void main() { color = vec4(float(__LINE__)); }\n";
		assertEquals("UNTOLD 5", renamed(build(line, "", null), "N", "N 20",
				"main.frag", line));
		String number = head + "#define N 10\n" +
				"#ifdef GL_EXT_shader_texture_lod\n#undef N\n#define N 20\n#endif\n" +
				"#line N\nfloat own() { float sin = 1.; return sin; }\n" +
				"void main() { color = vec4(own() + sin(1.)); }\n";
		assertEquals("9:20 9:37", renamed(build(number, "", null), "sin",
				"sin = 1.", "main.frag", number));
		// Not an app uniform, though a local hides it.
		String time = head + "uniform float time;\n#define CLOCK time\n" +
				"float local() { float time = 1.; return CLOCK; }\n" +
				"void main() { color = vec4(local() + CLOCK); }\n";
		assertEquals("APP_UNIFORM 3", renamed(build(time, "", null), "time",
				"time = 1.", "main.frag", time));
		// A chain of macros through 64 functions is one rename.
		StringBuilder chain = new StringBuilder(head);
		for (int i = 0; i < 63; ++i) {
			chain.append("#define M").append(i).append(" x\n");
		}
		for (int i = 0; i < 64; ++i) {
			chain.append("float f").append(i).append("() { float x = 1.; return ")
					.append(i > 0 ? "M" + (i - 1) + " + " : "")
					.append(i < 63 ? "M" + i : "0.").append("; }\n");
		}
		chain.append("void main() { color = vec4(f0()); }\n");
		assertEquals(127, renamed(build(chain.toString(), "", null), "x",
				"x = 1.; return M62 + 0.", "main.frag", chain.toString())
				.split(" ").length);
	}

	// What a rename of word changes, asked at the place of find in the
	// first of files, paths and texts by turns: line:column of each
	// place, after its path outside main.frag, or why none and the
	// line that says it.
	private static String renamed(BuiltTrees trees, String word, String find,
			String... files) {
		List<WordPlaces.Place> rows = new ArrayList<>();
		List<BuiltTrees.Place> places = new ArrayList<>();
		int asked = -1;
		for (int f = 0; f < files.length; f += 2) {
			for (WordPlaces.Place place : WordPlaces.in(files[f],
					Text.of(files[f + 1]), word)) {
				asked = f == 0 && place.start() == files[1].indexOf(find)
						? rows.size() : asked;
				rows.add(place);
				places.add(new BuiltTrees.Place(path(files[f]), place.line(),
						place.column(), place.column() + word.length(),
						place.code()));
			}
		}
		BuiltTrees.Uses uses = BuiltTrees.uses(List.of(trees), places, asked,
				BuiltinNames.ALL.names());
		BuiltTrees.Refusal refused = uses.refused();
		if (refused != null) {
			return refused.why() + " " + (refused.file().equals(
					path("main.frag")) ? "" : refused.file() + ":") +
					refused.line();
		}
		StringBuilder sb = new StringBuilder();
		for (int i : uses.renamed()) {
			WordPlaces.Place place = rows.get(i);
			sb.append(' ').append(place.file().equals("main.frag") ? ""
					: place.file() + ":").append(place.line()).append(':')
					.append(place.column());
		}
		return sb.toString().trim();
	}

	// What each place of word in text means, as Uses asks it, but in
	// comments where nothing is compiled: line:column and what at says.
	private static String uses(BuiltTrees trees, String file, String text,
			String word) {
		List<BuiltTrees.Place> places = new ArrayList<>();
		for (WordPlaces.Place place : WordPlaces.in(file, Text.of(text), word)) {
			places.add(new BuiltTrees.Place(path(file), place.line(),
					place.column(), place.column() + word.length(),
					place.code()));
		}
		List<BuiltTrees.Definition> meanings = BuiltTrees.uses(
				List.of(trees), places, -1, Set.of()).meanings();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < places.size(); ++i) {
			BuiltTrees.Definition d = meanings.get(i);
			if (d == null || d.why() != BuiltTrees.Why.NO_NAME ||
					!WordPlaces.in(file, Text.of(text), word).get(i).comment()) {
				sb.append(places.get(i).line()).append(':')
						.append(places.get(i).start()).append(' ')
						.append(d == null ? "null" : said(d)).append('\n');
			}
		}
		return sb.toString();
	}

	// Where the first ERROR or MISSING node stands, if it is at or
	// before the line the driver named, in that file.
	@Test
	public void anErrorIsPlacedAtTheFirstNodeAtOrBeforeTheDriversLine() {
		BuiltTrees trees = build(MAIN.replace("radius);", "radius)"), SHAPES, null);
		// The driver names the line after the missing ';'.
		assertEquals("main.frag:10:55-55", located(trees, "main.frag", 12));
		assertEquals("main.frag:10:55-55", located(trees, "main.frag", 11));
		assertEquals("null", located(trees, "main.frag", 10));
		assertEquals("null", located(trees, "lib/shapes.glsl", 3));
		trees = build(MAIN, SHAPES.replace("- r;", "- r"), null);
		assertEquals("lib/shapes.glsl:2:21-21", located(trees, "lib/shapes.glsl", 4));
		assertEquals("null", located(trees, "main.frag", 11));
		assertEquals("null", located(build(MAIN, SHAPES, null), "main.frag", 11));
		// A file included twice: which of the two the driver meant is
		// not known.
		trees = build(MAIN.replace("uniform vec2", "#include \"lib/shapes.glsl\"\n" +
				"uniform vec2"), SHAPES.replace("- r;", "- r"), null);
		assertEquals("null", located(trees, "lib/shapes.glsl", 4));
		// A pass in which the line is surely off has no say.
		MemoryProjectFiles files = new MemoryProjectFiles();
		String head = "#version 300 es\nprecision highp float;\nout vec4 color;\n";
		files.put("main.frag", head + "#pragma se input \"pass.frag\"\n" +
				"uniform sampler2D previous;\n#define BAD\n" +
				"#include \"lib.glsl\"\nvoid main() {}\n");
		files.put("pass.frag", head + "#include \"lib.glsl\"\nvoid main() {}\n");
		files.put("lib.glsl", "#ifdef BAD\nfloat x = );\n#endif\n");
		trees = BuiltTrees.of(Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), null);
		assertEquals("lib.glsl:1:10-11", located(trees, "lib.glsl", 2));
	}

	// Where the engine showed a ';' missing: behind the token before it,
	// as it is written; the editor counts two for what the compiler
	// reads as one space. Not in a line compiled twice: an edit there
	// changes both.
	@Test
	public void aMissingSemicolonIsPlacedInTheLineAsWritten() {
		MemoryProjectFiles files = new MemoryProjectFiles();
		String head = "#version 300 es\nprecision highp float;\nout vec4 color;\n";
		files.put("main.frag", head + "void main() {\n" +
				"/*\uD83D\uDE42*/ color = vec4(float(1))\n}\n");
		BuiltTrees trees = BuiltTrees.of(Preparation.prepare(files,
				path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), null);
		assertEquals("main.frag:4:28-29", located(trees, "main.frag", 5, true));
		files.put("main.frag", head + "void main() {\n#include \"lib.glsl\"\n" +
				"#include \"lib.glsl\"\n}\n");
		files.put("lib.glsl", "color = vec4(1.0)\n");
		trees = BuiltTrees.of(Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), null);
		assertEquals("null", located(trees, "lib.glsl", 1, true));
	}

	private static String located(BuiltTrees trees, String file, int line) {
		return located(trees, file, line, false);
	}

	// What a build keeps of its trees, which holds no tree, places an
	// error as they do.
	private static String located(BuiltTrees trees, String file, int line,
			boolean semicolon) {
		BuiltTrees.Place place = trees.located(path(file), line, 3, semicolon);
		BuiltTrees lines = (BuiltTrees) trees.lines();
		assertEquals(place, lines.located(path(file), line, 3, semicolon));
		for (BuiltTrees.Program program : lines.programs) {
			assertNull(program.tree());
		}
		return place == null ? "null" : place.file() + ":" + place.line() + ":" +
				place.start() + "-" + place.end();
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static BuiltTrees build(String main, String shapes,
			BuiltTrees before) {
		MemoryProjectFiles files = new MemoryProjectFiles();
		files.put("main.frag", main);
		files.put("lib/shapes.glsl", shapes);
		return BuiltTrees.of(Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), before);
	}

	private static BuiltTrees.Definition definition(BuiltTrees trees,
			String text, String find) {
		int offset = text.indexOf(find);
		int line = text.substring(0, offset).split("\n", -1).length - 1;
		return trees.definition(path("main.frag"), line,
				offset - text.lastIndexOf('\n', offset) - 1);
	}

	// What the name at the first place of find in text means: its
	// place as file:line:start-end, places joined by a space, or why
	// it has none.
	private static String at(BuiltTrees trees, String file, String text,
			String find) {
		int offset = text.indexOf(find);
		int line = 0;
		int lineStart = 0;
		for (int i = 0; i < offset; ++i) {
			if (text.charAt(i) == '\n') {
				++line;
				lineStart = i + 1;
			}
		}
		return said(trees.definition(path(file), line, offset - lineStart));
	}

	private static String said(BuiltTrees.Definition definition) {
		StringBuilder sb = new StringBuilder();
		for (BuiltTrees.Place place : definition.places()) {
			sb.append(sb.length() > 0 ? " " : "").append(place.file()).append(':')
					.append(place.line()).append(':').append(place.start())
					.append('-').append(place.end());
		}
		return sb.length() > 0 ? sb.toString() : String.valueOf(definition.why());
	}
}
