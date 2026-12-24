package de.markusfisch.android.shadereditor.widget;

import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

// Runs of whole lines, in order and apart, each of which stands as one block of
// its own height in the place of its lines, unless it is open: then its lines
// show. Those the selection touches are open, and those with an error. A place
// or a line is found by halves; opening one and a line break go through the
// blocks below it, any other key through none.
final class LineBlocks {
	static class Block {
		private int from;
		private int to;
		private int height;
		private boolean touched;
		private boolean failing;

		Block(int from, int to, int height) {
			this.from = from;
			this.to = to;
			this.height = height;
		}

		// Its first line.
		int from() {
			return from;
		}

		// Its last line.
		int to() {
			return to;
		}

		int height() {
			return height;
		}

		boolean isOpen() {
			return touched || failing;
		}

		private int lines() {
			return to - from + 1;
		}
	}

	private final Block[] blocks;
	// How much further down than among lines alone what is behind the first
	// i blocks is.
	private final int[] shift;
	private int lineHeight;
	private int size;
	// The blocks touched are among these.
	private int first;
	private int last = -1;

	LineBlocks(List<? extends Block> blocks, int lineHeight) {
		this.blocks = blocks.toArray(new Block[0]);
		this.lineHeight = lineHeight;
		size = this.blocks.length;
		shift = new int[size + 1];
		last = size - 1;
		sum(0);
	}

	private void sum(int from) {
		for (int i = from; i < size; ++i) {
			Block b = blocks[i];
			shift[i + 1] = shift[i] + (b.isOpen() ? 0
					: b.height - b.lines() * lineHeight);
		}
	}

	int size() {
		return size;
	}

	Block get(int index) {
		return blocks[index];
	}

	// The index of the first block that ends at line or below it.
	int from(int line) {
		int low = 0;
		int high = size;
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (blocks[mid].to < line) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		return low;
	}

	// The block that stands in the place of line, or null.
	Block hiding(int line) {
		int i = from(line);
		return i < size && blocks[i].from <= line && !blocks[i].isOpen()
				? blocks[i] : null;
	}

	// How much further down than among lines alone the top of line is. The
	// first line of a block is at its top and the last at its bottom, so a
	// caret that walks in at either end stays where it is.
	float offset(int line) {
		int i = from(line);
		if (i == size || blocks[i].from >= line || blocks[i].isOpen()) {
			return shift[i];
		}
		Block b = blocks[i];
		return shift[i] + (line - b.from) * ((b.height - lineHeight) /
				(float) (b.lines() - 1) - lineHeight);
	}

	// The index of the last block whose top is at y or above, or -1.
	private int above(float y) {
		int low = 0;
		int high = size - 1;
		while (low <= high) {
			int mid = (low + high) >>> 1;
			if (top(mid) <= y) {
				low = mid + 1;
			} else {
				high = mid - 1;
			}
		}
		return high;
	}

	private float top(int index) {
		return blocks[index].from * (float) lineHeight + shift[index];
	}

	// The line at y, for a block its first one.
	int lineAt(float y) {
		int i = above(y);
		return i >= 0 && !blocks[i].isOpen() && y < top(i) + blocks[i].height
				? blocks[i].from
				: (int) Math.floor(plain(y) / lineHeight);
	}

	// Where y is among lines alone; as far down a block as down its lines.
	float plain(float y) {
		int i = above(y);
		if (i < 0) {
			return y;
		}
		Block b = blocks[i];
		float into = y - top(i);
		if (b.isOpen()) {
			return y - shift[i];
		}
		return into < b.height
				? (b.from + into / b.height * b.lines()) * lineHeight
				: y - shift[i + 1];
	}

	// The y that plain gives.
	float placed(float plain) {
		int line = (int) Math.floor(plain / lineHeight);
		int i = from(line);
		if (i == size || blocks[i].from > line || blocks[i].isOpen()) {
			return plain + shift[i];
		}
		Block b = blocks[i];
		return top(i) + (plain / lineHeight - b.from) / b.lines() * b.height;
	}

	// How much higher all is than lines alone.
	int total() {
		return shift[size];
	}

	// Whether touch would open or close one.
	boolean touches(int from, int to) {
		int begin = from(from);
		for (int i = first; i <= last; ++i) {
			if (blocks[i].touched != (i >= begin && blocks[i].from <= to)) {
				return true;
			}
		}
		for (int i = begin; i < size && blocks[i].from <= to; ++i) {
			if (!blocks[i].touched) {
				return true;
			}
		}
		return false;
	}

	// The selection touches the lines from from to to, and no others.
	void touch(int from, int to) {
		int begin = from(from);
		int end = begin;
		int changed = Math.min(begin, first);
		for (int i = first; i <= last; ++i) {
			blocks[i].touched = false;
		}
		while (end < size && blocks[end].from <= to) {
			blocks[end++].touched = true;
		}
		first = begin;
		last = end - 1;
		sum(changed);
	}

	// lines, in order, are all that have an error. Returns whether one more
	// or one less is open now.
	boolean fail(int[] lines) {
		boolean changed = false;
		for (int i = 0, k = 0; i < size; ++i) {
			Block b = blocks[i];
			while (k < lines.length && lines[k] < b.from) {
				++k;
			}
			boolean open = b.isOpen();
			b.failing = k < lines.length && lines[k] <= b.to;
			changed |= open != b.isOpen();
		}
		if (changed) {
			sum(0);
		}
		return changed;
	}

	void resize(int index, int height) {
		if (blocks[index].height != height) {
			blocks[index].height = height;
			sum(index);
		}
	}

	// For another size of the text; heights go with it until they are
	// measured again.
	void setLineHeight(int lineHeight) {
		for (int i = 0; i < size; ++i) {
			blocks[i].height = Math.max(lineHeight, Math.round(
					blocks[i].height * (float) lineHeight / this.lineHeight));
		}
		this.lineHeight = lineHeight;
		sum(0);
	}

	// Moves the blocks below an edit. One it touches is none any more: its
	// lines show until the text is read again.
	void change(Document.Change change, Text before) {
		int line = before.lineOf(change.start());
		int removed = change.removed().lineCount() - 1;
		int moved = change.inserted().lineCount() - 1 - removed;
		int begin = from(line);
		int end = begin;
		while (end < size && blocks[end].from <= line + removed) {
			++end;
		}
		if (moved != 0) {
			for (int i = end; i < size; ++i) {
				blocks[i].from += moved;
				blocks[i].to += moved;
			}
		}
		if (end > begin) {
			System.arraycopy(blocks, end, blocks, begin, size - end);
			int kept = size - (end - begin);
			Arrays.fill(blocks, kept, size, null);
			size = kept;
			first = 0;
			last = size - 1;
			sum(begin);
		}
	}
}
