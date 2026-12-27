package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.opengl.UniformTable;

// What the sheet of an update says of the inside of a merged file: nothing of
// code that is right, whatever its author wrote there.
public class LibraryCallsInsideTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private LibraryCalls.Calls merged(String head, String was, String is)
			throws Exception {
		File root = new File(folder.newFolder(), "project");
		File a = new File(root, "Sunset/lib/a/a.glsl");
		a.getParentFile().mkdirs();
		Files.write(a.toPath(), was.getBytes(StandardCharsets.UTF_8));
		Files.write(new File(root, "Sunset/main.frag").toPath(), (head +
				"#include <a/a.glsl>\nvoid main() {}\n").getBytes(StandardCharsets.UTF_8));
		ProjectOnDisk disk = new ProjectOnDisk(root.getParentFile());
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		ProjectPath at = ProjectPath.of("Sunset/lib/a/a.glsl");
		return LibraryCalls.of(texts[0], texts[0].files(), ProjectPath.of(
				"Sunset/lib/a"), Set.of(at), Set.of(at), Map.of(at,
				is.getBytes(StandardCharsets.UTF_8)), UniformTable.builtins(), () -> true);
	}

	@Test
	public void whatIsRightIsNotTold() throws Exception {
		String v3 = "#version 300 es\nprecision highp float;\n";
		String f = "float f(float x) { return x; }\n";
		Map<String, String[]> cases = new LinkedHashMap<>();
		cases.put("macro makes a form", new String[]{v3, "#define D(T) float f(T x) { return 1.0; }\n" +
				"D(vec2)\n" + f + "float g() { return f(vec2(1.0)); }\n"});
		cases.put("macro param type", new String[]{v3, "#define R float\n" +
				"float f(R x) { return x; }\n" +
				"float g() { return f(1.0); }\n"});
		cases.put("macro of two args", new String[]{v3, "#define XY 1.0, 2.0\n" +
				"float f(float x, float y) { return x; }\n" +
				"float g() { return f(XY); }\n"});
		cases.put("array", new String[]{v3, "float f(float x[3]) { return x[0]; }\n" +
				"float g() { float a[3]; return f(a) + f(float[3](1.0, 2.0, 3.0)); }\n"});
		cases.put("array of const size", new String[]{v3, "const int N = 3;\n" +
				"float f(vec2 x[N]) { return 1.0; }\n" +
				"float g() { vec2 a[N]; vec2 b[3]; return f(a) + f(b); }\n"});
		cases.put("type first array", new String[]{v3, "float f(float[3] x) { return x[0]; }\n" +
				"float g() { float[3] a; return f(a); }\n"});
		cases.put("two array sizes", new String[]{v3, "float f(float x[3]) { return x[0]; }\n" +
				"float f(float x[2]) { return x[1]; }\n" + f});
		cases.put("array sizes swapped", new String[]{v3, "float f(float[3] x) { return x[0]; }\n" +
				"float f(float[2] x) { return x[1]; }\n"});
		cases.put("void", new String[]{v3, "float f(void) { return 1.0; }\n" +
				"float g() { return f(); }\n"});
		cases.put("void two", new String[]{v3, "float f(void) { return 1.0; }\n" +
				"float f(float x) { return 1.0; }\n" +
				"float g() { return f(); }\n"});
		cases.put("struct", new String[]{v3, "struct S { vec3 p; float r[2]; };\n" +
				"float f(S s) { return s.r[0]; }\n" +
				"float f(vec3 p) { return 1.0; }\n" +
				"float g() { S s = S(vec3(0.0), float[2](1.0, 2.0)); return f(s) + f(s.p) + f(S(vec3(0.0), float[2](1.0, 2.0))) + f(s.p.xyz); }\n"});
		cases.put("array of struct", new String[]{v3, "struct S { vec3 p; };\n" +
				"S all[4];\n" +
				"float f(S s) { return 1.0; }\n" +
				"float f(float s) { return 1.0; }\n" +
				"float g() { float t; for (int i = 0; i < 4; ++i) t += f(all[i]) + f(all[i].p.x); return t; }\n"});
		cases.put("builtin overload", new String[]{v3, "struct D { float a; };\n" +
				"D mix(D a, D b, float t) { return a; }\n" +
				"float min(float a, float b, float c) { return a; }\n" +
				"float g() { return mix(1.0, 2.0, 0.5) + min(1.0, 2.0) + mix(vec3(1.0), vec3(2.0), 0.5).x; }\n"});
		cases.put("builtin overload 1.00", new String[]{"precision mediump float;\n", "struct D { float a; };\n" +
				"D mix(D a, D b, float t) { return a; }\n" +
				"float g() { return mix(1.0, 2.0, 0.5); }\n"});
		cases.put("operators", new String[]{v3, "uniform mat3 m;\n" +
				"float f(vec3 x) { return 1.0; }\n" +
				"float f(float x) { return 1.0; }\n" +
				"float f(int x) { return 1.0; }\n" +
				"float f(uint x) { return 1.0; }\n" +
				"float f(bool x) { return 1.0; }\n" +
				"float g(vec3 p) { int i = 3; uint u = 2u; return f(m * p) + f(p * m) + f(2.0 * p) + f(p * 2.0) + f(i << 2) + f(u >> 1) + f(u & 0xffu) + f(p.x > 1.0 && i == 3) + f(!true) + f(-p) + f(true ? p : -p) + f((p, 1.0)) + f(i++) + f(p.x += 1.0) + f(~u) + f(m[0]) + f(m[0][1]) + f(p[2]) + f(1e3) + f(0x1F) + f(.5) + f(i % 2) + f(p.xy.x) + f(vec3(ivec3(1))); }\n"});
		cases.put("builtin results", new String[]{v3, "uniform sampler2D t;\n" +
				"float f(vec4 x) { return 1.0; }\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"float f(ivec2 x) { return 1.0; }\n" +
				"float f(float x) { return 1.0; }\n" +
				"float f(bvec2 x) { return 1.0; }\n" +
				"float f(uvec2 x) { return 1.0; }\n" +
				"float g(vec2 p) { return f(texture(t, p)) + f(textureSize(t, 0)) + f(length(p)) + f(lessThan(p, p)) + f(floatBitsToUint(p)) + f(dFdx(p)) + f(vec2(textureSize(t, 0))) + f(outerProduct(p, p) * p) + f(dot(p, p)) + f(ivec2(gl_FragCoord.xy)) + f(gl_FragCoord) + f(inverse(mat2(1.0)) * p) + f(texelFetch(t, ivec2(0), 0).xy); }\n"});
		cases.put("arms by version", new String[]{v3, "#if __VERSION__ >= 300\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"#else\n" +
				"float f(vec2 x) { return 2.0; }\n" +
				"#endif\n" +
				"float g() { return f(vec2(1.0)); }\n"});
		cases.put("arms by undefined", new String[]{v3, "#if QUALITY > 1\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"#else\n" +
				"float f(vec2 x) { return 2.0; }\n" +
				"#endif\n" +
				"float g() { return f(vec2(1.0)); }\n"});
		cases.put("arms by extension", new String[]{v3, "#ifdef GL_OES_standard_derivatives\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"#else\n" +
				"float f(vec2 x) { return 2.0; }\n" +
				"#endif\n" +
				"float g() { return f(vec2(1.0)); }\n"});
		cases.put("arms by precision", new String[]{v3, "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"#else\n" +
				"float f(vec2 x) { return 2.0; }\n" +
				"#endif\n" +
				"float g() { return f(vec2(1.0)); }\n"});
		cases.put("arms by max", new String[]{v3, "#if GL_MAX_X > 3 || defined(FOO) && FOO(2)\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"#else\n" +
				"float f(vec2 x) { return 2.0; }\n" +
				"#endif\n"});
		cases.put("call in other arm", new String[]{v3, "#ifdef FAST\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"#else\n" +
				"float f(float x) { return 2.0; }\n" +
				"#endif\n" +
				"float g() {\n" +
				"#ifdef FAST\n" +
				"\treturn f(vec2(1.0));\n" +
				"#else\n" +
				"\treturn f(1.0);\n" +
				"#endif\n" +
				"}\n"});
		cases.put("call in if 0", new String[]{v3, f + "#if 0\n" +
				"float h() { return f(1.0, 2.0); }\n" +
				"float f(float x) { return 2.0; }\n" +
				"#endif\n"});
		cases.put("comment", new String[]{v3, f + "// f(1.0, 2.0)\n" +
				"/* f(vec2(1.0)) */\n" +
				"/*\n" +
				"f(1.0, 2.0)\n" +
				"*/\n" +
				"/** f(a, b): x */\n"});
		cases.put("call in macro", new String[]{v3, "float f(float x, float y) { return x; }\n" +
				"#define G(a) f(a, 1.0)\n" +
				"#define H f(1.0, 2.0)\n" +
				"#define ARGS(a) (a, a)\n" +
				"#define K(a) f ARGS(a)\n" +
				"#define L(p) f(p.x, p.y)\n" +
				"#define M f(\n" +
				"float g() { return G(1.0) + H + K(1.0) + L(vec2(1.0)) + M 1.0, 2.0); }\n"});
		cases.put("macro passes name", new String[]{v3, f + "#define AT(n, x) n(x)\n" +
				"#define P(x) (x)\n" +
				"float g() { return AT(f, 1.0) + P(f(1.0)); }\n"});
		cases.put("prototypes", new String[]{v3, "float f(float);\n" +
				"float f(vec2 a);\n" +
				"float g() { return f(1.0) + f(vec2(1.0)); }\n" + f + "float f(vec2 a) { return a.x; }\n"});
		cases.put("two lines", new String[]{v3, "float\n" +
				"f(float x) { return x; }\n" +
				"highp float\n" +
				"f(vec2 x)\n" +
				"{ return x.x; }\n" +
				"float g() { return f(\n" +
				"1.0\n" +
				") + f(vec2(\n" +
				"1.0,\n" +
				"2.0)); }\n"});
		cases.put("shadow", new String[]{v3, f + "float f(vec2 x) { return 1.0; }\n" +
				"float g(vec2 x) { { float x = 1.0; f(x); } for (float x = 0.0; x < 1.0; x += 1.0) f(x); return f(x); }\n"});
		cases.put("aliased locals", new String[]{v3, "#define V vec2\n" +
				"#define T(x) float x\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"float g(V p) { V q = p; T(z); return f(p) + f(q) + f(V(1.0)) + f(V(z)); }\n"});
		cases.put("sampler", new String[]{v3, "uniform sampler2D t;\n" +
				"vec4 f(sampler2D s, vec2 p) { return texture(s, p); }\n" +
				"vec4 g(sampler2D q) { return f(t, vec2(0.0)) + f(q, vec2(0.0)); }\n"});
		cases.put("qualifiers", new String[]{v3, "void f(inout highp vec3 a, const in float b, out mediump int c) { c = 1; }\n" +
				"void g() { vec3 a; int c; f(a, 1.0, c); }\n"});
		cases.put("1.00", new String[]{"precision mediump float;\n", f + "float f(vec2 x) { return 1.0; }\n" +
				"float g() { float a[2]; return f(a[0]) + f(vec2(1)) + f(texture2D(tex, vec2(0.0)).x); }\n" +
				"uniform sampler2D tex;\n"});
		cases.put("mat2x3", new String[]{v3, "float f(vec3 x) { return 1.0; }\n" +
				"float f(mat3 x) { return 1.0; }\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"float g(mat2x3 m, vec2 v) { return f(m * v) + f(vec3(1.0) * m) + f(transpose(m)[0].xy) + f(matrixCompMult(mat3(1.0), mat3(1.0))) + f(mat3x3(1.0)); }\n"});
		for (Map.Entry<String, String[]> c : cases.entrySet()) {
			String lib = c.getValue()[1];
			// Grown by one function, and from one that had only f(float).
			assertEquals(c.getKey(), "", say(merged(c.getValue()[0], lib,
					lib + "float extra() { return 1.0; }\n")));
			assertEquals(c.getKey(), "", say(merged(c.getValue()[0], f, lib)));
		}
	}

	private static String say(LibraryCalls.Calls calls) {
		StringBuilder s = new StringBuilder();
		for (LibraryCalls.Call call : calls.calls()) {
			s.append(call.name()).append(' ').append(call.fate()).append(' ').append(call.lines().values()).append("; ");
		}
		return s + (calls.unread().isEmpty() ? "" : "unread " + calls.unread());
	}

	@Test
	public void onlyWhatFitNoMoreIsTold() throws Exception {
		String v = "#version 300 es\nprecision highp float;\n";
		String g = "float g() { return f(1.0); }\n";
		String[][] p = {
			{"alias", "float f(float x) { return x; }\n" + g, "#define R float\n" +
				"float f(R x) { return x; }\n" + g, ""},
			{"mat3x3", "float f(mat3x3 x) { return 1.0; }\n" +
				"float g() { return f(mat3x3(1.0)); }\n", "float f(mat3 x) { return 1.0; }\n" +
				"float g() { return f(mat3x3(1.0)); }\n", ""},
			{"size spelled", "float f(float x[3]) { return 1.0; }\n" +
				"float g() { float a[3]; return f(a); }\n", "const int N = 3;\n" +
				"float f(float x[N]) { return 1.0; }\n" +
				"float g() { float a[3]; return f(a); }\n", ""},
			{"arms", "float f(vec2 x) { return 1.0; }\n" +
				"float g() { return f(vec2(1.0)); }\n", "#ifdef FAST\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"#else\n" +
				"float f(float x) { return 2.0; }\n" +
				"#endif\n" +
				"float g() {\n" +
				"#ifdef FAST\n" +
				"\treturn f(vec2(1.0));\n" +
				"#else\n" +
				"\treturn f(1.0);\n" +
				"#endif\n" +
				"}\n", ""},
			{"driver arms", "float f(vec2 x) { return 1.0; }\n" +
				"float g() { return f(vec2(1.0)); }\n", "#ifdef GL_EXT_x\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"#endif\n" +
				"#ifndef GL_EXT_x\n" +
				"float f(vec2 x) { return 2.0; }\n" +
				"#endif\n" +
				"float g() { return f(vec2(1.0)); }\n", ""},
			{"driver arms call", "float f(vec2 x) { return 1.0; }\n" +
				"float g() { return f(vec2(1.0)); }\n", "#ifdef GL_EXT_x\n" +
				"float f(vec2 x) { return 1.0; }\n" +
				"float g() { return f(vec2(1.0)); }\n" +
				"#else\n" +
				"float f(float x) { return 2.0; }\n" +
				"float g() { return f(1.0); }\n" +
				"#endif\n", ""},
			{"macro makes it", "float f(vec2 x) { return 1.0; }\n" +
				"float f(float x) { return 1.0; }\n" +
				"float g() { return f(vec2(1.0)); }\n", "#define D(T) float f(T x) { return 1.0; }\n" +
				"D(vec2)\n" +
				"float f(float x) { return 1.0; }\n" +
				"float g() { return f(vec2(1.0)); }\n", ""},
			{"became macro", "float f(float x) { return 1.0; }\n" + g, "#define f(x) (x)\n" + g, ""},
			{"builtin now", "float round(float x) { return 1.0; }\n" +
				"float g() { return round(1.0); }\n", "vec2 round(vec2 x, float y) { return x; }\n" +
				"float g() { return round(1.0); }\n", ""},
			{"macro text", "float f() { return 1.0; }\n" +
				"#define G f()\n" +
				"float g() { return G; }\n", "float f(float x) { return 1.0; }\n" +
				"#define G \\\n" +
				"  f(1.0)\n" +
				"float g() { return G; }\n", ""},
			{"comment", "float f(vec2 x) { return 1.0; }\n", "float f(float x) { return 1.0; }\n" +
				"// f(vec2(1.0))\n" +
				"/*\n" +
				" f(vec2(1.0)) */\n", ""},
			{"type", "float f(float x) { return x; }\n" + g, "float f(vec2 x) { return x.x; }\n" + g, "f CHANGED [[2]]; "},
			{"count", "float f(float x) { return x; }\n" + g, "float f(float x, float y) { return x; }\n" + g, "f CHANGED [[2]]; "},
			{"count none", "float f() { return 1.0; }\n" +
				"float g() { return f(); }\n", "float f(float x, float y) { return x; }\n" +
				"float g() { return f(); }\n", "f CHANGED [[2]]; "},
			{"any type", "struct B { float a; };\nfloat f(float x) { return x; }\n" +
				"float f(B x) { return x.a; }\nfloat g() { return f(B(1.0)); }\n",
				"struct T { float a; };\nfloat f(float x) { return x; }\n" +
				"float f(T x) { return x.a; }\nfloat g() { return f(T(1.0)); }\n", ""},
			{"prototype", "float f(float);\nfloat f(float x) { return x; }\n",
				"float f(float);\nfloat f(float x) { return x; }\n" +
				"float f(float x) { return x; }\n", "f TWICE [[2, 3]]; "},
			{"array twice", "float f(float x[3]) { return 1.0; }\n", "float f(float x[3]) { return 1.0; }\n" +
				"float f(float x[3]) { return 2.0; }\n", "f TWICE [[1, 2]]; "},
		};
		for (String[] c : p) {
			assertEquals(c[0], c[3], say(merged(v, c[1], c[2])));
		}
	}
}
