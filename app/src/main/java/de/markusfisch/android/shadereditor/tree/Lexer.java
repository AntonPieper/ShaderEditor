package de.markusfisch.android.shadereditor.tree;

/**
 * Reads GLSL into tokens as Mesa's compiler does, and never throws. Each
 * rule was checked against Mesa, and LexerTest has a test of its name:
 * - A backslash at a line end joins the next line first.
 * - A backslash at the end of the text joins nothing.
 * - One line end is a line feed, a carriage return, or both in any order.
 * - A block comment does not end a directive.
 * - A line comment goes on behind a backslash.
 * - A directive starts at a hash first on its line.
 * - A continued line starts no directive.
 * - Two hashes are one operator and start no directive.
 * - A quote closed on its line is one token.
 * - No comment starts in a pragma or error line.
 * - Numbers are those of the language.
 * - What a compiler cannot read is invalid in code.
 */
final class Lexer {
	private static final String PUNCTUATORS = "<>+-*/%&|^=!,~;:?(){}[].#";
	private static final String GROWING = "<>+-*/%&|^=!#";
	// What Mesa's PATH token cannot hold of printable ASCII.
	private static final String UNQUOTED = "#$'<>@\\`";
	// How far into a directive a line ends, see RawLine.
	private static final int HASH = 1;
	private static final int NAMED = 2;
	private static final int RAW = 3;

	// No CharSequence: on Android 6 a call through the interface costs ten
	// times the read, and every character is read through it.
	private final String text;
	private final int length;
	private final RawTokens out;
	// Null when reading a line: then no token has a symbol.
	private final Symbols symbols;
	private final StringBuilder joinedSpelling = new StringBuilder();
	private int position;
	private boolean lineStart = true;
	private boolean spaced;
	private boolean directive;
	private int directiveTokens;
	// No comment starts in this directive line.
	private boolean raw;
	private boolean joined;
	// Reading one line by itself, whose comments are tokens too.
	private boolean line;
	private boolean breakFollows;
	private boolean half;
	private boolean continues;
	private int open;

	Lexer(String text, Symbols symbols, RawTokens out) {
		this.text = text;
		this.symbols = symbols;
		this.out = out;
		length = text.length();
	}

	// Reads line, without its line end, from state, see RawLine.
	Lexer(String line, int state, boolean breakFollows, RawTokens out) {
		this(line, null, out);
		this.line = true;
		this.breakFollows = breakFollows;
		lineStart = (state & RawLine.GOES_ON) == 0;
		int progress = state >> RawLine.DIRECTIVE_SHIFT;
		directive = progress != 0;
		directiveTokens = progress == HASH ? 1 : 2;
		raw = progress == RAW;
		half = (state & RawLine.HALF) != 0;
		int from = half ? past(0) : 0;
		if ((state & RawLine.BLOCK_COMMENT) != 0) {
			position = half && at(from) == '/'
					? from + 1 : blockCommentEnd(0);
		} else if ((state & RawLine.LINE_COMMENT) != 0) {
			position = lineCommentEnd(0);
		} else if (half && !raw && (at(from) == '/' || at(from) == '*')) {
			// The "/" the line before ends with starts a comment.
			position = at(from) == '/'
					? lineCommentEnd(from + 1) : blockCommentEnd(from + 1);
		}
		half &= from == length;
		comment(0, position);
	}

	int state() {
		if (open == RawLine.LINE_COMMENT || (open == 0 && !continues)) {
			return open;
		}
		// Whether a "*" in a block comment, or a "/" where a comment may
		// start, goes on into the next line.
		int last = out.size - 1;
		boolean goesOn = open != 0 ? continues : last < 0 ? half
				: !(directive && raw) &&
				out.kind[last] == RawTokens.PUNCTUATOR &&
				out.end[last] - out.start[last] == 1 &&
				text.charAt(out.start[last]) == '/' &&
				past(out.end[last]) == length;
		int progress = !directive ? 0 : directiveTokens == 1 ? HASH
				: raw ? RAW : NAMED;
		return open | (lineStart ? 0 : RawLine.GOES_ON) |
				progress << RawLine.DIRECTIVE_SHIFT |
				(goesOn ? RawLine.HALF : 0);
	}

	boolean next() {
		spaced = false;
		int start = gap(position);
		if (start >= length) {
			position = length;
			return false;
		}
		char c = text.charAt(start);
		int flags = (lineStart ? RawTokens.LINE_START : 0) |
				(directive ? RawTokens.DIRECTIVE : 0) |
				(spaced ? RawTokens.SPACED : 0);
		byte kind = RawTokens.PUNCTUATOR;
		int end = start + 1;
		joined = false;
		if (c == '#' && lineStart && !directive && after(end) != '#') {
			directive = true;
			directiveTokens = 0;
			raw = false;
			flags |= RawTokens.DIRECTIVE;
		} else if (isNameStart(c)) {
			kind = RawTokens.NAME;
			while (isNamePart(after(end))) {
				end = take(end);
			}
		} else if (isDigit(c) || (c == '.' && isDigit(after(end)))) {
			kind = RawTokens.NUMBER;
			end = number(start, c);
		} else if (c == '"' && (end = quoteEnd(end)) > start + 1) {
			kind = RawTokens.QUOTE;
		} else if (GROWING.indexOf(c) >= 0) {
			end = operator(end, c);
		} else if (PUNCTUATORS.indexOf(c) < 0) {
			kind = RawTokens.INVALID;
			if (Character.isHighSurrogate(c) &&
					Character.isLowSurrogate(at(end))) {
				++end;
			}
		}
		lineStart = false;
		position = end;
		flags |= line && directive
				? Math.min(directiveTokens + 1, 3) << RawTokens.PLACE : 0;
		int symbol = symbols == null ? -1 : joined
				? symbols.of(unjoined(start, end), 0, joinedSpelling.length())
				: symbols.of(text, start, end);
		out.add(kind, start, end, symbol, flags);
		if (directive && ++directiveTokens == 2) {
			String word = joined ? unjoined(start, end)
					: text.substring(start, end);
			raw = word.equals("pragma") || word.equals("error");
		}
		return true;
	}

