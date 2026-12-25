package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;

public class UnsetGlobalsTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;\nout vec4 c;\n";

	// The names told of a shader with these lines before main and in it.
	private static String unset(String globals, String main) {
		var names = new ArrayList<String>();
		for (var global : ShaderTree.read(HEAD + globals +
				"\nvoid main() {\n" + main + "\n}\n").unsetGlobals()) {
			names.add(global.name() + "=" + global.zero());
		}
		return String.join(" ", names);
	}

	@Test
	public void aGlobalThatIsOnlyReadIsTold() {
		assertEquals("o=ivec2(0)", unset("ivec2 o;",
				"if (o == ivec2(0)) c = vec4(1);"));
		assertEquals("a=0.0 b=0 u=0u t=false v=bvec2(false) m=mat3(0)",
				unset("mediump float a; int b; uint u; bool t; bvec2 v; mat3 m;",
						"c = vec4(a, b, u, t) + vec4(v, m[0].xy);"));
		assertEquals("a=0.0", unset("float a, b = 1.;", "c = vec4(a + b);"));
		assertEquals("b=0.0", unset("float a = 1., b;", "c = vec4(a + b);"));
		assertEquals("a=0.0", unset("float a;\nfloat f() { return a; }",
				"c = vec4(f());"));
		assertEquals("a=0.0", unset("#define A a\nfloat a;", "c = vec4(A);"));
		assertEquals("a=0.0", unset("#define DECL float a;\nDECL",
				"c = vec4(a);"));
		assertEquals("a=0.0", unset("float a;\nvoid f(float x) {}",
				"f(a); float v[3]; v[int(a)] = (a); c = vec4(v[0]) * (a);"));
	}

	@Test
	public void anyValueSilences() {
		for (String write : new String[]{"a = vec2(1);", "a += vec2(1);",
				"a.x = 1.;", "a[1] = 1.;", "a.yx *= 2.;", "(a).x = 1.;",
				"++a;", "a--;", "a.x++;", "--a[0];", "c.x = a.x = 1.;",
				"set(a);", "both(1., a);", "set((a));",
				"if (a.x > 0.) a = vec2(0);", "for (a.x = 0.; a.x < 1.; ) {}",
				"c.x = modf(1.5, a.x);", "SET(a);",
				// Parentheses after a word are no call.
				"if (c.x > 0.) c.x = 1.; else (a) = vec2(1);",
				"if (c.x > 0.) c.x = 1.; else (a)++;",
				"do (a) += 1.; while (c.x < 3.);"}) {
			assertEquals(write, "", unset("vec2 a;\n" +
					"#define SET(x) x = vec2(1)\n" +
					"void set(out vec2 x) { x = vec2(1); }\n" +
					"void both(float y, inout vec2 x) {}",
					write + " c.xy += a;"));
		}
		assertEquals("", unset("float a;\nvoid w() { a = 1.; }",
				"c = vec4(a);"));
		assertEquals("", unset("float a;\nfloat f() { return (a) = 1.; }",
				"c = vec4(f() + a);"));
		assertEquals("", unset("int a;\nint f() { return (a)++; }",
				"c = vec4(f() + a);"));
		assertEquals("", unset("vec2 a;\nfloat f() { return (a).x = 1.; }",
				"c = vec4(f() + a.x);"));
		assertEquals("", unset("struct S { float x; };\nfloat a;\n" +
				"void set(out S s, out float x) {}",
				"S s; set(s, a); c = vec4(a + s.x);"));
	}

	@Test
	public void whatIsNotAPlainGlobalIsNotTold() {
		assertEquals("", unset("const float a = 1.; uniform float b;\n" +
				"in float d; float e[2]; float[2] f; struct S { float g; };\n" +
				"S h; float i = 0.;",
				"c = vec4(a + b + d + e[0] + f[0] + h.g + i);"));
		// Never read, or only a namesake is.
		assertEquals("", unset("float a;", "c = vec4(0);"));
		assertEquals("", unset("float a;", "float a = 1.; c = vec4(a);"));
		assertEquals("", unset("float a;\nfloat f(float a) { return a; }",
				"c = vec4(f(1.));"));
		assertEquals("", unset("float a;\nstruct S { float a; };",
				"S s = S(1.); c = vec4(s.a); // a"));
		assertEquals("", unset("float a;\n#define UNUSED c.x = a", "c = vec4(0);"));
		assertEquals("", unset("float a;\n#if 0\nfloat f() { return a; }\n#endif",
				"c = vec4(0);"));
		assertEquals("", unset("", "float local; c = vec4(local);"));
	}

	@Test
	public void aReadThatMainNeverComesToIsNotTold() {
		assertEquals("", unset("vec2 pen;\nfloat f() { return pen.x; }\n" +
				"float g() { return f(); }", "c = vec4(0);"));
		assertEquals("pen=vec2(0)", unset("vec2 pen;\n" +
				"float f() { return pen.x; }\nfloat g() { return f(); }",
				"c = vec4(g());"));
		// A value given where nothing runs is still a value.
		assertEquals("", unset("float a;\nvoid w() { a = 1.; }",
				"c = vec4(a);"));
	}

	@Test
	public void onlyTheOverloadACallMeansIsComeTo() {
		String globals = "float pen;\nfloat f(vec2 x) { return pen; }\n" +
				"float f(float x) { return x; }";
		assertEquals("", unset(globals, "c = vec4(f(1.));"));
		assertEquals("", unset("float pen;\nfloat f(float x, float y) " +
				"{ return pen; }\nfloat f(float x) { return x; }",
				"c = vec4(f(1.));"));
		// Behind a prototype.
		assertEquals("pen=0.0", unset("float pen;\nfloat f(float x);\n" +
				"float g() { return f(1.); }\n" +
				"float f(float x) { return pen; }", "c = vec4(g());"));
	}

	@Test
	public void doubtSilences() {
		assertEquals("", unset("float a;\n#ifdef GL_OES_standard_derivatives\n" +
				"void w() { a = 1.; }\n#endif", "c = vec4(a);"));
		assertEquals("", unset("float a;", "c = vec4(a) "));
		assertEquals("", unset("float a;", "c = vec4(a); nonsense ) ;"));
		assertEquals("a=0.0", unset("#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
				"precision highp float;\n#else\nprecision mediump float;\n" +
				"#endif\nfloat a;", "c = vec4(a);"));
	}
}
