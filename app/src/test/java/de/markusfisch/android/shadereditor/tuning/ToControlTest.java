package de.markusfisch.android.shadereditor.tuning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The number at "‸" in the text becomes a control; every result that is a
// whole shader is read as the app reads it, and one Undo takes it back.
public class ToControlTest {
	private static final String HEAD = "precision highp float;\n\n";
	private static final String MAIN = "void main() {\n" +
			"\tgl_FragColor = vec4(1);\n}\n";

	@Test
	public void aNumberInAnExpressionGetsAConstantBehindTheHead() {
		Control made = check(HEAD + "uniform float time;\n\n" +
				"// Soft.\nfloat glow(float d) {\n\treturn d * ‸0.3;\n}\n" +
				MAIN, "precision highp float;\n\nuniform float time;\n\n" +
				"#pragma se control min=0 max=1\nconst float GLOW = 0.3;\n\n" +
				"// Soft.\nfloat glow(float d) {\n\treturn d * GLOW;\n}\n" +
				MAIN);
		assertEquals("Glow", made.name());
	}

	@Test
	public void itStandsBehindTheControlsBefore() {
		check(HEAD + "#pragma se control min=0 max=1\n" +
				"const float SEA = 0.5; // high\n\nfloat glow = ‸0.3;\n" + MAIN,
				HEAD + "#pragma se control min=0 max=1\n" +
				"const float SEA = 0.5; // high\n" +
				"#pragma se control min=0 max=1\nconst float GLOW = 0.3;\n\n" +
				"float glow = GLOW;\n" + MAIN);
	}

	// Its name has all its uses already.
	@Test
	public void aConstantThatIsTheNumberGetsTheLine() {
		check(HEAD + "  const  highp float GLOW_SIZE=‸0.3 ; // wide\n" + MAIN,
				HEAD + "  #pragma se control min=0 max=1\n" +
				"  const  highp float GLOW_SIZE=0.3 ; // wide\n" + MAIN);
		check(HEAD + "const int STEPS = ‸5;\n" + MAIN, HEAD +
				"#pragma se control min=0 max=10\nconst int STEPS = 5;\n" +
				MAIN);
	}

	@Test
	public void aDefineThatIsTheNumberBecomesAConstant() {
		check(HEAD + "#define GLOW ‸-1.25 // dark\nfloat f = GLOW;\n" + MAIN,
				HEAD + "#pragma se control min=-5 max=5\n" +
				"const float GLOW = -1.25; // dark\nfloat f = GLOW;\n" + MAIN);
		check(HEAD + "#define GLOW (‸0.5)\n" + MAIN, HEAD +
				"#pragma se control min=0 max=1\nconst float GLOW = 0.5;\n" +
				MAIN);
		// Of a longer body only the number.
		check(HEAD + "#define SAT(x) clamp(x, 0.0, ‸0.9)\n" + MAIN, HEAD +
				"#define SAT(x) clamp(x, 0.0, VALUE)\n\n" +
				"#pragma se control min=0 max=2\nconst float VALUE = 0.9;\n\n" +
				MAIN);
	}

	@Test
	public void whereNoControlCanBe() {
		for (String text : new String[]{
				"float a[‸3];", "float f() { return a[‸1]; }",
				"const int N = ‸3;\nfloat a[N];",
				"const int N = ‸3;\nfloat a[2 * N + 1];",
				"#define N ‸3\n#if N > 2\n#endif\n",
				"#define N ‸3\nprecision highp float;\n",
				"uint a = ‸3u;",
				"layout(location = ‸0) in vec2 a;",
				"void f() { for (int i = 0; i < 5; i += ‸1) {} }",
				"void f() { switch (a) { case ‸1: break; } }",
				"// ‸0.3\n", "float f = ‸1e39;"}) {
			assertNull(text, of(text, null));
		}
		// A bound of a loop can be one, and is never 0.
		check(HEAD + "void f() {\n\tfor (int i = 0; i < ‸5; ++i) {}\n}\n" +
				MAIN, HEAD + "#pragma se control min=1 max=10\n" +
				"const int VALUE = 5;\n\n" +
				"void f() {\n\tfor (int i = 0; i < VALUE; ++i) {}\n}\n" + MAIN);
	}