	// A comment of a line read by itself is a token.
	private void comment(int start, int end) {
		if (line && end > start) {
			out.add(RawTokens.COMMENT, start, end, -1,
					directive ? RawTokens.DIRECTIVE : 0);
		}
	}

	private char at(int i) {
		return i < length ? text.charAt(i) : 0;
	}

	// Behind the backslashes at i that end their lines, or i.
	private int past(int i) {
		while (at(i) == '\\') {
			char c = at(i + 1);
			if (i + 1 >= length && breakFollows) {
				continues = true;
				return length;
			} else if (c == '\n') {
				i = at(i + 2) == '\r' ? i + 3 : i + 2;
			} else if (c == '\r') {
				i = at(i + 2) == '\n' ? i + 3 : i + 2;
			} else {
				break;
			}
		}
		return i;
	}

	private char after(int end) {
		return at(past(end));
	}

	private int take(int end) {
		int i = past(end);
		joined |= i != end;
		return i + 1;
	}

	private int gap(int i) {
		while (true) {
			char c = at(i);
			if (i >= length) {
				return length;
			} else if (c == '\\') {
				int j = past(i);
				if (j == i) {
					return i;
				}
				i = j;
			} else if (c == '/') {
				int j = past(i + 1);
				char d = at(j);
				if ((d != '/' && d != '*') || (directive && raw)) {
					return i;
				}
				int end = d == '/' ? lineCommentEnd(j + 1)
						: blockCommentEnd(j + 1);
				comment(i, end);
				i = end;
				spaced = true;
			} else if (c == '\n' || c == '\r') {
				lineStart = true;
				directive = false;
				spaced = true;
				++i;
			} else if (c == ' ' || c == '\t' || c == '\u000b' || c == '\f') {
				spaced = true;
				++i;
			} else {
				return i;
			}
		}
	}

	private int lineCommentEnd(int i) {
		while (true) {
			i = past(i);
			char c = at(i);
			if (i >= length || c == '\n' || c == '\r') {
				open = continues ? RawLine.LINE_COMMENT : 0;
				return i;
			}
			++i;
		}
	}

	private int blockCommentEnd(int i) {
		for (; i < length; ++i) {
			if (text.charAt(i) == '*') {
				int j = past(i + 1);
				if (at(j) == '/') {
					return j + 1;
				}
			}
		}
		open = RawLine.BLOCK_COMMENT;
		return length;
	}

	// Behind the quote that closes one opened before i, or i.
	private int quoteEnd(int i) {
		for (int j = i; ; ++j) {
			char c = at(j);
			if (c == '"') {
				return j + 1;
			} else if (j >= length || c < ' ' || c > '~' ||
					UNQUOTED.indexOf(c) >= 0) {
				return i;
			}
		}
	}

	// No longer than a number of the language: "09" is "0" and "9".
	private int number(int start, char first) {
		int end = start + 1;
		if (first == '0' && (after(end) | 0x20) == 'x') {
			int digits = take(end);
			if (!isHexDigit(after(digits))) {
				return end;
			}
			end = digits;
			while (isHexDigit(after(end))) {
				end = take(end);
			}
			return (after(end) | 0x20) == 'u' ? take(end) : end;
		}
		boolean real = first == '.';
		end = digits(end);
		if (!real && after(end) == '.') {
			real = true;
			end = digits(take(end));
		}
		if ((after(end) | 0x20) == 'e') {
			int exponent = take(end);
			char sign = after(exponent);
			if (sign == '+' || sign == '-') {
				exponent = take(exponent);
			}
			if (isDigit(after(exponent))) {
				real = true;
				end = digits(exponent);
			}
		}
		if (!real && first == '0') {
			// Octal: it ends before an 8 or a 9.
			end = start + 1;
			for (char c; (c = after(end)) >= '0' && c <= '7'; ) {
				end = take(end);
			}
		}
		char suffix = (char) (after(end) | 0x20);
		return suffix == (real ? 'f' : 'u') ? take(end) : end;
	}

	private int digits(int end) {
		while (isDigit(after(end))) {
			end = take(end);
		}
		return end;
	}

	private int operator(int end, char c) {
		char d = after(end);
		boolean twice = d == c && "+-&|^<>#".indexOf(c) >= 0;
		if (twice || (d == '=' && c != '#')) {
			end = take(end);
			if (twice && (c == '<' || c == '>') && after(end) == '=') {
				end = take(end);
			}
		}
		return end;
	}

	private String unjoined(int start, int end) {
		joinedSpelling.setLength(0);
		for (int i = past(start); i < end; i = past(i + 1)) {
			joinedSpelling.append(text.charAt(i));
		}
		return joinedSpelling.toString();
	}

	private static boolean isNameStart(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
	}

	private static boolean isNamePart(char c) {
		return isNameStart(c) || isDigit(c);
	}

	private static boolean isDigit(char c) {
		return c >= '0' && c <= '9';
	}

	private static boolean isHexDigit(char c) {
		return isDigit(c) || ((c | 0x20) >= 'a' && (c | 0x20) <= 'f');
	}
}
