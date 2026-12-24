package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Set;

import de.markusfisch.android.shadereditor.tree.ShaderTree.Place;

// Where GLSL needs a constant, each case is one the offline Mesa
// compiler refuses with a uniform in the number's place, except the
// two of Appendix A of GLSL ES 1.00, which it accepts and a driver
// need not. The number is where @ stands; it is put there as tuning
// puts a uniform.
public class ConstantPlacesTest {
	@Test
	public void aConstOrGlobalInitializer() {
		assertEquals(Place.CONSTANT, es100(
				"void main() { const float k = @2.0; }"));
		assertEquals(Place.CONSTANT, es300(
				"const vec3 c = vec3(1.0, @0.5, 0.2);"));
		assertEquals(Place.CONSTANT, es100("float g = @2.0;"));
		assertEquals(Place.CONSTANT, es100(
				"struct S { float a; } s = S(@1.0);"));
		assertEquals(Place.CONSTANT, es100(
				"void main() { float a = 1.0, b; const float c = @2.0; }"));
		assertEquals(Place.CONSTANT, es100(
				"void main() { const struct S { float a; } s = S(@1.0); }"));
		// A function's body is no initializer of a global.
		assertEquals(Place.FREE, es100("float f(float x) { return x * @2.0; }"));
		assertEquals(Place.FREE, es100("void main() { float a = @2.0; }"));
		assertEquals(Place.FREE, es100(
				"float f(const float x) { float y = x * @2.0; return y; }"));
		assertEquals(Place.FREE, es100(
				"const float k = 1.0; void main() { float a = k * @2.0; }"));
	}

	@Test
	public void theSizeOfAnArray() {
		assertEquals(Place.CONSTANT, es300("void main() { float a[@3]; }"));
		assertEquals(Place.CONSTANT, es300(
				"void main() { float a[] = float[@3](1.0, 2.0, 3.0); }"));
		assertEquals(Place.FREE, es300(
				"void main() { float a[3] = float[3](@1.0, 2.0, 3.0); }"));
		assertEquals(Place.CONSTANT, es300("struct S { vec2 p[@4]; };"));
		assertEquals(Place.CONSTANT, es300("struct S { int a; };\n" +
				"void main() { S s[@2]; }"));
		assertEquals(Place.CONSTANT, es300("float f(float a[@2]) { return a[0]; }"));
		// An index may be a uniform in GLSL ES 3.00, not in ES 1.00.
		assertEquals(Place.FREE, es300(
				"uniform vec4 u[4]; void main() { vec4 a = u[@2]; }"));
		assertEquals(Place.CONSTANT, es100(
				"uniform vec4 u[4]; void main() { vec4 a = u[@2]; }"));
		assertEquals(Place.CONSTANT, es100(
				"void main() { vec3 v; float a = v[@1]; }"));
		assertEquals(Place.FREE, es100(
				"void main() { float a = vec2(@1.0, 2.0)[0]; }"));
	}

	@Test
	public void aLoopHeaderInGlslEs100() {
		String loop = "void main() { for (int i = 0; i < @3; ++i) { } }";
		assertEquals(Place.CONSTANT, es100(loop));
		assertEquals(Place.FREE, es300(loop));
		assertEquals(Place.CONSTANT, es100(
				"void main() { for (float x = 0.0; x < 1.0; x += @0.1) {} }"));
		// The body is not the header.
		assertEquals(Place.FREE, es100(
				"void main() { float s; for (int i = 0; i < 3; ++i) " +
						"{ s += @0.1; } }"));
	}

	@Test
	public void aCaseLabelOrALayout() {
		String cases = "void main() { int x; float c; switch (x) { " +
				"case 1: c = 2.0; break; case %s: c = %s; } }";
		assertEquals(Place.CONSTANT, es300(String.format(cases, "@2", "1.0")));
		assertEquals(Place.FREE, es300(String.format(cases, "2", "@1.0")));
		assertEquals(Place.CONSTANT, es300(
				"layout(location = @0) out vec4 color;"));
	}