	@Test
	public void oneThatIsAControlStays() {
		for (String text : new String[]{
				"#pragma se control min=0 max=1\n// how wide\n\n" +
						"const float GLOW = ‸0.3;\n",
				"#pragma se control\n" +
						"const vec3 GLOW = vec3(0.1, ‸0.2, 0.3);\n"}) {
			ToControl same = of(text, null);
			assertNotNull(same);
			assertEquals("GLOW", same.constant());
			assertTrue(same.edits().isEmpty());
		}
	}

	@Test
	public void signsExponentsAndHowANumberIsWritten() {
		range("1e-3", "min=0 max=0.002", "1e-3");
		range("2.5E4", "min=0 max=50000", "2.5E4");
		range("1e-30", "min=0 max=2E-30", "1e-30");
		range("3e38", "min=0 max=3.4E+38", "3e38");
		range(".5", "min=0 max=1", ".5");
		range("7.", "min=0 max=20", "7.");
		range("-0.25", "min=-0.5 max=0.5", "-0.25");
		range("0.0", "min=-1 max=1", "0.0");
		range("960.0", "min=0 max=2000", "960.0");
		// After an operator its minus is no sign, and after a word a space
		// keeps the name apart.
		check(HEAD + "float f(float y) {\n\treturn y-‸5.0;\n}\n" + MAIN, HEAD +
				"#pragma se control min=0 max=10\nconst float VALUE = 5.0;\n\n" +
				"float f(float y) {\n\treturn y-VALUE;\n}\n" + MAIN);
		check(HEAD + "float glow() {\n\treturn‸-1.;\n}\n" + MAIN, HEAD +
				"#pragma se control min=-2 max=2\nconst float GLOW = -1.;\n\n" +
				"float glow() {\n\treturn GLOW;\n}\n" + MAIN);
		// As Tune writes a negative value behind an operator.
		check(HEAD + "float glow = 1.0 - (‸-0.2);\n" + MAIN, HEAD +
				"#pragma se control min=-0.5 max=0.5\n" +
				"const float GLOW = -0.2;\n\nfloat glow = 1.0 - (GLOW);\n" + MAIN);
		// An int in another base.
		check("#version 300 es\n" + HEAD + "out vec4 c;\n\nint steps = ‸0x1F;\n" +
				"void main() {\n}\n", "#version 300 es\n" + HEAD +
				"out vec4 c;\n\n#pragma se control min=0 max=100\n" +
				"const int STEPS = 31;\n\nint steps = STEPS;\nvoid main() {\n}\n");
	}

	@Test
	public void theRangeHasWhatWasTunedAndNeverDividesByZero() {
		Control wide = control(apply(HEAD + "float glow = ‸0.3;\n" + MAIN,
				new BigDecimal("-4"), null));
		assertEquals(-10, wide.min(), 0);
		assertEquals(10, wide.max(), 0);
		check(HEAD + "float glow = 1.0 / ‸4.0;\n" + MAIN, HEAD +
				"#pragma se control min=0.1 max=10\n" +
				"const float GLOW = 4.0;\n\nfloat glow = 1.0 / GLOW;\n" + MAIN);
		check(HEAD + "const float N = ‸4.0;\nfloat g = 1.0 / N;\n" + MAIN,
				HEAD + "#pragma se control min=0.1 max=10\n" +
				"const float N = 4.0;\nfloat g = 1.0 / N;\n" + MAIN);
		check(HEAD + "float angle = radians(‸45.0);\n" + MAIN, HEAD +
				"#pragma se control min=0 max=360\n" +
				"const float ANGLE = 45.0;\n\nfloat angle = radians(ANGLE);\n" + MAIN);
	}

