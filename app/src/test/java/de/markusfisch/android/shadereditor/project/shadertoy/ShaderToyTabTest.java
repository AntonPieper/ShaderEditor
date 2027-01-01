package de.markusfisch.android.shadereditor.project.shadertoy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject.Tab;

/** One pasted tab, written as the import writes a tab. */
public class ShaderToyTabTest {
	private static final String TOY = "void mainImage(out vec4 c, " +
			"in vec2 p) {\n\tc = texture(iChannel0, p / iResolution.xy)" +
			" * sin(iTime);\n}\n";

	private static String code(Tab tab) {
		return tab.text().substring(tab.code());
	}

	@Test
	public void theCodeIsKeptAndAnInputIsDeclaredOnlyWhenNamed() {
		Tab tab = ShaderToyProject.tab(TOY, false, null);

		assertEquals(TOY, code(tab));
		assertTrue(tab.text().startsWith("#version 300 es\n"));
		assertTrue(tab.text().contains("uniform sampler2D iChannel0;"));
		assertTrue(tab.text().contains("uniform float time;"));
		assertFalse(tab.text().contains("uniform highp int frame;"));
		assertFalse(tab.text().contains("iChannel1"));
		assertFalse(tab.text().contains("README"));
		assertFalse(tab.text().contains("channel0.png"));
		assertFalse(tab.text().contains("does not say"));
		assertFalse(tab.text().contains("imported"));
		assertFalse(tab.text().contains("#pragma se input \"buffer"));
	}

	@Test
	public void aChannelTheTabDeclaresItselfIsNotDeclaredAgain() {
		assertEquals(1, declarations(ShaderToyProject.tab(
				"uniform sampler2D iChannel0;\n" + TOY, false, null)));
	}

	@Test
	public void aWiredChannelTheTabDeclaresItselfKeepsItsLine() {
		String own = "#pragma se input \"noise.png\" wrap=repeat\n" +
				"uniform sampler2D iChannel0;\n" + TOY;
		Tab tab = ShaderToyProject.tab(own, false, null);

		assertEquals(1, declarations(tab));
		assertEquals(own, code(tab));
	}

	@Test
	public void aChannelOnlyTextureCubeReadsIsACubeMap() {
		String main = "void mainImage(out vec4 c, in vec2 p) {\n\tc = ";
		assertTrue(ShaderToyProject.tab(main +
				"textureCube(iChannel0, vec3(p, 1.0));\n}\n", false, null)
				.text().contains("uniform samplerCube iChannel0;"));
		assertTrue(ShaderToyProject.tab(main +
				"texture(iChannel0, vec3(p, 1.0));\n}\n", false, null)
				.text().contains("uniform sampler2D iChannel0;"));
		assertTrue(ShaderToyProject.tab(main +
				"textureCube(iChannel0, vec3(p, 1.0)) + " +
				"texture(iChannel0, p);\n}\n", false, null)
				.text().contains("uniform sampler2D iChannel0;"));
	}

	private static int declarations(Tab tab) {
		return tab.text().split("uniform sampler2D iChannel0;", -1).length - 1;
	}

	@Test
	public void theFunctionsOfOlderTabsAreNamedAsTheyAreNow() {
		Tab old = ShaderToyProject.tab("void mainImage(out vec4 c, " +
				"in vec2 p) {\n\tc = texture2D(iChannel0, p);\n}\n",
				false, null);

		assertTrue(old.text().contains("#define texture2D texture\n"));
		assertFalse(old.text().contains("textureCube"));
		assertFalse(ShaderToyProject.tab(TOY, false, null).text()
				.contains("texture2D texture"));
	}

	@Test
	public void anImageDrawsOpaqueAndAPassKeepsItsAlpha() {
		assertTrue(ShaderToyProject.tab(TOY, false, null).text()
				.contains("shaderToyColor = vec4(color.rgb, 1.0);"));
		Tab pass = ShaderToyProject.tab(TOY, true, null);
		assertTrue(pass.text().contains("shaderToyColor = color;"));
		assertTrue(pass.text().contains("#pragma se output format=rgba16f\n"));
		assertFalse(pass.text().contains("initial="));
	}

	@Test
	public void aNameOfItsOwnStaysItsOwn() {
		String own = "float time = 1.0;\nvec2 resolution = vec2(2.0);\n" +
				TOY;
		Tab tab = ShaderToyProject.tab(own, false, null);

		assertEquals(own, code(tab));
		assertTrue(tab.text().contains("#define time shaderToyOwn_time"));
	}

	@Test
	public void windowsLineEndsStayAsTheyAre() {
		String crlf = TOY.replace("\n", "\r\n");
		Tab tab = ShaderToyProject.tab(crlf, false, null);

		assertEquals(crlf, code(tab));
		assertTrue(tab.text().contains("uniform float time;"));
	}

	@Test
	public void aVersionLineOfItsOwnIsReplacedByTheOneAbove() {
		Tab tab = ShaderToyProject.tab("#version 300 es\nprecision " +
				"mediump float;\n" + TOY, false, null);

		assertEquals(1, tab.text().split("#version", -1).length - 1);
		assertTrue(code(tab).startsWith("precision mediump float;\n"));
	}

