package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

// The tokens the compiler parses, every macro expanded; each says
// where it is written and through which invocation it came.
final class CompiledTokens {
	int size;
	int[] symbol = new int[64];
	byte[] kind = new byte[64];
	// The raw token that spells it, or -1 - k for the k-th token out of
	// a macro's text, see macro and bodyIndex.
	int[] raw = new int[64];
	/** The raw token that names the outermost macro it came through, or -1. */
	int[] via = new int[64];
	// For tokens out of a macro's text: its name and which token of its
	// text; the #define line is the one in force at the invocation.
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

	void truncate(int index) {
		size = index;
		// Tokens out of macros' texts are numbered in order: the last
		// one left says how many there are.
		bodies = 0;
		for (int i = size; i-- > 0 && bodies == 0; ) {
			bodies = Math.max(0, -raw[i]);
		}
	}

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
