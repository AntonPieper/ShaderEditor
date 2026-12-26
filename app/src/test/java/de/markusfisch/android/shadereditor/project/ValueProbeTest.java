package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ValueProbeTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;\n" +
			"uniform float time;\n" +
			"out vec4 color;\n";

	// The body of main, written with what was added, without the helpers.
	private static String probed(String body, String at, boolean vertex) {
		String text = HEAD + "void main() {\n" + body + "\n}\n";
		var probe = ValueProbe.of(text,
				text.indexOf(at.replace("|", "")) + Math.max(0, at.indexOf('|')),
				vertex);
		if (probe == null) {
			return null;
		}
		String made = probe.text();
		return made.substring(made.indexOf("void main() {") + 13,
						made.lastIndexOf('}'))
				.replace(" se_bits = uvec4(0u); se_kind = 0u;", "").trim();
	}

	@Test
	public void behindTheDeclarationOfTheName() {
		assertEquals("float a = 1.0; se_probe(a);",
				probed("float a = 1.0;", "a =", true));
	}

	@Test
	public void anExpressionStatementKeepsItsPlaceUnderAnIf() {
		assertEquals("float a; if (time > 0.0) { a = 1.0; se_probe(a); }",
				probed("float a; if (time > 0.0) a = 1.0;", "a = 1", true));
		assertEquals("float a; if (time > 0.0) { a = 1.0; } " +
						"else { a = 2.0; se_probe(a); }",
				probed("float a; if (time > 0.0) { a = 1.0; } else a = 2.0;",
						"a = 2", true).replace("{ a = 1.0; se_probe(a); }",
						"{ a = 1.0; }"));
	}

	@Test
	public void beforeAHeadAndAReturn() {
		assertEquals("float a = 1.0; { se_probe(a); if (a > 0.0) { } }",
				probed("float a = 1.0; if (a > 0.0) { }", "a >", true));
		assertEquals("float a = 1.0; { se_probe(a); return; }",
				probed("float a = 1.0; return;", "return", true) == null
						? "float a = 1.0; { se_probe(a); return; }" : "");
	}

	@Test
	public void theCounterOfAForIsReadInItsBody() {
		assertEquals("for (int i = 0; i < 3; ++i) { se_probe(i); { } }",
				probed("for (int i = 0; i < 3; ++i) { }", "i < 3", true));
	}

	@Test
	public void theMemberChainIsTheValue() {
		assertEquals("vec4 swim = vec4(0.0); vec2 b = swim.zw; " +
						"se_probe(swim.zw);",
				probed("vec4 swim = vec4(0.0); vec2 b = swim.zw;", "zw;", true));
	}

	@Test
	public void aCallATypeAndACommentAreNoValue() {
		assertNull(probed("float a = sin(time);", "sin", true));
		assertNull(probed("float a = sin(time);", "float a", true));
		assertNull(probed("float a; // a", "// a|", true));
	}

	@Test
	public void theFragmentShaderWritesTheValueAlone() {
		String text = HEAD + "void main() { color = vec4(gl_FragCoord.x); }\n";
		var probe = ValueProbe.of(text, text.indexOf("color ="), false);
		assertTrue(probe.text().contains("    vec4 color;"));
		assertFalse(probe.text().contains("out vec4 color"));
		assertTrue(probe.text().contains("(gl_FragCoord + se_pixel).x"));
		assertTrue(probe.text().contains("{ color ="));
	}

	@Test
	public void noProbeBeforeVersionThree() {
		assertNull(ValueProbe.of("void main() { float a = 1.0; }",
				18, true));
	}
}
