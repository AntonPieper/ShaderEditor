package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

public class EndlessLoopsTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;\nuniform int n;\nuniform float f;\n" +
			"out vec4 c;\n";

	// The lines, from 1 behind HEAD, of the loops found.
	private static String lines(String text) {
		String whole = HEAD + text;
		var lines = new StringBuilder();
		for (int at : ShaderTree.read(whole).endlessLoops()) {
			int line = whole.substring(0, at).split("\n", -1).length - 5;
			lines.append(lines.length() > 0 ? " " : "").append(line);
		}
		return lines.toString();
	}

	private static String inMain(String globals, String main) {
		return globals + "void main() { c = vec4(1);\n" + main + "\n}\n";
	}

	private static void endless(String... mains) {
		for (String main : mains) {
			assertEquals(main, "2", lines(inMain("", main)));
		}
	}

	private static void silent(String... mains) {
		for (String main : mains) {
			assertEquals(main, "", lines(inMain("", main)));
		}
	}

	@Test
	public void aCounterThatNothingChangesNeverEnds() {
		endless("for (int i = 0; i < 9; i = i) c.x += 1.;",
				"for (int i = 0; i < 9; ) { c.x += 1.; }",
				"for (int i = 0; i < 9; i + 1) { c.x += 1.; }",
				"for (int i = 0; i < n; i = i) { c.x += 1.; }",
				"for (int i = n; i < 9; i = i) { c.x += 1.; }",
				"for (uint i = 0u; i < 9u; i = i) { c.x += 1.; }",
				"for (float t = 0.; t < f; ) { c.x += t; }",
				"for (int i = 0, j = 0; i < 9; j++) { c.x += 1.; }",
				"int i; for (i = 0; i < 9; i = i) { c.x += 1.; }",
				"int i = 0; while (i < 9) { c.x += 1.; }",
				"int i = 0; while (!(i >= 9)) { i = i; }",
				"int i = 0; do { c.x += 1.; } while (i < 9);",
				"int i = 0; do c.x += 1.; while (i < 9);");
	}

	@Test
	public void aConditionThatIsAlwaysTrueNeverEnds() {
		endless("while (true) { c.x += 1.; }", "while (true);", "for (;;) {}",
				"for (int i = 0; ; i++) { c.x += 1.; }",
				"for (int i = 0; true; i++) { c.x += 1.; }",
				"do { c.x += 1.; } while (true);", "while (1 == 1) {}",
				"while (-1 < 0) {}", "while (true) { if (n > 1) continue; }",
				"while (true) { for (int j = 0; j < 3; j++) { break; } }",
				"while (true) { switch (n) { case 1: break; } }",
				"if (n > 3) { while (true) {} }",
				"if (n > 3) return; while (true) {}");
	}

	@Test
	public void aStepAwayFromTheLimitNeverEnds() {
		endless("for (int i = 0; i >= 0; i++) { c.x += 1.; }",
				"for (int i = 9; i >= 0; i = i + 1) { c.x += 1.; }",
				"for (int i = 9; i > -1; i += 2) { c.x += 1.; }",
				"for (int i = 0; i < 9; i--) { c.x += 1.; }",
				"for (int i = 0; i <= 9; --i) { c.x += 1.; }",
				"for (float t = 0.5; t < 9.; t -= 0.1) { c.x += 1.; }");
		silent("for (int i = 9; i >= 0; i--) { c.x += 1.; }",
				"for (int i = 0; i < 9; i++) { c.x += 1.; }",
				"for (int i = 0; i > 0; i++) { c.x += 1.; }",
				"for (int i = 0; i > n; i++) { c.x += 1.; }",
				"for (int i = 0; i < 9; i--) { i += 2; }",
				"for (int i = 0; i != 9; i--) { c.x += 1.; }",
				"for (int i = 0; i >= 0; i += n) { c.x += 1.; }",
				"for (int i = 0; i >= 0 && c.x < 9.; i++) { c.x += 1.; }",
				"for (int i = 1; i >= 0; i = 3 - i * 2) { c.x += 1.; }",
				"for (uint i = 9u; i >= 1u; i++) { c.x += 1.; }");
	}

	@Test
	public void whatMayLeaveItSilences() {
		silent("while (true) { if (c.x > 3.) break; c.x += 1.; }",
				"while (true) { if (c.x > 3.) return; c.x += 1.; }",
				"while (true) { if (c.x > 3.) discard; c.x += 1.; }",
				"while (true) { if (c.x > 3.) { { break; } } c.x += 1.; }",
				"do { if (c.x > 3.) break; c.x += 1.; } while (true);",
				"for (int i = 0; i < 9; ) { if (c.x > 3.) break; c.x += 1.; }",
				"while (true) { for (;c.x < 3.;) { c.x += 1.; } break; }");
		assertEquals("", lines(inMain("void out_() { if (f > 1.) discard; }\n",
				"while (true) out_();")));
	}

	@Test
	public void whatMayChangeTheConditionSilences() {
		silent("int i = 0; while (i < 9) { i++; }",
				"int i = 0; i = 9; while (i < 9) { c.x += 1.; }",
				"int i = 0; while (i++ < 9) { c.x += 1.; }",
				"for (int i = 0; i < 9; ) { i += 3; }",
				"for (int i = 0; i < 9; ) { if (n > i) i = 9; }",
				"int i = 0; do { i++; } while (i < 9);",
				"bool go = true; while (go) { go = c.x < 3.; c.x += 1.; }",
				"bool go = true; while (go) { go = go ? false : true; }",
				"vec2 v = vec2(0); for (v.x = 0.; v.x < 9.; ) { v += 1.; }",
				"vec2 v; for (v.x = 0.; v.x < 9.; ) { v.x++; }",
				"float a[2]; for (a[0] = 0.; a[0] < 9.; ) { a[n]++; }",
				"for (float t = 0.; t < 9.; ) { c.x = modf(3., t); }",
				"int i = 0; for (; i < n; i++) { c.x += 1.; }",
				"for (int i = 0; i < 9; ) { for (; i < 20; i++) {} }");
		for (String write : new String[]{"void w() { g = 9; }\n",
				"void w() { int a; a = g++; }\n"}) {
			assertEquals("", lines(inMain("int g;\n" + write,
					"for (g = 0; g < 9; ) { w(); }")));
			assertEquals("", lines(inMain("int g = 0;\n" + write,
					"while (g < 9) { w(); }")));
		}
		assertEquals("", lines(inMain("void w(inout int a) { a++; }\n",
				"for (int i = 0; i < 9; ) { w(i); }")));
		assertEquals("", lines(inMain("struct R { float t; };\n" +
				"void w(inout R r) { r.t += 1.; }\n",
				"R r; for (r.t = 0.; r.t < 9.; ) { w(r); }")));
	}

	// The language's own are declared nowhere in the text.
	@Test
	public void aWrittenVariableOfTheLanguageSilences() {
		for (String name : new String[]{"gl_FragColor.a", "gl_FragData[0].a",
				"gl_FragDepth", "gl_PointSize", "gl_Position.x"}) {
			for (String loop : new String[]{
					"for (float l = 1.; X < l; ) X += .1;",
					"for (float l = 1.; X < l; X += .1) {}",
					"for (int i = 0; i < 8 && X < 1.; ) X += .1;",
					"while (X < 1.) X += .1;"}) {
				String text = loop.replace("X", name);
				assertEquals(text, "", lines(inMain("", name + " = 0.;\n" + text)));
			}
		}
	}

	@Test
	public void anAtomicFunctionWrites() {
		for (String write : new String[]{"atomicAdd(q, 1u);",
				"uint z = atomicMax(q, 9u);"}) {
			assertEquals(List.of(), ShaderTree.read("#version 310 es\n" +
					"precision highp float;\nout vec4 c;\n" +
					"layout(std430, binding = 0) buffer B { uint q; };\n" +
					"void main() {\nfor (uint l = 8u; q < l; ) { " + write +
					" }\n}\n").endlessLoops());
		}
	}

	// Read anew at every use, this would take 2^45 steps.
	@Test(timeout = 20000)
	public void constantsMadeOfConstantsAreReadOnce() {
		var chain = new StringBuilder("const bool a0 = true;\n");
		for (int i = 1; i <= 45; ++i) {
			chain.append("const bool a").append(i).append(" = a").append(i - 1)
					.append(" == a").append(i - 1).append(";\n");
		}
		assertEquals("48", lines(inMain(chain.toString(),
				"while (a45) {}")));
	}

	@Test
	public void aLoopThatMayNotBeEnteredRunsOn() {
		silent("while (false) {}", "while (n == 1) {}", "while (f > 1.) {}",
				"bool debug = n > 3; while (debug) { c.x += 1.; }",
				"int debug = 0; while (debug == 1) { c.x += 1.; }",
				"for (int i = 0; i < 0; i = i) { c.x += 1.; }",
				"int i = 0; while (i > 9) { c.x += 1.; }",
				"do { c.x += 1.; } while (false);",
				"do { c.x += 1.; } while (n == 1);",
				"if (false) { while (true) {} }",
				"if (1 == 2) for (int i = 0; i < 9; ) {}",
				"return; while (true) {}", "{ return; } while (c.x < 1.) {}");
		String debug = "#define DEBUG 0\n";
		assertEquals("", lines(inMain(debug, "while (DEBUG == 1) {}")));
		assertEquals("", lines(inMain("const int DEBUG = 0;\n",
				"while (DEBUG == 1) {}")));
		assertEquals("", lines(inMain(debug + "void w() { while (true) {} }\n",
				"if (DEBUG == 1) { w(); }")));
		assertEquals("", lines(inMain(debug,
				"#if DEBUG\nwhile (true) {}\n#endif")));
		assertEquals("", lines(inMain("const int N = 0;\n",
				"for (int i = 0; i < N; i = i) { c.x += 1.; }")));
	}

	@Test
	public void onlyWhatMainComesToIsTold() {
		String loop = "void w() {\nwhile (true) {}\n}\n";
		assertEquals("", lines(loop + "void main() { c = vec4(1); }\n"));
		assertEquals("2", lines(loop + "void main() { w(); }\n"));
		assertEquals("2", lines(loop + "void v() { w(); }\n" +
				"void main() { v(); }\n"));
		assertEquals("2 3", lines(inMain("",
				"while (true) {}\nfor (;;) {}")));
	}

	@Test
	public void aMacroIsReadAsItIsCompiled() {
		assertEquals("3", lines(inMain("#define EVER (;;)\n", "for EVER {}")));
		assertEquals("3", lines(inMain("#define REPEAT while (true)\n",
				"REPEAT {}")));
		assertEquals("3", lines(inMain("#define N (9)\n",
				"for (int i = 0; i < N; i--) {}")));
		assertEquals("3", lines(inMain("#define STAY(x) x = x\n",
				"for (int i = 0; i < 9; STAY(i)) {}")));
		assertEquals("", lines(inMain("#define NEXT(x) x++\n",
				"for (int i = 0; i < 9; NEXT(i)) {}")));
	}

	@Test
	public void inDoubtItSaysNothing() {
		silent("while (sin(1.) < 2.) {}", "while (min(1, 2) < 3) {}",
				"for (int i = 0; i < min(3, n); ) {}",
				"while (true || any(bvec2(n > 1))) {}", "while (x) {}",
				// Broken: the compiler says so.
				"while (true) { c.x = ; }", "while (true) { c.x += 1. }",
				"for (int i = 0; i < 9; i = i + ) {}", "while () {}", "do {} ",
				"do if (n > 1) {} else (1 < 2); while (c.x < 3.);",
				"do if (n > 1) { c.x = 1.; } else ; while (c.x < 3.);",
				"#ifdef GL_SOMETHING_else\nwhile (true) {}\n#endif");
		assertEquals("", lines(""));
		assertEquals("", lines("while (true) {}"));
	}
}
