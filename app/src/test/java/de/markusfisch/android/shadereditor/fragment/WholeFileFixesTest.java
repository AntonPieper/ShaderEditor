package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

/** When the row of a file offers a fix that changes the file as a whole. */
public class WholeFileFixesTest {
	private static final List<String> FORM =
			List.of(ProjectDiagnostic.SHADERTOY_FORM);
	private static final List<String> NO_PRECISION =
			List.of("' : No precision specified for (float)");
	private static final String TOY =
			"void mainImage(out vec4 c, in vec2 p) { c = vec4(1.0); }\n";

	@Test
	public void theRowOfTheFormOffersItWhileTheTextIsThatForm() {
		assertTrue(WholeFileFixes.convert(FORM, TOY));
	}

	@Test
	public void theRowOfAPassOffersItToo() {
		assertTrue(WholeFileFixes.convert(
				List.of(ProjectDiagnostic.SHADERTOY_PASS), TOY));
	}

	// One undo step; a pass keeps its alpha, any other file does not.
	@Test
	public void theTapWritesTheTabAsOneStepOfUndo() {
		Document document = new Document(Text.of(TOY));
		WholeFileFixes.write(document,
				List.of(ProjectDiagnostic.SHADERTOY_PASS));

		String text = document.text().toString();
		assertTrue(text.contains("shaderToyColor = color;"));
		assertTrue(text.endsWith(TOY));
		assertEquals(text.length() - TOY.length(),
				document.selection().head());
		document.undo();
		assertEquals(TOY, document.text().toString());
		assertFalse(document.canUndo());

		WholeFileFixes.write(document, FORM);
		assertTrue(document.text().toString()
				.contains("vec4(color.rgb, 1.0)"));
	}

	@Test
	public void noOtherRowOffersIt() {
		assertFalse(WholeFileFixes.convert(
				List.of("defines no main, so it cannot run"), TOY));
		assertFalse(WholeFileFixes.convert(List.of(), TOY));
		assertFalse(WholeFileFixes.convert(NO_PRECISION, TOY));
	}

	// The row stays until the next build: an edit that wrote a main or
	// cut the mainImage takes the offer back.
	@Test
	public void anEditedTextTakesTheOfferBack() {
		assertFalse(WholeFileFixes.convert(FORM, TOY +
				"void main() { mainImage(gl_FragColor, gl_FragCoord.xy); }"));
		assertFalse(WholeFileFixes.convert(FORM, "float k;\n"));
	}

	@Test
	public void theRowOfAFloatWithoutPrecisionOffersIt() {
		assertTrue(WholeFileFixes.precision(NO_PRECISION, "float k;\n"));
		assertFalse(WholeFileFixes.precision(FORM, "float k;\n"));
	}

	@Test
	public void aSecondTapAddsNoSecondBlock() {
		Document document = new Document(Text.of("float k;\n"));
		AddPrecision.apply(document);
		assertFalse(WholeFileFixes.precision(NO_PRECISION,
				document.text().toString()));
	}
}
