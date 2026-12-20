package de.markusfisch.android.shadereditor.widget;

import de.markusfisch.android.shadereditor.editor.LineStyles;

// A line in a font whose characters all have one width: a character takes one
// column, a tab reaches the next multiple of the tab width.
final class Columns {
	private Columns() {
	}

	static boolean isSimple(String line) {
		return isSimple(line, 0, line.length());
	}

	// Whether there is nothing but printable ASCII and tabs from start to end.
	static boolean isSimple(String line, int start, int end) {
		for (int i = start; i < end; ++i) {
			char c = line.charAt(i);
			if ((c < 0x20 && c != '\t') || c > 0x7e) {
				return false;
			}
		}
		return true;
	}

	static int columnOf(String line, int offset, int tabWidth) {
		int column = 0;
		for (int i = 0, n = Math.min(offset, line.length()); i < n; ++i) {
			column = next(line.charAt(i), column, tabWidth);
		}
		return column;
	}

	static int next(char c, int column, int tabWidth) {
		if (c != '\t') {
			return column + 1;
		}
		int width = Math.max(1, tabWidth);
		return (column / width + 1) * width;
	}

	// column may be fractional: the start of the character it falls in, or its
	// end if column is in its right half.
	static int offsetAt(String line, float column, int tabWidth) {
		int at = 0;
		for (int i = 0, n = line.length(); i < n; ++i) {
			int next = next(line.charAt(i), at, tabWidth);
			if (column < (at + next) * .5f) {
				return i;
			}
			at = next;
		}
		return line.length();
	}

	// The first offset a match of length characters may start at to have a
	// part in the columns shown, when offsetAtLeft is the offset nearest the
	// left edge. A character cut by the edge counts, and when the edge is in
	// its right half the nearest offset is the one after it, so a match that
	// ends with it starts length offsets before that.
	static int markFrom(int offsetAtLeft, int length) {
		return Math.max(0, offsetAtLeft - length);
	}

	// The offset after the last a match may start at, when offsetAtRight is
	// the offset nearest the right edge. A character cut by the edge counts,
	// and it is the one at the nearest offset when the edge is in its left
	// half, else the one before.
	static int markTo(int offsetAtRight, int lineLength) {
		return Math.min(lineLength, offsetAtRight + 1);
	}

	// A tab-free line has a column for each offset, so it needs no marks.
	// Else the column at each STEP-th offset, so that a column is a walk of
	// less than STEP characters, whatever the length of the line.
	static final int STEP = 256;

	static int[] marks(String line, int tabWidth) {
		if (line.indexOf('\t') < 0) {
			return null;
		}
		int[] marks = new int[line.length() / STEP + 1];
		for (int i = 0, column = 0, n = line.length(); i < n; ++i) {
			if (i % STEP == 0) {
				marks[i / STEP] = column;
			}
			column = next(line.charAt(i), column, tabWidth);
		}
		if (line.length() % STEP == 0) {
			marks[line.length() / STEP] = columnOf(line, line.length(),
					tabWidth);
		}
		return marks;
	}

	// columnOf, in at most STEP steps.
	static int columnOf(String line, int offset, int tabWidth, int[] marks) {
		offset = Math.min(offset, line.length());
		if (marks == null) {
			return offset;
		}
		int column = marks[offset / STEP];
		for (int i = offset / STEP * STEP; i < offset; ++i) {
			column = next(line.charAt(i), column, tabWidth);
		}
		return column;
	}

	// offsetAt, in a search over the marks and at most STEP steps.
	static int offsetAt(String line, float column, int tabWidth, int[] marks) {
		if (marks == null) {
			return column < .5f
					? 0
					: Math.min(line.length(), (int) (column + .5f));
		}
		int low = 0;
		for (int high = marks.length - 1; low < high; ) {
			int mid = (low + high + 1) >>> 1;
			if (marks[mid] <= column) {
				low = mid;
			} else {
				high = mid - 1;
			}
		}
		int at = marks[low];
		for (int i = low * STEP, n = line.length(); i < n; ++i) {
			int next = next(line.charAt(i), at, tabWidth);
			if (column < (at + next) * .5f) {
				return i;
			}
			at = next;
		}
		return line.length();
	}

	interface Sink {
		// Characters start to end, none a tab, the first in column.
		void piece(int start, int end, int column, int color);
	}

	// What one drawText each draws for the characters from from to to, at
	// least: start, end, column and colour. A piece holds no tab and is not
	// only spaces; pieces of one colour that only spaces separate are one
	// piece. The window is moved out of a surrogate pair at either edge. The
	// runs before it are found by a search and none after it is read.
	// Returns the number of runs read after that search.
	static int pieces(String line, LineStyles.Runs runs, int[] colors,
			int plain, int tabWidth, int[] marks, int from, int to,
			Sink sink) {
		int length = line.length();
		from = Math.max(0, Math.min(from, length));
		to = Math.max(from, Math.min(to, length));
		if (from > 0 && from < length &&
				Character.isLowSurrogate(line.charAt(from))) {
			--from;
		}
		if (to > 0 && to < length &&
				Character.isLowSurrogate(line.charAt(to))) {
			++to;
		}
		int count = runs == null ? 0 : runs.size();
		// The first run that ends after from.
		int first = 0;
		for (int high = count; first < high; ) {
			int mid = (first + high) >>> 1;
			if (runs.end(mid) > from) {
				high = mid;
			} else {
				first = mid + 1;
			}
		}
		Pieces pieces = new Pieces(line, sink);
		int column = columnOf(line, from, tabWidth, marks);
		int r = first;
		for (int i = from; i < to; ) {
			int end;
			int color;
			if (r < count && runs.start(r) <= i) {
				end = Math.min(to, runs.end(r));
				color = colors[runs.style(r).ordinal()];
				++r;
			} else {
				end = r < count ? Math.min(to, runs.start(r)) : to;
				color = plain;
			}
			int start = i;
			int startColumn = column;
			for (; i < end; ++i) {
				char c = line.charAt(i);
				if (c == '\t') {
					pieces.add(start, i, startColumn, color);
					pieces.tabbed = true;
					start = i + 1;
					startColumn = next(c, column, tabWidth);
				}
				column = next(c, column, tabWidth);
			}
			pieces.add(start, end, startColumn, color);
		}
		pieces.flush();
		return r - first;
	}

	private static final class Pieces {
		private final String line;
		private final Sink sink;
		private int start;
		private int end;
		private int column;
		private int color;
		private boolean pending;
		// Whether a tab came after the pending piece, so it cannot grow.
		private boolean tabbed = true;

		private Pieces(String line, Sink sink) {
			this.line = line;
			this.sink = sink;
		}

		private void add(int start, int end, int column, int color) {
			int i = start;
			while (i < end && line.charAt(i) == ' ') {
				++i;
			}
			if (i >= end) {
				return;
			}
			column += i - start;
			if (!tabbed && pending && this.color == color) {
				this.end = end;
				return;
			}
			flush();
			this.start = i;
			this.end = end;
			this.column = column;
			this.color = color;
			pending = true;
			tabbed = false;
		}

		private void flush() {
			if (pending) {
				sink.piece(start, end, column, color);
				pending = false;
			}
		}
	}
}