	@Test
	public void aColourIsOneControlAndAPartANumber() {
		String text = HEAD + "vec3 skyTint = vec3(0.1, ‸0.2, 1);\n" + MAIN;
		check(text, HEAD + "#pragma se control min=0 max=0.5\n" +
				"const float SKY_TINT_Y = 0.2;\n\n" +
				"vec3 skyTint = vec3(0.1, SKY_TINT_Y, 1);\n" + MAIN);
		checkColour(text, HEAD + "#pragma se control\n" +
				"const vec3 SKY_TINT = vec3(0.1, 0.2, 1);\n\n" +
				"vec3 skyTint = SKY_TINT;\n" + MAIN);
		checkColour(HEAD + "const vec3 SKY = vec3(0.1, ‸0.2, 1);\n" + MAIN,
				HEAD + "#pragma se control\n" +
				"const vec3 SKY = vec3(0.1, 0.2, 1);\n" + MAIN);
		checkColour(HEAD + "void main() {\n\tgl_FragColor = " +
				"vec4(0.1, ‸0.2, 0.3, 1.0);\n}\n", HEAD +
				"#pragma se control\nconst vec3 COLOR = vec3(0.1, 0.2, 0.3);" +
				"\n\nvoid main() {\n\tgl_FragColor = vec4(COLOR, 1.0);\n}\n");
		assertNull(colour("vec3 a = vec3(0.1, ‸0.2, 1.5);"));
		assertNull(colour("vec2 a = vec2(0.1, ‸0.2);"));
		// A whole number that is a part of a float vector.
		check(HEAD + "vec2 at = vec2(‸3, 4);\n" + MAIN, HEAD +
				"#pragma se control min=0 max=10\n" +
				"const float AT_X = 3.0;\n\nvec2 at = vec2(AT_X, 4);\n" + MAIN);
	}

	@Test
	public void itsNameComesFromTheCodeAround() {
		named("SPEED", "float f = sin(time * ‸0.5);");
		named("SPEED", "float f = sin(‸0.5 * time);");
		named("RADIUS", "float ring(vec2 p, float radius) {\n\treturn 0.0;\n" +
				"}\nfloat f = ring(vec2(0.0), ‸0.5);");
		named("AT_Y", "float ring(vec2 at, float radius) {\n\treturn 0.0;\n" +
				"}\nfloat f = ring(vec2(0.0, ‸0.5), 0.1);");
		named("GLOW_SIZE", "void f() {\n\tfloat glowSize;\n" +
				"\tglowSize *= ‸0.5;\n}");
		named("UV", "void f(vec2 uv) {\n\tgl_FragColor = vec4(uv * ‸8.0, " +
				"0.0, 1.0);\n}");
		named("VALUE", "void f(float d) {\n\tif (d < ‸0.5) {\n\t}\n}");
	}

	// One letter says nothing in Adjust, wherever it comes from.
	@Test
	public void oneLetterIsNoName() {
		named("VALUE", "float w = ‸0.5;");
		named("VALUE", "void f(float d) {\n\tfloat c;\n\tc = d + ‸0.5;\n}");
		// The next source: what it is passed to, makes, stands beside, is in.
		named("GLOW", "float f(float r) {\n\treturn r;\n}\n" +
				"float glow = f(‸0.5);");
		named("UV", "void f(vec2 uv) {\n\tvec2 p = uv * ‸0.5;\n}");
		named("WAVE", "float wave(float d) {\n\tfloat w = ‸0.5;\n" +
				"\treturn w;\n}");
		named("VALUE_Y", "vec2 p = vec2(0.0, ‸0.5);");
		// What its author called it stays.
		named("K", "const float K = ‸0.5;");
	}

	@Test
	public void aNameAlreadyTakenIsNotTaken() {
		String text = HEAD + "const float GLOW = 1.0, GLOW_2 = 2.0;\n" +
				"float glow = ‸0.3;\n" + MAIN;
		assertEquals("GLOW_3", of(text, null).constant());
		int at = text.indexOf('‸');
		assertEquals("GLOW_4", ToControl.of(text.replace("‸", ""), at, false,
				BigDecimal.ONE, null, "",
				"float GLOW_3;").constant());
	}

	@Test
	public void aNameTypedIsItsConstantAndInQuotesWhereItReadsOtherwise() {
		String text = HEAD + "float glow = ‸0.3;\n" + MAIN;
		Control same = control(apply(text, null, "Soft light"));
		assertEquals("SOFT_LIGHT", same.constant());
		assertEquals("Soft light", same.name());
		Control other = control(apply(text, null, " Größe \"oben\" "));
		assertEquals("GROSSE_OBEN", other.constant());
		assertEquals("Größe 'oben'", other.name());
		Control none = control(apply(text, null, "大小"));
		assertEquals("VALUE", none.constant());
		assertEquals("大小", none.name());
		assertEquals(Control.MAX_NAME, control(apply(text, null,
				"a b".repeat(30))).name().length());
	}

