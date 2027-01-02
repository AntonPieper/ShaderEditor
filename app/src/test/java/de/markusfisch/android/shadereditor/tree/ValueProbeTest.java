package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

// Where the line goes that writes a value down. What a driver makes of it is
// not seen here.
public class ValueProbeTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;\n" +
			"uniform float time;\n" +
			"bool hit(out float t) { t = 7.0; return true; }\n" +
			"#define TIMES(i, n) for (int i = 0; i < n; ++i)\n" +
			"out vec4 color;\n";

	// The probe of the name between bars.
	private static ValueProbe of(String marked, boolean vertex) {
		int at = marked.indexOf('|');
		return ValueProbe.of(marked.replace("|", ""), at, vertex, false, 1);
	}

	// The body of main as it is built, where only what is said differs.
	private static void probed(String marked, String made) {
		var probe = of(HEAD + "void main() { " + marked + " }\n", true);
		String text = probe.text();
		int from = text.indexOf("void se_main() { ") + 17;
		assertEquals(made, text.substring(from, text.indexOf(" }\n", from)));
	}

	private static void none(String marked) {
		assertNull(of(HEAD + "void main() { " + marked + " }\n", true));
	}

	@Test
	public void behindTheStatement() {
		probed("float |a| = 1.0;", "float a = 1.0; se_probe(a);");
		probed("float a; if (time > 0.0) |a| = 1.0;",
				"float a; if (time > 0.0) { a = 1.0; se_probe(a); }");
		probed("float a; if (time > 0.0) { a = 1.0; } else |a| = 2.0;",
				"float a; if (time > 0.0) { a = 1.0; } " +
						"else { a = 2.0; se_probe(a); }");
	}

	@Test
	public void theInitializerReadsTheNameFromBefore() {
		probed("float a = 1.0; { float a = |a|; }",
				"float a = 1.0; { se_probe(a); float a = a; }");
	}

	@Test
	public void aConditionOnceItIsWorkedOut() {
		probed("float a; if (hit(|a|)) { }",
				"float a; if (se_is = (hit(a)), se_probe(a), se_is) { }");
		probed("float a; do a = 1.0; while (|a| < 1.0);",
				"float a; do a = 1.0; while (se_is = (a < 1.0), " +
						"se_probe(a), se_is);");
	}

	@Test
	public void aForByThePartTheNameStandsIn() {
		probed("for (int |i| = 0; i < 3; ++i) { }",
				"for (int i = 0; i < 3; ++i) { se_probe(i); { } }");
		probed("float d; for (int i = 0; i < 3; i += 2, d += |d|) { }",
				"float d; for (int i = 0; i < 3; i += 2, d += d, " +
						"se_probe(d)) { }");
	}

	@Test
	public void beforeAReturnUnlessItChangesTheName() {
		probed("float a; if (|a| > 0.0) return;",
				"float a; if (se_is = (a > 0.0), se_probe(a), se_is) return;");
		String f = "bool f() { float a = 1.0; return %s; }\nvoid main() { }\n";
		assertTrue(of(HEAD + String.format(f, "|a| > 0.0"), true).text()
				.contains("{ se_probe(a); return a > 0.0; }"));
		assertNull(of(HEAD + String.format(f, "hit(|a|)"), true));
	}

	@Test
	public void theWholeShadersNameOnceMainIsDone() {
		String text = of(HEAD.replace("float time", "float |time|") +
				"void main() { float time = 2.0; return; }\n", true).text();
		assertTrue(text.endsWith("se_main(); se_probe(time); }\n"));
	}

	@Test
	public void inAMacrosLoop() {
		probed("float a; TIMES(i, 3) |a| += 1.0;",
				"float a; TIMES(i, 3) { a += 1.0; se_probe(a); }");
		probed("float a; TIMES(|i|, 3) a += 1.0;",
				"float a; TIMES(i, 3) { se_probe(i); a += 1.0; }");
	}

	@Test
	public void theMemberChainIsTheValue() {
		probed("vec4 swim; vec2 b = swim.|zw|;",
				"vec4 swim; vec2 b = swim.zw; se_probe(swim.zw);");
	}

	@Test
	public void aCallATypeACommentAndWhatIsOffAreNoValue() {
		none("float a = |sin|(time);");
		none("|float| a = 1.0;");
		none("float a; // |a|\n");
		none("float a = vec2(time).|x|;");
		none("\n#if 0\nfloat |a|;\n#endif\n");
	}

	@Test
	public void whetherMainGetsToTheFunction() {
		String text = HEAD + "float f(float |v|) { return v; }\n" +
				"float g() { return f(1.0); }\nvoid main() { %s }\n";
		assertFalse(of(String.format(text, ""), true).called());
		assertTrue(of(String.format(text, "g();"), true).called());
	}

	@Test
	public void theFragmentShaderWritesTheValueAloneAtItsPixel() {
		String text = of(HEAD + "#define UV gl_FragCoord.xy\n" +
				"void main() { |color| = vec4(gl_FragCoord.x); }\n", false)
				.text();
		assertTrue(text.contains("    vec4 color;"));
		assertFalse(text.contains("out vec4 color"));
		assertTrue(text.contains("(out float t)"));
		assertTrue(text.contains("#define UV (gl_FragCoord + se_pixel).xy"));
		assertTrue(text.contains("(gl_FragCoord + se_pixel).x)"));
	}

	// The shader GLSL ES 3 gets, to the letter.
	@Test
	public void theWholeTextOfGlslEs3() throws IOException {
		String text = HEAD + "void main() { float |a| = time; " +
				"color = vec4(gl_FragCoord.x, a, 0.0, 1.0); }\n";
		try (var in = getClass().getResourceAsStream("/value-probe-300.txt")) {
			assertEquals(new String(in.readAllBytes(), StandardCharsets.UTF_8),
					of(text, true).text() + "----\n" + of(text, false).text());
		}
	}

	private static String old(String marked) {
		int at = marked.indexOf('|');
		String text = ValueProbe.of(marked.replace("|", ""), at, false, true,
				0).text();
		return text.substring(text.indexOf('\n') + 1);
	}

	@Test
	public void anOldShaderKeepsItsColorsToItselfAndWritesBytes() {
		assertEquals("precision mediump float;\n" +
						"#define OUT se_gl_FragColor\n" +
						"void se_main() { float a = (gl_FragCoord + se_pixel).x; " +
						"se_probe(a); OUT = vec4(a); }\n\n" +
						"#undef void\n#undef main\n" +
						"void main() { se_begin(); se_main(); se_write(); }\n",
				old("precision mediump float;\n#define OUT gl_FragColor\n" +
						"void main() { float |a| = gl_FragCoord.x; " +
						"OUT = vec4(a); }\n"));
		assertTrue(old("void main() { float |a| = 1.0; " +
				"gl_FragData[0] = vec4(a); }\n")
				.contains(" se_gl_FragData[0] = vec4(a);"));
	}

	@Test
	public void whatIsAskedIsWhatTheShaderAroundItReads() {
		assertTrue(old("void main() { |gl_FragColor| = vec4(1.0); }\n")
				.contains("{ se_gl_FragColor = vec4(1.0); " +
						"se_probe(se_gl_FragColor); }"));
		String place = "void main() { highp vec2 a = gl_FragCoord.|xy|; }\n";
		String made = "se_probe((gl_FragCoord + se_pixel).xy);";
		assertTrue(old(place).contains(made));
		assertTrue(of(HEAD + place, false).text().contains(made));
	}

	// The shader's macros hold for all that stands behind it: nothing there
	// may be a word they can mean, but the name that is asked.
	@Test
	public void noMacroOfTheShaderReachesTheProbe() {
		String text = "float |a| = 1.0;\nvoid main() { a; }\n";
		behindTheShader(old(text));
		behindTheShader(of(HEAD + text, false).text());
		behindTheShader(of(HEAD + text, true).text());
	}

	private static void behindTheShader(String text) {
		String own = text.substring(text.indexOf("void se_main() { a; }") + 21);
		assertTrue(own, own.contains("se_main(); se_probe(a); "));
		for (String word : own.split("\\W+")) {
			assertTrue(word + " in " + own, word.isEmpty() ||
					word.startsWith("se_") || word.equals("a") ||
					word.equals("undef") ||
					own.contains("\n#undef " + word + "\n"));
		}
	}

	// mediump and mediump may be added up in 16 bits, which have no half
	// pixels above 1024.
	@Test
	public void thePixelIsAddedUpInHighp() {
		String marked = "void main() { highp float |a| = gl_FragCoord.x; }\n";
		assertTrue(ValueProbe.of(marked.replace("|", ""), marked.indexOf('|'),
				false, true, 0).text().contains(" highp vec4 se_pixel;"));
	}
}
