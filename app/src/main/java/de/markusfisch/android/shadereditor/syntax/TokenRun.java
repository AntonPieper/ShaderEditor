package de.markusfisch.android.shadereditor.syntax;

// The tokens of a line, or of a text, in order.
interface TokenRun {
	int start(int index);

	int end(int index);

	Style style(int index);
}
