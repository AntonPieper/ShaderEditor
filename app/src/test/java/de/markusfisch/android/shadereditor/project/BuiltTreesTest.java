package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.at;
import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.path;
import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.renamed;
import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.said;
import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.uses;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.tree.OneText;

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

	// A program of one file that reads a global nothing gives a value.
	private static RenderPlan.Program program(String name, String value) {
		ProjectFiles.Content content = new ProjectFiles.Content(("float g;\n" +
				"void main() { gl_FragColor = vec4(g, " + value + ", 0, 1); }\n")
				.getBytes(StandardCharsets.UTF_8), "1");
		return Preparation.prepare(file -> file.equals(path(name))
						? content : null, path(name), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).plan().programs().get(0);
	}

	// A text that did not change keeps its tree, which keeps what was read.
	@Test
	public void anEditReadsOnlyTheChangedProgramAgain() {
		BuiltTrees before = BuiltTrees.of(List.of(program("a.frag", "1.0"),
				program("b.frag", "1.0")), null);
		assertEquals(2, before.warnings("%1$s", () -> true).size());
		BuiltTrees after = BuiltTrees.of(List.of(program("a.frag", "1.0"),
				program("b.frag", "2.0")), before);
		assertSame(before.programs.get(0).tree().unsetGlobals(),
				after.programs.get(0).tree().unsetGlobals());
		assertNotSame(before.programs.get(1).tree().unsetGlobals(),
				after.programs.get(1).tree().unsetGlobals());
		// Asked before each program.
		int[] asked = {0};
		assertNull(after.warnings("%1$s", () -> ++asked[0] < 2));
		assertEquals(2, asked[0]);
	}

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
		assertEquals(OneText.Why.NOT_COMPILED,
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
		assertEquals(OneText.Why.NO_NAME, BuiltTrees.uses(List.of(trees),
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
	}

	@Test
	public void aRenameChangesThePlacesInEveryFileOfABuild() {
		assertEquals("10:48 lib/shapes.glsl:0:12", renamed(build(MAIN, SHAPES,
				null), "radius", "radius);", "main.frag", MAIN,
				"lib/shapes.glsl", SHAPES));
		// Each a case a review found Rename wrong in, with Mesa.
		String head = "#version 300 es\nprecision highp float;\nout vec4 color;\n";
		// A use the editor's lexer reads as a comment is changed.
		String split = head + "#include \"lib/shapes.glsl\"\n" +
				"void main() { /* split *\\\n/ color = vec4(radius); } // */\n";
		assertEquals("lib/shapes.glsl:0:12 5:15", renamed(build(split, SHAPES,
				null), "radius", "radius", "lib/shapes.glsl", SHAPES, "main.frag",
				split));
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

	// The engine counts characters of the compiled text, the editor two
	// for the face.
	@Test
	public void wholeNumbersArePlacedFromTheFirstToTheLast() {
		MemoryProjectFiles files = new MemoryProjectFiles();
		files.put("main.frag", "#version 300 es\nprecision highp float;\n" +
				"out vec4 color;\nvoid main() {\n" +
				"/*\uD83D\uDE42*/ color = vec4(1.0) * 2 + 3;\n}\n");
		BuiltTrees trees = BuiltTrees.of(Preparation.prepare(files,
				path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), null);
		assertEquals("main.frag:4:28-33", located(trees,
				ProjectDiagnostic.wholeNumbers(path("main.frag"), 5,
						List.of("2", "3"), List.of(27, 31))));
	}

	private static String located(BuiltTrees trees, String file, int line) {
		return located(trees, file, line, false);
	}

	// What a build keeps of its trees, which holds no tree, places an
	// error as they do.
	private static String located(BuiltTrees trees, String file, int line,
			boolean semicolon) {
		ProjectDiagnostic error = semicolon
				? ProjectDiagnostic.missingSemicolon(path(file), line, "")
				: new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR, "",
						path(file), line);
		return located(trees, error);
	}

	private static String located(BuiltTrees trees, ProjectDiagnostic error) {
		BuiltTrees.Place place = trees.located(error.file(), error, 300);
		BuiltTrees lines = (BuiltTrees) trees.lines();
		assertEquals(place, lines.located(error.file(), error, 300));
		for (BuiltTrees.Program program : lines.programs) {
			assertNull(program.tree());
		}
		return place == null ? "null" : place.file() + ":" + place.line() + ":" +
				place.start() + "-" + place.end();
	}

	// The build reads a program with what it includes, and a tree is read
	// for no more than 100,000 tokens: a small file that includes a large
	// one has none. It builds as before, and has its tree again as the
	// included file shrinks.
	@Test
	public void aProgramTooLargeForATreeHasNoneAndBuildsAsBefore() {
		BuiltTrees under = build(MAIN, SHAPES + lines(30_000), null);
		assertEquals("lib/shapes.glsl:1:6-12", at(under, "main.frag", MAIN, "circle("));
		assertEquals(List.of(7), under.off(path("main.frag"), 300));
		String large = SHAPES + lines(34_000);
		MemoryProjectFiles files = new MemoryProjectFiles();
		files.put("main.frag", MAIN);
		files.put("lib/shapes.glsl", large);
		Preparation built = Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertTrue(built.diagnostics().isEmpty());
		assertTrue(built.plan().programs().get(0).lines().size() > 34_000);
		BuiltTrees over = BuiltTrees.of(built.plan(), under);
		assertEquals("NO_NAME", at(over, "main.frag", MAIN, "circle("));
		assertEquals(List.of(), over.off(path("main.frag"), 300));
		assertTrue(over.compiles(path("main.frag")));
		assertEquals("lib/shapes.glsl:1:6-12",
				at(build(MAIN, SHAPES, over), "main.frag", MAIN, "circle("));
	}

	private static String lines(int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; ++i) {
			text.append("float x;\n");
		}
		return text.toString();
	}

	// Of the files, as "name text name text", what nothing uses in file.
	private static String unused(String file, String... files) {
		MemoryProjectFiles all = new MemoryProjectFiles();
		String text = null;
		for (int i = 0; i < files.length; i += 2) {
			all.put(files[i], files[i + 1]);
			text = files[i].equals(file) ? files[i + 1] : text;
		}
		StringBuilder names = new StringBuilder();
		for (BuiltTrees.Unused name : BuiltTrees.of(Preparation.programs(all,
				path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL),
				null).unusedNames(path(file), Text.of(text))) {
			names.append(name.at().spelled()).append(':')
					.append(name.at().line() + 1).append(' ');
		}
		return names.toString();
	}

	@Test
	public void anUnusedNameIsToldInTheFileThatStartsAProgram() {
		String lib = "float spare() { return K; }\nfloat used() { return 1.0; }\n";
		String main = "precision highp float;\n#define K 1.0\n" +
				"#include \"lib.glsl\"\nuniform vec2 resolution;\n" +
				"uniform float time;\n" +
				"void main() { gl_FragColor = vec4(used(), resolution, 1); }\n";
		// What an include uses is used, and what it has is for others.
		assertEquals("time:5 ", unused("main.frag", "main.frag", main,
				"lib.glsl", lib));
		assertEquals("", unused("lib.glsl", "main.frag", main, "lib.glsl", lib));
		// What the missing include uses is not known.
		assertEquals("", unused("main.frag", "main.frag", main));
	}

	@Test
	public void whatAPragmaIsForIsNotTold() {
		String main = "precision highp float;\n" +
				"#pragma se control min=0 max=2\n\n// The clock.\n" +
				"uniform float time;\n#pragma se input \"a.frag\"\n" +
				"uniform sampler2D a;\n#pragma se control min=0.0 max=2.0\n" +
				"const float GLOW = 1.0;\nuniform vec2 resolution;\n" +
				"void main() { gl_FragColor = vec4(1.0); }\n";
		String pass = "precision highp float;\nuniform float time;\n" +
				"void main() { gl_FragColor = vec4(1.0); }\n";
		// Without GLOW its slider would have no declaration.
		assertEquals("resolution:10 ", unused("main.frag", "main.frag",
				main, "a.frag", pass));
		// Each pass by itself.
		assertEquals("time:2 ", unused("a.frag", "main.frag", main, "a.frag",
				pass));
		// The declaration goes up to its ';', over lines.
		assertEquals("b:7 ", unused("main.frag", "main.frag",
				"precision highp float;\n#pragma se input \"a.frag\"\n" +
						"uniform sampler2D\n\n    // The pass.\n    a;\n" +
						"float b;\nvoid main() { gl_FragColor = vec4(1.0); }\n",
				"a.frag", pass));
	}

	@Test
	public void whatTheOtherStageNamesIsNotTold() {
		String head = "#version 300 es\nprecision highp float;\n" +
				"uniform float time;\nuniform vec2 resolution;\n";
		String vertex = "#version 300 es\n#pragma se draw points vertices=3\n" +
				"uniform highp float time;\nout highp float size;\n" +
				"void main() { size = time; gl_Position = vec4(time); }\n";
		String fragment = head + "in float size;\nout vec4 color;\n" +
				"void main() { color = vec4(1.0); }\n";
		assertEquals("resolution:4 ", unused("main.frag", "main.frag",
				fragment, "main.vert", vertex));
		assertEquals("", unused("main.vert", "main.frag", fragment, "main.vert",
				vertex));
		// Without it in the vertex shader the two no longer link.
		assertEquals("w:4 ", unused("main.vert", "main.frag",
				"precision highp float;\nvarying vec2 v;\n" +
						"void main() { gl_FragColor = v.xyxy; }\n",
				"main.vert", "#pragma se draw points vertices=3\n\n" +
						"varying highp vec2 v;\nvarying highp vec2 w;\n" +
						"void main() { gl_Position = vec4(0.0); }\n"));
	}

	private static BuiltTrees build(String main, String shapes,
			BuiltTrees before) {
		MemoryProjectFiles files = new MemoryProjectFiles();
		files.put("main.frag", main);
		files.put("lib/shapes.glsl", shapes);
		return BuiltTrees.of(Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), before);
	}
}
