package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.syntax.Knowledge.Symbol;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * {@link GlslKnowledge} tells what the syntax tree reads: the outline,
 * what a name means where it is written, the comments that belong to
 * declarations and the files a text includes.
 */
public class GlslKnowledgeTest {
	private static final Pattern UNIFORM = Pattern.compile(
			"^uniform\\s+(?:(?:lowp|mediump|highp)\\s+)?\\w+\\s+(\\w+)", Pattern.MULTILINE);
	private static final Pattern CONSTANT = Pattern.compile(
			"^const\\s+\\w+\\s+(\\w+)", Pattern.MULTILINE);
	private static final Pattern FUNCTION = Pattern.compile(
			"^(?:(?:lowp|mediump|highp)\\s+)?\\w+\\s+(\\w+)\\s*\\(",
			Pattern.MULTILINE);

	@Test
	public void bundledShaders() throws IOException {
		for (Map.Entry<String, String> shader :
				BundledShaders.read().entrySet()) {
			String text = shader.getValue();
			// A library's file may have its code for 3.00 alone.
			Knowledge known = GlslKnowledge.of(ShaderTree.readIn(text,
					shader.getKey().endsWith(".glsl") ? 300 : 100), text);
			List<String> outline = outline(known.symbols());
			int found = 0;
			for (Matcher m = UNIFORM.matcher(text); m.find(); ++found) {
				assertTrue(shader.getKey() + ": " + m.group(1),
						outline.contains("UNIFORM " + m.group(1)));
			}
			for (Matcher m = CONSTANT.matcher(text); m.find(); ++found) {
				assertTrue(shader.getKey() + ": " + m.group(1),
						outline.contains("CONSTANT " + m.group(1)));
			}
			for (Matcher m = FUNCTION.matcher(text); m.find(); ++found) {
				assertTrue(shader.getKey() + ": " + m.group(1),
						outline.contains("FUNCTION " + m.group(1)));
			}
			assertTrue(shader.getKey(), found > 0);
			assertRanges(text, known);
		}
	}

	@Test
	public void declarationsOfEveryKind() {
		assertEquals(Arrays.asList(
						"MACRO PI",
						"UNIFORM resolution",
						"UNIFORM pointers",
						"CONSTANT a",
						"CONSTANT b",
						"CONSTANT c",
						"TYPE Ray",
						"VARIABLE fragColor",
						"FUNCTION trace",
						"FUNCTION main"),
				outline("#version 300 es\n" +
						"#define PI 3.14159\n" +
						"precision mediump float;\n" +
						"uniform vec2 resolution;\n" +
						"uniform vec3 pointers[10];\n" +
						"const float a = max(1.0, 2.0), b, c[2] = float[2](a, b);\n" +
						"struct Ray { vec3 o; vec3 d; };\n" +
						"layout(location = 0) out vec4 fragColor;\n" +
						"float trace(Ray r, float t) { float local = t; return local; }\n" +
						"void main() { vec3 inner = vec3(0.0); }\n"));
	}

	@Test
	public void howADeclarationIsWritten() {
		String text = "#version 300 es\n" +
				"#define PI 3.14159\n" +
				"#define  SAT(x)   clamp(x, 0.0,\\\n\t1.0)\n" +
				"uniform   vec3\tpointers[10];\n" +
				"const float a = max(1.0, 2.0), b, c[2] = float[2](a, b);\n" +
				"struct Ray { vec3 o; vec3 d; };\n" +
				"layout(location = 0) out vec4 fragColor;\n" +
				"float trace(Ray r,\n\t\tin /* c */ float t) { return t; }\n" +
				"void main(void) {}\n" +
				"vec2 f(vec2 v);\n";
		assertEquals(Arrays.asList(
						"#define PI 3.14159",
						"#define SAT(x) clamp(x, 0.0, 1.0)",
						"uniform vec3 pointers[10]",
						"const float a = max(1.0, 2.0)",
						"const float b",
						"const float c[2] = float[2](a, b)",
						"struct Ray",
						"layout(location = 0) out vec4 fragColor",
						"float trace(Ray r, in float t)",
						"void main(void)",
						"vec2 f(vec2 v)"),
				details(GlslKnowledge.of(text).symbols()));
		assertRanges(text, GlslKnowledge.of(text));
	}