	// Only an include's own guard may stand round a control.
	@Test
	public void itStandsInNoConditionButAGuard() {
		ToControl guarded = of("#ifndef A\n#define A\nfloat glow() {\n" +
				"\treturn ‸0.3;\n}\n#endif\n", null);
		assertEquals("#ifndef A\n#define A\n\n" +
				"#pragma se control min=0 max=1\nconst float GLOW = 0.3;\n\n" +
				"float glow() {\n\treturn GLOW;\n}\n#endif\n",
				applied(guarded, "#ifndef A\n#define A\nfloat glow() {\n" +
				"\treturn 0.3;\n}\n#endif\n"));
		check(HEAD + "#ifdef GL_ES\nconst float GLOW = ‸0.3;\n#endif\n" + MAIN,
				HEAD + "#pragma se control min=0 max=1\n" +
				"const float GLOW_2 = 0.3;\n\n" +
				"#ifdef GL_ES\nconst float GLOW = GLOW_2;\n#endif\n" + MAIN);
		// Above the #if also from its #else, compiled or not,
		// where the tree has no name for it.
		for (String arm : new String[]{"#ifdef GL_ES", "#ifndef GL_ES"}) {
			String name = arm.contains("ifn") ? "GLOW" : "VALUE";
			check(HEAD + arm + "\nfloat glow = 1.0;\n#else\nfloat glow = ‸2.0;\n" +
					"#endif\n" + MAIN, HEAD +
					"#pragma se control min=0 max=5\nconst float " + name +
					" = 2.0;\n\n" +
					arm + "\nfloat glow = 1.0;\n#else\nfloat glow = " +
					name + ";\n#endif\n" +
					MAIN);
		}
		check("#ifdef GL_ES\nprecision highp float;\n#endif\n" +
				"/* Two\n\nlines. */\nfloat glow = ‸0.3;\n" + MAIN,
				"#ifdef GL_ES\nprecision highp float;\n#endif\n\n" +
				"#pragma se control min=0 max=1\nconst float GLOW = 0.3;\n\n" +
				"/* Two\n\nlines. */\nfloat glow = GLOW;\n" + MAIN);
	}

	// A document has one kind of line end, and its file gets its own back.
	@Test
	public void aFileOfWindowsEndsAsAnyOther() {
		String text = HEAD + "float glow = 0.3;\n" + MAIN;
		Document document = new Document(
				Text.of(text.replace("\n", "\r\n")));
		ToControl.of(document.text().toString(), text.indexOf("0.3"), false,
				BigDecimal.ONE, null, "", "").apply(document);
		assertEquals(-1, document.text().toString().indexOf('\r'));
		control(document.text().toString());
	}

	// Another value of it would not compile, or the host reads its text.
	@Test
	public void aNameSomethingReadsAsTextIsNone() {
		for (String text : new String[]{
				"#define FTIME_PERIOD ‸4.0\n",
				"#define N ‸3\n#define M (N + 1)\n#if M > 2\n#endif\n",
				"#define N ‸3\n#define M N\nfloat a[M];",
				"#define N ‸44\n#line N\n",
				"#define K ‸0.5\n#undef K\n#define K 0.6\nfloat f = K;",
				"#define N ‸3\n#if 0\nfloat a[N];\n#endif\n",
				"float a[2];\n#if 0\nfloat b[‸3];\n#endif\n",
				"float f = 0.\\\n‸25;", "float f = 0.‸2\\\n5;"}) {
			assertNull(text, of(text, null));
		}
		assertNull(of("#version 300 es\n" + HEAD + "uniform sampler2D s;\n" +
				"vec4 f() {\n\treturn textureOffset(s, vec2(0.0), " +
				"ivec2(‸1, 0));\n}\n", null));
		// In the body of a case, and in an arm that is off, it is a number.
		assertNotNull(of("#version 300 es\n" + HEAD + "float f(int a) {\n" +
				"\tswitch (a) { case 1: return ‸0.5; }\n\treturn 0.0;\n}\n",
				null));
		assertNotNull(of(HEAD + "#if 0\nfloat f = ‸0.5;\n#endif\n" + MAIN,
				null));
	}

