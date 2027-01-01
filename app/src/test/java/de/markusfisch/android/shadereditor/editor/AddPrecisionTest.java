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
		assertEquals(BLOCK + es1 + "uniform int frame;\n",
				addedInt(BLOCK + "uniform int frame;\n"));
	}

	private static String addedInt(String text) {
		Document document = new Document(Text.of(text));
		assertTrue(AddPrecision.lacksInt(text));
		AddPrecision.applyInt(document);
		String result = document.text().toString();
		assertFalse(AddPrecision.lacksInt(result));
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
