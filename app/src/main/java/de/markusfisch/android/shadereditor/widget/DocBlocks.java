package de.markusfisch.android.shadereditor.widget;

import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

// The comments of a document that stand rendered in the place of their lines.
// One that is open shows its lines. Heights are estimates until a page is laid
// out. Prototype.
final class DocBlocks {
	static final class Block {
		int from;
		int to;
		int height;
		boolean open;
		boolean exact;
		DocPage page;
	}

	private Block[] blocks;
	private int size;
	// How much further down than in a text of lines alone the lines behind
	// the first i blocks are.
	private int[] shift;
	private final int lineHeight;

	DocBlocks(List<int[]> found, int[] estimates, int lineHeight,
			DocBlocks before) {
		this.lineHeight = lineHeight;
		size = found.size();
		blocks = new Block[size];
		for (int i = 0; i < size; ++i) {
			int[] f = found.get(i);
			Block old = before != null ? before.at(f[0]) : null;
			if (old == null || old.from != f[0] || old.to != f[1]) {
				old = new Block();
				old.from = f[0];
				old.to = f[1];
				old.height = estimates[i];
			}
			blocks[i] = old;
		}
		sum();
	}

	private void sum() {
		if (shift == null || shift.length <= size) {
			shift = new int[size + 1];
		}
		for (int i = 0; i < size; ++i) {
			Block b = blocks[i];
			shift[i + 1] = shift[i] + (b.open ? 0
					: b.height - (b.to - b.from + 1) * lineHeight);
		}
	}

	int size() {
		return size;
	}

	Block get(int i) {
		return blocks[i];
	}

	// The last block that starts at or above line, or -1.
	int before(int line) {
		int low = 0;
		int high = size - 1;
		while (low <= high) {
			int mid = (low + high) >>> 1;
			if (blocks[mid].from <= line) {
				low = mid + 1;
			} else {
				high = mid - 1;
			}
		}
		return high;
	}

	private Block at(int line) {
		int i = before(line);
		return i >= 0 && blocks[i].to >= line ? blocks[i] : null;
	}

	// The block line is hidden in, or null.
	Block hiding(int line) {
		Block b = at(line);
		return b != null && !b.open ? b : null;
	}

	// How much further down line is. The first line of a hidden block is at
	// its top, the last at its bottom, so that a caret that walks in or out
	// stays where it is.
	float offset(int line) {
		int i = before(line);
		if (i < 0) {
			return 0;
		}
		Block b = blocks[i];
		if (line > b.to) {
			return shift[i + 1];
		}
		return b.open || b.from == b.to ? shift[i] : shift[i] +
				(line - b.from) * ((b.height - lineHeight) /
						(float) (b.to - b.from) - lineHeight);
	}

	// The line at y, a hidden block being its first line.
	int lineAt(float y) {
		int low = 0;
		int high = size - 1;
		while (low <= high) {
			int mid = (low + high) >>> 1;
			if (blocks[mid].from * (float) lineHeight + shift[mid] <= y) {
				low = mid + 1;
			} else {
				high = mid - 1;
			}
		}
		if (high >= 0) {
			Block b = blocks[high];
			float top = b.from * (float) lineHeight + shift[high];
			if (!b.open && y < top + b.height) {
				return b.from;
			}
			y -= y < top + (b.to - b.from + 1) * (float) lineHeight && b.open
					? shift[high] : shift[high + 1];
		}
		return (int) Math.floor(y / lineHeight);
	}

	float total() {
		return shift[size];
	}

	// Moves the blocks below an edit; one the edit touches is no block
	// until the text is read again.
	void changed(Document.Change change, Text before) {
		int first = before.lineOf(change.start());
		int removed = change.removed().lineCount() - 1;
		int moved = change.inserted().lineCount() - 1 - removed;
		int kept = 0;
		for (int i = 0; i < size; ++i) {
			Block b = blocks[i];
			if (b.from > first + removed) {
				b.from += moved;
				b.to += moved;
			} else if (b.to >= first) {
				continue;
			}
			blocks[kept++] = b;
		}
		if (kept < size) {
			Arrays.fill(blocks, kept, size, null);
			size = kept;
			sum();
		}
	}

	// Opens the blocks lines from to to touch, and closes all others.
	// Returns whether one changed.
	boolean open(int from, int to) {
		boolean changed = false;
		for (int i = 0; i < size; ++i) {
			Block b = blocks[i];
			boolean open = b.from <= to && b.to >= from;
			changed |= open != b.open;
			b.open = open;
		}
		if (changed) {
			sum();
		}
		return changed;
	}

	boolean opens(int from, int to) {
		for (int i = 0; i < size; ++i) {
			Block b = blocks[i];
			if (b.open != (b.from <= to && b.to >= from)) {
				return true;
			}
		}
		return false;
	}

	void measured(Block b, DocPage page) {
		b.page = page;
		b.exact = true;
		if (page.height() != b.height) {
			b.height = page.height();
			sum();
		}
	}

	// After the width or the font changed.
	void forgetPages() {
		for (int i = 0; i < size; ++i) {
			blocks[i].page = null;
			blocks[i].exact = false;
		}
	}

	// Lets the pages of the blocks outside of the two go when many are held.
	void trim(int from, int to) {
		for (int i = 0; i < size; ++i) {
			if (i < from - 32 || i > to + 32) {
				blocks[i].page = null;
			}
		}
	}
}
