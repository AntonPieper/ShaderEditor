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

// Go to definition, Uses and Rename in a text that includes no file.
public class OneFileUsesTest {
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
			BuiltTrees.Definition f = definition(build(main),
					main, "f);");
			assertEquals(BuiltTrees.Why.NOT_DECLARED, f.why());
			assertTrue(f.guess());
		}
		// Not so where no macro is a guess.
		String main = head + "#define F float g = 1.0;\nF\n" + tail;
		assertFalse(definition(build(main), main, "f);").guess());
	}

	@Test
	public void aNameInAMacrosTextMeansWhatItMeansWhereItIsInvoked() {
		String main = "#version 300 es\nprecision highp float;\nout vec4 color;\n" +
				"#define SCALED (x * scale)\nconst float scale = 2.0;\n" +
				"float a(float x) { return SCALED; }\n" +
				"float b() { float x = 1.0; return SCALED; }\n" +
				"void main() { color = vec4(a(1.0) + b()); }\n";
		BuiltTrees trees = build(main);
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
	public void aNameOfAConditionThatIsNotReadIsNotCompiled() {
		String elif = "#if 1\n#elif radius\n#endif\nvoid main() {}\n";
		assertEquals("1:6 NOT_COMPILED\n", uses(build(elif),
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
		BuiltTrees trees = build(main);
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
		// None for a call that may be the built-in function, nor for a
		// declaration or a use not written as one name.
		String old = "precision mediump float;\n" +
				"float mix(float a) { return a; }\n" +
				"float rad\\\nius = 1.0;\n" +
				"float size = 1.0;\n" +
				"void main() { gl_FragColor = vec4(mix(radius) + si\\\nze); }\n";
		BuiltTrees es1 = build(old);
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
		// "in" and a precision change nothing of a function.
		String prototype = head + "float shade(in highp float x);\n" +
				"float f() { return shade(1.); }\n" +
				"float shade(float x) { return x; }\n" +
				"void main() { color = vec4(f()); }\n";
		assertEquals("3:6 4:19 5:6", renamed(build(prototype),
				"shade", "shade(float", "main.frag", prototype));
		// Forms of one function with as many parameters are one rename.
		String forms = head + "float pick(float x) { return x; }\n" +
				"vec2 pick(vec2 x) { return -x; }\n" +
				"void main() { color = vec4(pick(1.), pick(vec2(1.)), 1.); }\n";
		assertEquals("3:6 4:5 5:27 5:37", renamed(build(forms),
				"pick", "pick", "main.frag", forms));
		// A #define like the one before it goes on with its macro.
		String again = head + "#define LEVEL 1\n#define LEVEL 1\n" +
				"const int one = LEVEL;\n#undef LEVEL\n#define LEVEL 2\n" +
				"void main() { color = vec4(float(one + LEVEL)); }\n";
		assertEquals("3:8 4:8 5:16 6:7", renamed(build(again),
				"LEVEL", "LEVEL 1\nconst", "main.frag", again));
		// A #line its macros are left in for the budget is a guess, and
		// the macros of a #line declare nothing.
		String line = head + "#define ID(x) x\n#define N 20\n#line " +
				"ID(".repeat(35) + "N" + ")".repeat(35) + "\n" +
				"void main() { color = vec4(float(__LINE__)); }\n";
		assertEquals("UNTOLD 5", renamed(build(line), "N", "N 20",
				"main.frag", line));
		String number = head + "#define N 10\n" +
				"#ifdef GL_EXT_shader_texture_lod\n#undef N\n#define N 20\n#endif\n" +
				"#line N\nfloat own() { float sin = 1.; return sin; }\n" +
				"void main() { color = vec4(own() + sin(1.)); }\n";
		assertEquals("9:20 9:37", renamed(build(number), "sin",
				"sin = 1.", "main.frag", number));
		// Not an app uniform, though a local hides it.
		String time = head + "uniform float time;\n#define CLOCK time\n" +
				"float local() { float time = 1.; return CLOCK; }\n" +
				"void main() { color = vec4(local() + CLOCK); }\n";
		assertEquals("APP_UNIFORM 3", renamed(build(time), "time",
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
		assertEquals(127, renamed(build(chain.toString()), "x",
				"x = 1.; return M62 + 0.", "main.frag", chain.toString())
				.split(" ").length);
	}

	// What a rename of word changes, asked at the place of find in the
	// first of files, paths and texts by turns: line:column of each
	// place, after its path outside main.frag, or why none and the
	// line that says it.
	static String renamed(BuiltTrees trees, String word, String find,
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
	static String uses(BuiltTrees trees, String file, String text,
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
	static String at(BuiltTrees trees, String file, String text,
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

	static String said(BuiltTrees.Definition definition) {
		StringBuilder sb = new StringBuilder();
		for (BuiltTrees.Place place : definition.places()) {
			sb.append(sb.length() > 0 ? " " : "").append(place.file()).append(':')
					.append(place.line()).append(':').append(place.start())
					.append('-').append(place.end());
		}
		return sb.length() > 0 ? sb.toString() : String.valueOf(definition.why());
	}

	static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static BuiltTrees build(String main) {
		MemoryProjectFiles files = new MemoryProjectFiles();
		files.put("main.frag", main);
		return BuiltTrees.of(Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), null);
	}
}
