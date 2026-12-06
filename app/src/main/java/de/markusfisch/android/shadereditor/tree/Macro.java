package de.markusfisch.android.shadereditor.tree;

// What a #define line defines; #undef leaves one without a body. guess: a
// conditional that could not be decided defines or undefines it.
record Macro(int name, boolean function, int[] parameters, int[] body,
		byte[] kinds, boolean guess) {
	// Whether its text has "#" or "##", which GLSL ES does not have.
	boolean pastes() {
		for (int i = 0; body != null && i < body.length; ++i) {
			if (body[i] == Words.HASH || body[i] == Words.PASTE) {
				return true;
			}
		}
		return false;
	}

	static Macro undefined(int name, boolean guess) {
		return new Macro(name, false, null, null, null, guess);
	}

	Macro guessed() {
		return new Macro(name, function, parameters, body, kinds, true);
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
}
