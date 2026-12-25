package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;

// One line laid out with its colours, in one row or, where lines wrap, in
// several. Offsets count UTF-16 units into the line;
// x is measured from the start of the line, y from its top.
interface LineLayout extends TouchSelection.Line {
	// What a line's length may decide, and the only thing it does: a longer
	// line is laid out column by column (MonoLineLayout) whatever it holds,
	// since the platform's layout costs its whole length, and is not recorded
	// whole (isWhole). It is coloured and drawn only where it is visible.
	int LONG = 10_000;

	float xOf(int offset);

	// The x of each offset from from to to into xs.
	default void xsOf(int from, int to, float[] xs) {
		for (int i = from; i <= to; ++i) {
			xs[i - from] = xOf(i);
		}
	}

	int offsetAt(float x);

	float width();

	int height();

	// Of the first row.
	float baseline();

	// A line has one row unless it wraps; what follows is of its rows. A
	// place between two is the start of the lower one.
	default int rows() {
		return 1;
	}

	default int rowOf(int offset) {
		return 0;
	}

	default int rowAt(float y) {
		return 0;
	}

	default int rowStart(int row) {
		return 0;
	}

	// For the count of rows, the height.
	default int rowTop(int row) {
		return row == 0 ? 0 : height();
	}

	// The x its text ends at: the left end of one from right to left.
	default float rowEnd(int row) {
		return width();
	}

	default boolean isRightToLeft(int row) {
		return false;
	}

	default TouchSelection.Line row(int row) {
		return this;
	}

	// Whether the drawing of the whole line may be recorded and replayed: a
	// line of at most LONG characters.
	boolean isWhole();

	// At least the part from left to right.
	void draw(Canvas canvas, float left, float right);

	void drawSelection(Canvas canvas, int from, int to, Paint paint);
}
