package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import de.markusfisch.android.shadereditor.widget.DocsSheet;
import de.markusfisch.android.shadereditor.project.IncludedNames;
import de.markusfisch.android.shadereditor.project.IncludedNamesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.syntax.GlslDocs;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;

/** What Look up and the row's fix add for the app's uniforms. */
public class WordDocsTest {
	@Test
	public void addsWhatAddUniformAdds() {
		assertEquals("uniform float time;",
				WordDocs.statement(WordDocs.uniform("time")));
		assertEquals("uniform sampler2D backbuffer;",
				WordDocs.statement(WordDocs.uniform("backbuffer")));
		assertNull(WordDocs.uniform("smoothstep"));
	}

	@Test
	public void fixesAnUndeclaredUniformOfTheApp() {
		assertEquals("time", only(WordDocs.undeclaredUniforms(List.of(
				"'time' : undeclared identifier"), Knowledge.NONE)));
		assertEquals("touch", only(WordDocs.undeclaredUniforms(List.of(
				"'x' : syntax error",
				"use of undeclared identifier 'touch'"), Knowledge.NONE)));
		// Not one of the app's, not undeclared, or declared after all.
		assertTrue(WordDocs.undeclaredUniforms(List.of(
				"'timeScale' : undeclared identifier"), Knowledge.NONE)
				.isEmpty());
		assertTrue(WordDocs.undeclaredUniforms(List.of(
				"'time' : redefinition"), Knowledge.NONE).isEmpty());
		String text = "float time;\n";
		assertTrue(WordDocs.undeclaredUniforms(List.of(
						"'time' : undeclared identifier"),
				GlslKnowledge.of(text)).isEmpty());
		// A parameter of the first function is no declaration.
		assertEquals("time", only(WordDocs.undeclaredUniforms(List.of(
						"'time' : undeclared identifier"),
				GlslKnowledge.of("float f(float time) { return time; }\n" +
						"void main() { gl_FragColor = vec4(time); }\n"))));
	}

	@Test
	public void fixesAllUndeclaredUniformsOfALineOnceInTheirOrder() {
		List<String> uniforms = WordDocs.undeclaredUniforms(List.of(
				"'cameraOrientation' : undeclared identifier",
				"'cameraAddent' : undeclared identifier",
				"'cameraOrientation' : undeclared identifier"),
				Knowledge.NONE);
		assertEquals(List.of("cameraOrientation", "cameraAddent"), uniforms);
	}

	// The samples of sound are declared as Add to shader declares them.
	@Test
	public void addsTheSamplesAsAddToShaderDoes() {
		for (String word : new String[]{"microphoneSamples", "soundSamples",
				"playbackSamples"}) {
			assertEquals(word, only(WordDocs.undeclaredUniforms(List.of(
					"'" + word + "' : undeclared identifier"),
					Knowledge.NONE)));
			assertEquals(UniformMicrophonePageFragment.samples(word),
					WordDocs.statement(word));
		}
	}

	@Test
	public void joinsWithCommasAndAnd() {
		String and = "%1$s and %2$s";
		assertEquals("", WordDocs.joinAnd(List.of(), and));
		assertEquals("a", WordDocs.joinAnd(List.of("a"), and));
		assertEquals("a and b", WordDocs.joinAnd(List.of("a", "b"), and));
		assertEquals("a, b and c",
				WordDocs.joinAnd(List.of("a", "b", "c"), and));
	}

	private static String only(List<String> uniforms) {
		assertEquals(1, uniforms.size());
		return uniforms.get(0);
	}

	@Test
	public void writesOwnDeclarationsAsTheSheetShowsThem() {
		String text = "struct Ray { vec3 o, d; float t; };\n" +
				"float f(float x);\n" +
				"float f(vec2 p) { return p.x; }\n" +
				"#define SAT(x) clamp(x, 0.0, 1.0)\n";
		GlslKnowledge known = GlslKnowledge.of(text);
		assertEquals("struct Ray {\n  vec3 o;\n  vec3 d;\n  float t;\n}",
				WordDocs.code(known.at(-1, "Ray")));
		// A function with every form, each in a line.
		assertEquals("float f(float x)\nfloat f(vec2 p)",
				WordDocs.code(known.at(-1, "f")));
		assertEquals("#define SAT(x) clamp(x, 0.0, 1.0)",
				WordDocs.code(known.at(-1, "SAT")));
	}

