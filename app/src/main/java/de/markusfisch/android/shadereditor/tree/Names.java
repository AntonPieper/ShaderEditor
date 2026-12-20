package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

/**
 * What a piece of the tree does with names, in the order of the text:
 * scopes opened and closed, declarations, uses. The parser writes it
 * without knowing what a name means ({@link Meanings} works that out).
 * Where a step needs a value's type it names the step that has it; a
 * type of the language is NO_STRUCT, or -2 - t, t the token of its word.
 */
final class Names {
	/**
	 * A scope opens before token b; a is the step that closes it. It
	 * closes with token b of that step.
	 */
	static final byte OPEN = 1;
	/**
	 * a is CUT where the scope does not end by itself: the text ends in
	 * it ("}" or ";" missing at its end, a loop with no body yet), or a
	 * word that never stands in a function ends it, as "in" does while
	 * "int" is typed. It goes on to the end of the text, or of that word.
	 */
	static final byte CLOSE = 2;
	static final int CUT = 1;
	/** Token a declares a variable; b is the step of its type. */
	static final byte VARIABLE = 3;
	/** Token a is the name of a function's head; b the step of what it returns. */
	static final byte FUNCTION = 4;
	/**
	 * A struct with the name of token a, or -1 for none: FIELD steps
	 * follow up to END. The step is also the struct as a type.
	 */
	static final byte STRUCT = 5;
	/** As STRUCT, for the block of token a behind uniform, in or out. */
	static final byte BLOCK = 6;
	/** Token a declares a field of the struct or block that is open; b is the step of its type. */
	static final byte FIELD = 7;
	/** The fields end. For a block, b is 1 if it has no instance: its fields are variables. */
	static final byte END = 8;
	/** Token a is a name where a type stands. */
	static final byte TYPE = 9;
	/** Token a is a name used as a value. */
	static final byte VALUE = 10;
	/** Token a is a name that is called, with b arguments. */
	static final byte CALL = 11;
	/** Token a selects a member of the value of step b. */
	static final byte MEMBER = 12;
	/** The value of step a or step b, which are of one type: of "?:". */
	static final byte EITHER = 13;
	/** Token a is a name inside an ERROR node. */
	static final byte SKIPPED = 14;
	/** The head of the last FUNCTION step has a parameters. */
	static final byte PARAMETERS = 15;

	static final int NO_STRUCT = -1;

	int size;
	byte[] step = new byte[64];
	int[] a = new int[64];
	int[] b = new int[64];

	int add(byte step, int a, int b) {
		if (size == this.step.length) {
			resize(Math.max(16, size * 2));
		}
		this.step[size] = step;
		this.a[size] = a;
		this.b[size] = b;
		return size++;
	}

	void trim() {
		resize(size);
	}

	private void resize(int capacity) {
		step = Arrays.copyOf(step, capacity);
		a = Arrays.copyOf(a, capacity);
		b = Arrays.copyOf(b, capacity);
	}
}
