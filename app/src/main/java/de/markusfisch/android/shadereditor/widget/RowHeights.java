package de.markusfisch.android.shadereditor.widget;

import java.util.Arrays;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

// How high the lines of a text are whose lines wrap. A line has its height once
// it was laid out, which only those that come into view are; the others are
// taken for a row and what their characters fill of more. The text's own tree
// adds those up, so nothing is done for a line out of view, whatever the length
// of the text; an edit and a new height go through the lines known. All places
// are whole pixels, and those of lines known are exactly their heights apart.
final class RowHeights {
	private final int lineHeight;
	private final float columns;
	private Text text;
	// The lines known, in order, with their characters and line break and
	// their height, and the sums of both of those before each.
	private int[] known = new int[64];
	private int[] chars = new int[64];
	private int[] heights = new int[64];
	private int[] charsBefore = new int[65];
	private int[] heightsBefore = new int[65];
	private int size;
	// The sums up to this one are current.
	private int summed;

	// columns: how many characters a row takes.
	RowHeights(Text text, int lineHeight, float columns) {
		this.text = text;
		this.lineHeight = lineHeight;
		this.columns = Math.max(1, columns);
	}

	Text text() {
		return text;
	}

	// For the count of lines, the bottom of the last.
	int top(int line) {
		int i = from(line);
		sum(i);
		long start = line < text.lineCount() ? text.lineStart(line)
				: text.length() + 1L;
		return (line - i) * lineHeight + heightsBefore[i] +
				(int) ((start - charsBefore[i]) * (double) lineHeight /
						columns);
	}

	int height(int line) {
		int i = from(line);
		return i < size && known[i] == line ? heights[i]
				: top(line + 1) - top(line);
	}

	boolean knows(int line) {
		int i = from(line);
		return i < size && known[i] == line;
	}

	// The first line above all, the last below them.
	int lineAt(float y) {
		int low = 0;
		int high = text.lineCount() - 1;
		while (low < high) {
			int mid = (low + high + 1) >>> 1;
			if (top(mid) <= y) {
				low = mid;
			} else {
				high = mid - 1;
			}
		}
		return low;
	}

	// Returns whether that is new.
	boolean set(int line, int height) {
		int i = from(line);
		if (i < size && known[i] == line) {
			if (heights[i] == height) {
				return false;
			}
		} else {
			if (size == known.length) {
				grow();
			}
			move(i, i + 1);
			known[i] = line;
			chars[i] = text.line(line).length() + 1;
		}
		heights[i] = height;
		summed = Math.min(summed, i);
		return true;
	}

	// The first line of an edit keeps its height until it is laid out again.
	void change(Document.Change change, Text after) {
		int line = text.lineOf(change.start());
		int removed = change.removed().lineCount() - 1;
		int moved = change.inserted().lineCount() - 1 - removed;
		text = after;
		int first = from(line);
		int kept = first;
		if (first < size && known[first] == line) {
			chars[first] = after.line(line).length() + 1;
			++kept;
		}
		int below = from(line + removed + 1);
		if (moved != 0) {
			for (int i = below; i < size; ++i) {
				known[i] += moved;
			}
		}
		if (below > kept) {
			move(below, kept);
		}
		summed = Math.min(summed, first);
	}

	// The index of the first known one from line on.
	private int from(int line) {
		int i = Arrays.binarySearch(known, 0, size, line);
		return i < 0 ? -i - 1 : i;
	}

	private void sum(int to) {
		for (; summed < to; ++summed) {
			charsBefore[summed + 1] = charsBefore[summed] + chars[summed];
			heightsBefore[summed + 1] = heightsBefore[summed] +
					heights[summed];
		}
	}

	private void move(int from, int to) {
		int count = size - from;
		System.arraycopy(known, from, known, to, count);
		System.arraycopy(chars, from, chars, to, count);
		System.arraycopy(heights, from, heights, to, count);
		size = to + count;
	}

	private void grow() {
		int length = size * 2;
		known = Arrays.copyOf(known, length);
		chars = Arrays.copyOf(chars, length);
		heights = Arrays.copyOf(heights, length);
		charsBefore = Arrays.copyOf(charsBefore, length + 1);
		heightsBefore = Arrays.copyOf(heightsBefore, length + 1);
	}
}
