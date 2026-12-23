package de.markusfisch.android.shadereditor.tree;

// Reads a text into tokens, one at a time, as a compiler does. It accepts any
// text and never throws. It also reads one line by itself from the state the
// line before ends in (RawLine), and then gives its comments too.
final class Lexer {
	private static final String PUNCTUATORS = "<>+-*/%&|^=!,~;:?(){}[].#";
	// Those of them another character may make a longer operator of.
	private static final String GROWING = "<>+-*/%&|^=!#";

	// A String and no CharSequence: every character is read through it,
	// and on Android 6 a call through the interface costs ten times
	// the read.
	private final String text;
	private final int length;
	private final Symbols symbols;
	private final RawTokens out;
	private final StringBuilder joinedSpelling = new StringBuilder();
	private int position;
	private boolean lineStart = true;
	private boolean spaced;
	// In a directive line: how many tokens it has so far.
	private boolean directive;
	private int directiveTokens;
	// Whether the token being read is written across a line continuation.
	private boolean joined;
	// Reading one line: whether its comments are tokens, whether a line
	// break follows it, whether it ends in a continuation, and in which
	// comment.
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

	// Reads line, without its line end, from state; see RawLine.
	Lexer(Symbols symbols, String line, int state, boolean breakFollows,
			RawTokens out) {
		this(line, symbols, out);
		this.line = true;
		this.breakFollows = breakFollows;
		lineStart = (state & RawLine.GOES_ON) == 0;
		int progress = state >> RawLine.DIRECTIVE_SHIFT;
		directive = progress != 0;
		directiveTokens = progress;
		half = (state & RawLine.HALF) != 0;
		int from = half ? past(0) : 0;
		if ((state & RawLine.BLOCK_COMMENT) != 0) {
			position = half && at(from) == '/'
					? from + 1 : blockCommentEnd(0);
		} else if ((state & RawLine.LINE_COMMENT) != 0) {
			position = lineCommentEnd(0);
		} else if (half && (at(from) == '/' || at(from) == '*')) {
			// The "/" the line before ends with starts a comment.
			position = at(from) == '/'
					? lineCommentEnd(from + 1) : blockCommentEnd(from + 1);
		}
		// What stands before a continuation of the line ends the half.
		half &= from == length;
		comment(0, position);
	}

	// After the last token of a line read by itself: the state it ends in.
	int state() {
		if (open == 0 && !continues) {
			return 0;
		} else if (open == RawLine.LINE_COMMENT) {
			// All that counts of a directive is that the comment is in one.
			return open | (directive ? 1 << RawLine.DIRECTIVE_SHIFT : 0);
		}
		// Whether a "*" in a block comment, or a "/" in code, goes on
		// into the next line.
		int last = out.size - 1;
		boolean goesOn = open != 0 ? continues : last < 0 ? half
				: out.kind[last] == RawTokens.PUNCTUATOR &&
				out.end[last] - out.start[last] == 1 &&
				text.charAt(out.start[last]) == '/' &&
				past(out.end[last]) == length;
		int progress = directive ? Math.min(directiveTokens, 2) : 0;
		return open | (lineStart ? 0 : RawLine.GOES_ON) |
				progress << RawLine.DIRECTIVE_SHIFT | (goesOn ? RawLine.HALF : 0);
	}

	/** Reads one more token; false at the end of the text. */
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
		if (c == '#' && lineStart && !directive) {
			directive = true;
			directiveTokens = 0;
			flags |= RawTokens.DIRECTIVE;
		} else if (c == '#' && directive && directiveTokens == 1) {
			// "##" first on a line: no directive has the name "#".
			kind = RawTokens.INVALID;
		} else if (isNameStart(c)) {
			kind = RawTokens.NAME;
			while (isNamePart(after(end))) {
				end = take(end);
			}
		} else if (isDigit(c) || (c == '.' && isDigit(after(end)))) {
			kind = RawTokens.NUMBER;
			end = number(start, c);
			if (end < 0) {
				kind = RawTokens.INVALID;
				end = ~end;
			}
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
		int symbol = joined ? symbols.of(unjoined(start, end), 0,
				joinedSpelling.length()) : symbols.of(text, start, end);
		flags |= line && directive
				? Math.min(directiveTokens + 1, 3) << RawTokens.PLACE : 0;
		out.add(kind, start, end, symbol, flags);
		if (directive) {
			++directiveTokens;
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

	// The character at i, 0 behind the end.
	private char at(int i) {
		return i < length ? text.charAt(i) : 0;
	}

	// Where the line goes on: i, or behind the backslashes that end
	// their lines at i.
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

	// The character a token that ends at end would go on with.
	private char after(int end) {
		return at(past(end));
	}

	// The end of the token with that character taken.
	private int take(int end) {
		int i = past(end);
		joined |= i != end;
		return i + 1;
	}

	// Where the next token starts at or behind i, or the end of the text.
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
				continue;
			} else if (c == '/') {
				int j = past(i + 1);
				char d = at(j);
				if (d != '/' && d != '*') {
					return i;
				}
				int end = d == '/' ? lineCommentEnd(j + 1)
						: blockCommentEnd(j + 1);
				comment(i, end);
				i = end;
			} else if (c == '\n' || c == '\r') {
				lineStart = true;
				directive = false;
				++i;
			} else if (Character.isWhitespace(c)) {
				++i;
			} else {
				return i;
			}
			spaced = true;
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
		at(length);
		open = RawLine.BLOCK_COMMENT;
		return length;
	}

	// The end of the number of the language that starts at start with
	// first: no longer than it is one. ~end for what is none: a decimal
	// integer that starts with 0 and has an 8 or a 9, an exponent
	// without digits.
	private int number(int start, char first) {
		int end = start + 1;
		if (first == '0' && (after(end) | 0x20) == 'x') {
			int x = end = take(end);
			while (isHexDigit(after(end))) {
				end = take(end);
			}
			return end != x && (after(end) | 0x20) == 'u' ? take(end) : end;
		}
		boolean real = first == '.';
		boolean notOctal = false;
		for (char c; isDigit(c = after(end)); ) {
			notOctal |= c > '7';
			end = take(end);
		}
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
			if (!isDigit(after(exponent))) {
				return ~exponent;
			}
			real = true;
			end = digits(exponent);
		}
		char suffix = (char) (after(end) | 0x20);
		end = suffix == (real ? 'f' : 'u') ? take(end) : end;
		return !real && first == '0' && notOctal ? ~end : end;
	}

	private int digits(int end) {
		while (isDigit(after(end))) {
			end = take(end);
		}
		return end;
	}

	// The end of the operator that starts with c before end.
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

	// The token [start, end) as it reads with its lines joined.
	private String unjoined(int start, int end) {
		joinedSpelling.setLength(0);
		for (int i = past(start); i < end; i = past(i + 1)) {
			joinedSpelling.append(text.charAt(i));
		}
		return joinedSpelling.toString();
	}

	// Any letter, as the editor has always coloured names; a compiler takes
	// only ASCII ones.
	private static boolean isNameStart(char c) {
		return Character.isLetter(c) || c == '_';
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
