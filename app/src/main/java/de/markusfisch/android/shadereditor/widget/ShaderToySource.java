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
	// The head of a mainImage() whose body has begun, without comments.
	private static final Pattern PATTERN_BODY = Pattern.compile(
			"void\\s+mainImage\\s*\\([^)]*\\)\\s*\\{");
	private static final Pattern PATTERN_COMMENT = Pattern.compile(
			"//[^\n]*|/\\*(?s:.*?)\\*/");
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
	 * texts the edits put in brought its mainImage() in. A head without a
	 * body converts nothing and is {@linkplain #awaitBody kept} until the
	 * body is there; otherwise the texts are used up, the conversion's own
	 * among them. asImport writes the file as {@link #tab} does. The caret
	 * goes to the author's first line, but stays where it is in the
	 * author's text when the head was typed and its body came later.
	 *
	 * @return the converted text, or null if it is not converted.
	 */
	@Nullable
	public static String convert(@NonNull Document document,
			@NonNull String src, @NonNull List<Text> inserted,
			boolean asImport) {
		boolean brought = false;
		boolean pasted = false;
		for (Text text : inserted) {
			String put = text.toString();
			if (PATTERN_SHADER_TOY.matcher(put).find()) {
				brought = true;
				// A paste has its lines or its body, a typed head neither.
				pasted |= text.lineCount() > 1 || hasBody(put);
			}
		}
		if (!brought || !needsConversion(src)) {
			inserted.clear();
			return null;
		}
		if (!hasBody(src)) {
			awaitBody(inserted);
			return null;
		}
		int anchor = document.selection().anchor();
		int head = document.selection().head();
		String converted;
		if (asImport) {
			ShaderToyProject.Tab tab = tab(src);
			converted = tab.text();
			if (pasted) {
				anchor = head = tab.code();
			} else {
				anchor = tab.code() + ShaderToyProject.inCode(src, anchor);
				head = tab.code() + ShaderToyProject.inCode(src, head);
			}
		} else {
			converted = convert(src);
			if (pasted) {
				anchor = head = 0;
			} else {
				int code = AddPrecision.BLOCK.length() + 1 +
						ShaderToyInputs.declarations(src).length();
				anchor = code + renamed(src, anchor);
				head = code + renamed(src, head);
			}
		}
		replace(document, converted, anchor, head);
		inserted.clear();
		return converted;
	}

	/** Keep of inserted only the heads that still wait for their body. */
	public static void awaitBody(@NonNull List<Text> inserted) {
		for (int i = inserted.size() - 1; i >= 0; --i) {
			String put = inserted.get(i).toString();
			if (!PATTERN_SHADER_TOY.matcher(put).find() || hasBody(put)) {
				inserted.remove(i);
			}
		}
	}

	private static boolean hasBody(String src) {
		return PATTERN_BODY.matcher(
				PATTERN_COMMENT.matcher(src).replaceAll(" ")).find();
	}

	// Where offset of src is once its inputs are renamed.
	private static int renamed(String src, int offset) {
		int word = offset;
		while (word > 0 && isWordPart(src.charAt(word - 1))) {
			--word;
		}
		int end = offset;
		while (end < src.length() && isWordPart(src.charAt(end))) {
			++end;
		}
		return ShaderToyInputs.rename(src.substring(0, word)).length() +
				Math.min(offset - word, ShaderToyInputs.rename(
						src.substring(word, end)).length());
	}

	private static boolean isWordPart(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}

	/** Put converted in place of the whole text, as one undo step. */
	public static void replace(@NonNull Document document,
			@NonNull String converted, int caret) {
		replace(document, converted, caret, caret);
	}

	private static void replace(Document document, String converted,
			int anchor, int head) {
		document.beginBatch();
		document.take(Text.of(converted), false);
		document.select(anchor, head);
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
