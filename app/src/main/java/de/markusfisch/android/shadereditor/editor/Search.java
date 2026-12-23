package de.markusfisch.android.shadereditor.editor;

import java.util.Arrays;

// The text is a sequence of characters, a line break being one that no match
// contains, so every match is inside one line. Matches do not overlap: each
// is the first from the end of the one before. Every search here is measured
// in the characters it reads, line breaks included, so how the characters
// are split into lines does not change what it costs. It only reads
// immutable texts, so it runs on any thread.
public final class Search {
	// A text with more is told as having more.
	public static final int MAX = 10_000;
	// next stopped before it was done.
	public static final int UNKNOWN = -2;

	// What a key may read on the main thread: 10,000 characters, as much as
	// the 200 lines of code it used to read. A character costs 3 to 14 ns on
	// a laptop, the most when it is a line break of an empty line, so
	// this is 0.14 ms there and, ten times slower, 1.4 ms of the 4 ms a key
	// may take on a slow phone. A match not found within is the
	// background's to find.
	public static final int MAIN_CHARS = 10_000;

	// The characters all reads between two looks at whether it is cancelled.
	private static final int SLICE = 4096;

	public record Query(String text, boolean matchCase, boolean wholeWord) {
		public static final Query NONE = new Query("", false, false);

		public boolean isEmpty() {
			return text.isEmpty() || text.indexOf('\n') > -1;
		}
	}

	public record Replace(int from, int to, Text text, int caret) {
		// False when document refuses it, which changes nothing.
		public boolean in(Document document) {
			document.beginBatch();
			boolean replaced = document.replace(from, to, text);
			if (replaced) {
				document.select(caret, caret);
			}
			document.endBatch();
			return replaced;
		}
	}

	public interface Cancel {
		boolean cancelled();
	}

	// How many characters a search may read; it counts what it reads. A
	// search that cannot tell within it says UNKNOWN and guesses nothing.
	public static final class Budget {
		private long left;
		private long read;

		public Budget(long chars) {
			reset(chars);
		}

		public void reset(long chars) {
			left = chars;
			read = 0;
		}

		// The characters read since it was made or reset.
		public long read() {
			return read;
		}

		private void charge(long chars) {
			left -= chars;
			read += chars;
		}

		// Reads the line break between two lines if the budget allows.
		private boolean cross() {
			if (left < 1) {
				return false;
			}
			charge(1);
			return true;
		}
	}

	// What a mark of a match goes through.
	public interface Mark {
		void at(int start);
	}

	// At most MAX from the start of the text, and whether there are more.
	public static final class Matches {
		private final Text text;
		private final Query query;
		private final int[] starts;
		private final boolean more;

		private Matches(Text text, Query query, int[] starts, boolean more) {
			this.text = text;
			this.query = query;
			this.starts = starts;
			this.more = more;
		}

		public Text text() {
			return text;
		}

		public Query query() {
			return query;
		}

		public int count() {
			return starts.length;
		}

		public boolean more() {
			return more;
		}

		public int start(int i) {
			return starts[i];
		}

		// -1 when none kept does.
		public int indexOf(int offset) {
			int i = Arrays.binarySearch(starts, offset);
			return i < 0 ? -1 : i;
		}

		// The first kept at or after offset, or count() when none is.
		public int after(int offset) {
			int i = Arrays.binarySearch(starts, offset);
			return i < 0 ? -i - 1 : i;
		}
	}

	private Search() {
	}

	// At most MAX; null when cancel stopped it.
	public static Matches all(Text text, Query query, Cancel cancel) {
		return all(text, query, 0, cancel);
	}

	// From from on, the start of the text or the end of a match.
	private static Matches all(Text text, Query query, int from,
			Cancel cancel) {
		if (query.isEmpty()) {
			return new Matches(text, query, new int[0], false);
		}
		int[] starts = new int[16];
		int count = 0;
		int length = query.text().length();
		// The characters read since cancel was asked.
		int worked = 0;
		Text.Cursor lines = text.cursor(text.lineOf(from));
		do {
			String line = lines.line();
			for (int i = Math.max(0, from - lines.start());
					i <= line.length() - length; ) {
				int to = i + SLICE;
				int at = find(line, i, to, query, null);
				int end = at > -1 ? at + length : to;
				if (at > -1) {
					if (count == MAX) {
						return new Matches(text, query, starts, true);
					} else if (count == starts.length) {
						starts = Arrays.copyOf(starts,
								Math.min(MAX, count * 2));
					}
					starts[count++] = lines.start() + at;
				}
				worked += end - i;
				i = end;
				if (worked >= SLICE) {
					worked = 0;
					if (cancel.cancelled()) {
						return null;
					}
				}
			}
			// The line break.
			if (++worked >= SLICE) {
				worked = 0;
				if (cancel.cancelled()) {
					return null;
				}
			}
		} while (lines.next());
		return new Matches(text, query, Arrays.copyOf(starts, count), false);
	}

