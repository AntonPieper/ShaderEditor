package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

// What the directives before a place have set up: the version, the
// macros in force and the open conditionals.
final class Environment {
	// What is known of an open conditional.
	/** The code around it is compiled. */
	static final byte AROUND = 1;
	/** An arm of it is or was compiled. */
	static final byte TAKEN = 2;
	static final byte COMPILING = 4;
	static final byte ELSE = 8;
	static final byte UNDECIDED = 16;

	int version = 100;
	/** Whether an #include line was compiled: it may define any name. */
	boolean included;
	int open;
	int undecided;
	private byte[] conditionals = new byte[8];
	// By symbol.
	private Macro[] macros = new Macro[256];

	boolean compiling() {
		return open == 0 || (conditionals[open - 1] & COMPILING) != 0;
	}

	/** The macro a name is defined as, or null. */
	Macro macro(int symbol) {
		Macro macro = known(symbol);
		return macro != null && macro.isDefined() ? macro : null;
	}

	/** What the last #define or #undef of a name left, or null. */
	Macro known(int symbol) {
		return symbol < macros.length ? macros[symbol] : null;
	}

	/** Takes a #define line, or a #undef as {@link Macro#undefined}. */
	void define(Macro macro) {
		if (macro.name() >= macros.length) {
			macros = Arrays.copyOf(macros, Math.max(macro.name() + 1,
					macros.length * 2));
		}
		macros[macro.name()] = macro;
	}

	byte top() {
		return conditionals[open - 1];
	}

	void push(int conditional) {
		if (open == conditionals.length) {
			conditionals = Arrays.copyOf(conditionals, open * 2);
		}
		conditionals[open++] = (byte) conditional;
		undecided += (conditional & UNDECIDED) != 0 ? 1 : 0;
	}

	void replace(int conditional) {
		pop();
		push(conditional);
	}

	void pop() {
		undecided -= (top() & UNDECIDED) != 0 ? 1 : 0;
		--open;
	}

	byte[] conditionals() {
		return Arrays.copyOf(conditionals, open);
	}

	boolean has(byte[] conditionals) {
		if (conditionals.length != open) {
			return false;
		}
		for (int i = 0; i < open; ++i) {
			if (conditionals[i] != this.conditionals[i]) {
				return false;
			}
		}
		return true;
	}

	/** Takes what a piece that was read before leaves behind. */
	void pass(Piece piece) {
		for (Macro macro : piece.definitions) {
			define(macro);
		}
		version = piece.versionAfter;
		included = piece.included;
		open = 0;
		undecided = 0;
		for (byte conditional : piece.conditionalsAfter) {
			push(conditional);
		}
	}
}
