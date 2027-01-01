package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class NarrowNumbersTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;\nlayout(location = 0) out vec4 c;\n";

	// The names told of a shader with these lines before main and in it, with
	// "!" where the text itself says mediump.
	private static String narrow(String globals, String main) {
		var names = new ArrayList<String>();
		for (var number : ShaderTree.read(HEAD + globals +
				"\nvoid main() {\n" + main + "\n}\n").narrowNumbers()) {
			names.add(number.name() + (number.byHand() ? "!" : ""));
		}
		return String.join(" ", names);
	}

	@Test
	public void whatNeedsMoreThan16BitsIsTold() {
		for (String needs : new String[]{"c.x = float(h >> 16);",
				"h = h << 0x10u;", "h <<= 31;", "h ^= h >> 16u;",
				"c.x = float(uint(h) << 16);", "c.x = float((h + 1u) >> 20);",
				"h *= 0x45d9f3bu;", "h = h * 1664525u + 3u;",
				"c.x = float(2654435769u * h);", "h ^= 0xFFFF0000u;",
				"if (h > 70000u) c.x = 1.;", "h = 65536u;",
				"h = floatBitsToUint(c.x);", "h ^= floatBitsToUint(c.x);",
				"h = h + 1u * (h >> 16);"}) {
			assertEquals(needs, "h", narrow("", "uint h = 1u; " + needs));
		}
		assertEquals("h", narrow("", "uint h = 0x9E3779B9u;"));
		assertEquals("h", narrow("", "int a, h = floatBitsToInt(c.x);"));
		assertEquals("v", narrow("", "uvec2 v; c.x = float(v.x >> 16);"));
		assertEquals("o", narrow("layout(location = 1) out uint o;",
				"o = floatBitsToUint(c.x);"));
		assertEquals("g", narrow("int g = 100000;", "c.x = float(g);"));
		assertEquals("x", narrow("#define MUL 1103515245\n" +
				"int f(const in int x) { return x * MUL; }",
				"c.x = float(f(1));"));
	}

	@Test
	public void whatIsWholeOrInDoubtIsNot() {
		for (String whole : new String[]{"c.x = float(h >> 15);",
				"h *= 65535u;", "h = (w >> 16) & 255u;", "h = w * 70000u;",
				"c.x = float((h ^ w) >> 16);", "c.x = float(w + h * w >> 16);",
				"c.x = float(w ^ h ^ 0x10000u);", "c.x = float(k >> 16);",
				"c.x = float(uint(c.y) >> 16);", "c.x = float(f(h) >> 16);",
				"h = floatBitsToUint(c.x) & 255u;", "c.x = 1e9 * float(h);",
				"c.x = float(h) * 100000.;", "h = h, w << 16;",
				"c.x = float(w >> h);"}) {
			assertEquals(whole, "", narrow("highp uint w;\n" +
							"const uint k = 99999u;\n" +
							"uint f(uint x) { return x; }",
					"uint h = 1u; " + whole));
		}
		assertEquals("", narrow("precision highp int;",
				"uint h = 0x9E3779B9u; h ^= h >> 16;"));
		// On a phone that has it, as the driver chooses.
		assertEquals("", narrow("#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
						"precision highp int;\n#else\n" +
						"precision mediump int;\n#endif",
				"uint h = 0x9E3779B9u;"));
		// A float of a cast, and the name behind it.
		assertEquals("", narrow("", "float a = float(int(c.x)), h; " +
				"h = 70000.; h += 70000.;"));
	}

	@Test
	public void onlyWhatMainComesTo() {
		String hash = "uint hash(uint x) { return x ^ (x >> 16); }";
		assertEquals("", narrow(hash, "c = vec4(1);"));
		assertEquals("x", narrow(hash, "c.x = float(hash(1u));"));
	}

	@Test
	public void theOrderOfThePrecisionsCounts() {
		String use = "h ^= h >> 16;";
		assertEquals("h", narrow("uint h;\nprecision highp int;", use));
		assertEquals("h!", narrow("precision mediump int;\nuint h;", use));
		assertEquals("h!", narrow("precision highp int;\nmediump uint h;",
				use));
		assertEquals("", narrow("precision mediump int;\nhighp uint h;",
				use));
		// Over pieces, which the tree reads apart.
		assertEquals("", narrow("precision highp int;\n" +
				"float f() { return 1.; }\n".repeat(200)
						.replace("f()", "f(int a)") + "uint h;", use));
	}

	@Test
	public void aPrecisionThatIsNotCompiledIsNone() {
		String use = "uint h = 1u; h ^= h >> 16;";
		assertEquals("h", narrow("#if 0\nprecision highp int;\n#endif", use));
		assertEquals("h", narrow("#if 0\nprecision mediump int;\n#endif",
				use));
		assertEquals("h", narrow("#if 0\n#define INT int\n" +
				"precision highp INT;\n#endif", use));
		// A name only a driver defines: it may be.
		String main = "void main() { int i = 100000; }\n";
		assertEquals(1, ShaderTree.read(main).narrowNumbers().size());
		assertEquals(List.of(), ShaderTree.read("#ifdef GL__HIGH\n" +
				"precision highp int;\n#endif\n" + main).narrowNumbers());
	}

	@Test
	public void aMacroForThePrecisionOrTheTypeIsNotTold() {
		String use = "uint h = 1u; h ^= h >> 16;";
		for (String macro : new String[]{
				"#define PREC highp\nprecision PREC int;",
				"#define PREC mediump\nprecision PREC int;",
				"#define INT int\nprecision highp INT;",
				"#define P precision highp int;\nP",
				"#define P precision highp\nP int;",
				"#define P \\\n precision highp \\\n int;\nP",
				"#define P(p,t) precision p t;\nP(highp,int)",
				"#ifdef GL_FRAGMENT_PRECISION_HIGH\n#define PREC highp\n" +
						"#else\n#define PREC mediump\n#endif\n" +
						"precision PREC int;"}) {
			assertEquals(macro, "", narrow(macro, use));
		}
		String read = "g ^= g >> 16;";
		assertEquals("", narrow("#define HP highp\nHP uint g;", read));
		assertEquals("", narrow("#define LOW mediump\nLOW uint g;", read));
		assertEquals("", narrow("#define U highp uint\nU g;", read));
		assertEquals("", narrow("#define U uint\nU g;", read));
		assertEquals(List.of(), ShaderTree.read(HEAD +
				"void main() { uint h = 70000u; }\n#define P precision")
				.narrowNumbers());
		// One that is surely empty says nothing.
		assertEquals("g", narrow("#define HP\nHP uint g;", read));
		// Nor does one of another type.
		assertEquals("h", narrow("#define PREC highp\n" +
				"precision PREC float;\nprecision PREC usampler2D;", use));
		assertEquals("h", narrow("#define P precision highp float;\nP", use));
	}

	@Test
	public void whatIsBrokenTellsNothing() {
		assertEquals("", narrow("uint h;", "h ^= h >> 16"));
	}
}
