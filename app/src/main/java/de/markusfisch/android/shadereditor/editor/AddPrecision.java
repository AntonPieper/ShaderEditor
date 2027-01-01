package de.markusfisch.android.shadereditor.editor;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.SourceText;

/**
 * Puts the precision of float or int into a document, in the head of the
 * file, above the uniforms and below #version: for float the block the
 * conversion from ShaderToy's form writes.
 */
public final class AddPrecision {
	public static final String BLOCK =
			"#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
					"precision highp float;\n" +
					"#else\n" +
					"precision mediump float;\n" +
					"#endif\n";

	private AddPrecision() {
	}

	private static final String INT = "precision highp int;\n";

	/** Whether text lacks the line of int, and so can be given it. */
	public static boolean lacksInt(String text) {
		return !PreprocessorScan.code(text).contains(INT.trim());
	}

	/** Add the line of int to document as one undo step. */
	public static void applyInt(Document document) {
		String text = document.text().toString();
		AddUniform.Place place = AddUniform.head(text);
		// Only GLSL ES 1.00 has phones without it.
		String line = CompiledSource.version(PreprocessorScan.scan(
				SourceText.lines(text), null)) >= 300 ? INT
				: "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" + INT + "#endif\n";
		document.replace(place.offset(), place.offset(),
				Text.of(place.afterLine() ? "\n" + line : line));
	}

	/** Add the block to document as one undo step. */
	public static void apply(Document document) {
		AddUniform.Place place = AddUniform.head(
				document.text().toString());
		String inserted = place.afterLine() ? "\n" + BLOCK : BLOCK + "\n";
		if (place.afterEndif()) {
			inserted = "\n" + inserted;
		}
		document.replace(place.offset(), place.offset(),
				Text.of(inserted));
	}
}
