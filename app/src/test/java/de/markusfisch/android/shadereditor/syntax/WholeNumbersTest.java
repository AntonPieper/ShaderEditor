package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Map;

import de.markusfisch.android.shadereditor.tree.ShaderTree;

public class WholeNumbersTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;\n" +
			"#define TWO 2\n" +
			"#define TWICE(x) ((x) * 2)\n" +
			"#define SAME(x) (x)\n" +
			"uniform float iTime;\n" +
			"uniform sampler2D tex;\n" +
			"struct Ray { vec3 at; float far; int steps; };\n" +
			"float f(float a, int b) { return a; }\n" +
			"float two(float a) { return a; }\n" +
			"float two(int a) { return 1.0; }\n" +
			"out vec4 color;\n" +
			"void main() {\n" +
			"vec2 uv; vec3 p; mat2 m; int i; uint u; float x; float[4] a;\n";

	@Test
	public void numbersBesideFloatsNeedToBeFloats() {
		assertEquals("iTime * [3]", found("iTime * 3"));
		assertEquals("[2] - iTime", found("2 - iTime"));
		assertEquals("uv * [2]", found("uv * 2"));
		assertEquals("m * [2]", found("m * 2"));
		assertEquals("sin(iTime) * -([3]) + [1]", found("sin(iTime) * -(3) + 1"));
		assertEquals("iTime > [2]", found("iTime > 2"));
		assertEquals("iTime * ([1] / [2])", found("iTime * (1 / 2)"));
		assertEquals("i > 0 ? x : [0]", found("i > 0 ? x : 0"));
		assertEquals("a[1] * [2]", found("a[1] * 2"));
	}

	@Test
	public void whatTakesAFloatNeedsOne() {
		assertEquals("float s = [2];", line("float s = 2;"));
		assertEquals("float s = -[2], t = 1.0, r = [0];",
				line("float s = -2, t = 1.0, r = 0;"));
		assertEquals("float s = i > 0 ? [1] : [0];",
				line("float s = i > 0 ? 1 : 0;"));
		assertEquals("x = [1];", line("x = 1;"));
		assertEquals("p.x = [1];", line("p.x = 1;"));
		assertEquals("p *= [2];", line("p *= 2;"));
		assertEquals("if (iTime > [3]) x = [0];", line("if (iTime > 3) x = 0;"));
		assertEquals("max(x, [0])", found("max(x, 0)"));
		assertEquals("clamp(p, [0], [1])", found("clamp(p, 0, 1)"));
		assertEquals("pow([2], [3])", found("pow(2, 3)"));
		assertEquals("textureLod(tex, uv, [0])", found("textureLod(tex, uv, 0)"));
		assertEquals("f([1], 1)", found("f(1, 1)"));
		assertEquals("Ray(p, [1], 1)", found("Ray(p, 1, 1)"));
		assertEquals("float[2]([1], 2.0)", found("float[2](1, 2.0)"));
		assertEquals("float g() { return [1]; }",
				marked("float g() { return 1; }", ""));
		assertEquals("const float K = [2];", marked("const float K = 2;", ""));
	}

	@Test
	public void whereAWholeNumberBelongsNothingIsSaid() {
		for (String line : new String[]{"int j = 2;", "i = i * 2;",
				"uint v = u >> 2;", "x = a[2];", "x = a[i + 1];",
				"for (int j = 0; j < 3; ++j) ++i;",
				"for (int j = 0; j < 3; j += 1) { }",
				"for (int j = 0, k = 1; j + k < 3; j += 2) { }",
				"vec2 v = vec2(1, 0);", "x = float(i * 2);",
				"i = 1 << 2;", "float[2] b;", "i = max(i, 0);",
				"ivec2 s = textureSize(tex, 0);",
				"color = texelFetch(tex, ivec2(0), 0);",
				"i = int(x) * 2;", "switch (i) { case 1: break; }"}) {
			assertEquals(line, line(line));
		}
	}

	@Test
	public void whereInDoubtNothingIsSaid() {
		for (String line : new String[]{
				// Out of a macro's text.
				"x = iTime * TWO;", "x = TWICE(iTime);",
				// Not known, or several heads.
				"x = nowhere * 2;", "x = nowhere(1);", "x = two(1);",
				// Not plain whole numbers.
				"x = iTime * 3u;", "x = iTime * 0x10;", "x = iTime * 010;",
				"x = iTime * i;"}) {
			assertEquals(line, line(line));
		}
		// An argument is written where it is.
		assertEquals("x = iTime * SAME([3]);", line("x = iTime * SAME(3);"));
	}

	// The one of GLSL ES 1.00 has the values in the head of a for as
	// constants.
	@Test
	public void aLoopIsReadAsAnyCodeInBothLanguages() {
		for (String line : new String[]{
				"for (float t = [0]; t < [3]; t += [1]) ++i;",
				"for (float t = [0]; t < 8.0; t++) x += [1];",
				"for (float t = 0.0; t < [8]; t++) { }",
				"for (float t = 9.0; t > 0.0; t -= [2]) { }",
				"for (int j = 0; j < 3; j += 1) x += [1];",
				"for (int j = 0; j < 3; ++j) i += 1;",
				"while (x < [3]) { x += [1]; }"}) {
			String written = line.replace("[", "").replace("]", "");
			assertEquals(line, line(written));
			String head = "precision highp float;\n" +
					"void main() {\nint i; float x;\n";
			assertEquals(line, marked(head, written, "}\n"));
		}
	}

	private static String found(String value) {
		String line = "x = float(" + value + ");";
		String marked = line(line);
		return marked.substring("x = float(".length(), marked.length() - 2);
	}

	private static String line(String line) {
		return marked(line, "}\n");
	}

	private static String marked(String line, String tail) {
		String head = tail.isEmpty() ? HEAD.substring(0,
				HEAD.indexOf("void main")) : HEAD;
		return marked(head, line, tail);
	}

	private static String marked(String head, String line, String tail) {
		String text = head + line + "\n" + tail;
		Map<Integer, String> numbers = WholeNumbers.of(ShaderTree.read(text),
				text, head.length(), head.length() + line.length());
		StringBuilder marked = new StringBuilder(text);
		int shift = 0;
		for (Map.Entry<Integer, String> number : numbers.entrySet()) {
			int at = number.getKey() + shift;
			marked.insert(at + number.getValue().length(), ']').insert(at, '[');
			shift += 2;
		}
		return marked.substring(head.length(), marked.length() -
				tail.length() - 1);
	}
}