	@Test
	public void theOffsetOfATexture() {
		String call = "uniform sampler2D s; void main() { vec4 c = %s; }";
		for (String constant : new String[]{
				"textureOffset(s, vec2(0.0), ivec2(@1))",
				"textureOffset(s, vec2(0.0), ivec2(@1), 0.5)",
				"textureProjOffset(s, vec3(1.0), ivec2(@1))",
				"texelFetchOffset(s, ivec2(0), 0, ivec2(@1))",
				"textureLodOffset(s, vec2(0.0), 0.0, ivec2(@1))",
				"textureProjLodOffset(s, vec3(1.0), 0.0, ivec2(0, @1))",
				"textureGradOffset(s, vec2(0.0), vec2(0.0), vec2(0.0), " +
						"ivec2(@1))",
				"textureProjGradOffset(s, vec3(1.0), vec2(0.0), vec2(0.0), " +
						"ivec2(@1))",
				// GLSL ES 3.10: the component too.
				"textureGather(s, vec2(0.0), @2)",
				"textureGatherOffset(s, vec2(0.0), ivec2(@1))",
				"textureGatherOffset(s, vec2(0.0), ivec2(1), @2)"}) {
			assertEquals(constant, Place.CONSTANT, of("#version 310 es\n" +
					String.format(call, constant)));
		}
		for (String free : new String[]{
				"textureGather(s, vec2(@0.5), 2)",
				"textureOffset(s, vec2(@0.5), ivec2(1))",
				"textureOffset(s, vec2(0.0), ivec2(1), @0.5)",
				"textureLodOffset(s, vec2(0.0), @0.5, ivec2(1))",
				"textureLod(s, vec2(0.0), @0.5)"}) {
			assertEquals(free, Place.FREE, of("#version 310 es\n" +
					String.format(call, free)));
		}
	}

	// Before 3.10 a textureGather is the shader's own.
	@Test
	public void theGathersAre310s() {
		String own = "float textureGather(float a, float b, float c) " +
				"{ return c; } void main() { textureGather(1.0, 2.0, @3.0); }";
		assertEquals(Place.FREE, es300(own));
		assertEquals(Place.CONSTANT, of("#version 310 es\nuniform sampler2D s; " +
				"void main() { textureGather(s, vec2(0.0), @2); }"));
	}

	// A macro's text is compiled where the macro is invoked; one the
	// app reads itself is read before that, as directives are.
	@Test
	public void macrosAndDirectives() {
		assertEquals(Place.CONSTANT, es100("#if FOO > @2\n#endif\n"));
		assertEquals(Place.CONSTANT, es100("#line @10\n"));
		assertEquals(Place.CONSTANT, es100("#define FTIME_PERIOD @7.0\n"));
		assertEquals(Place.CONSTANT, es100(
				"# define  FTIME_PERIOD \\\n@7.0\n"));
		assertEquals(Place.FREE, es100("#define SPEED @2.0\nvoid main() { }"));
		assertEquals(Place.FREE, es100("#define SPEED \\\n@2.0\n" +
				"void main() { float a = SPEED; }"));
		String both = "#define N @3\nvoid main() { float a[N]; int b = N; }";
		assertEquals(Place.CONSTANT, es100(both));
		assertEquals(Place.CONSTANT, es100(
				"#define SIZE(x) float a[x]\nvoid main() { SIZE(@2); }"));
	}

	// What no program compiles changes nothing; what a driver may
	// compile, it judges.
	@Test
	public void armsThatAreOff() {
		assertEquals(Place.NOT_COMPILED, es100(
				"#if 0\nfloat g = @2.0;\n#endif\n"));
		assertEquals(Place.NOT_COMPILED, es100(
				"#ifdef FOO\n#define N @3\n#endif\nvoid main() {}"));
		assertEquals(Place.FREE, es100(
				"#ifdef GL_OES_standard_derivatives\nfloat g = @2.0;\n#endif\n"));
		assertEquals(Place.FREE, es100(
				"#if 0\n#else\nvoid main() { float a = @2.0; }\n#endif\n"));
		assertEquals(Place.NOT_COMPILED, es100(
				"#if 0\r\nfloat g = @2.0;\r\n#endif\r\n"));
		assertEquals(Place.CONSTANT, es100(
				"#define FTIME_PERIOD \\\r\n@7.0\r\n"));
		// Nowhere: nothing to tell.
		assertEquals(Place.FREE, ShaderTree.read("float g;\n")
				.placeOf("se_tune0", Set.of()));
	}

	@Test
	public void commentsAreNotCode() {
		assertEquals(Place.FREE, es100("/* const float k = */ void main() { " +
				"float a = @2.0; }"));
		assertEquals(Place.FREE, es100("// float g = 1.0;\nvoid main() { " +
				"float a = @2.0; }"));
	}

	private static Place es100(String code) {
		return of(code);
	}

	private static Place es300(String code) {
		return of("#version 300 es\n" + code);
	}

	private static Place of(String code) {
		return ShaderTree.read(code.replace("@", "(se_tune0)"))
				.placeOf("se_tune0", Set.of("FTIME_PERIOD"));
	}
}
