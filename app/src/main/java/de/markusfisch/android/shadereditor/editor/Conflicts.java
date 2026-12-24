package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.List;

/**
 * The conflicts of a text as Git marks them, found from the text alone:
 *
 * <pre>
 * &lt;&lt;&lt;&lt;&lt;&lt;&lt; HEAD
 * our lines
 * ||||||| the lines before both, only where Git is set to write them
 * =======
 * their lines
 * &gt;&gt;&gt;&gt;&gt;&gt;&gt; name
 * </pre>
 *
 * Only a whole one counts. A mark without its others is plain text, and so
 * are the marks around a conflict that stands inside another one: with a
 * second ======= nobody can tell which one parts the sides.
 */
public final class Conflicts {
	public enum Side { OURS, THEIRS, BOTH }

	/** What a line is; a MARK is one of Git's lines. */
	public enum Role {
		NONE, OURS_MARK, OURS, BASE_MARK, BASE, THEIRS_MARK, THEIRS, END_MARK
	}

	/** Its marks by their lines; base is middle where there is none. */
	public record Conflict(int start, int base, int middle, int end) {
		/** The first line of a side's code, or start where it has none. */
		public int code() {
			return base > start + 1
					? start + 1
					: end > middle + 1 ? middle + 1 : start;
		}

		private Conflict down(int lines) {
			return new Conflict(start + lines, base + lines, middle + lines,
					end + lines);
		}
	}

	public static final Conflicts NONE = new Conflicts(List.of(), List.of());

	// In the order of the text.
	private final List<Conflict> all;
	// The lines that begin or end a conflict which is not whole.
	private final List<Integer> left;

	private Conflicts(List<Conflict> all, List<Integer> left) {
		this.all = all;
		this.left = left;
	}

	public static Conflicts of(Text text) {
		List<Conflict> all = new ArrayList<>();
		List<Integer> left = new ArrayList<>();
		int start = -1;
		int base = -1;
		int middle = -1;
		Text.Cursor lines = text.cursor(0);
		int n = 0;
		do {
			switch (mark(lines.line())) {
				case '<' -> {
					if (start > -1) {
						left.add(start);
					}
					start = n;
					base = middle = -1;
				}
				case '|' -> {
					if (base < 0 && middle < 0) {
						base = n;
					} else if (start > -1) {
						left.add(start);
						start = -1;
					}
				}
				case '=' -> {
					if (start > -1 && middle < 0) {
						middle = n;
					} else if (start > -1) {
						left.add(start);
						start = -1;
					}
				}
				case '>' -> {
					if (start > -1 && middle > -1) {
						all.add(new Conflict(start, base > -1 ? base : middle,
								middle, n));
					} else {
						if (start > -1) {
							left.add(start);
						}
						left.add(n);
					}
					start = -1;
				}
				default -> {
				}
			}
			++n;
		} while (lines.next());
		if (start > -1) {
			left.add(start);
		}
		return all.isEmpty() && left.isEmpty()
				? NONE
				: new Conflicts(all, left);
	}

	// The character of the mark that line is, as Git reads it, or 0.
	private static char mark(String line) {
		if (line.length() < 7) {
			return 0;
		}
		char c = line.charAt(0);
		if (c != '<' && c != '|' && c != '=' && c != '>') {
			return 0;
		}
		for (int i = 1; i < 7; ++i) {
			if (line.charAt(i) != c) {
				return 0;
			}
		}
		// Only ======= may stand alone; the others have a name.
		return line.length() == 7
				? c == '=' || c == '|' ? c : 0
				: line.charAt(7) == ' ' || c == '=' && line.charAt(7) == '\t'
						? c
						: 0;
	}

