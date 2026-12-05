package de.markusfisch.android.shadereditor.tree;

/**
 * The tokens of one line, read by the lexer of the tree from the state
 * the line before ends in, with its comments among them: what the
 * editor colours. Reading a text line by line gives the tokens of the
 * whole text cut at line ends, but for a token written across a line
 * continuation, which each line has its half of. Not thread-safe: one
 * per thread, read again for every line.
 */
public final class RawLine {
	/** The kinds of token. */
	public static final int NUMBER = RawTokens.NUMBER;
	public static final int PUNCTUATOR = RawTokens.PUNCTUATOR;
	public static final int PATH = RawTokens.STRING;
	public static final int QUOTE = RawTokens.QUOTE;
	public static final int INVALID = RawTokens.INVALID;
	public static final int COMMENT = RawTokens.COMMENT;

	// The state, in 7 bits: in which comment the line ends, whether
	// its line goes on behind a token, whether a "/" or, in a block
	// comment, a "*" stands right before that continuation, and how far
	// into a directive the line is (0: none, 1: "#", 2: "# pragma", 3:
	// the name or more, 4: a quote starts a path, 5: no comment starts).
	public static final int BLOCK_COMMENT = 1;
	public static final int LINE_COMMENT = 2;
	/** The bits of a state that say it is in a directive line. */
	public static final int DIRECTIVE = 0x70;
	static final int GOES_ON = 4;
	public static final int HALF = 8;
	static final int DIRECTIVE_SHIFT = 4;

	private final RawTokens tokens = new RawTokens();
	private Symbols symbols = new Symbols();

	/**
	 * Reads line, without its line end, that starts in state: 0 for the
	 * first line or one behind a line that ends in nothing; else what
	 * the line before returned, which a line break follows. Returns the
	 * state the next line starts in, less than 128.
	 */
	public int read(String line, int state) {
		tokens.truncate(0);
		if (symbols.characters() > 1 << 16) {
			// Every name typed is kept; begin anew now and then.
			symbols = new Symbols();
		}
		Lexer lexer = new Lexer(symbols, line, state, tokens);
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

	/** Whether it is in a directive line, its "#" included. */
	public boolean inDirective(int index) {
		return tokens.is(index, RawTokens.DIRECTIVE);
	}

	/**
	 * Which token of its directive line it is: 1 for the "#", 2 for the
	 * name of the directive, 3 for any behind; 0 outside of one and for
	 * a comment.
	 */
	public int place(int index) {
		return tokens.flags[index] >> RawTokens.PLACE & 3;
	}
}
