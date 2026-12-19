package de.markusfisch.android.shadereditor.editor;

/**
 * Puts the precision of float into a document: the block the conversion
 * from ShaderToy's form writes, in the head of the file, above the
 * uniforms and below #version.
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
