package de.markusfisch.android.shadereditor.editor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.syntax.GlslWords;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.LexedLine;
import de.markusfisch.android.shadereditor.syntax.Style;

/**
 * Which words of the code are no name of their own to look up. Pure.
 */
public final class NameFilter {
	private NameFilter() {
	}

	/**
	 * Return the name the caret at column of line, which starts at offset
	 * lineStart of text, rests in: a name, or a built-in function or
	 * variable, in code or behind #define; null for none.
	 */
	@Nullable
	public static String nameAt(@NonNull LexedLine line, int column,
			int lineStart, @NonNull Knowledge known, @NonNull Text text) {
		String code = line.text();
		int start = column;
		while (start > 0 && isWordChar(code.charAt(start - 1))) {
			--start;
		}
		int end = column;
		while (end < code.length() && isWordChar(code.charAt(end))) {
			++end;
		}
		int i = start < end ? line.indexAt(start) : -1;
		Style style = i < 0 ? null : line.style(i);
		if ((style != Style.IDENTIFIER && style != Style.TYPE &&
				style != Style.BUILTIN_FUNCTION) ||
				(line.inDirective(i) && !code.trim().startsWith("#define")) ||
				noName(known, text, lineStart + start)) {
			return null;
		}
		String word = code.substring(start, end);
		Style kind = GlslWords.style(word, 0, word.length());
		return kind == Style.IDENTIFIER || kind == Style.BUILTIN_FUNCTION
				? word
				: null;
	}

	private static boolean isWordChar(char c) {
		return c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
				(c >= '0' && c <= '9');
	}

	/**
	 * Return whether the word at offset of text is no name of its own
	 * to look up: a field, behind a "." across spaces, line breaks, the
	 * comments that end lines and the backslashes that continue them,
	 * or where its struct declares it; or a qualifier in "layout(...)".
	 */
	public static boolean noName(Knowledge known, Text text, int offset) {
		if (inLayout(text, offset)) {
			return true;
		}
		int n = text.lineOf(offset);
		String line = text.line(n);
		int i = offset - text.lineStart(n);
		for (int lines = 0; lines < 8; ++lines) {
			while (i > 0 && (Character.isWhitespace(line.charAt(i - 1)) ||
					line.charAt(i - 1) == '\\')) {
				--i;
			}
			if (i > 0 || n == 0) {
				if (i > 0 && line.charAt(i - 1) == '.') {
					return true;
				}
				break;
			}
			line = text.line(--n);
			int comment = line.indexOf("//");
			i = comment > -1 ? comment : line.length();
		}
		for (Knowledge.Symbol symbol : known.symbols()) {
			if (symbol.from() > offset) {
				break;
			} else if (symbol.kind() == Knowledge.Kind.TYPE &&
					offset < symbol.to()) {
				for (Knowledge.Symbol part : symbol.parts()) {
					if (part.start() == offset) {
						return true;
					}
				}
			}
		}
		return false;
	}

	// Whether offset stands in the parentheses of a "layout" on its
	// line.
	private static boolean inLayout(Text text, int offset) {
		int lineStart = text.lineStart(text.lineOf(offset));
		String line = text.substring(lineStart, offset);
		for (int i = line.length(), depth = 0; i-- > 0; ) {
			char c = line.charAt(i);
			if (c == ')') {
				++depth;
			} else if (c == '(' && depth-- == 0) {
				return line.substring(0, i).trim().endsWith("layout");
			}
		}
		return false;
	}
}
