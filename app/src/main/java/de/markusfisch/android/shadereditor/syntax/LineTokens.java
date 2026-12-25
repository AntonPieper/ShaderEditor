package de.markusfisch.android.shadereditor.syntax;

import java.util.Arrays;

// The tokens of one line, with UTF-16 offsets into it. One instance is filled
// again for every line.
public final class LineTokens {
	// A flag of a token's kind: it is in a directive line.
	static final int IN_DIRECTIVE = 1 << 8;
	private static final Style[] STYLES = Style.values();

	int[] starts = new int[16];
	int[] ends = new int[16];
	int[] kinds = new int[16];
	private int size;
	private boolean commentGoesOn;
	private boolean directiveGoesOn;

	public int size() {
		return size;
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
		return (kinds[index] & IN_DIRECTIVE) != 0;
	}

	public boolean commentGoesOn() {
		return commentGoesOn;
	}

	public boolean directiveGoesOn() {
		return directiveGoesOn;
	}

	// -1 if there is none.
	public int indexAt(int offset) {
		int low = 0;
		int high = size - 1;
		while (low <= high) {
			int mid = (low + high) >>> 1;
			if (starts[mid] <= offset) {
				low = mid + 1;
			} else {
				high = mid - 1;
			}
		}
		return high >= 0 && offset < ends[high] ? high : -1;
	}

	public void clear() {
		size = 0;
		commentGoesOn = false;
		directiveGoesOn = false;
	}

	void goOn(boolean comment, boolean directive) {
		commentGoesOn = comment;
		directiveGoesOn = directive;
	}

	void add(int start, int end, Style style, boolean inDirective) {
		add(start, end, style);
		if (inDirective) {
			kinds[size - 1] |= IN_DIRECTIVE;
		}
	}

	public void add(int start, int end, Style style) {
		if (size == starts.length) {
			int capacity = size * 2;
			starts = Arrays.copyOf(starts, capacity);
			ends = Arrays.copyOf(ends, capacity);
			kinds = Arrays.copyOf(kinds, capacity);
		}
		starts[size] = start;
		ends[size] = end;
		kinds[size] = style.ordinal();
		++size;
	}

	// Moves the tokens to start at from, between a token of style from
	// start on and one from to to end.
	void enclose(int start, int from, int to, int end, Style style) {
		add(0, 0, style);
		for (int i = size - 1; i > 0; --i) {
			starts[i] = starts[i - 1] + from;
			ends[i] = ends[i - 1] + from;
			kinds[i] = kinds[i - 1];
		}
		starts[0] = start;
		ends[0] = from;
		kinds[0] = style.ordinal();
		if (to < end) {
			add(to, end, style);
		}
	}

	void set(int[] starts, int[] ends, int[] kinds, int size) {
		this.starts = starts;
		this.ends = ends;
		this.kinds = kinds;
		this.size = size;
		commentGoesOn = false;
		directiveGoesOn = false;
	}
}
