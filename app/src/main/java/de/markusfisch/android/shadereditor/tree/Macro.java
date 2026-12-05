package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

/**
 * What a #define line defines. body and kinds are its text: the raw
 * tokens from bodyAt on in the piece that has the line, a place good
 * only with that piece, so other text keeps only {@link #guessed}.
 * guess: an undecided conditional defines or undefines it. equals
 * compares the arrays as objects, {@link #expandsAs} what they hold.
 */
record Macro(int name, int nameAt, boolean function, int[] parameters,
		int[] body, byte[] kinds, int bodyAt, boolean guess) {
	/** Whether its text has "#" or "##", which GLSL ES does not have. */
	boolean pastes() {
		for (int i = 0; body != null && i < body.length; ++i) {
			if (body[i] == Words.HASH || body[i] == Words.PASTE) {
				return true;
			}
		}
		return false;
	}

	/** What #undef leaves of a name: nothing; it has no text. */
	static Macro undefined(int name, int nameAt, boolean guess) {
		return new Macro(name, nameAt, false, null, null, null, -1, guess);
	}

	// The same as a guess, for the line at nameAt that may define or
	// undefine it; its text is not written there, so bodyAt is -1.
	Macro guessed(int nameAt) {
		return new Macro(name, nameAt, function, parameters, body, kinds, -1,
				true);
	}

	boolean isDefined() {
		return body != null;
	}

	int parameter(int symbol) {
		for (int i = 0; i < parameters.length; ++i) {
			if (parameters[i] == symbol) {
				return i;
			}
		}
		return -1;
	}

	/** Whether other expands as this does, wherever each is written. */
	boolean expandsAs(Macro other) {
		return other != null && name == other.name &&
				guess == other.guess && function == other.function &&
				Arrays.equals(parameters, other.parameters) &&
				Arrays.equals(body, other.body) &&
				Arrays.equals(kinds, other.kinds);
	}
}