	// A prototype and its definition are one form; an overload is its
	// own.
	@Test
	public void writesAPrototypeAndItsDefinitionOnce() {
		GlslKnowledge known = GlslKnowledge.of("float tri(float x);\n" +
				"float tri(float x) { return abs(fract(x) - 0.5); }\n" +
				"float wave(float x);\n" +
				"float wave(float x) { return x; }\n" +
				"vec2 wave(vec2 x) { return x; }\n");
		assertEquals("float tri(float x)",
				WordDocs.code(known.at(-1, "tri")));
		assertEquals("float wave(float x)\nvec2 wave(vec2 x)",
				WordDocs.code(known.at(-1, "wave")));
	}

	// The form the strip shows is chosen by the argument the caret is
	// in: the first with that many parameters.
	@Test
	public void choosesAFormByTheArgumentCount() {
		List<WordDocs.Form> forms = List.of(
				form("T atan(T y_over_x)"), form("T atan(T y, T x)"),
				form("float f(float a, float b, float c)"));
		List<String> none = List.of();
		assertEquals(List.of("y_over_x"), WordDocs.form(forms, 0, none, Map.of()));
		assertEquals(List.of("y", "x"), WordDocs.form(forms, 1, none, Map.of()));
		assertEquals(List.of("a", "b", "c"), WordDocs.form(forms, 2, none, Map.of()));
		// More arguments than any form takes: the longest.
		assertEquals(List.of("a", "b", "c"), WordDocs.form(forms, 5, none, Map.of()));
		assertNull(WordDocs.form(List.of(), 0, none, Map.of()));
	}

	// Among the forms with that many parameters, the first that takes
	// the arguments written so far.
	@Test
	public void choosesAFormByTheArgumentTypes() {
		List<WordDocs.Form> mix = List.of(form("T mix(T x, T y, T a)"),
				form("T mix(T x, T y, float a)"),
				form("T mix(T x, T y, B a)"));
		assertEquals("T T T", types(mix, 2, "vec3", "vec3"));
		assertEquals("T T float", types(mix, 2, "vec3", "vec3", "float"));
		assertEquals("T T T", types(mix, 2, "float", "float", "float"));
		assertEquals("T T B", types(mix, 2, "vec3", "vec3", "bvec3"));
		// What is not known fits, and what no form takes shows the
		// first with that many parameters.
		assertEquals("T T T", types(mix, 2, null, "vec3", null));
		assertEquals("T T T", types(mix, 1, "vec3", "vec2"));
		List<WordDocs.Form> own = List.of(form("float sd(vec2 p, float r)"),
				form("float sd(vec3 p, float r)"),
				form("float sd(vec3 p, vec3 size, float round)"));
		assertEquals("vec2 float", types(own, 0));
		assertEquals("vec2 float", types(own, 0, "vec2"));
		assertEquals("vec3 float", types(own, 1, "vec3"));
		assertEquals("vec3 vec3 float", types(own, 1, "vec3", "vec3"));
		assertEquals("vec3 vec3 float", types(own, 2, null, null));
		assertEquals(List.of("float", "vec3"), GlslDocs.parameterTypes(
				"float f(in float a, const highp vec3 b)"));
		// The size of an array counts where both write it.
		List<WordDocs.Form> arrays = List.of(
				new WordDocs.Form(List.of("wrong"), List.of("vec4[3]")),
				new WordDocs.Form(List.of("right"), List.of("vec2[2]")),
				new WordDocs.Form(List.of("short"), List.of("vec2[1]")));
		assertEquals("vec2[2]", types(arrays, 0, "vec2[]"));
		assertEquals("vec2[1]", types(arrays, 0, "vec2[1]"));
		assertEquals("vec4[3]", types(arrays, 0, "vec3[]"));
		// A macro whose text is a type stands for it.
		List<WordDocs.Form> gather = List.of(
				form("void gather(Pixel v, Pixel c, out float e)"),
				form("Pixel gather(Pixel v, float c)"));
		assertEquals("Pixel float", typesWith(Map.of("Pixel", "vec4"),
				gather, 1, "vec4", "float"));
		assertEquals("Pixel Pixel float", types(gather, 1, "vec4",
				"float"));
	}

	private static WordDocs.Form form(String declaration) {
		return new WordDocs.Form(GlslDocs.parameterNames(declaration),
				GlslDocs.parameterTypes(declaration));
	}

	// The types of the form chosen, to tell forms of the same names
	// apart.
	private static String types(List<WordDocs.Form> forms, int argument,
			String... types) {
		return typesWith(Map.of(), forms, argument, types);
	}

