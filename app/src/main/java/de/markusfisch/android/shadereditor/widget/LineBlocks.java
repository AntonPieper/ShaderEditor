package de.markusfisch.android.shadereditor.widget;

import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

// Runs of whole lines, in order and apart, each of which stands as one block of
// its own height in the place of its lines, unless it is open: then its lines
// show. Which are open is for the owner to say; one with a line that must be
// seen always is. A place or a line is found by halves; opening one and a line
// break go through the blocks below it, any other key through none.
final class LineBlocks {
	static class Block {
		private int from;
		private int to;
		private int height;
		private boolean opened;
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
			return opened || failing;
		}

		// Whether its owner opened it.
		boolean isOpened() {
			return opened;
		}

		// Whether a line of it must be seen.
		boolean isFailing() {
			return failing;
		}

		private int lines() {
			return to - from + 1;
		}
	}

	interface Lines {
		// Whether any of them is from from to to.
		boolean any(int from, int to);
	}

	private final Block[] blocks;
	// How much further down than among lines alone what is behind the first
	// i blocks is.
	private final int[] shift;
	private int lineHeight;
	private int size;
	// Counts what may have changed shift.
	private int changes;

	LineBlocks(List<? extends Block> blocks, int lineHeight) {
		this.blocks = blocks.toArray(new Block[0]);
		this.lineHeight = lineHeight;
		size = this.blocks.length;
		shift = new int[size + 1];
		sum(0);
	}

	private void sum(int from) {
		++changes;
		for (int i = from; i < size; ++i) {
			Block b = blocks[i];
			shift[i + 1] = shift[i] + (b.isOpen() ? 0
					: b.height - b.lines() * lineHeight);
		}
	}

	int size() {
		return size;
	}

	int changes() {
		return changes;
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
	// first line of a block is at its top and the last at its bottom, where
	// the ends of a selection of all of it are.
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

	// One that is written in has lines more now.
	void grow(int index, int lines) {
		blocks[index].to += lines;
		for (int i = index + 1; i < size; ++i) {
			blocks[i].from += lines;
			blocks[i].to += lines;
		}
		sum(index);
	}

	void setHeight(int index, int height) {
		blocks[index].height = height;
		sum(index);
	}

	void open(int index, boolean open) {
		blocks[index].opened = open;
		sum(index);
	}

	// Those with any of lines show them, whoever opened them or not.
	void fail(Lines lines) {
		for (int i = 0; i < size; ++i) {
			blocks[i].failing = lines.any(blocks[i].from, blocks[i].to);
		}
		sum(0);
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

	// Moves the blocks below an edit, which made after of before. One it
	// changed is none any more: its lines show until the text is read again.
	void change(Document.Change change, Text before, Text after) {
		int moved = change.inserted().lineCount() -
				change.removed().lineCount();
		int begin = changed(change, before, after, true);
		int end = changed(change, before, after, false);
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
			sum(begin);
		}
	}

	// Whether an edit shows lines that a block hid.
	boolean uncovers(Document.Change change, Text before, Text after) {
		int end = changed(change, before, after, false);
		for (int i = changed(change, before, after, true); i < end; ++i) {
			if (!blocks[i].isOpen()) {
				return true;
			}
		}
		return false;
	}

	// The first of the blocks an edit changed, or the one behind the last.
	// One it only comes before or after, in lines of its own, is as it was.
	private int changed(Document.Change change, Text before, Text after,
			boolean first) {
		int line = before.lineOf(change.start());
		int last = line + change.removed().lineCount() - 1;
		int begin = from(line);
		if (begin < size && blocks[begin].to == line &&
				change.start() == before.lineStart(line) +
						before.line(line).length() &&
				after.line(line).equals(before.line(line))) {
			++begin;
		}
		if (first) {
			return begin;
		}
		int end = begin;
		while (end < size && blocks[end].from <= last) {
			++end;
		}
		int moved = change.inserted().lineCount() - 1 - (last - line);
		return end > begin && blocks[end - 1].from == last &&
				change.start() + change.removed().length() ==
						before.lineStart(last) &&
				after.line(last + moved).equals(before.line(last))
				? end - 1 : end;
	}
}