	// 0 is a value of the control, and no size.
	@Test
	public void aSizeThroughAnotherConstantIsCounted() {
		for (String text : new String[]{
				"const int N = ‸8;\nconst int M = N * 2;\nfloat a[M];",
				"const int M = 4 * ‸2;\nfloat a[M];",
				"const int A = 1, M = A * ‸2;\n#define S M\nfloat a[S];",
				"const float K = ‸0.5;\nconst int M = int(K * 8.0);\n" +
						"const int S[2] = int[2](1, M);\nfloat a[S[1]];",
				"const int A = ‸1;\nconst int B = A + 1;\nvoid f(int i) {\n" +
						"\tswitch (i) { case B: break; }\n}"}) {
			assertNull(text, of("#version 300 es\n" + HEAD + text, null));
		}
		// What only reads it, and a name that is no size.
		assertNotNull(of(HEAD + "const int N = ‸8;\nconst int M = N * 2;\n" +
				"const int S = 3;\nfloat a[S];\nint m = M;\n" + MAIN, null));
	}

	@Test
	public void aSizeInAnotherFileIsCounted() {
		String text = "const int N = 8;\nfloat f() {\n\treturn 1.0;\n}\n";
		for (String other : new String[]{"float a[N];",
				"const int M = N * 2;\nfloat a[M];",
				"#define M N\nfloat a[M];"}) {
			assertNull(other, in("noise.glsl", text, "8", null, other));
		}
		assertNull(in("noise.glsl", "const int N = 8;\nconst int M = N;\n",
				"8", null, "float a[M];"));
		assertNotNull(in("noise.glsl", text, "8", null,
				"const int S = 3;\nfloat a[S];\nint n = N;"));
	}

	// A shader that does not run now may ask for it in an #if.
	@Test
	public void aDefineOfAnIncludeStays() {
		for (String text : new String[]{"#define N 8\n",
				"#define M (2 * 8)\n", "#define M(x) \\\n\t((x) * 8)\n"}) {
			assertNull(text, in("noise.glsl", text, "8", null, ""));
		}
		for (String other : new String[]{"#if N > 3\n#endif\n",
				"#define K N\n#if K > 3\n#endif\n"}) {
			String text = "#define N 8\n" + MAIN;
			assertNull(other, in("main.frag", text, "8", null, other));
			assertNotNull(in("main.frag", text, "8", null, "int n = N;"));
		}
	}

	@Test
	public void aNameKeepsNoControlCharacters() {
		String text = HEAD + "float glow = ‸0.3;\n" + MAIN;
		assertEquals("a b c", control(apply(text, null, "a\u0085b\u007fc"))
				.name());
	}

	@Test
	public void modDividesToo() {
		check(HEAD + "float f(float x) {\n\treturn mod(x, ‸2.0);\n}\n" + MAIN,
				HEAD + "#pragma se control min=0.05 max=5\n" +
				"const float VALUE = 2.0;\n\n" +
				"float f(float x) {\n\treturn mod(x, VALUE);\n}\n" + MAIN);
	}

	@Test
	public void aDefineKeepsWhatIsNoNumber() {
		// Its parenthesis is closed where it is used.
		check(HEAD + "#define OPEN (‸0.5\nfloat f = OPEN);\n" + MAIN, HEAD +
				"#define OPEN (VALUE\n\n#pragma se control min=0 max=1\n" +
				"const float VALUE = 0.5;\n\nfloat f = OPEN);\n" + MAIN);
		checkColour(HEAD + "#define SKY vec3(0.1, ‸0.2, 1)\n" +
				"vec3 a = SKY;\n" + MAIN, HEAD + "#pragma se control\n" +
				"const vec3 SKY = vec3(0.1, 0.2, 1);\nvec3 a = SKY;\n" +
				MAIN);
	}

	// Each means its own, as before.
	@Test
	public void aConstantALocalHidesIsOne() {
		check(HEAD + "const float K = ‸0.5;\nfloat f() {\n" +
				"\tfloat K = 0.1;\n\treturn K;\n}\n" + MAIN, HEAD +
				"#pragma se control min=0 max=1\nconst float K = 0.5;\n" +
				"float f() {\n\tfloat K = 0.1;\n\treturn K;\n}\n" + MAIN);
	}