	// The strip says Uses where Definition would list the uses.
	@Test
	public void theCaretOnTheNameOfItsOwnDeclarationIsOnIt() {
		String text = "float noise(vec2 p) { return p.x; }\n" +
				"void main() { gl_FragColor = vec4(noise(vec2(1.0))); }\n";
		Knowledge known = GlslKnowledge.of(text);
		int at = text.indexOf("noise");
		assertTrue(WordDocs.onDeclaration(known.at(at, "noise"), at));
		assertTrue(WordDocs.onDeclaration(known.at(at, "noise"), at + 5));
		int call = text.lastIndexOf("noise");
		assertFalse(WordDocs.onDeclaration(known.at(call, "noise"), call));
		assertFalse(WordDocs.onDeclaration(known.at(at, "noise"),
				at + 6));
	}

	@Test
	public void aMacroAndSeveralFormsKeepDefinition() {
		String macro = "#define noise 1.0\nvoid main() { float x = noise; }\n";
		int at = macro.indexOf("noise");
		assertFalse(WordDocs.onDeclaration(
				GlslKnowledge.of(macro).at(at, "noise"), at));
		String forms = "float f(float x);\nfloat f(float x) { return x; }\n";
		assertFalse(WordDocs.onDeclaration(
				GlslKnowledge.of(forms).at(6, "f"), 6));
	}

	// As above, with the macros that stand for types.
	private static String typesWith(Map<String, String> aliases,
			List<WordDocs.Form> forms, int argument, String... types) {
		List<String> names = WordDocs.form(forms, argument,
				java.util.Arrays.asList(types), aliases);
		for (WordDocs.Form form : forms) {
			if (form.names() == names) {
				return String.join(" ", form.types());
			}
		}
		return null;
	}

	@Test
	public void aLocalIsWhatItsFunctionDeclares() {
		String text = "uniform float time;\nfloat speed;\n" +
				"float f(float time) {\n\tvec3 speed = vec3(time);\n" +
				"\treturn speed.x;\n}\n" +
				"void main() {\n\tgl_FragColor = vec4(time * speed);\n}\n";
		Knowledge known = GlslKnowledge.of(text);
		int inF = text.indexOf("return speed") + 7;
		int inMain = text.indexOf("time * speed");
		// In f, both names are its own: a parameter named like one of
		// the app's uniforms, a local named like a global.
		assertTrue(WordDocs.isLocal(known, text.indexOf("vec3(time)") + 5,
				"time"));
		assertTrue(WordDocs.isLocal(known, inF, "speed"));
		assertEquals("vec3", known.at(inF, "speed").get(0).type());
		assertEquals("vec3 speed", known.at(inF, "speed").get(0).detail());
		// Also where they are declared.
		assertTrue(WordDocs.isLocal(known, text.indexOf("time) {"), "time"));
		assertTrue(WordDocs.isLocal(known, text.indexOf("speed = vec3"),
				"speed"));
		// In main they are what the file declares.
		assertFalse(WordDocs.isLocal(known, inMain, "time"));
		assertFalse(WordDocs.isLocal(known, inMain + 7, "speed"));
		assertEquals("float", known.at(inMain + 7, "speed").get(0).type());
		assertFalse(WordDocs.isLocal(known, inMain, "missing"));
		assertFalse(WordDocs.isLocal(Knowledge.NONE, 3, "time"));
	}

	@Test
	public void anIncludeFileShowsEachFunctionWithItsFirstSentence() {
		DocsSheet.Content content = WordDocs.file(
				ProjectPath.of("lib/noise/noise.glsl"), "Noise.",
				List.of(function("float top()", "Noise. And more."),
						function("float hash(vec2 p)",
								"A number in 0..1, e.g. for p. It repeats."),
						symbol(Knowledge.Kind.MACRO, "#define N 4", null),
						function("float bare(float x)", null),
						function("float bare(float x)", null)));
		assertEquals("noise.glsl", content.word());
		assertEquals("lib/noise/noise.glsl", content.kind());
		assertEquals("Noise.", content.text());
		assertEquals(List.of(new DocsSheet.Function(null, "float top()"),
				new DocsSheet.Function("A number in 0..1, e.g. for p.",
						"float hash(vec2 p)"),
				new DocsSheet.Function(null, "float bare(float x)")),
				content.functions());
	}

