package de.markusfisch.android.shadereditor.editor;

import java.util.Arrays;
import java.util.BitSet;

// The lines a compiler leaves out, moved along with each edit until the next
// reading of the text replaces them: a line typed among them is one of them.
final class DimmedLines {
	// The most characters an edit's lines are looked at for.
	private static final int LIMIT = 4096;

	// Sorted ranges of lines, from inclusive, to exclusive.
	private int[] from = new int[0];
	private int[] to = new int[0];

	// Whether the lines first to last of text may change which lines are
	// compiled; so may lines too long to look at.
	static boolean mayChange(Text text, int first, int last) {
		int length = 0;
		for (int n = first; n <= last; ++n) {
			String line = text.line(n);
			length += line.length();
			if (length > LIMIT || line.indexOf('#') >= 0 ||
					line.indexOf('\\') >= 0 || line.contains("/*") ||
					line.contains("*/")) {
				return true;
			}
		}
		return first > 0 && text.line(first - 1).endsWith("\\");
	}

	void set(BitSet off) {
		int count = 0;
		int[] f = new int[16];
		int[] t = new int[16];
		for (int line = off.nextSetBit(0); line >= 0;
				line = off.nextSetBit(t[count - 1])) {
			if (count == f.length) {
				f = Arrays.copyOf(f, count * 2);
				t = Arrays.copyOf(t, count * 2);
			}
			f[count] = line;
			t[count++] = off.nextClearBit(line);
		}
		from = Arrays.copyOf(f, count);
		to = Arrays.copyOf(t, count);
	}

	boolean isOff(int line) {
		int i = Arrays.binarySearch(from, line);
		i = i >= 0 ? i : -i - 2;
		return i >= 0 && line < to[i];
	}

	// The lines first to last were replaced by delta more; they take what
	// the first of them was.
	void move(int first, int last, int delta) {
		int n = 0;
		for (int i = 0; i < from.length; ++i) {
			int f = from[i];
			int t = to[i];
			if (f <= first) {
				// Above the edit, or around its first line.
				t = t <= first ? t : Math.max(t, last + 1) + delta;
			} else if (t > last + 1) {
				f = Math.max(f, last + 1) + delta;
				t += delta;
			} else {
				continue;
			}
			from[n] = f;
			to[n++] = t;
		}
		if (n < from.length) {
			from = Arrays.copyOf(from, n);
			to = Arrays.copyOf(to, n);
		}
	}
}
