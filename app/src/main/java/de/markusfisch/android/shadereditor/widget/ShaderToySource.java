package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyInputs;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyJson;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;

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
		return AddPrecision.BLOCK + "\n" +
				ShaderToyInputs.declarations(src) +
				ShaderToyInputs.rename(src) +
				"\n\nvoid main() {\n" +
				"\tvec4 fragment_color;\n" +
				"\tmainImage(fragment_color, gl_FragCoord.xy);\n" +
				"\tgl_FragColor = fragment_color;\n" +
				"}\n";
	}

	/**
	 * @return {@code src} written as the import writes a tab, which is
	 * what project mode makes of it, or null if it needs no conversion.
	 */
	@Nullable
	public static ShaderToyProject.Tab tab(@NonNull String src) {
		return needsConversion(src)
				? ShaderToyProject.tab(src, false, null)
				: null;
	}

	/**
	 * Converts {@code document}, whose text is {@code src}, if one of the
	 * texts the edits put in brought its mainImage() in. The texts are
	 * used up, the conversion's own among them. asImport writes the file
	 * as {@link #tab} does, with the caret on the author's first line.
	 *
	 * @return the converted text, or null if it needs no conversion.
	 */
	@Nullable
	public static String convert(@NonNull Document document,
			@NonNull String src, @NonNull List<Text> inserted,
			boolean asImport) {
		String converted = null;
		int caret = 0;
		for (int i = 0; converted == null && i < inserted.size(); ++i) {
			if (needsConversion(src, inserted.get(i).toString())) {
				if (asImport) {
					ShaderToyProject.Tab tab = tab(src);
					converted = tab.text();
					caret = tab.code();
				} else {
					converted = convert(src);
				}
			}
		}
		if (converted != null) {
			replace(document, converted, caret);
		}
		inserted.clear();
		return converted;
	}

	/** Put converted in place of the whole text, as one undo step. */
	public static void replace(@NonNull Document document,
			@NonNull String converted, int caret) {
		document.beginBatch();
		document.replace(0, document.text().length(), Text.of(converted));
		document.select(caret, caret);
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
	 * @return True if {@code src} defines mainImage() but no main(). A
	 * shader from ShaderToy as JSON does not: its code is in its strings,
	 * and a main() round them makes no shader.
	 */
	public static boolean needsConversion(CharSequence src) {
		return PATTERN_SHADER_TOY.matcher(src).find() &&
				!PATTERN_MAIN.matcher(src).find() &&
				!ShaderToyJson.recognizes(src.toString());
	}
}
