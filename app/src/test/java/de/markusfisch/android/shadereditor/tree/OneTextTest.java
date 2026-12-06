package de.markusfisch.android.shadereditor.tree;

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

// Go to definition, Uses and Rename in one text, asked of its own tree:
// the cases of project/BuiltTreesTest and OneFileUsesTest. MAIN is
// BuiltTreesTest's MAIN with the shapes file written in place of its
// #include (lines from 2 on shift by 3).
public class OneTextTest {
	private static final String MAIN = "#version 300 es\n" +
			"precision highp float;\n" +
			"const float radius = 0.5;\n" +
			"float circle(vec2 p, float r) {\n" +
			"\treturn length(p) - r;\n" +
			"}\n" +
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
	// The app's uniforms a rename must not take from a global.
	private static final Set<String> APP_UNIFORMS = Set.of("time",
			"resolution");

	@Test
	public void aNameMeansItsDeclaration() {
		assertEquals("3:6-12", at(MAIN, "circle(gl"));
		assertEquals("2:12-18", at(MAIN, "radius)"));
		assertEquals("6:13-23", at(MAIN, "resolution,"));
		assertEquals("13:7-8", at(MAIN, "d));"));
		assertEquals("7:9-14", at(MAIN, "color ="));
		assertEquals("3:27-28", at(MAIN, "r;"));
		assertEquals("3:18-19", at(MAIN, "p) -"));
		// A declaration is its own.
		assertEquals("3:6-12", at(MAIN, "circle("));
	}

	@Test
	public void aMacrosNameMeansItsDefine() {
		assertEquals("8:8-13", at(MAIN, "TWICE(d)"));
		assertEquals("8:8-13", at(MAIN, "TWICE(v)"));
	}

