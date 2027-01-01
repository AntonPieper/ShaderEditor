package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;

public class UnusedNamesTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;\nout vec4 c;\n";

	// The names told of a shader with these lines before main and in it;
	// "~" before one whose spelling means something else elsewhere.
	private static String unused(String globals, String main) {
		return told(HEAD + globals + "\nvoid main() {\n" + main + "\n}\n");
	}

	private static String told(String text) {
		var names = new ArrayList<String>();
		for (var name : ShaderTree.read(text).unusedNames()) {
			assertEquals(name.name(), text.substring(name.start(), name.end()));
			names.add((name.namesake() ? "~" : "") + name.name() + " " +
					name.kind());
		}
		return String.join(", ", names);
	}

	@Test
	public void whatNothingNamesIsToldByItsKind() {
		assertEquals("D DEFINE, u UNIFORM, i INPUT, g GLOBAL, k GLOBAL, " +
				"S STRUCT, f FUNCTION, l LOCAL",
				unused("#define D 1\nuniform highp vec2 u;\nflat in int i;\n" +
						"float g;\nconst float k = 1.;\nstruct S { float x; };\n" +
						"float f(float x) { return x; }",
						"float l = 1.; c = vec4(0);"));
		assertEquals("v INPUT", told("varying mediump vec2 v;\n" +
				"void main() { gl_FragColor = vec4(0); }"));
		assertEquals("b GLOBAL", unused("float a = 1., b = a;", "c = vec4(a);"));
		assertEquals("b UNIFORM", unused("uniform B { float x; } b;",
				"c = vec4(0);"));
	}

	@Test
	public void anyUseSilences() {
		assertEquals("", unused("#define D 1.\n#define E(x) (x * D)\n" +
				"uniform vec2 u[2];\nin float i;\nconst int N = 2;\n" +
				"struct S { float x; };\nfloat f(S s) { return s.x; }",
				"float a[N]; a[0] = E(i); c = vec4(f(S(a[0])), u[1], 1);"));
		// Written and never read is named all the same.
		assertEquals("", unused("float g;", "g = 1.; float l; l = 2.; c = vec4(0);"));
		assertEquals("", unused("struct S { float x; } s;", "c = vec4(s.x);"));
		assertEquals("", unused("struct S { float x; };\nS f() { return S(1.); }",
				"c = vec4(f().x);"));
	}

	@Test
	public void aNamesakeIsNoUse() {
		assertEquals("~a GLOBAL", unused("float a;", "float a = 1.; c = vec4(a);"));
		assertEquals("~a LOCAL", unused("float f() { float a = 1.; return a; }",
				"float a = f(); c = vec4(0);"));
		assertEquals("~a LOCAL", unused("",
				"float a = 1.; { float a = 2.; c = vec4(a); }"));
		// The fields of a struct and of a vector, and a comment.
		assertEquals("~x GLOBAL", unused("float x;\nstruct S { float x; };",
				"S s = S(1.); c = vec4(s.x); // x"));
		assertEquals("x GLOBAL", unused("float x;", "c = vec4(c.x);"));
	}

	@Test
	public void whatTheCompilerDoesNotSeeMayBeAUse() {
		assertEquals("", unused("float a;\n#if 0\nfloat f() { return a; }\n#endif",
				"c = vec4(0);"));
		assertEquals("", unused("#define HIGH 1\n#if HIGH\n#else\n#endif",
				"c = vec4(0);"));
		assertEquals("", unused("#ifndef G\n#define G\n#endif", "c = vec4(0);"));
		assertEquals("", unused("float a;\n#define A a", "c = vec4(A);"));
		assertEquals("A DEFINE", unused("float a;\n#define A a", "c = vec4(0);"));
		assertEquals("", unused("float a;\n#define DROP(x) 1.",
				"c = vec4(DROP(a));"));
		// Declared by a macro.
		assertEquals("", unused("#define DECL(x) float x; float y;\nDECL(a)",
				"c = vec4(0);"));
	}

	@Test
	public void whatOthersReadOrCallIsNotTold() {
		assertEquals("", unused("out vec4 second;", "c = vec4(0);"));
		assertEquals("", unused("void mainImage(out vec4 o, in vec2 p) {}",
				"c = vec4(0);"));
		// A parameter is its function's form.
		assertEquals("", unused("float f(float x, float y) { return x; }",
				"c = vec4(f(1., 2.));"));
		assertEquals("", unused("float f(float x);", "c = vec4(0);"));
		assertEquals("", unused("uniform B { float x; };", "c = vec4(0);"));
		// The engine reads it in the text.
		assertEquals("", unused("#define FTIME_PERIOD 4.0\nuniform float ftime;",
				"c = vec4(ftime);"));
	}

	@Test
	public void aCallIsAUseOfAllOverloads() {
		String two = "float f(float x) { return x; }\n" +
				"float f(vec2 x) { return x.x; }";
		assertEquals("", unused(two, "c = vec4(f(1.));"));
		assertEquals("f FUNCTION, f FUNCTION", unused(two, "c = vec4(0);"));
		assertEquals("", unused("float f(float x);\n" +
				"float g() { return f(1.); }\n" +
				"float f(float x) { return x; }", "c = vec4(g());"));
		// One of the language's name.
		assertEquals("", unused("float min(vec3 v) { return v.x; }",
				"c = vec4(min(vec3(1)));"));
	}

	@Test
	public void doubtSilences() {
		assertEquals("", unused("float a;", "c = vec4(0) "));
		assertEquals("", unused("float a;", "c = vec4(0); nonsense ) ;"));
		assertEquals("", unused("float a;\n#ifdef GL_OES_standard_derivatives\n" +
				"float b;\n#endif", "c = vec4(0);"));
		// Without a main it is there for others.
		assertEquals("", told("float a;\nfloat f() { return 1.; }\n"));
	}
}