	@Test
	public void parametersFieldsAndTypes() {
		String text = "struct Ray { vec3 o, d; highp float t[2]; };\n" +
				"float f(Ray r, in vec2 uv, const float w[3]) {}\n" +
				"#define MIX(a, b) mix(a, b, 0.5)\n" +
				"void main(void) {}\n" +
				"vec2 g(float, float y);\n" +
				"vec2 h(in float /* , */, S[2] s, highp vec3[2]);\n";
		List<Symbol> symbols = GlslKnowledge.of(text).symbols();
		assertEquals(Arrays.asList("FIELD o: vec3 o: vec3",
				"FIELD d: vec3 d: vec3",
				"FIELD t: highp float t[2]: float[]"), parts(symbols.get(0)));
		assertEquals(Arrays.asList("PARAMETER r: Ray r: Ray",
				"PARAMETER uv: in vec2 uv: vec2",
				"PARAMETER w: const float w[3]: float[]"),
				parts(symbols.get(1)));
		assertEquals("float", symbols.get(1).type());
		assertEquals(Arrays.asList("PARAMETER a: a: null",
				"PARAMETER b: b: null"), parts(symbols.get(2)));
		assertEquals(Arrays.asList(), parts(symbols.get(3)));
		// A parameter without a name is one all the same, in its place.
		assertEquals(Arrays.asList("PARAMETER : float: float",
				"PARAMETER y: float y: float"), parts(symbols.get(4)));
		assertEquals(Arrays.asList("PARAMETER : in float: float",
				"PARAMETER s: S[2] s: S[]", "PARAMETER : highp vec3[2]: vec3[]"),
				parts(symbols.get(5)));
		assertRanges(text, GlslKnowledge.of(text));
	}

	@Test
	public void ranges() {
		String text = "float x;\nvoid main() {\n}\n#define A 1\n" +
				"uniform float a, b;";
		List<Symbol> symbols = GlslKnowledge.of(text).symbols();
		// A declaration holds what declares it, up to the end of its
		// declarator; a function, its body.
		assertEquals("float x", range(text, symbols.get(0)));
		assertEquals("void main() {\n}", range(text, symbols.get(1)));
		assertEquals(14, symbols.get(1).start());
		assertEquals(18, symbols.get(1).end());
		assertEquals("#define A 1", range(text, symbols.get(2)));
		assertEquals("uniform float a", range(text, symbols.get(3)));
		assertEquals("b", range(text, symbols.get(4)));
	}

	@Test
	public void theCommentThatBelongsToADeclaration() {
		String text = "// About the file.\n" +
				"\n" +
				"// A disc: 1 inside,\n" +
				"// 0 outside.\n" +
				"float disc(vec2 p) { return 1.0; }\n" +
				"uniform float time; // seconds since load\n" +
				"/**\n * The light.\n * Unit length.\n */\n" +
				"const vec3 LIGHT = vec3(0.0, 1.0, 0.0); // not this\n" +
				"// Above wins.\n" +
				"#define STEPS 48 // not this either\n" +
				"#define FAR 40.0 // how far a ray goes\n" +
				"float none;\n" +
				"// Not about b: an empty line stands between.\n" +
				"\n" +
				"float b; /* behind b */\n" +
				"float f(float x) { // about the body\n}\n" +
				"// Not about c: a directive stands between.\n" +
				"#define C\n" +
				"float c; float d; // not about c, nor d\n" +
				"/* Two */ /* in one line. */\n" +
				"float e;\n";
		List<String> documentation = new ArrayList<>();
		for (Symbol s : GlslKnowledge.of(text).symbols()) {
			documentation.add(s.name() + ": " + s.documentation());
		}
		assertEquals(Arrays.asList(
				"disc: A disc: 1 inside, 0 outside.",
				"time: seconds since load",
				"LIGHT: The light. Unit length.",
				"STEPS: Above wins.",
				"FAR: how far a ray goes",
				"none: null",
				"b: behind b",
				"f: null",
				"C: Not about c: a directive stands between.",
				"c: null",
				"d: not about c, nor d",
				"e: Two in one line."), documentation);
	}

