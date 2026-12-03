package de.markusfisch.android.shadereditor.syntax;

import java.util.Arrays;

/**
 * The comments and directive lines of a GLSL text, as the build reads
 * them (PreprocessorScan); the editor reads the tree's lexer
 * (GlslSyntax). It accepts any text and never throws. Its tokens are the
 * comments and the "#" that starts a directive, a DIRECTIVE token, in
 * order, each non-empty and inside the text.
 *
 * A directive starts at a "#" that is the first token on its physical
 * line and ends at the end of the logical line. As in GLSL, a comment
 * does not remove the line ends inside it. In a directive, a quote starts a
 * string that ends at the next quote or the end of the line, and holds
 * no comment.
 */
public final class GlslLexer {
	private final CharSequence text;
	private final int length;
	private int[] starts;
	private int[] ends;
	private int[] kinds;
	private int size;
	private boolean directive;
	private boolean lineStart = true;

	private GlslLexer(CharSequence text) {
		this.text = text;
		length = text.length();
		int capacity = length / 32 + 16;
		starts = new int[capacity];
		ends = new int[capacity];
		kinds = new int[capacity];
	}

	public static Tokens lex(CharSequence text) {
		GlslLexer lexer = new GlslLexer(text);
		lexer.run();
		return new Tokens(lexer.starts, lexer.ends, lexer.kinds, lexer.size);
	}

	private void run() {
		for (int i = 0; i < length; ) {
			char c = text.charAt(i);
			boolean first = lineStart;
			if (c == '\n' || c == '\r') {
				i = afterLineEnd(i);
				directive = false;
				lineStart = true;
			} else if (c == '\\' && isLineEnd(i + 1)) {
				i = afterLineEnd(i + 1);
				lineStart = true;
			} else if (Character.isWhitespace(c)) {
				++i;
			} else if (c == '/' && charAt(i + 1) == '/') {
				i = add(i, lineCommentEnd(i + 2), Style.COMMENT);
			} else if (c == '/' && charAt(i + 1) == '*') {
				add(i, i + 2, Style.COMMENT);
				i = ends[size - 1] = blockCommentEnd(i + 2);
			} else if (c == '#' && first && !directive) {
				directive = true;
				lineStart = false;
				i = add(i, i + 1, Style.DIRECTIVE);
			} else {
				// Any other token: a quote in a directive starts a string,
				// what else it is does not matter here.
				lineStart = false;
				i = c == '"' && directive ? stringEnd(i + 1) : i + 1;
			}
		}
	}

	private int lineCommentEnd(int i) {
		while (i < length) {
			char c = text.charAt(i);
			if (c == '\\' && isLineEnd(i + 1)) {
				i = afterLineEnd(i + 1);
			} else if (c == '\n' || c == '\r') {
				return i;
			} else {
				++i;
			}
		}
		return length;
	}

	private int blockCommentEnd(int i) {
		for (; i < length; ++i) {
			char c = text.charAt(i);
			if (c == '*' && charAt(i + 1) == '/') {
				return i + 2;
			} else if (c == '\n' || c == '\r') {
				directive = false;
				lineStart = true;
			}
		}
		return length;
	}

	private int stringEnd(int i) {
		for (; i < length; ++i) {
			char c = text.charAt(i);
			if (c == '"') {
				return i + 1;
			} else if (c == '\n' || c == '\r' ||
					(c == '\\' && isLineEnd(i + 1))) {
				return i;
			}
		}
		return length;
	}

	private int add(int start, int end, Style style) {
		if (size == starts.length) {
			int capacity = size * 2;
			starts = Arrays.copyOf(starts, capacity);
			ends = Arrays.copyOf(ends, capacity);
			kinds = Arrays.copyOf(kinds, capacity);
		}
		starts[size] = start;
		ends[size] = end;
		kinds[size] = style.ordinal() | (directive ? LineTokens.IN_DIRECTIVE : 0);
		++size;
		return end;
	}

	private boolean isLineEnd(int i) {
		char c = charAt(i);
		return c == '\n' || c == '\r';
	}

	private int afterLineEnd(int i) {
		return charAt(i) == '\r' && charAt(i + 1) == '\n' ? i + 2 : i + 1;
	}

	private char charAt(int i) {
		return i < length ? text.charAt(i) : 0;
	}
}