	@Test
	public void withoutAPlaceItSaysWhy() {
		assertEquals("LANGUAGE", at(MAIN, "gl_FragCoord"));
		assertEquals("LANGUAGE", at(MAIN, "vec4(TWICE"));
		assertEquals("LANGUAGE", at(MAIN, "length("));
		assertEquals("NO_NAME", at(MAIN, "= circle"));
		assertEquals("NOT_COMPILED", at(MAIN, "extra"));
		String radios = MAIN.replace("radius)", "radios)");
		assertEquals("NOT_DECLARED", at(radios, "radios)"));
		// A condition only the driver decides is no error in the text.
		String undecided = MAIN.replace("out vec4",
				"#ifdef GL_OES_standard_derivatives\n" +
						"float fine = 1.0;\n#endif\nout vec4")
				.replace("radius)", "radios)");
		assertEquals("NOT_DECLARED", at(undecided, "radios)"));
		// With an error in the text it may only not have been read.
		String broken = MAIN.replace("float d =", "float d = = (")
				.replace("vec4(TWICE", "vec4(zz + TWICE");
		assertEquals("BROKEN", at(broken, "zz +"));
		// No offset before the text is a place.
		assertEquals(OneText.Why.NOT_COMPILED,
				OneText.definition(ShaderTree.read(MAIN), -1).why());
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
			OneText.Definition<OneText.Place> f = definition(main, "f);");
			assertEquals(OneText.Why.NOT_DECLARED, f.why());
			assertTrue(f.guess());
		}
		// Not so where no macro is a guess.
		String main = head + "#define F float g = 1.0;\nF\n" + tail;
		assertFalse(definition(main, "f);").guess());
	}

	@Test
	public void aNameInAMacrosTextMeansWhatItMeansWhereItIsInvoked() {
		String main = "#version 300 es\nprecision highp float;\nout vec4 color;\n" +
				"#define SCALED (x * scale)\nconst float scale = 2.0;\n" +
				"float a(float x) { return SCALED; }\n" +
				"float b() { float x = 1.0; return SCALED; }\n" +
				"void main() { color = vec4(a(1.0) + b()); }\n";
		// One meaning for all uses, and two.
		assertEquals("4:12-17", at(main, "scale)"));
		Text text = Text.of(main);
		OneText.Definition<OneText.Place> x = OneText.definition(ShaderTree.read(main),
				text.lineStart(3) + 16);
		assertEquals("5:14-15 6:18-19", said(main, x));
		assertNull(x.why());
	}

	@Test
	public void theTreeOfAnEarlierTextIsReadAgain() {
		ShaderTree before = ShaderTree.read(MAIN);
		String edited = MAIN.replace("float d =",
				"float e = 2.0;\n\tfloat d = e *");
		ShaderTree tree = before.edit(edited);
		assertEquals("13:7-8", said(edited, OneText.definition(tree,
				edited.indexOf("e *"))));
		assertEquals("14:7-8", said(edited, OneText.definition(tree,
				edited.indexOf("d));"))));
		assertEquals("3:6-12", said(edited, OneText.definition(tree,
				edited.indexOf("circle(gl"))));
		// A condition only the driver decides makes the answer a guess.
		String guess = MAIN.replace("#ifdef SOFT", "#ifdef GL_SOFT");
		assertTrue(OneText.definition(tree.edit(guess),
				guess.indexOf("extra")).guess());
	}

	@Test
	public void offsetsAreThoseOfTheTextAsTheEditorHoldsIt() {
		// Two characters for one emoji; a name may go on in the next
		// line: its place runs to its last character.
		String main = "#version 300 es\nprecision highp float;\nout vec4 color;\n" +
				"/*\uD83D\uDE00\uD83D\uDE00*/uniform float x;\n" +
				"uniform float amo\\\nunt;\n" +
				"void main() { color = vec4(/*\uD83D\uDE00*/x + amount); }\n";
		assertEquals("3:22-23", at(main, "x +"));
		assertEquals("3:22-23", at(main, "x;"));
		assertEquals("4:14-5:3", at(main, "amount"));
		assertEquals("4:14-5:3", at(main, "unt;"));
	}

	// Uses asks for every place a word is written: two loops' own i are
	// two meanings, a place in an #if that is off is not compiled. A
	// place where the tree reads another name, as one that goes on
	// behind a backslash, cannot be told.
	@Test
	public void eachPlaceOfAWordMeansWhatItsNameMeansThere() {
		String main = """
				#version 300 es
				precision highp float;
				const float radius = 0.5;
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
		assertEquals("""
				7:10 7:10-11
				7:17 7:10-11
				7:26 7:10-11
				7:42 7:10-11
				8:10 8:10-11
				8:17 8:10-11
				8:26 8:10-11
				8:42 8:10-11
				10:11 NOT_COMPILED
				""", uses(main, "i"));
		assertEquals("2:12 2:12-18\n5:11 2:12-18\n", uses(main, "radius"));
		assertEquals("5:20 NO_NAME\n", uses(main, "rad"));
		// A name the old lexer reads as a comment, behind a closer split
		// by a continuation, is told; a word of #extension tells nothing.
		String other = """
				#version 300 es
				#extension GL_OES_standard_derivatives : enable
				precision highp float;
				const float radius = 0.5;
				out vec4 color;
				void main() { /* split *\\
				/ color = vec4(radius); } // */
				""";
		assertEquals("3:12 3:12-18\n6:15 3:12-18\n", uses(other, "radius"));
		assertEquals("1:11 null\n", uses(other,
				"GL_OES_standard_derivatives"));
	}

	@Test
	public void aNameOfAConditionThatIsNotReadIsNotCompiled() {
		String elif = "#if 1\n#elif radius\n#endif\nvoid main() {}\n";
		assertEquals("1:6 NOT_COMPILED\n", uses(elif, "radius"));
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
		// Two locals of one name are two; a macro's text that means two
		// makes them one rename, with the text.
		assertEquals("7:18 7:39", renamed(main, "radius", "radius = 3.0"));
		assertEquals("3:10 5:18 6:18", renamed(main, "radius",
				"radius = 1.0"));
		// A prototype goes with its function; a call that is not
		// compiled is not changed.
		assertEquals("4:6 15:27 16:6", renamed(main, "shade",
				"shade(float x);"));
		// None where a place means it only by a guess, or where the
		// name asked is not compiled: the line says why.
		assertEquals("UNTOLD 10", renamed(main, "r", "r = 1.0"));
		assertEquals("NOT_COMPILED 13", renamed(main, "r", "r);"));
		// None for a call that may be the built-in function, nor for a
		// declaration or a use not written as one name.
		String old = "precision mediump float;\n" +
				"float mix(float a) { return a; }\n" +
				"float rad\\\nius = 1.0;\n" +
				"float size = 1.0;\n" +
				"void main() { gl_FragColor = vec4(mix(radius) + si\\\nze); }\n";
		assertEquals("BUILT_IN 5", renamed(old, "mix", "mix(float a)"));
		assertEquals("UNWRITTEN 2", renamed(old, "radius", "radius)"));
		assertEquals("UNWRITTEN 5", renamed(old, "size", "size"));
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
		assertEquals("3:6 4:19 5:6", renamed(prototype, "shade",
				"shade(float"));
		// Forms of one function with as many parameters are one rename.
		String forms = head + "float pick(float x) { return x; }\n" +
				"vec2 pick(vec2 x) { return -x; }\n" +
				"void main() { color = vec4(pick(1.), pick(vec2(1.)), 1.); }\n";
		assertEquals("3:6 4:5 5:27 5:37", renamed(forms, "pick", "pick"));
		// A #define like the one before it goes on with its macro.
		String again = head + "#define LEVEL 1\n#define LEVEL 1\n" +
				"const int one = LEVEL;\n#undef LEVEL\n#define LEVEL 2\n" +
				"void main() { color = vec4(float(one + LEVEL)); }\n";
		assertEquals("3:8 4:8 5:16 6:7", renamed(again, "LEVEL",
				"LEVEL 1\nconst"));
		// A #line its macros are left in for the budget is a guess, and
		// the macros of a #line declare nothing.
		String line = head + "#define ID(x) x\n#define N 20\n#line " +
				"ID(".repeat(35) + "N" + ")".repeat(35) + "\n" +
				"void main() { color = vec4(float(__LINE__)); }\n";
		assertEquals("UNTOLD 5", renamed(line, "N", "N 20"));
		String number = head + "#define N 10\n" +
				"#ifdef GL_EXT_shader_texture_lod\n#undef N\n#define N 20\n#endif\n" +
				"#line N\nfloat own() { float sin = 1.; return sin; }\n" +
				"void main() { color = vec4(own() + sin(1.)); }\n";
		assertEquals("9:20 9:37", renamed(number, "sin", "sin = 1."));
		// Not an app uniform, though a local hides it.
		String time = head + "uniform float time;\n#define CLOCK time\n" +
				"float local() { float time = 1.; return CLOCK; }\n" +
				"void main() { color = vec4(local() + CLOCK); }\n";
		assertEquals("APP_UNIFORM 3", renamed(time, "time", "time = 1."));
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
		assertEquals(127, renamed(chain.toString(), "x",
				"x = 1.; return M62 + 0.").split(" ").length);
	}

	// What a rename of word changes, asked at the place of find:
	// line:column of each place, or why none and the line that says it.
	private static String renamed(String text, String word, String find) {
		Text t = Text.of(text);
		List<WordPlaces.Place> rows = WordPlaces.in("main.frag", t, word);
		List<OneText.Place> places = new ArrayList<>();
		int asked = -1;
		for (WordPlaces.Place place : rows) {
			asked = place.start() == text.indexOf(find) ? places.size() : asked;
			places.add(new OneText.Place(place.start(),
					place.start() + word.length()));
		}
		OneText.Uses<OneText.Place> uses = OneText.uses(ShaderTree.read(text), places, asked,
				APP_UNIFORMS);
		if (uses.refused() != null) {
			return uses.refused().why() + " " + t.lineOf(uses.refused().at().start());
		}
		StringBuilder sb = new StringBuilder();
		for (int i : uses.renamed()) {
			sb.append(' ').append(rows.get(i).line()).append(':')
					.append(rows.get(i).column());
		}
		return sb.toString().trim();
	}

	// What each place of word means, as Uses asks it, but in comments
	// where nothing is compiled: line:column and what it says.
	private static String uses(String text, String word) {
		List<WordPlaces.Place> rows = WordPlaces.in("main.frag", Text.of(text), word);
		List<OneText.Place> places = new ArrayList<>();
		for (WordPlaces.Place place : rows) {
			places.add(new OneText.Place(place.start(),
					place.start() + word.length()));
		}
		List<OneText.Definition<OneText.Place>> meanings = OneText.uses(
				ShaderTree.read(text), places, -1, Set.of()).meanings();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < places.size(); ++i) {
			OneText.Definition<OneText.Place> d = meanings.get(i);
			if (d == null || d.why() != OneText.Why.NO_NAME ||
					!rows.get(i).comment()) {
				sb.append(rows.get(i).line()).append(':')
						.append(rows.get(i).column()).append(' ')
						.append(d == null ? "null" : said(text, d)).append('\n');
			}
		}
		return sb.toString();
	}

	private static OneText.Definition<OneText.Place> definition(String text, String find) {
		return OneText.definition(ShaderTree.read(text), text.indexOf(find));
	}

	private static String at(String text, String find) {
		return said(text, definition(text, find));
	}

	// Places as line:start-end, end with its line when it is another.
	private static String said(String text, OneText.Definition<OneText.Place> definition) {
		Text t = Text.of(text);
		StringBuilder sb = new StringBuilder();
		for (OneText.Place place : definition.places()) {
			int line = t.lineOf(place.start());
			int endLine = t.lineOf(place.end());
			sb.append(sb.length() > 0 ? " " : "").append(line).append(':')
					.append(place.start() - t.lineStart(line)).append('-')
					.append(endLine != line ? endLine + ":" : "")
					.append(place.end() - t.lineStart(endLine));
		}
		return sb.length() > 0 ? sb.toString()
				: String.valueOf(definition.why());
	}
}