	// A shader that does not run now may have the short name already.
	@Test
	public void aConstantOfAnIncludeBeginsWithItsFile() {
		String text = "float glow() {\n\treturn 0.3;\n}\n";
		ToControl made = in("noise.glsl", text, "0.3", null, "");
		assertEquals("NOISE_GLOW", made.constant());
		assertEquals("#pragma se control \"Glow\" min=0 max=1\n" +
				"const float NOISE_GLOW = 0.3;\n\nfloat glow() {\n" +
				"\treturn NOISE_GLOW;\n}\n", applied(made, text));
		assertEquals("NOISE_2", in("noise.glsl", text, "0.3", "Noise",
				"float NOISE;").constant());
	}

	@Test
	public void aLongNameIsCutBetweenCharacters() {
		String text = HEAD + "float glow = ‸0.3;\n" + MAIN;
		assertEquals("a".repeat(39), control(apply(text, null,
				"a".repeat(39) + "😀")).name());
		assertEquals("A".repeat(32), control(apply(text, null,
				"a".repeat(33))).constant());
	}

	// As in a generated text: two on a line, and tabs.
	@Test
	public void onlyTheNumberAtThePlaceChanges() {
		check(HEAD + "vec2\tat\t= vec2(0.5)*0.5+\t‸0.5;\n" + MAIN, HEAD +
				"#pragma se control min=0 max=1\nconst float AT = 0.5;\n\n" +
				"vec2\tat\t= vec2(0.5)*0.5+\tAT;\n" + MAIN);
	}

	private static void range(String number, String range, String written) {
		check(HEAD + "float glow = ‸" + number + ";\n" + MAIN, HEAD +
				"#pragma se control " + range + "\nconst float GLOW = " +
				written + ";\n\nfloat glow = GLOW;\n" + MAIN);
	}

	private static void named(String constant, String text) {
		assertEquals(constant, of(HEAD + "uniform float time;\n" + text,
				null).constant());
	}

	private static Control check(String text, String expected) {
		String made = apply(text, null, null);
		assertEquals(expected, made);
		return control(made);
	}

	private static void checkColour(String text, String expected) {
		String made = applied(colour(text), text.replace("‸", ""));
		assertEquals(expected, made);
		assertEquals(Control.Kind.COLOUR, control(made).kind());
	}

	private static ToControl colour(String text) {
		return ToControl.of(text.replace("‸", ""), text.indexOf('‸'), true,
				BigDecimal.ZERO, null, "", "");
	}

	private static ToControl in(String file, String text, String number,
			String name, String others) {
		return ToControl.of(text, text.indexOf(number), false,
				new BigDecimal(number), name, file, others);
	}

	private static ToControl of(String text, String name) {
		return of(text, null, name);
	}

	private static ToControl of(String text, BigDecimal start, String name) {
		String plain = text.replace("‸", "");
		int at = text.indexOf('‸');
		// On the minus there is no number.
		int in = plain.charAt(at) == '-' ? at + 1 : at;
		TunedPlace place = TunedPlace.at(plain, in);
		return ToControl.of(plain, in, false, start != null ? start
				: place != null ? place.value : BigDecimal.ZERO, name, "",
				"");
	}

	private static String apply(String text, BigDecimal start, String name) {
		ToControl made = of(text, start, name);
		assertNotNull(text, made);
		return applied(made, text.replace("‸", ""));
	}

	private static String applied(ToControl made, String text) {
		Document document = new Document(Text.of(text));
		made.apply(document);
		String now = document.text().toString();
		document.undo();
		assertEquals(text, document.text().toString());
		return now;
	}

	// The last control of text, as a build reads it.
	private static Control control(String text) {
		ProjectPath path = ProjectPath.parse("main.frag").value();
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		Preparation built = Preparation.prepare(file -> file.equals(path)
				? new ProjectFiles.Content(bytes, ProjectFiles.revision(bytes))
				: null, path, ProjectLimits.DEFAULT, UniformTable.builtins());
		assertNotNull(text + built.diagnostics(), built.plan());
		var controls = built.plan().controls();
		return controls.get(controls.size() - 1);
	}
}