	@Test
	public void aVersionBelowACommentAndAnOutputOfItsOwnAreNotRepeated() {
		Tab tab = ShaderToyProject.tab("// by me\r\n#version 300 es\r\n" +
				"out vec4 shaderToyColor;\r\n" + TOY, false, null);

		assertEquals(1, tab.text().split("#version", -1).length - 1);
		assertEquals(1, tab.text().split("out vec4 shaderToyColor", -1)
				.length - 1);
		assertTrue(code(tab).startsWith("// by me"));
	}

	@Test
	public void aVersionLineGoesWhateverItSays() {
		for (String line : new String[]{"#version 330 core",
				"#version 450 compatibility", "#version 300 es /* x */",
				"# version 100"}) {
			Tab tab = ShaderToyProject.tab("// by me\n" + line + "\n" + TOY,
					false, null);

			assertEquals(line, 1,
					tab.text().split("#\\s*version", -1).length - 1);
		}
	}

	@Test
	public void anOutputWithALocationIsNotDeclaredAgain() {
		Tab tab = ShaderToyProject.tab(
				"layout(location = 0) out vec4 shaderToyColor;\n" + TOY,
				false, null);

		assertEquals(TOY, code(tab));
	}

	@Test
	public void mainImageWithACommentOrALineBreakBeforeTheParenthesis() {
		String toy = "void mainImage // the entry\n(out vec4 c, in vec2 p)" +
				" { c = vec4(iTime); }\n";
		Tab tab = ShaderToyProject.tab(toy, false, null);

		assertEquals(toy, code(tab));
		assertTrue(tab.text().contains("mainImage(color, gl_FragCoord.xy)"));
	}

	@Test
	public void allFourChannelsAndTheirSizes() {
		String toy = "void mainImage(out vec4 c, in vec2 p) {\n" +
				"\tc = texture(iChannel0, p) + texture(iChannel1, p) +" +
				" texture(iChannel2, p) + texture(iChannel3, p);\n" +
				"\tc.xy *= iChannelResolution[3].xy;\n}\n";
		String text = ShaderToyProject.tab(toy, false, null).text();

		assertTrue(text.contains("uniform sampler2D iChannel0;\n" +
				"uniform sampler2D iChannel1;\nuniform sampler2D iChannel2;\n" +
				"uniform sampler2D iChannel3;\n"));
		for (int n = 0; n < 4; ++n) {
			assertTrue(text.contains("uniform sampler2D iChannel" + n + ";"));
			assertTrue(text.contains("textureSize(iChannel" + n + ", 0)"));
		}
		assertFalse(text.contains("#pragma se input \"buffer"));
	}

	@Test
	public void anEmptyMainImage() {
		String toy = "void mainImage(out vec4 c, in vec2 p) {}\n";
		Tab tab = ShaderToyProject.tab(toy, false, null);

		assertEquals(toy, code(tab));
		assertFalse(tab.text().contains("uniform"));
	}

	@Test
	public void aTextWithoutAFinalLineBreakEndsWithOne() {
		assertEquals("void mainImage(out vec4 c, in vec2 p) {}\n",
				code(ShaderToyProject.tab(
						"void mainImage(out vec4 c, in vec2 p) {}", false, null)));
	}

	@Test
	public void aFileOfFiveThousandLines() {
		StringBuilder sb = new StringBuilder(
				"float f0(float x) { return x * iTime; }\n");
		for (int i = 1; i < 2500; ++i) {
			sb.append("float f").append(i).append("(float x) {\n\treturn f")
					.append(i - 1).append("(x) + 1.0;\n}\n");
		}
		sb.append("void mainImage(out vec4 c, in vec2 p) {\n" +
				"\tc = vec4(f2499(p.x) + iResolution.x);\n}\n");
		String toy = sb.toString();
		assertTrue(toy.split("\n").length > 5000);

		Tab tab = ShaderToyProject.tab(toy, true, null);

		assertEquals(toy, code(tab));
		assertTrue(tab.code() < 2000);
	}

	// Below main, where the import has it: a #define of Common changes
	// nothing above.
	@Test
	public void theCommonTabBesideItIsIncludedAboveTheCode() {
		String common = "#define R iResolution\n#define F iFrame\n";
		Tab tab = ShaderToyProject.tab(TOY, false, common);

		assertEquals(TOY, code(tab));
		assertTrue(tab.text().endsWith("}\n\n#include \"common.glsl\"\n\n" +
				TOY));
		// Only Common names it.
		assertTrue(tab.text().contains("uniform highp int frame;"));
	}

	@Test
	public void anIncludeTheCodeHasIsNotWrittenTwice() {
		String own = "#include \"common.glsl\"\n" + TOY;
		Tab tab = ShaderToyProject.tab(own, false, "int f() { return iFrame; }");

		assertEquals(own, code(tab));
		assertEquals(tab.text().indexOf("#include"),
				tab.text().lastIndexOf("#include"));
		assertTrue(tab.text().contains("uniform highp int frame;"));
	}
}
