package de.markusfisch.android.shadereditor.tree;

// What a #define line leaves: whether the name takes arguments, and the
// symbols of its text; #undef leaves no text. guess: a conditional that could
// not be decided defines or undefines it.
record Macro(int name, boolean function, int[] body, boolean guess) {
	static Macro undefined(int name, boolean guess) {
		return new Macro(name, false, null, guess);
	}

	Macro guessed() {
		return new Macro(name, function, body, true);
	}

	boolean isDefined() {
		return body != null;
	}
}