	// One change from the first match to the end of the last, so it is one
	// step of undo; null when there is no match or cancel stopped it. caret
	// keeps its place, or goes to the start of the match it is in.
	public static Replace replaceAll(Text text, Query query, String with,
			int caret, Cancel cancel) {
		// Longer than this, the document refuses it, so the rest need not
		// be built.
		long most = Math.max(Document.MAX_BYTES, Document.bytes(text));
		int length = query.text().length();
		int first = -1;
		int end = 0;
		int moved = 0;
		StringBuilder sb = new StringBuilder();
		Matches matches;
		do {
			matches = all(text, query, end, cancel);
			if (matches == null) {
				return null;
			}
			for (int i = 0; i < matches.count() && sb.length() <= most; ++i) {
				int start = matches.start(i);
				if (first < 0) {
					first = end = start;
				}
				sb.append(text.substring(end, start)).append(with);
				end = start + length;
				if (end <= caret) {
					moved += with.length() - length;
				} else if (start < caret) {
					caret = start;
				}
			}
		} while (matches.more() && sb.length() <= most);
		return first < 0
				? null
				: new Replace(first, end, Text.of(sb), caret + moved);
	}

	// Whether start to end is one of the matches of the text, also when it
	// overlaps another.
	public static boolean isMatch(Text text, Query query, int start,
			int end) {
		return !query.isEmpty() && end - start == query.text().length() &&
				next(text, query, start, new Budget(MAIN_CHARS)) == start;
	}

	// The first start in from..to-1 where query occurs in line, -1 when
	// there is none, UNKNOWN when budget, if there is one, would not do. The
	// occurrences overlap; the matches do not, see match().
	public static int find(String line, int from, int to, Query query,
			Budget budget) {
		if (query.isEmpty()) {
			return -1;
		}
		String q = query.text();
		int length = q.length();
		int last = (int) Math.min(line.length() - length, to - 1L);
		long room = budget == null ? Long.MAX_VALUE : budget.left;
		long used = 0;
		int found = -1;
		for (int at = Math.max(0, from); at <= last; ++at) {
			if (used + length + 2 > room) {
				found = UNKNOWN;
				break;
			}
			int read = compare(line, at, query);
			used += Math.abs(read);
			if (read > 0) {
				found = at;
				break;
			}
		}
		if (budget != null) {
			budget.charge(used);
		}
		return found;
	}

	// The characters read to tell whether query occurs at at in line, which
	// has room for it: that many when it does, minus that many when it does
	// not.
	private static int compare(String line, int at, Query query) {
		String q = query.text();
		int length = q.length();
		boolean ignoreCase = !query.matchCase();
		int i = 0;
		for (; i < length; ++i) {
			char c = line.charAt(at + i);
			char d = q.charAt(i);
			if (c != d && !(ignoreCase && sameLetter(c, d))) {
				return -(i + 1);
			}
		}
		if (!query.wholeWord()) {
			return length;
		}
		// No letter, digit or _ right before or after it.
		int to = at + length;
		boolean whole = true;
		int read = length;
		if (at > 0) {
			++read;
			whole = !isWordChar(line.charAt(at - 1));
		}
		if (whole && to < line.length()) {
			++read;
			whole = !isWordChar(line.charAt(to));
		}
		return whole ? read : -read;
	}

	// What String.regionMatches asks of two letters in any case.
	private static boolean sameLetter(char c, char d) {
		char u = Character.toUpperCase(c);
		char v = Character.toUpperCase(d);
		return u == v || Character.toLowerCase(u) == Character.toLowerCase(v);
	}

	// The first match that starts in from..to-1 of line, -1 when there is
	// none, UNKNOWN when budget would not do. Matches are the occurrences
	// that all() takes, each the first from the end of the one before, so
	// the first occurrence after a gap of the query's length is one. From
	// an occurrence that no other overlaps from before, which is one, the
	// matches after it follow, and that anchor is looked for only as far
	// back as occurrences overlap, so what comes from the start of the text
	// is read where it is asked for, and all(), Next, Previous and the
	// marks speak of the same matches. An overlapping run longer than the
	// budget is UNKNOWN: the count's result decides, not a guess.
	public static int match(String line, int from, int to, Query query,
			Budget budget) {
		int at = find(line, from, to, query, budget);
		if (at < 0) {
			return at;
		}
		int length = query.text().length();
		int match = anchor(line, at, query, budget);
		while (match >= 0 && match < from) {
			match = find(line, match + length, Integer.MAX_VALUE, query,
					budget);
		}
		return match < to ? match : -1;
	}

