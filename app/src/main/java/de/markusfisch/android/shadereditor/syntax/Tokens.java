package de.markusfisch.android.shadereditor.syntax;

import java.util.Arrays;

// In order, without overlap, with UTF-16 offsets into exactly the text that was
// tokenized.
public final class Tokens implements TokenRun {
	private static final Style[] STYLES = Style.values();

	private final int[] starts;
	private final int[] ends;
	final int[] kinds;

	Tokens(int[] starts, int[] ends, int[] kinds, int size) {
		this.starts = Arrays.copyOf(starts, size);
		this.ends = Arrays.copyOf(ends, size);
		this.kinds = Arrays.copyOf(kinds, size);
	}

	Tokens(Tokens tokens, int[] kinds) {
		starts = tokens.starts;
		ends = tokens.ends;
		this.kinds = kinds;
	}

	public int size() {
		return starts.length;
	}

	public int start(int index) {
		return starts[index];
	}

	public int end(int index) {
		return ends[index];
	}

	public Style style(int index) {
		return STYLES[kinds[index] & 0xff];
	}

	public boolean inDirective(int index) {
		return (kinds[index] & LineTokens.IN_DIRECTIVE) != 0;
	}

	// -1 if there is none.
	public int indexAt(int offset) {
		int i = floor(starts, offset);
		return i >= 0 && offset < ends[i] ? i : -1;
	}

	// Index of the last value not greater than key, or -1.
	private static int floor(int[] values, int key) {
		int low = 0;
		int high = values.length - 1;
		while (low <= high) {
			int mid = (low + high) >>> 1;
			if (values[mid] <= key) {
				low = mid + 1;
			} else {
				high = mid - 1;
			}
		}
		return high;
	}

	/** Tokens of whole lines, added in their order. */
	static final class Builder {
		private int[] starts;
		private int[] ends;
		private int[] kinds;
		private int size;

		Builder(int capacity) {
			starts = new int[capacity];
			ends = new int[capacity];
			kinds = new int[capacity];
		}

		// A comment that goes on over the line end is one token.
		void addLine(int lineStart, LineTokens line, boolean inComment) {
			int i = 0;
			if (inComment && size > 0) {
				ends[size - 1] = lineStart + (line.size() > 0 &&
						line.starts[0] == 0 ? line.ends[i++] : 0);
			}
			for (int n = line.size(); i < n; ++i) {
				add(lineStart + line.starts[i], lineStart + line.ends[i],
						line.kinds[i]);
			}
		}

		void add(int start, int end, int kind) {
			if (size == starts.length) {
				starts = Arrays.copyOf(starts, size * 2);
				ends = Arrays.copyOf(ends, size * 2);
				kinds = Arrays.copyOf(kinds, size * 2);
			}
			starts[size] = start;
			ends[size] = end;
			kinds[size++] = kind;
		}

		Tokens build() {
			return new Tokens(starts, ends, kinds, size);
		}
	}
}
