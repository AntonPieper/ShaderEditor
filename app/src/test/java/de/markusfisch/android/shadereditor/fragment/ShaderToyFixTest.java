package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

/** When the row of a file in Shadertoy's form offers to convert it. */
public class ShaderToyFixTest {
	private static final List<String> ROW =
			List.of(ProjectDiagnostic.SHADERTOY_FORM);
	private static final String TOY =
			"void mainImage(out vec4 c, in vec2 p) { c = vec4(1.0); }\n";

	@Test
	public void theRowOfTheFormOffersItWhileTheTextIsThatForm() {
		assertTrue(ShaderToyFix.offered(ROW, TOY));
	}

	@Test
	public void noOtherRowOffersIt() {
		assertFalse(ShaderToyFix.offered(
				List.of("defines no main, so it cannot run"), TOY));
		assertFalse(ShaderToyFix.offered(List.of(), TOY));
	}

	// The row stays until the next build: an edit that wrote a main or
	// cut the mainImage takes the offer back.
	@Test
	public void anEditedTextTakesTheOfferBack() {
		assertFalse(ShaderToyFix.offered(ROW,
				TOY + "void main() { mainImage(gl_FragColor, gl_FragCoord.xy); }"));
		assertFalse(ShaderToyFix.offered(ROW, "float k;\n"));
	}
}
