package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AddPrecisionTest {
	private static final String BLOCK = AddPrecision.BLOCK;

	private static String added(String text) {
		Document document = new Document(Text.of(text));
		AddPrecision.apply(document);
		String result = document.text().toString();
		// One step of undo.
		document.undo();
		assertEquals(text, document.text().toString());
		assertFalse(document.canUndo());
		return result;
	}

	@Test
	public void theBlockStandsAtTheTopWhereTheConverterPutsIt() {
		assertEquals(BLOCK + "\nuniform float time;\nfloat k = time;\n",
				added("uniform float time;\nfloat k = time;\n"));
		assertEquals(BLOCK + "\n", added(""));
	}

	@Test
	public void itStaysBelowTheVersionAndAboveTheUniforms() {
		assertEquals("#version 300 es\n" + BLOCK + "\nuniform float t;\n",
				added("#version 300 es\nuniform float t;\n"));
		assertEquals("#version 100", added("#version 100").substring(0, 12));
		assertTrue(added("#version 100").endsWith(BLOCK));
	}

	@Test
	public void theLineOfIntStandsBesideThatOfFloat() {
		assertEquals("#version 300 es\nprecision highp float;\n" +
						"precision highp int;\n\nuniform int frame;\n",
				addedInt("#version 300 es\nprecision highp float;\n\n" +
						"uniform int frame;\n"));
		assertEquals("#version 300 es\nprecision highp int;\n" +
						"uniform int frame;\nprecision highp float;\n",
				addedInt("#version 300 es\nuniform int frame;\n" +
						"precision highp float;\n"));
		// GLSL ES 1.00 has phones without it.
		String es1 = "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
				"precision highp int;\n#endif\n";
		assertEquals(es1 + "uniform int frame;\n",
				addedInt("uniform int frame;\n"));
		assertEquals(es1 + BLOCK + "uniform int frame;\n",
				addedInt(BLOCK + "uniform int frame;\n"));
		assertEquals("precision mediump float;\n" + es1 + "void main() {}\n",
				addedInt("precision mediump float;\nvoid main() {}\n"));
	}

	@Test
	public void theLineOfIntStandsAboveAllCode() {
		String int3 = "precision highp int;\n";
		// "@" is where it goes.
		for (String text : new String[]{
				"#version 300 es\n@#include \"u.glsl\"\nprecision highp float;\n",
				"#version 300 es\n@uniform int frame;\nprecision highp int;\n",
				"#version 300 es\n@precision highp\n float;\nuniform int frame;\n",
				"#version 300 es\n@precision highp float; uniform int frame;\n",
				"#version 300 es\nprecision highp float;\n@/* a */ int a;\n",
				"#version 300 es\n\nprecision highp float;\n@\nint a;\n",
				"#version 300 es\n@precision highp float; /* a\n b */\nint a;\n",
				"/* a\n\n b */\n#version 300 es\n@// x\nuniform int frame;\n",
				"#version 300 es /* a\n b */\n@int a;\n",
				"#version 300 es\n#extension GL_OES_x : enable\n@int a;\n",
				"#version 300 es\n#ifdef GL_OES_x\n" +
						"#extension GL_OES_x : enable\n#endif\n@int a;\n",
				"#version 300 es\n#extension GL_OES_x \\\n : enable\n@int a;\n",
				"#version 300 es\n@#define A \\\n 1\nuniform int frame;\n"}) {
			assertEquals(text.replace("@", int3),
					addedInt(text.replace("@", "")));
		}
		assertEquals("#version 300 es\n" + int3, addedInt("#version 300 es"));
		String es1 = "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" + int3 + "#endif\n";
		for (String text : new String[]{
				"@#ifdef GL_ES\nprecision mediump float;\n" +
						"uniform int frame;\n#endif\n",
				"/* a\n\n b */\n\n@uniform int frame;\n",
				"@// the frame\nuniform int frame;\n",
				"#extension GL_OES_x : enable\n@int a;\n"}) {
			assertEquals(text.replace("@", es1),
					addedInt(text.replace("@", "")));
		}
	}

	@Test
	public void withoutASurePlaceThereIsNoLineOfInt() {
		for (String text : new String[]{
				// What stands above an #extension may be compiled or not.
				"#ifdef A\nint a;\n#endif\n#extension GL_OES_x : enable\n",
				"int a;\n#extension GL_OES_x : enable\n",
				"#include \"a.glsl\"\n#extension GL_OES_x : enable\n",
				"#ifdef A\n#extension GL_OES_x : enable\nint a;\n#endif\n",
				// Not whole, or there already.
				"#ifdef A\n#extension GL_OES_x : enable\nint a;\n",
				"/* a\nuniform int frame;\n",
				"#version 300 es\nprecision highp int;\nint a;\n",
				"#version 300 es\nprecision highp int;\n" +
						"precision highp float;\nint a;\n"}) {
			Document document = new Document(Text.of(text));
			assertFalse(text, AddPrecision.takesInt(AddPrecision.lines(text)));
			assertFalse(AddPrecision.applyInt(document));
			assertEquals(text, document.text().toString());
		}
	}

	private static String addedInt(String text) {
		Document document = new Document(Text.of(text));
		assertTrue(text, AddPrecision.takesInt(AddPrecision.lines(text)));
		assertTrue(AddPrecision.applyInt(document));
		String result = document.text().toString();
		assertFalse(text, AddPrecision.takesInt(AddPrecision.lines(result)));
		document.undo();
		assertEquals(text, document.text().toString());
		assertFalse(document.canUndo());
		return result;
	}

	@Test
	public void theConversionWritesTheSameBlock() {
		assertTrue(de.markusfisch.android.shadereditor.widget.ShaderToySource
				.convert("void mainImage(out vec4 c, in vec2 p) {}")
				.startsWith(BLOCK + "\n"));
	}
}
