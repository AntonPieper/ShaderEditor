package de.markusfisch.android.shadereditor.syntax;

import java.util.Arrays;

// The tokens of one line, with offsets into it. One instance is filled again
// for every line.
public final class LineTokens {
	int[] starts = new int[16];
	int[] ends = new int[16];
	int[] kinds = new int[16];
	private int size;

	public int size() {
		return size;
	}

	void clear() {
		size = 0;
	}

	void add(int start, int end, int kind) {
		if (size == starts.length) {
			int capacity = size * 2;
			starts = Arrays.copyOf(starts, capacity);
			ends = Arrays.copyOf(ends, capacity);
			kinds = Arrays.copyOf(kinds, capacity);
		}
		starts[size] = start;
		ends[size] = end;
		kinds[size++] = kind;
	}
}
