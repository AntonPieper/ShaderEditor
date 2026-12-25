package de.markusfisch.android.shadereditor.editor;

// The rows a view shows a text in whose lines wrap: Up, Down, Home and End go by
// them, and a screen reader's lines are they. A place between two rows of a line
// is the start of the lower one.
public interface Rows {
	// The start of the row count rows below that of offset, above it for a
	// count below 0; -1 where there is none.
	int row(int offset, int count);

	// How far right offset is.
	float x(int offset);

	// The offset nearest x in the row that starts at start.
	int at(int start, float x);
}