	// What an arm that is off declares the compiler does not see. What
	// an arm declares that a driver may compile, the tree tells without
	// a place, so it is not in the outline either.
	@Test
	public void declarationsInsideConditionals() {
		assertEquals(Arrays.asList(
						"VARIABLE low",
						"VARIABLE other"),
				outline("#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
						"float high;\n" +
						"#if Q > 1\n" +
						"#define Q 2\n" +
						"#endif\n" +
						"#else\n" +
						"float low;\n" +
						"#endif\n" +
						"float other;\n"));
		assertEquals(Arrays.asList(
						"VARIABLE enabled",
						"VARIABLE inElse",
						"VARIABLE after"),
				outline("// float commented;\n" +
						"/* void hidden() {} */\n" +
						"float enabled;\n" +
						"#if 0\n" +
						"float disabled;\n" +
						"#define DISABLED\n" +
						"#else\n" +
						"float inElse;\n" +
						"#endif\n" +
						"float after;\n"));
	}

	// A macro that declares is read where it is invoked.
	@Test
	public void declarationsAMacroMakes() {
		String text = "#define DECLARE(type, name) type name;\n" +
				"#define LONG \\\n\tfloat inMacro;\n" +
				"DECLARE(float, made)\n" +
				"LONG\n" +
				"void main() {}\n";
		List<Symbol> symbols = GlslKnowledge.of(text).symbols();
		assertEquals(Arrays.asList("MACRO DECLARE", "MACRO LONG",
				"VARIABLE made", "VARIABLE inMacro", "FUNCTION main"),
				outline(text));
		// Where Go to definition goes: the name as the macro is given it,
		// or as its text writes it.
		assertEquals(text.indexOf("made"), symbols.get(2).start());
		assertEquals(text.indexOf("inMacro"), symbols.get(3).start());
	}

	@Test
	public void structWithAnInstanceName() {
		assertEquals(Arrays.asList(
						"TYPE Light",
						"VARIABLE sun",
						"TYPE Material",
						"UNIFORM lamp",
						"VARIABLE anonymous",
						"UNIFORM colour",
						"UNIFORM block"),
				outline("#version 300 es\n" +
						"struct Light { vec3 color; float power; } sun;\n" +
						"uniform struct Material { vec3 albedo; } lamp;\n" +
						"struct { int a; } anonymous;\n" +
						"uniform Loose { vec4 colour; };\n" +
						"uniform Named { vec4 inside; } block;\n"));
		String anonymous = "void main() {\n\tstruct { float v; } a, b;\n\ta.v = b.v;\n}\n";
		Knowledge known = GlslKnowledge.of(anonymous);
		assertEquals(Arrays.asList("struct { float v; } b"), details(known.at(
				anonymous.indexOf("b.v"), "b")));
		assertEquals(Arrays.asList("FIELD v"), outline(known.at(
				anonymous.indexOf("v = b"), "v")));
		String text = "#version 300 es\nuniform Named { vec4 inside; } block;\n" +
				"uniform Many { float f; } many[2];\n" +
				"layout(std140) uniform n /* { */ { float nf; } ni;\n";
		List<Symbol> symbols = GlslKnowledge.of(text).symbols();
		assertEquals("uniform Named block", symbols.get(0).detail());
		assertEquals(Arrays.asList("FIELD inside: vec4 inside: vec4"),
				parts(symbols.get(0)));
		assertEquals("UNIFORM many: uniform Many many: Many[]", symbols.get(1).kind() +
				" " + symbols.get(1).name() + ": " + symbols.get(1).detail() + ": " +
				symbols.get(1).type());
		// The block's name is the word before its brace, not an "n" of
		// what qualifies it.
		assertEquals("UNIFORM layout(std140) uniform n ni", symbols.get(2).kind() + " " +
				symbols.get(2).detail());
	}

