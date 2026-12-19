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
	public void theConversionWritesTheSameBlock() {
		assertTrue(de.markusfisch.android.shadereditor.widget.ShaderToySource
				.convert("void mainImage(out vec4 c, in vec2 p) {}")
				.startsWith(BLOCK + "\n"));
	}
}
