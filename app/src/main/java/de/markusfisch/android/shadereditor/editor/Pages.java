package de.markusfisch.android.shadereditor.editor;

// Comments that are written in as set pages among the lines of code: Up, Down,
// Home and End go by their rows. Each answers -1 where no page is concerned.
public interface Pages {
	// The offset count rows below head at x, above it for a count below 0.
	int beside(int head, int count, float x);

	// The start or the end of the row of head.
	int edge(int head, boolean end);

	// How far right offset is, also in code.
	float x(int offset);

	// The column of code nearest x.
	int column(float x);
}