	// The last match that starts before before.
	private static int lastMatch(String line, int before, Query query,
			Budget budget) {
		int length = query.text().length();
		long room = budget == null ? Long.MAX_VALUE : budget.left;
		long used = 0;
		int at = -1;
		for (int i = Math.min(before - 1, line.length() - length); i >= 0;
				--i) {
			if (used + length + 2 > room) {
				at = UNKNOWN;
				break;
			}
			int read = compare(line, i, query);
			used += Math.abs(read);
			if (read > 0) {
				at = i;
				break;
			}
		}
		if (budget != null) {
			budget.charge(used);
		}
		if (at < 0) {
			return at;
		}
		int match = anchor(line, at, query, budget);
		while (match >= 0) {
			int following = find(line, match + length, at + 1, query,
					budget);
			if (following < 0) {
				return following == UNKNOWN ? UNKNOWN : match;
			}
			match = following;
		}
		return match;
	}

	// The match from which the matches up to the occurrence at at follow:
	// an occurrence that no other overlaps from before.
	private static int anchor(String line, int at, Query query,
			Budget budget) {
		int length = query.text().length();
		for (int before; ; at = before) {
			before = find(line, at - length + 1, at, query, budget);
			if (before < 0) {
				return before == UNKNOWN ? UNKNOWN : at;
			}
		}
	}

	// What reading the matches that start in from..to-1 of line costs at
	// most to mark, for budget: a few characters read for each one in
	// that stretch, and for the length of the query on each side of it.
	public static long marksBudget(int from, int to, int length) {
		return 8L * (to - from + length) + 256;
	}

	// Tells mark the starts of the matches in from..to-1 of line. False
	// when budget would not do: some may have been told, none wrongly.
	public static boolean marks(String line, int from, int to, Query query,
			Budget budget, Mark mark) {
		int length = query.text().length();
		int at = match(line, from, to, query, budget);
		for (; at > -1; at = find(line, at + length, to, query, budget)) {
			mark.at(at);
		}
		return at != UNKNOWN;
	}

	// From the start after the end; -1 when the text has none, UNKNOWN when
	// none is found within the budget.
	public static int next(Text text, Query query, int offset,
			Budget budget) {
		if (query.isEmpty()) {
			return -1;
		}
		int first = text.lineOf(offset);
		int column = offset - text.lineStart(first);
		Text.Cursor lines = text.cursor(first);
		// From the caret on: the matches before it are the end of the
		// round.
		int at = match(lines.line(), column, Integer.MAX_VALUE, query,
				budget);
		while (at == -1 && lines.next()) {
			at = budget.cross() ? find(lines.line(), 0, Integer.MAX_VALUE,
					query, budget) : UNKNOWN;
		}
		if (at != -1) {
			return at == UNKNOWN ? UNKNOWN : lines.start() + at;
		}
		if (!budget.cross()) {
			return UNKNOWN;
		}
		lines = text.cursor(0);
		for (int n = 0; ; ++n) {
			// Up to the caret in its own line.
			at = find(lines.line(), 0, n == first ? column
					: Integer.MAX_VALUE, query, budget);
			if (at != -1) {
				return at == UNKNOWN ? UNKNOWN : lines.start() + at;
			} else if (n == first) {
				return -1;
			}
			lines.next();
			if (!budget.cross()) {
				return UNKNOWN;
			}
		}
	}

	// From the end before the start; -1 when the text has none, UNKNOWN
	// when none is found within the budget.
	public static int previous(Text text, Query query, int offset,
			Budget budget) {
		if (query.isEmpty()) {
			return -1;
		}
		int first = text.lineOf(offset);
		int column = offset - text.lineStart(first);
		Text.Cursor lines = text.cursor(first);
		int at = lastMatch(lines.line(), column, query, budget);
		while (at == -1 && lines.previous()) {
			at = budget.cross() ? lastMatch(lines.line(),
					Integer.MAX_VALUE, query, budget) : UNKNOWN;
		}
		if (at != -1) {
			return at == UNKNOWN ? UNKNOWN : lines.start() + at;
		}
		if (!budget.cross()) {
			return UNKNOWN;
		}
		lines = text.cursor(text.lineCount() - 1);
		for (int n = text.lineCount() - 1; ; --n) {
			// From the caret on in its own line.
			at = lastMatch(lines.line(), Integer.MAX_VALUE, query, budget);
			if (at == UNKNOWN) {
				return UNKNOWN;
			} else if (at > -1 && (n > first || at >= column)) {
				return lines.start() + at;
			} else if (n == first) {
				return -1;
			}
			lines.previous();
			if (!budget.cross()) {
				return UNKNOWN;
			}
		}
	}

	// A letter, digit or _.
	private static boolean isWordChar(char c) {
		return c == '_' || Character.isLetterOrDigit(c);
	}
}