	/**
	 * Those of after, which change made of before, whose they are. The text
	 * is read again only where a mark was touched.
	 */
	public Conflicts after(Document.Change change, Text before, Text after) {
		int first = before.lineOf(change.start());
		if (marked(before, first, before.lineOf(change.start() +
				change.removed().length())) || marked(after, first,
				after.lineOf(change.start() + change.inserted().length()))) {
			return of(after);
		}
		int lines = after.lineCount() - before.lineCount();
		if (lines == 0 || this == NONE) {
			return this;
		}
		// Those below move, and one around the change grows.
		List<Conflict> moved = new ArrayList<>(all.size());
		for (Conflict c : all) {
			moved.add(c.start() > first
					? c.down(lines)
					: new Conflict(c.start(),
							c.base() > first ? c.base() + lines : c.base(),
							c.middle() > first
									? c.middle() + lines
									: c.middle(),
							c.end() > first ? c.end() + lines : c.end()));
		}
		List<Integer> movedLeft = new ArrayList<>(left.size());
		for (int line : left) {
			movedLeft.add(line > first ? line + lines : line);
		}
		return new Conflicts(moved, movedLeft);
	}

	private static boolean marked(Text text, int from, int to) {
		Text.Cursor lines = text.cursor(from);
		for (int n = from; n <= to; ++n, lines.next()) {
			if (mark(lines.line()) != 0) {
				return true;
			}
		}
		return false;
	}

	public int count() {
		return all.size();
	}

	public Conflict get(int index) {
		return all.get(index);
	}

	/** The first line that begins or ends one that is not whole, or -1. */
	public int left() {
		return left.isEmpty() ? -1 : left.get(0);
	}

	/** The one line is in, or -1. */
	public int at(int line) {
		int next = next(line);
		return next < all.size() && all.get(next).start() <= line ? next : -1;
	}

	/** The first that ends at line or below it, or count(). */
	public int next(int line) {
		int low = 0;
		int high = all.size();
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (all.get(mid).end() < line) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		return low;
	}

	public Role role(int line) {
		int at = at(line);
		if (at < 0) {
			return Role.NONE;
		}
		Conflict c = all.get(at);
		return line == c.start() ? Role.OURS_MARK
				: line == c.end() ? Role.END_MARK
				: line == c.middle() ? Role.THEIRS_MARK
				: line == c.base() ? Role.BASE_MARK
				: line > c.middle() ? Role.THEIRS
				: line > c.base() ? Role.BASE
				: Role.OURS;
	}

	/**
	 * Put the lines of side in place of each conflict from from to to,
	 * exclusive, of document, whose these are, as one step of its history.
	 * The caret goes where the first one was.
	 */
	public void decide(Document document, int from, int to, Side side) {
		document.beginBatch();
		try {
			// From the last on, so that the places of the others stand.
			for (int i = to; i-- > from; ) {
				decide(document, all.get(i), side);
			}
			int at = document.text().lineStart(Math.min(all.get(from).start(),
					document.text().lineCount() - 1));
			document.select(at, at);
		} finally {
			document.endBatch();
		}
	}

	private static void decide(Document document, Conflict c, Side side) {
		Text text = document.text();
		Text ours = lines(text, c.start() + 1, c.base());
		Text theirs = lines(text, c.middle() + 1, c.end());
		Text kept = side == Side.OURS ? ours
				: side == Side.THEIRS ? theirs
				: ours.replace(ours.length(), ours.length(), theirs);
		boolean last = c.end() == text.lineCount() - 1;
		if (last && kept.length() > 0) {
			// No line break behind the last mark: none behind the code.
			kept = kept.slice(0, kept.length() - 1);
		}
		document.replace(text.lineStart(c.start()), last
				? text.length()
				: text.lineStart(c.end() + 1), kept);
	}

	// With the line break of the last one; there is always a line behind.
	private static Text lines(Text text, int from, int to) {
		return text.slice(text.lineStart(from), text.lineStart(to));
	}

	/**
	 * text, whose these are, as our side has it: every other line of a
	 * conflict is empty, so that all lines keep their numbers.
	 */
	public Text ours(Text text) {
		if (all.isEmpty()) {
			return text;
		}
		List<String> lines = new ArrayList<>(text.lineCount());
		Text.Cursor cursor = text.cursor(0);
		int at = 0;
		do {
			int n = lines.size();
			if (at < all.size() && all.get(at).end() < n) {
				++at;
			}
			boolean blank = at < all.size() && (n == all.get(at).start() ||
					n >= all.get(at).base() && n <= all.get(at).end());
			lines.add(blank ? "" : cursor.line());
		} while (cursor.next());
		return Text.ofLines(lines);
	}
}
