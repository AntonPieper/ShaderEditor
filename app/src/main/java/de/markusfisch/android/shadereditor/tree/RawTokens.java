package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

// The tokens of a piece of text, in order and without overlap, with
// offsets from its start. Between two tokens lie only white space,
// comments and line continuations: text and tokens lose nothing.
final class RawTokens {
	static final byte NAME = 1;
	static final byte NUMBER = 2;
	static final byte PUNCTUATOR = 3;
	/** A quoted path; only #include and #pragma se have one. */
	static final byte STRING = 4;
	/** A character no token of the language starts with. */
	static final byte INVALID = 5;
	// A name right behind a number ("oo" of "1.0foo", "A" of "0x1e+A"):
	// the preprocessor reads both as one number and expands no macro there.
	static final byte GLUED_NAME = 6;
	/** A comment; only a line read by itself has them (RawLine). */
	static final byte COMMENT = 7;
	/** A quote closed on its line that is no path (Lexer). */
	static final byte QUOTE = 8;
	// In a line read by itself, the flags from this bit on hold which
	// token of its directive a token is (RawLine.place).
	static final int PLACE = 6;

	static final byte LINE_START = 1;
	/** Flag: a token of a directive line, its "#" included. */
	static final byte DIRECTIVE = 2;
	// Flag: white space or a comment stands before the token; a line
	// continuation does not, it leaves what it joins side by side.
	static final byte SPACED = 4;
	/** Flag, set by the directives: not compiled, in a branch that is off. */
	static final byte OFF = 8;
	// Flag, set by the directives: in a conditional that could not be
	// decided, so whether it is compiled is a guess.
	static final byte UNDECIDED = 16;
	// Flag, set by the directives on a directive line: the code before it,
	// back to the directive line before, is surely not compiled. OFF but on
	// an #elif, #else or #endif ending a branch that is off in compiled code.
	static final byte OFF_BEFORE = 32;

	int size;
	byte[] kind = new byte[64];
	byte[] flags = new byte[64];
	int[] start = new int[64];
	int[] end = new int[64];
	int[] symbol = new int[64];

	void add(byte kind, int start, int end, int symbol, int flags) {
		if (size == this.kind.length) {
			resize(Math.max(16, size * 2));
		}
		this.kind[size] = kind;
		this.flags[size] = (byte) flags;
		this.start[size] = start;
		this.end[size] = end;
		this.symbol[size++] = symbol;
	}

	boolean is(int index, int flag) {
		return (flags[index] & flag) != 0;
	}

	void truncate(int index) {
		size = index;
	}

	void trim() {
		resize(size);
	}

	private void resize(int capacity) {
		kind = Arrays.copyOf(kind, capacity);
		flags = Arrays.copyOf(flags, capacity);
		start = Arrays.copyOf(start, capacity);
		end = Arrays.copyOf(end, capacity);
		symbol = Arrays.copyOf(symbol, capacity);
	}
}
