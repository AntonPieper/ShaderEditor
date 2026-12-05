package de.markusfisch.android.shadereditor.tree;

// The tokens of one line, its comments among them, read from the state the
// line before ends in. Not thread-safe: one per thread, read for every line.
public final class RawLine {
	public static final int NUMBER = RawTokens.NUMBER;
	public static final int PUNCTUATOR = RawTokens.PUNCTUATOR;
	public static final int QUOTE = RawTokens.QUOTE;
	public static final int INVALID = RawTokens.INVALID;
	public static final int COMMENT = RawTokens.COMMENT;

	// The state, in 6 bits: in which comment the line ends, whether its
	// line goes on behind a token, whether a "/" or, in a block comment, a
	// "*" stands right before that continuation, and how far into a
	// directive the line is (0: none, 1: "#", 2: the name or more, 3: no
	// comment starts).
	public static final int BLOCK_COMMENT = 1;
	public static final int LINE_COMMENT = 2;
	static final int GOES_ON = 4;
	static final int HALF = 8;
	static final int DIRECTIVE_SHIFT = 4;

	private final RawTokens tokens = new RawTokens();

	// state is 0 for the first line, else what the line before returned.
	// Returns the state the next line starts in, less than 64.
	public int read(String line, int state, boolean breakFollows) {
		tokens.size = 0;
		Lexer lexer = new Lexer(line, state, breakFollows, tokens);
		while (lexer.next()) {
			// The tokens are in tokens.
		}
		return lexer.state();
	}

	public int size() {
		return tokens.size;
	}

	public int kind(int index) {
		return tokens.kind[index];
	}

	public int start(int index) {
		return tokens.start[index];
	}

	public int end(int index) {
		return tokens.end[index];
	}

	public boolean inDirective(int index) {
		return tokens.is(index, RawTokens.DIRECTIVE);
	}

	// 1 for the "#" of a directive, 2 for its name, 3 behind, else 0.
	public int place(int index) {
		return tokens.flags[index] >> RawTokens.PLACE & 3;
	}
}
