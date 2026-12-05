package de.markusfisch.android.shadereditor.tree;

/**
 * Layer 0 of the tree: reads a text into tokens, one at a time. It
 * accepts any text and never throws.
 *
 * It reads as a compiler does (each rule checked against Mesa):
 *
 * A backslash that ends its line joins the next line to it before
 * anything else is read, in every version of the language. So a name,
 * a number, an operator or a comment marker may be written across it,
 * and is one token. A backslash that ends the text ends a line too:
 * the engine compiles the text with a line end behind it.
 *
 * A comment is white space. A block comment does not end the line it
 * starts on: a directive goes on behind one that spans lines.
 *
 * A directive starts at a "#" that is the first token on its line and
 * ends with the line.
 *
 * The tokens are those of the language: "1.0foo" is "1.0f" and "oo",
 * "09" is "0" and "9". But the preprocessor takes a number and every
 * letter, digit, dot and signed exponent that follows it without a
 * gap for one number, and expands no macro there: such a name is a
 * GLUED_NAME.
 *
 * A character a compiler cannot read (anything but a tab, a line end
 * and printable ASCII) is white space, as it is in the text the engine
 * compiles. Behind a backslash that ends a line of code it is left
 * out, and the line still goes on; in a comment it is a space there,
 * and the comment ends with its line.
 *
 * In #include and #pragma se a quote starts a path that ends at the
 * next quote or with the line. GLSL has no strings, but the
 * preprocessor reads a quote closed on its line as one token, in any
 * line, if it holds none of UNQUOTED: no comment starts in it. Any
 * other quote is a character no token starts with. Behind "# pragma"
 * but for #pragma se, and behind "# error", no comment starts.
 *
 * It also reads one line by itself, from the state the line before
 * ends in (see {@link RawLine}); it then gives its comments too.
 */
final class Lexer {
	private static final String PUNCTUATORS = "<>+-*/%&|^=!,~;:?(){}[].#";
	// Those of them another character may make a longer operator of.
	private static final String GROWING = "<>+-*/%&|^=!#";
	// What a quote of the preprocessor cannot hold (Mesa's PATH): a
	// backslash also where it joins the next line.
	private static final String UNQUOTED = "#$'<>@\\`\t\n\r";

	// A String and no CharSequence: every character is read through it,
	// and on Android 6 a call through the interface costs ten times
	// the read.
	private final String text;
	private final int length;
	private final int base;
	private final Symbols symbols;
	private final RawTokens out;
	private final StringBuilder joinedSpelling = new StringBuilder();
	private int position;
	private int reach;
	private boolean lineStart;
	private boolean spaced;
	// In a directive line: how many tokens it has so far, whether a
	// quote starts a path in it, and whether no comment starts.
	private boolean directive;
	private int directiveTokens;
	private boolean paths;
	private boolean raw;
	// Whether the token being read is written across a line continuation.
	private boolean joined;
	// Where the number ends that the preprocessor sees at this place.
	private int numberEnd;
	// Reading one line: whether its comments are tokens, the second
	// token of the directive was "pragma", the line ends in a
	// continuation, and in which comment.
	private boolean line;
	private boolean half;
	private boolean pragma;
	private boolean continues;
	private int open;

	/**
	 * @param from where to start: the start of the text, or behind a
	 *             token that is not in a directive line and is a ";"
	 *             or "}" or has a gap behind it
	 * @param out  receives the tokens, with offsets from there
	 */
	Lexer(String text, int from, Symbols symbols, RawTokens out) {
		this.text = text;
		this.symbols = symbols;
		this.out = out;
		length = text.length();
		base = from;
		position = from;
		reach = from - 1;
		lineStart = from == 0;
	}

	/** Reads line, without its line end, from state; see {@link RawLine}. */
	Lexer(Symbols symbols, String line, int state, RawTokens out) {
		this(line, 0, symbols, out);
		this.line = true;
		lineStart = (state & RawLine.GOES_ON) == 0;
		int progress = state >> RawLine.DIRECTIVE_SHIFT;
		directive = progress != 0;
		directiveTokens = Math.min(progress, 3);
		pragma = progress == 2;
		raw = pragma || progress == 5;
		paths = progress == 4;
		half = (state & RawLine.HALF) != 0;
		int from = half ? past(0, (state & RawLine.BLOCK_COMMENT) == 0) : 0;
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
		// What stands before a continuation of the line ends the half.
		half &= from == length;
		comment(0, position);
	}

	/** After the last token of a line read by itself: the state it ends in. */
	int state() {
		if (open == RawLine.LINE_COMMENT || (open == 0 && !continues)) {
			return open;
		}
		// Whether a "*" in a block comment, or a "/" in code, goes on
		// into the next line.
		int last = out.size - 1;
		boolean goesOn = open != 0 ? continues : last < 0 ? half
				: out.kind[last] == RawTokens.PUNCTUATOR &&
				out.end[last] - out.start[last] == 1 &&
				text.charAt(out.start[last]) == '/' &&
				past(out.end[last], true) == length;
		int progress = !directive ? 0 : paths ? 4 : directiveTokens == 1 ? 1
				: pragma ? 2 : raw ? 5 : 3;
		return open | (lineStart ? 0 : RawLine.GOES_ON) |
				progress << RawLine.DIRECTIVE_SHIFT | (goesOn ? RawLine.HALF : 0);
	}