	@Test
	public void macros() {
		String text = "#define SQUARE(x) ((x) * (x))\n" +
				"# /* c */ define EMPTY\n" +
				"#define texture texture2D\n" +
				"#define NONE() 0\n";
		assertEquals(Arrays.asList("MACRO SQUARE", "MACRO EMPTY",
				"MACRO texture", "MACRO NONE"), outline(text));
		assertEquals(Arrays.asList("#define SQUARE(x) ((x) * (x))",
				"# define EMPTY", "#define texture texture2D",
				"#define NONE() 0"), details(GlslKnowledge.of(text).symbols()));
		assertRanges(text, GlslKnowledge.of(text));
		// A parameter is where its list writes it, not in a comment.
		String commented = "#define H(/* x */ x) x\n";
		assertEquals(commented.indexOf("x)"), GlslKnowledge.of(commented)
				.at(commented.lastIndexOf("x"), "x").get(0).start());
	}

	@Test
	public void unfinishedCode() {
		// A body that does not end: the tree reads what is in it as it
		// reads it for completion, here outside of functions.
		assertEquals(Arrays.asList("VARIABLE a", "FUNCTION f", "VARIABLE b"),
				outline("float a;\nvoid f() {\n\tfloat b;\n\tif (a > 0.0) {\n"));
		assertEquals(Arrays.asList("FUNCTION f"), outline("vec3 f(vec3"));
		assertEquals(Arrays.asList(), outline("x = y\nz = 1;"));
		assertEquals(Arrays.asList(), outline(""));
		assertEquals(Arrays.asList("FUNCTION f"), outline("vec3\nvoid f() {}"));
	}

	@Test
	public void prototypeAndDefinition() {
		String text = "vec3 shade(vec3 p);\n" +
				"void main() { gl_FragColor = vec4(shade(vec3(0.0)), 1.0); }\n" +
				"vec3 shade(vec3 p, float t) { return p; }\n" +
				"vec4 shade(vec4 p) { return p; }\n" +
				"void g() { shade(vec4(0.0)); }\n";
		assertEquals(Arrays.asList("FUNCTION shade", "FUNCTION main",
				"FUNCTION shade", "FUNCTION shade", "FUNCTION g"),
				outline(text));
		Knowledge knowledge = GlslKnowledge.of(text);
		// A function answers with every form it is declared in, those
		// the call may mean first: declared before it, with as many
		// parameters as it has arguments.
		int call = text.indexOf("shade(vec3(0.0))");
		assertEquals(Arrays.asList("vec3 shade(vec3 p)",
				"vec3 shade(vec3 p, float t)", "vec4 shade(vec4 p)"),
				details(knowledge.at(call, "shade")));
		assertEquals(Arrays.asList("vec3 shade(vec3 p)", "vec4 shade(vec4 p)",
				"vec3 shade(vec3 p, float t)"), details(knowledge.at(
				text.indexOf("shade(vec4(0.0))") + 5, "shade")));
		assertEquals(Arrays.asList("vec3 shade(vec3 p, float t)",
				"vec3 shade(vec3 p)", "vec4 shade(vec4 p)"), details(knowledge.at(
				text.indexOf("shade(vec3 p, float"), "shade")));
		// A parameter where its function is, not elsewhere.
		assertEquals(Arrays.asList("float t"), details(knowledge.at(
				text.indexOf("return"), "t")));
		assertEquals(Arrays.asList(), details(knowledge.at(call, "t")));
	}