	@Test
	public void anIncludeFileWithNothingToSayHasNoSheet() {
		ProjectPath path = ProjectPath.of("a.glsl");
		assertNull(WordDocs.file(path, null, List.of()));
		assertNull(WordDocs.file(path, null, List.of(
				symbol(Knowledge.Kind.UNIFORM, "uniform float t", null))));
		assertEquals(List.of(), WordDocs.file(path, "Only a comment.",
				List.of()).functions());
	}

	@Test
	public void aPrototypeDoesNotHideTheComment() {
		assertEquals(List.of(new DocsSheet.Function("Doubles x.",
				"float f(float x)")), functions("float f(float x);" +
				"\n\n// Doubles x.\nfloat f(float x) { return 2.0 * x; }\n"));
	}

	@Test
	public void aHeaderWithCodeIsNotSaidAgainByTheFunctionBelow() {
		DocsSheet.Content content = WordDocs.file(ProjectPath.of("a.glsl"),
				"Call it so:\n```\nfloat n = a();\n```", List.of(
						function("float a()",
								"Call it so: float n = a();")));
		assertEquals(List.of(new DocsSheet.Function(null, "float a()")),
				content.functions());
	}

	@Test
	public void aHeaderWithCodeHidesOnlyItsOwnComment() {
		// Another comment, though it begins with the same words.
		assertEquals(List.of(new DocsSheet.Function("Noise in the plane.",
				"float a()")), functions("// Noise\n//   x = a();\n\n" +
				"// Noise in the plane.\nfloat a() { return 1.0; }\n"));
		// The function's comment is the header, however its code is read.
		for (String comment : List.of(
				"// Call it so:\n//   x = a();\n",
				"// ```glsl\n// x = a();\n// ```\n",
				"// ```\n// x = a();\n// ```\n// More of it.\n",
				"/** Call it so:\n *   x = a() * b * c;\n */\n",
				"/**\n * ```glsl\n * x = a() * b * c;\n * ```\n */\n")) {
			assertEquals(comment, List.of(new DocsSheet.Function(null,
					"float a()")), functions(comment +
					"float a() { return 1.0; }\n"));
		}
	}

	@Test
	public void aCommentThatBeginsAsTheHeaderIsShown() {
		assertEquals(List.of(new DocsSheet.Function(null, "float a()"),
				new DocsSheet.Function("Noise in two dimensions.",
						"float noise(vec2 p)")), functions("// Noise\n\n" +
				"float a() { return 1.0; }\n\n" +
				"// Noise in two dimensions.\n" +
				"float noise(vec2 p) { return p.x; }\n"));
	}

	@Test
	public void aCommentOfManyLinesIsOneSentenceOfWholeWords() {
		assertEquals(List.of(new DocsSheet.Function("A number in 0..1 for " +
				"each p; float arithmetic only, so it works.",
				"float a(vec2 p)")), functions("#define N\n" +
				"/* A number in 0..1 for each p;\n * float arithmetic only,\n" +
				" * so it works. More. */\nfloat a(vec2 p) { return p.x; }\n"));
		String endless = functions("#define N\n// " + "word ".repeat(900) +
				"\nfloat a() { return 1.0; }\n").get(0).text();
		assertTrue(endless, endless.length() <= 1000 &&
				endless.endsWith(" word\u2026"));
	}

	private static List<DocsSheet.Function> functions(String library) {
		IncludedNames read = IncludedNamesTest.read("main.frag", "main.frag",
				"#include \"a.glsl\"\nvoid main() {}\n", "a.glsl", library);
		ProjectPath path = ProjectPath.of("a.glsl");
		return WordDocs.file(path, read.header(path), read.declared(path))
				.functions();
	}

	@Test
	public void aSentenceEndsOnlyWhereAnotherMayStart() {
		assertEquals("No stop", WordDocs.sentence("No stop"));
		assertEquals("Is it? ", (WordDocs.sentence("Is it? Yes.") + " "));
		assertEquals("\u5149\u3002", WordDocs.sentence("\u5149\u3002\u5f71"));
		assertEquals("Version 1.5 of it, i.e. this.",
				WordDocs.sentence("Version 1.5 of it, i.e. this. Then."));
		assertEquals("", WordDocs.sentence(""));
	}

	private static Knowledge.Symbol function(String detail, String comment) {
		return symbol(Knowledge.Kind.FUNCTION, detail, comment);
	}

	private static Knowledge.Symbol symbol(Knowledge.Kind kind, String detail,
			String comment) {
		return new Knowledge.Symbol("f", kind, detail, comment, null, 0, 0, 0,
				0, List.of(), null);
	}
}
