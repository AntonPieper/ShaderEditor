package de.markusfisch.android.shadereditor.markdown;

import java.util.Arrays;

/**
 * Text made of pieces of a source, which knows where in it each of its
 * characters was.
 */
public final class Traced {
	private final String text;
	private final int[] at;
	// Where it goes on, also for one of no characters.
	private final int end;

	private Traced(String text, int[] at, int end) {
		this.text = text;
		this.at = at;
		this.end = end;
	}

	/** A source itself. */
	public static Traced of(String source) {
		int[] at = new int[source.length()];
		for (int i = 0; i < at.length; ++i) {
			at[i] = i;
		}
		return new Traced(source, at, at.length);
	}

	public String text() {
		return text;
	}

	/** Where character i was; behind the last for the end. */
	public int at(int i) {
		return i < at.length ? at[i] : end;
	}

	public int length() {
		return at.length;
	}

	public Traced sub(int from, int to) {
		return new Traced(text.substring(from, to),
				Arrays.copyOfRange(at, from, to),
				to > from ? at[to - 1] + 1 : at(from));
	}

	/** As String.trim. */
	public Traced trim() {
		int from = 0;
		int to = at.length;
		while (from < to && text.charAt(from) <= ' ') {
			++from;
		}
		while (to > from && text.charAt(to - 1) <= ' ') {
			--to;
		}
		return sub(from, to);
	}

	/** Collects pieces. */
	public static final class Builder {
		private final StringBuilder text = new StringBuilder();
		private int[] at = new int[64];

		public int length() {
			return text.length();
		}

		/** Whether nothing was added since the start of a line. */
		public boolean isLineStart() {
			return text.length() == 0 ||
					text.charAt(text.length() - 1) == '\n';
		}

		public Builder append(Traced piece) {
			return append(piece, 0, piece.length());
		}

		public Builder append(Traced piece, int from, int to) {
			int length = grow(to - from);
			System.arraycopy(piece.at, from, at, length, to - from);
			text.append(piece.text, from, to);
			return this;
		}

		/** Characters the source has not, said to be from origin. */
		public Builder append(String s, int origin) {
			int length = grow(s.length());
			Arrays.fill(at, length, length + s.length(), origin);
			text.append(s);
			return this;
		}

		// Makes room for count more and returns the length.
		private int grow(int count) {
			int length = text.length();
			if (length + count > at.length) {
				at = Arrays.copyOf(at, 2 * (length + count));
			}
			return length;
		}

		public Traced build() {
			return new Traced(text.toString(),
					Arrays.copyOf(at, text.length()),
					text.length() > 0 ? at[text.length() - 1] + 1 : 0);
		}
	}
}
