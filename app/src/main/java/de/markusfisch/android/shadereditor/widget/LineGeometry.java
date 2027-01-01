package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

// Where the lines of a CodeView are, from the top of line 0: every line has the
// same height, and at most one row of another height may follow a line and move
// the lines after it down. So the top of a line and the line at a place stay
// one multiplication and one division, besides a search in the LineBlocks of a
// text that has some. Where lines wrap, RowHeights says how high each is
// instead; such a text has no blocks. Runs of lines that are hidden are cut out
// of that, with the blocks in them: a hidden line is where the line above its
// run is.
final class LineGeometry {
	private int lineHeight = 1;
	private int rowLine = -1;
	private int rowHeight;
	@Nullable
	private LineBlocks blocks;
	@Nullable
	private RowHeights wrapped;
	// The first and the last line of each hidden run, in order, apart and
	// none at line 0.
	@NonNull
	private int[] hidden = new int[0];
	// How high the first i runs are together, for the blocks cutOf at
	// cutChanges; null before it is known.
	@Nullable
	private float[] cut;
	@Nullable
	private LineBlocks cutOf;
	private int cutChanges;

	void setLineHeight(int lineHeight) {
		this.lineHeight = Math.max(1, lineHeight);
		cut = null;
		if (blocks != null) {
			blocks.setLineHeight(this.lineHeight);
		}
	}

	// Null for none. The line of the row is never hidden in one.
	void setBlocks(@Nullable LineBlocks blocks) {
		this.blocks = blocks;
	}

	// See hidden; none where lines wrap.
	void setHidden(@NonNull int[] hidden) {
		this.hidden = hidden;
		cut = null;
	}

	// Line, or the one above its run if it is hidden.
	private int shown(int line) {
		int i = runs(line);
		return i > 0 && line <= hidden[2 * i - 1] ? hidden[2 * i - 2] - 1
				: line;
	}

	// How many runs begin at line or above it.
	private int runs(int line) {
		int low = 0;
		int high = hidden.length / 2;
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (hidden[2 * mid] <= line) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		return low;
	}

	// The top of line n where nothing is hidden, without the row.
	private float whole(int n) {
		return n * (float) lineHeight + (blocks != null ? blocks.offset(n) : 0);
	}

	private float[] cut() {
		int changes = blocks != null ? blocks.changes() : 0;
		if (cut == null || cutOf != blocks || cutChanges != changes) {
			cut = new float[hidden.length / 2 + 1];
			for (int i = 1; i < cut.length; ++i) {
				cut[i] = cut[i - 1] + whole(hidden[2 * i - 1] + 1) -
						whole(hidden[2 * i - 2]);
			}
			cutOf = blocks;
			cutChanges = changes;
		}
		return cut;
	}

	// Where y, among the lines that show, is where nothing is hidden.
	private float uncut(float y) {
		float[] cut = cut();
		int low = 0;
		int high = cut.length - 1;
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (whole(hidden[2 * mid]) - cut[mid] <= y) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		return y + cut[low];
	}

	// The y that uncut gives; one in a hidden run is at its place.
	private float cutOut(float whole) {
		float[] cut = cut();
		int i = runs(blocks != null ? blocks.lineAt(whole)
				: (int) Math.floor(whole / lineHeight));
		return i == 0 ? whole : Math.max(whole - cut[i],
				whole(hidden[2 * i - 2]) - cut[i - 1]);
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
		n = shown(n);
		return (wrapped != null ? wrapped.top(n)
				: whole(n) - cut()[runs(n)]) + offset(n, rowLine, rowHeight);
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
				? blocks.lineAt(uncut(y))
				: (int) Math.floor(uncut(y) / lineHeight);
		return shown(Math.max(0, Math.min(lineCount - 1, line)));
	}

	float height(int lineCount) {
		return (wrapped != null ? wrapped.top(lineCount)
				: lineCount * (float) lineHeight) +
				(blocks != null ? blocks.total() : 0) -
				cut()[hidden.length / 2] +
				(rowLine >= 0 && rowLine < lineCount ? rowHeight : 0);
	}

	// Where scrollY would be with nothing hidden, every block open and every
	// line one row: a place that holds over other heights of them, to be put back by placed.
	int plain(int scrollY) {
		if (wrapped != null) {
			int row = underRow(scrollY) ? rowHeight : 0;
			int line = wrapped.lineAt(scrollY - row);
			return Math.round((line + (scrollY - row - wrapped.top(line)) /
					(float) wrapped.height(line)) * lineHeight) + row;
		} else if (blocks == null && hidden.length == 0) {
			return scrollY;
		}
		int row = underRow(scrollY) ? rowHeight : 0;
		float y = uncut(scrollY - row);
		return Math.round(blocks != null ? blocks.plain(y) : y) + row;
	}

	int placed(int plain) {
		if (blocks == null && wrapped == null && hidden.length == 0) {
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
		return Math.round(cutOut(blocks != null ? blocks.placed(plain - row)
				: plain - row)) + row;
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
