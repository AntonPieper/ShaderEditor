package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyInputs;

public final class ShaderToySource {
	// Used with find(), so no leading or trailing ".*": that would make
	// the search cost the square of the line length.
	private static final Pattern PATTERN_SHADER_TOY = Pattern.compile(
			"void\\s+mainImage\\s*\\(");
	private static final Pattern PATTERN_MAIN = Pattern.compile(
			"void\\s+main\\s*\\(");

	private ShaderToySource() {
	}

	/**
	 * @return {@code src} wrapped in a main() with the uniforms that
	 * have an equivalent renamed, or null if it needs no conversion.
	 */
	@Nullable
	public static String convert(@NonNull String src) {
		if (!needsConversion(src)) {
			return null;
		}
		// Only include and translate uniforms that have an equivalent.
		return "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
				"precision highp float;\n" +
				"#else\n" +
				"precision mediump float;\n" +
				"#endif\n\n" +
				ShaderToyInputs.declarations(src) +
				ShaderToyInputs.rename(src) +
				"\n\nvoid main() {\n" +
				"\tvec4 fragment_color;\n" +
				"\tmainImage(fragment_color, gl_FragCoord.xy);\n" +
				"\tgl_FragColor = fragment_color;\n" +
				"}\n";
	}

	/**
	 * Converts {@code document}, whose text is {@code src}, if one of the
	 * texts the edits put in brought its mainImage() in. The texts are
	 * used up, the conversion's own among them.
	 *
	 * @return the converted text, or null if it needs no conversion.
	 */
	@Nullable
	public static String convert(@NonNull Document document,
			@NonNull String src, @NonNull List<Text> inserted) {
		String converted = null;
		for (int i = 0; converted == null && i < inserted.size(); ++i) {
			if (needsConversion(src, inserted.get(i).toString())) {
				converted = convert(src);
			}
		}
		if (converted != null) {
			replace(document, converted);
		}
		inserted.clear();
		return converted;
	}

	/**
	 * Converts {@code document} as it is, whatever was put in, as one
	 * step of undo.
	 *
	 * @return False if it needs no conversion.
	 */
	public static boolean convert(@NonNull Document document) {
		String converted = convert(document.text().toString());
		if (converted != null) {
			replace(document, converted);
		}
		return converted != null;
	}

	private static void replace(Document document, String converted) {
		document.beginBatch();
		document.replace(0, document.text().length(), Text.of(converted));
		document.select(0, 0);
		document.endBatch();
	}

	/**
	 * @return True if {@code inserted} brought a mainImage() into
	 * {@code src} and {@code src} defines no main().
	 */
	static boolean needsConversion(String src, CharSequence inserted) {
		return PATTERN_SHADER_TOY.matcher(inserted).find() &&
				needsConversion(src);
	}

	/**
	 * @return True if {@code src} defines mainImage() but no main().
	 */
	public static boolean needsConversion(CharSequence src) {
		return PATTERN_SHADER_TOY.matcher(src).find() &&
				!PATTERN_MAIN.matcher(src).find();
	}
}