	// Where the name stands, the tree says what it means: a local hides
	// a global, a parameter of a macro is one in its line, a field is
	// what its struct declares. Where it does not, what the compiler
	// sees there; from outside, what the text declares by that name.
	@Test
	public void whatANameMeans() {
		String text = "#define SAT(x) clamp(x, 0.0, 1.0)\n" +
				"struct Light { vec3 color; };\n" +
				"uniform Light sun;\n" +
				"float speed;\n" +
				"float f(float time) {\n" +
				"\tvec3 speed = vec3(time);\n" +
				"\treturn speed.x + sun.color.r;\n" +
				"}\n" +
				"void main() { gl_FragColor = vec4(speed); }\n";
		Knowledge known = GlslKnowledge.of(text);
		int local = text.indexOf("speed.x");
		assertEquals(Arrays.asList("vec3 speed"), details(known.at(local, "speed")));
		assertEquals(Arrays.asList("vec3 speed"), details(known.at(local + 5,
				"speed")));
		assertEquals(Arrays.asList("float speed"), details(known.at(
				text.indexOf("vec4(speed)") + 5, "speed")));
		assertEquals(Arrays.asList("x"), names(known.at(text.indexOf("(x, 0.0")
				+ 1, "x")));
		assertEquals(Arrays.asList("x"), names(known.at(text.indexOf("(x)")
				+ 1, "x")));
		assertEquals(Arrays.asList("FIELD color"), outline(known.at(
				text.indexOf("color.r"), "color")));
		assertEquals(Arrays.asList("MACRO SAT"), outline(known.at(
				text.indexOf("SAT"), "SAT")));
		// Not written there, or in a comment: seen there, else by the
		// name.
		assertEquals(Arrays.asList("vec3 speed"), details(known.at(
				text.indexOf("return"), "speed")));
		String commented = text.replace("\treturn", "\t// the speed\n\treturn");
		assertEquals(Arrays.asList("vec3 speed"), details(GlslKnowledge.of(
				commented).at(commented.indexOf("speed\n"), "speed")));
		assertEquals(Arrays.asList("float speed"), details(known.at(-1,
				"speed")));
		assertEquals(Arrays.asList("float speed"), details(known.at(0,
				"speed")));
		assertEquals(Arrays.asList(), known.at(-1, "time"));
		// At the very start and the very end of a text.
		String edge = "float a;\nvoid main() { a = 1.0; } float b";
		Knowledge edges = GlslKnowledge.of(edge);
		assertEquals(Arrays.asList("FUNCTION main"), outline(edges.at(
				edge.indexOf("main"), "main")));
		assertEquals(Arrays.asList("VARIABLE b"), outline(edges.at(
				edge.length(), "b")));
		assertEquals(Arrays.asList("VARIABLE a"), outline(edges.at(
				edge.indexOf("a = 1.0") + 1, "a")));
	}

	// Where the tree says a name is not compiled, as in an arm that is
	// off or undecided, or a #pragma, what is seen there answers, as in
	// a comment.
	@Test
	public void aNameInALineThatIsNotCompiled() {
		String text = "uniform vec2 resolution;\nfloat g;\n" +
				"#if 0\nvoid old() { g = 1.0; }\n#endif\n" +
				"#ifdef GL_OES_standard_derivatives\n" +
				"void aa() { resolution.x; }\n#endif\n" +
				"#pragma g\n";
		Knowledge known = GlslKnowledge.of(text);
		assertEquals(Arrays.asList("float g"), details(known.at(
				text.indexOf("g = 1.0"), "g")));
		assertEquals(Arrays.asList("uniform vec2 resolution"), details(known.at(
				text.indexOf("resolution.x"), "resolution")));
		assertEquals(Arrays.asList("float g"), details(known.at(
				text.lastIndexOf("g"), "g")));
	}

	// A name in a macro's text means once per invocation; Look up tells
	// each declaration once.
	@Test
	public void aNameInAMacroInvokedOften() {
		String text = "float f(float v) { return v; }\n#define CALL(v) f(v)\n" +
				"void main() { CALL(1.0); CALL(2.0); CALL(3.0); }\n";
		assertEquals(Arrays.asList("float f(float v)"), details(GlslKnowledge
				.of(text).at(text.indexOf("f(v)"), "f")));
	}

	// A knowledge a key behind the text: where the key moved the name
	// within itself, it is read where it stands; else what is seen
	// there answers.
	@Test
	public void aKnowledgeAKeyBehind() {
		String old = "float speed;\nvoid main() {\n\tvec3 speed = vec3(1.0);\n" +
				"\tspeed.x;\n}\n";
		Knowledge known = GlslKnowledge.of(old);
		String now = "x" + old;
		int use = now.indexOf("speed.x");
		assertEquals(Arrays.asList("vec3 speed"), details(known.at(use, "speed")));
		assertEquals(Arrays.asList("vec3 speed"), details(known.at(use + 5,
				"speed")));
		assertEquals(Arrays.asList("float speed"), details(known.at(
				now.indexOf("speed;"), "speed")));
	}

