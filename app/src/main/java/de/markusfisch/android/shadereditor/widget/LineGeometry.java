package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.Nullable;

// Where the lines of a CodeView are, from the top of line 0: every line has the
// same height, and at most one row of another height may follow a line and move
// the lines after it down. So the top of a line and the line at a place stay
// one multiplication and one division, besides a search in the LineBlocks of a
// text that has some. Where lines wrap, RowHeights says how high each is
// instead; such a text has no blocks.
final class LineGeometry {
	private int lineHeight = 1;
	private int rowLine = -1;
	private int rowHeight;
	@Nullable
	private LineBlocks blocks;
	@Nullable
	private RowHeights wrapped;

	void setLineHeight(int lineHeight) {
		this.lineHeight = Math.max(1, lineHeight);
		if (blocks != null) {
			blocks.setLineHeight(this.lineHeight);
		}
	}

	// Null for none. The line of the row is never hidden in one.
	void setBlocks(@Nullable LineBlocks blocks) {
		this.blocks = blocks;
	}

	// Null where no line wraps.
	void setWrapped(@Nullable RowHeights wrapped) {
		this.wrapped = wrapped;
	}

	@Nullable
	RowHeights wrapped() {
		return wrapped;
	}

	// Of line n without its row.
	int heightOf(int n) {
		return wrapped != null ? wrapped.height(n) : lineHeight;
	}

	// None for line -1.
	void setRow(int line, int height) {
		rowLine = line;
		rowHeight = line < 0 ? 0 : height;
	}

	// -1 for none.
	int rowLine() {
		return rowLine;
	}

	int rowHeight() {
		return rowHeight;
	}

	float top(int n) {
		return (wrapped != null ? wrapped.top(n) : n * (float) lineHeight) +
				(blocks != null ? blocks.offset(n) : 0) +
				offset(n, rowLine, rowHeight);
	}

	float rowTop() {
		return top(rowLine) + heightOf(rowLine);
	}

	// The row's line on the row; the first line above all lines, the last below
	// them.
	int lineAt(float y, int lineCount) {
		if (rowLine >= 0) {
			float rowTop = rowTop();
			if (y >= rowTop + rowHeight) {
				y -= rowHeight;
			} else if (y >= rowTop) {
				return Math.min(rowLine, lineCount - 1);
			}
		}
		int line = wrapped != null ? wrapped.lineAt(y) : blocks != null
				? blocks.lineAt(y)
				: (int) Math.floor(y / lineHeight);
		return Math.max(0, Math.min(lineCount - 1, line));
	}

	float height(int lineCount) {
		return (wrapped != null ? wrapped.top(lineCount)
				: lineCount * (float) lineHeight) +
				(blocks != null ? blocks.total() : 0) +
				(rowLine >= 0 && rowLine < lineCount ? rowHeight : 0);
	}

	// Where scrollY would be with every block open and every line one row: a
	// place that holds over other heights of them, to be put back by placed.
	int plain(int scrollY) {
		if (wrapped != null) {
			int row = underRow(scrollY) ? rowHeight : 0;
			int line = wrapped.lineAt(scrollY - row);
			return Math.round((line + (scrollY - row - wrapped.top(line)) /
					(float) wrapped.height(line)) * lineHeight) + row;
		} else if (blocks == null) {
			return scrollY;
		}
		int row = underRow(scrollY) ? rowHeight : 0;
		return Math.round(blocks.plain(scrollY - row)) + row;
	}

	int placed(int plain) {
		if (blocks == null && wrapped == null) {
			return plain;
		}
		int row = rowLine >= 0 &&
				plain >= (rowLine + 1) * (float) lineHeight + rowHeight
				? rowHeight : 0;
		if (wrapped != null) {
			int line = lineOfPlain(plain);
			return Math.round(wrapped.top(line) + ((plain - row) /
					(float) lineHeight - line) * wrapped.height(line)) + row;
		}
		return Math.round(blocks.placed(plain - row)) + row;
	}

	// The line that plain is in where lines wrap.
	int lineOfPlain(int plain) {
		int row = rowLine >= 0 &&
				plain >= (rowLine + 1) * (float) lineHeight + rowHeight
				? rowHeight : 0;
		return Math.max(0, Math.min(wrapped.text().lineCount() - 1,
				(plain - row) / lineHeight));
	}

	private boolean underRow(float y) {
		return rowLine >= 0 && y >= rowTop() + rowHeight;
	}

	// Keeps line anchor where it was on screen at scrollY after the row changed
	// from one of oldHeight under oldLine to the one now.
	int keep(int scrollY, int anchor, int oldLine, int oldHeight) {
		return scrollY + offset(anchor, rowLine, rowHeight) -
				offset(anchor, oldLine, oldHeight);
	}

	// What follows is of the part of line n from from to to, from its top:
	// a row of a line that wraps, else all of it.

	// Whether any of it is between visibleTop and visibleBottom from the
	// view's top at scrollY.
	boolean shows(int scrollY, int n, int from, int to, float visibleTop,
			float visibleBottom) {
		float top = top(n);
		return top + to > scrollY + visibleTop &&
				top + from < scrollY + visibleBottom;
	}

	// Nearest scrollY that shows it, with the line's row behind the last
	// part, between visibleTop and visibleBottom from the view's top; the
	// part itself wins when both do not fit.
	int reveal(int scrollY, int n, int from, int to, float visibleTop,
			float visibleBottom) {
		float top = top(n);
		float bottom = top + to +
				(n == rowLine && to >= heightOf(n) ? rowHeight : 0);
		top += from;
		if (bottom > scrollY + visibleBottom) {
			scrollY = (int) Math.ceil(bottom - visibleBottom);
		}
		if (top < scrollY + visibleTop) {
			scrollY = (int) Math.floor(top - visibleTop);
		}
		return scrollY;
	}

	// Where scrollY stays or goes to show it as a jump shows it: where it is
	// when all of it is between visibleTop and visibleBottom, else with a
	// third of the space above it, or with what a high part leaves of that.
	int landing(int scrollY, int n, int from, int to, float visibleTop,
			float visibleBottom) {
		float bottom = top(n) + to;
		float top = top(n) + from;
		if (top >= scrollY + visibleTop &&
				bottom <= scrollY + visibleBottom) {
			return scrollY;
		}
		float space = visibleBottom - visibleTop;
		return Math.round(top - visibleTop -
				Math.min(space / 3f, Math.max(0, space - (bottom - top))));
	}

	// above and below: padding and what covers the view's bottom. The last
	// line, or the row under it, rests at the bottom; 0 when everything fits.
	int maxScroll(int lineCount, float above, float below, int viewHeight) {
		return Math.max(0, (int) Math.ceil(above + height(lineCount) +
				below - viewHeight));
	}

	private static int offset(int n, int rowLine, int rowHeight) {
		return rowLine >= 0 && n > rowLine ? rowHeight : 0;
	}
}