	/**
	 * How many characters from the start were looked at, the end of
	 * the text counted as one. The tokens read so far stay the same
	 * whatever follows these.
	 */
	int reach() {
		return reach + 1 - base;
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
		if (c == '#' && lineStart && !directive && after(end) != '#') {
			directive = true;
			directiveTokens = 0;
			paths = false;
			flags |= RawTokens.DIRECTIVE;
		} else if (isNameStart(c)) {
			kind = start < numberEnd ? RawTokens.GLUED_NAME : RawTokens.NAME;
			while (isNamePart(after(end))) {
				end = take(end);
			}
		} else if (isDigit(c) || (c == '.' && isDigit(after(end)))) {
			kind = RawTokens.NUMBER;
			end = number(start, c);
			numberEnd = Math.max(numberEnd, preprocessingNumberEnd(end));
		} else if (c == '"' && paths) {
			kind = RawTokens.STRING;
			end = stringEnd(end);
		} else if (c == '"' && (end = quoteEnd(end)) > start + 1) {
			kind = RawTokens.QUOTE;
		} else if (GROWING.indexOf(c) >= 0) {
			end = operator(end, c);
		} else if (PUNCTUATORS.indexOf(c) < 0) {
			kind = RawTokens.INVALID;
		}
		lineStart = false;
		position = end;
		int symbol = joined ? symbols.of(unjoined(start, end), 0,
				joinedSpelling.length()) : symbols.of(text, start, end);
		flags |= line && directive
				? Math.min(directiveTokens + 1, 3) << RawTokens.PLACE : 0;
		out.add(kind, start - base, end - base, symbol, flags);
		if (directive && ++directiveTokens <= 3) {
			// "# include", or "# pragma se".
			paths |= directiveTokens == 2 ? symbol == Words.INCLUDE
					: directiveTokens == 3 && symbol == Words.SE && pragma;
			pragma = directiveTokens == 2 && symbol == Words.PRAGMA;
			raw = directiveTokens == 2 ? pragma || symbol == Words.ERROR
					: directiveTokens == 3 && raw && !paths;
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

	// The character at i, 0 behind the end; every look at the text.
	private char at(int i) {
		if (i > reach) {
			reach = i;
		}
		return i < length ? text.charAt(i) : 0;
	}

	// Where the line goes on: i, or behind the backslashes that end
	// their lines at i. In code what a compiler cannot read is left
	// out between such a backslash and its line end.
	private int past(int i, boolean code) {
		while (at(i) == '\\') {
			int j = i + 1;
			while (code && j < length && !compilerReads(at(j))) {
				++j;
			}
			char c = at(j);
			if (j >= length) {
				continues = true;
				return length;
			} else if (c == '\n') {
				i = at(j + 1) == '\r' ? j + 2 : j + 1;
			} else if (c == '\r') {
				i = at(j + 1) == '\n' ? j + 2 : j + 1;
			} else {
				break;
			}
		}
		return i;
	}

	// The character a token that ends at end would go on with.
	private char after(int end) {
		return at(past(end, true));
	}

	// The end of the token with that character taken.
	private int take(int end) {
		int i = past(end, true);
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
				int j = past(i, true);
				if (j == i) {
					return i;
				}
				i = j;
				continue;
			} else if (c == '/') {
				int j = past(i + 1, true);
				char d = at(j);
				if ((d != '/' && d != '*') || (directive && raw)) {
					return i;
				}
				int end = d == '/' ? lineCommentEnd(j + 1)
						: blockCommentEnd(j + 1);
				comment(i, end);
				i = end;
			} else if (c == '\n' || c == '\r') {
				lineStart = true;
				directive = false;
				paths = false;
				++i;
			} else if (c == ' ' || c == '\t' || !compilerReads(c)) {
				++i;
			} else {
				return i;
			}
			spaced = true;
		}
	}

	private int lineCommentEnd(int i) {
		while (true) {
			i = past(i, false);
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
				int j = past(i + 1, false);
				if (at(j) == '/') {
					return j + 1;
				}
			}
		}
		at(length);
		open = RawLine.BLOCK_COMMENT;
		return length;
	}

	private int stringEnd(int i) {
		for (; i < length; ++i) {
			char c = at(i);
			if (c == '"') {
				return i + 1;
			} else if (c == '\n' || c == '\r' ||
					(c == '\\' && past(i, true) != i)) {
				return i;
			}
		}
		at(length);
		return length;
	}

	// Behind the quote that closes one opened before i, or i.
	private int quoteEnd(int i) {
		for (int j = i; ; ++j) {
			char c = at(j);
			if (c == '"') {
				return j + 1;
			} else if (j >= length || UNQUOTED.indexOf(c) >= 0) {
				return i;
			}
		}
	}

	// The end of the number of the language that starts at start with
	// first: no longer than it is one.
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

	// Where the preprocessor's number ends that has a number of the
	// language up to end: behind every letter, digit, underscore and
	// dot that follows, and every sign behind an e or a p.
	private int preprocessingNumberEnd(int end) {
		boolean wasJoined = joined;
		while (true) {
			char c = after(end);
			if (isNamePart(c) || c == '.') {
				end = take(end);
			} else if ((c == '+' || c == '-') && isExponent(end)) {
				end = take(end);
			} else {
				joined = wasJoined;
				return end;
			}
		}
	}

	// Whether the character before end, which belongs to a number, is
	// an e or a p.
	private boolean isExponent(int end) {
		int c = text.charAt(end - 1) | 0x20;
		return c == 'e' || c == 'p';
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
		for (int i = past(start, true); i < end; i = past(i + 1, true)) {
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

	private static boolean compilerReads(char c) {
		return c == '\t' || c == '\n' || c == '\r' || (c >= 0x20 && c <= 0x7e);
	}
}