	// Chinese text has no spaces, an address is one word and an emoji two
	// chars: each is cut where a line may break, never to the first word
	// and never in half a pair.
	@Test
	public void aLongCommentIsCutWhereALineMayBreak() {
		for (String comment : new String[]{
				"FBM " + "\u566a\u58f0\u51fd\u6570\u3002".repeat(600),
				"See https://example.com/" + "a".repeat(3000),
				"\ud83d\ude00".repeat(1500),
				"a" + "\ud83d\ude00".repeat(1500)}) {
			String cut = GlslKnowledge.of("// " + comment + "\nfloat a;\n")
					.symbols().get(0).documentation();
			assertTrue(cut, cut.length() > 500 && cut.length() <= 1000 &&
					cut.endsWith("\u2026"));
			assertTrue(cut, comment.startsWith(cut.substring(0,
					cut.length() - 1)));
			assertTrue(cut, !Character.isHighSurrogate(
					cut.charAt(cut.length() - 2)));
		}
	}

	@Test
	public void theFilesATextIncludes() {
		String text = "#include \"lib/noise.glsl\"\n" +
				"#pragma se input \"paper.png\" filter=linear\n" +
				"#pragma other \"not a file\"\n" +
				"#if 0\n#include \"../off.glsl\"\n#endif\n" +
				"#ifdef GL_FRAGMENT_PRECISION_HIGH\n#include \"maybe.glsl\"\n#endif\n" +
				"#include <angle>\n";
		List<String> links = new ArrayList<>();
		for (Symbol s : GlslKnowledge.of(text).links()) {
			links.add(s.kind() + " " + s.name() + " " +
					text.substring(s.start(), s.end()));
		}
		assertEquals(Arrays.asList(
				"INCLUDE lib/noise.glsl lib/noise.glsl",
				"INCLUDE maybe.glsl maybe.glsl",
				"INCLUDE angle angle"), links);
	}

	// Every symbol lies in the text, its name is where it says, and
	// symbols come in the order they start.
	private static void assertRanges(String text, Knowledge knowledge) {
		int from = 0;
		for (Symbol s : knowledge.symbols()) {
			assertEquals(text, s.name(), text.substring(s.start(), s.end()));
			assertTrue(text, from <= s.from() && s.from() <= s.start() &&
					s.end() <= s.to() && s.to() <= text.length());
			from = s.from();
			for (Symbol part : s.parts()) {
				assertEquals(text, part.name(), text.substring(part.start(),
						part.end()));
				assertTrue(text, s.from() <= part.from() &&
						part.from() <= part.start() &&
						part.end() <= part.to() && part.to() <= s.to());
			}
			assertNull(s.file());
		}
	}

	private static String range(String text, Symbol symbol) {
		return text.substring(symbol.from(), symbol.to());
	}

	private static List<String> parts(Symbol symbol) {
		List<String> parts = new ArrayList<>();
		for (Symbol part : symbol.parts()) {
			parts.add(part.kind() + " " + part.name() + ": " +
					part.detail() + ": " + part.type());
		}
		return parts;
	}

	private static List<String> details(List<Symbol> symbols) {
		List<String> details = new ArrayList<>();
		for (Symbol symbol : symbols) {
			details.add(symbol.detail());
		}
		return details;
	}

	private static List<String> names(List<Symbol> symbols) {
		List<String> names = new ArrayList<>();
		for (Symbol symbol : symbols) {
			names.add(symbol.name());
		}
		return names;
	}

	private static List<String> outline(List<Symbol> symbols) {
		List<String> result = new ArrayList<>();
		for (Symbol symbol : symbols) {
			result.add(symbol.kind() + " " + symbol.name());
		}
		return result;
	}

	private static List<String> outline(String text) {
		return outline(GlslKnowledge.of(text).symbols());
	}
}
