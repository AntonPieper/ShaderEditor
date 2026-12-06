package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

// The tokens of a text in parallel arrays, so no token is an object.
final class RawTokens {
	static final byte NAME = 1;
	static final byte NUMBER = 2;
	static final byte PUNCTUATOR = 3;
	// A quote closed on its line, which the preprocessor reads as one token.
	static final byte QUOTE = 4;
	// A character no token of the language starts with.
	static final byte INVALID = 5;
	// Only a line read by itself has comments.
	static final byte COMMENT = 6;
	// The flags from this bit on hold RawLine.place.
	static final int PLACE = 6;

	static final byte LINE_START = 1;
	static final byte DIRECTIVE = 2;
	// White space or a comment stands before the token; a line continuation
	// does not, it leaves what it joins side by side.
	static final byte SPACED = 4;
	// Set by the preprocessor: in an arm that is not compiled.
	static final byte OFF = 8;
	// Set by the preprocessor: in a conditional it could not decide.
	static final byte UNDECIDED = 16;
	// Set by the preprocessor on a directive: the lines before it, back to
	// the directive before, are not compiled.
	static final byte OFF_BEFORE = 32;

	int size;
	byte[] kind = new byte[64];
	byte[] flags = new byte[64];
	int[] start = new int[64];
	int[] end = new int[64];
	int[] symbol = new int[64];

	void add(byte kind, int start, int end, int symbol, int flags) {
		if (size == this.kind.length) {
			int capacity = size * 2;
			this.kind = Arrays.copyOf(this.kind, capacity);
			this.flags = Arrays.copyOf(this.flags, capacity);
			this.start = Arrays.copyOf(this.start, capacity);
			this.end = Arrays.copyOf(this.end, capacity);
			this.symbol = Arrays.copyOf(this.symbol, capacity);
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
}
