package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.Nullable;

// Where the lines of a CodeView are, from the top of line 0: every line has the
// same height, and at most one row of another height may follow a line and move
// the lines after it down. So the top of a line and the line at a place stay
// one multiplication and one division, besides a search in the LineBlocks of a
// text that has some.
final class LineGeometry {
	private int lineHeight = 1;
	private int rowLine = -1;
	private int rowHeight;
	@Nullable
	private LineBlocks blocks;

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
		return n * (float) lineHeight +
				(blocks != null ? blocks.offset(n) : 0) +
				offset(n, rowLine, rowHeight);
	}

	float rowTop() {
		return top(rowLine) + lineHeight;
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
		int line = blocks != null
				? blocks.lineAt(y)
				: (int) Math.floor(y / lineHeight);
		return Math.max(0, Math.min(lineCount - 1, line));
	}

	float height(int lineCount) {
		return lineCount * (float) lineHeight +
				(blocks != null ? blocks.total() : 0) +
				(rowLine >= 0 && rowLine < lineCount ? rowHeight : 0);
	}

	// Where scrollY would be with every block open: a place that holds over
	// other heights of the blocks, to be put back by placed.
	int plain(int scrollY) {
		if (blocks == null) {
			return scrollY;
		}
		int row = underRow(scrollY) ? rowHeight : 0;
		return Math.round(blocks.plain(scrollY - row)) + row;
	}

	int placed(int plain) {
		if (blocks == null) {
			return plain;
		}
		int row = rowLine >= 0 &&
				plain >= (rowLine + 1) * (float) lineHeight + rowHeight
				? rowHeight : 0;
		return Math.round(blocks.placed(plain - row)) + row;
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

	// Whether any of line n is between visibleTop and visibleBottom from the
	// view's top at scrollY.
	boolean shows(int scrollY, int n, float visibleTop, float visibleBottom) {
		float top = top(n);
		return top + lineHeight > scrollY + visibleTop &&
				top < scrollY + visibleBottom;
	}

	// Nearest scrollY that shows line n, with its row, between visibleTop and
	// visibleBottom from the view's top; the line itself wins when both do not
	// fit.
	int reveal(int scrollY, int n, float visibleTop, float visibleBottom) {
		float top = top(n);
		float bottom = top + lineHeight + (n == rowLine ? rowHeight : 0);
		if (bottom > scrollY + visibleBottom) {
			scrollY = (int) Math.ceil(bottom - visibleBottom);
		}
		if (top < scrollY + visibleTop) {
			scrollY = (int) Math.floor(top - visibleTop);
		}
		return scrollY;
	}

	// Where scrollY stays or goes to show line n as a jump shows it: where it
	// is when all of the line is between visibleTop and visibleBottom, else
	// with a third of the space above it.
	int landing(int scrollY, int n, float visibleTop, float visibleBottom) {
		float top = top(n);
		if (top >= scrollY + visibleTop &&
				top + lineHeight <= scrollY + visibleBottom) {
			return scrollY;
		}
		return Math.round(top - visibleTop - (visibleBottom - visibleTop) / 3f);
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
