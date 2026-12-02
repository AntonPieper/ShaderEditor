package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

/**
 * The tokens the compiler parses: those of the text that no directive
 * turns off, with every macro expanded. Each says where it is written
 * and, if it came out of a macro, through which invocation.
 */
final class CompiledTokens {
	int size;
	int[] symbol = new int[64];
	byte[] kind = new byte[64];
	/**
	 * The raw token that spells it; or, for a token out of a macro's
	 * text, -1 - k for the k-th of {@link #macro} and {@link #bodyIndex}.
	 */
	int[] raw = new int[64];
	/** The raw token that names the outermost macro it came through, or -1. */
	int[] via = new int[64];
	/**
	 * For tokens out of a macro's text: the macro's name and which
	 * token of its text. Which #define line that is, is for whoever
	 * holds all the text to say: the one in force at the invocation.
	 */
	int[] macro = new int[4];
	int[] bodyIndex = new int[4];
	private int bodies;

	void add(int symbol, byte kind, int raw, int via) {
		if (size == this.symbol.length) {
			resize(Math.max(16, size * 2));
		}
		this.symbol[size] = symbol;
		this.kind[size] = kind;
		this.raw[size] = raw;
		this.via[size++] = via;
	}

	void add(int symbol, byte kind, int macro, int index, int via) {
		if (bodies == this.macro.length) {
			this.macro = Arrays.copyOf(this.macro, Math.max(4, bodies * 2));
			bodyIndex = Arrays.copyOf(bodyIndex, this.macro.length);
		}
		this.macro[bodies] = macro;
		bodyIndex[bodies] = index;
		add(symbol, kind, -1 - bodies++, via);
	}

	/** Forgets every token from index on. */
	void truncate(int index) {
		size = index;
		// Tokens out of macros' texts are numbered in order: the last
		// one left says how many there are.
		bodies = 0;
		for (int i = size; i-- > 0 && bodies == 0; ) {
			bodies = Math.max(0, -raw[i]);
		}
	}

	/** Gives back the room no token uses. */
	void trim() {
		resize(size);
		macro = Arrays.copyOf(macro, bodies);
		bodyIndex = Arrays.copyOf(bodyIndex, bodies);
	}

	private void resize(int capacity) {
		symbol = Arrays.copyOf(symbol, capacity);
		kind = Arrays.copyOf(kind, capacity);
		raw = Arrays.copyOf(raw, capacity);
		via = Arrays.copyOf(via, capacity);
	}
}
