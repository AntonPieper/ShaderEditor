package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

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
	}

	// See LineMerge.
	private static final Pattern APP = Pattern.compile(
			"<<<<<<< (-?\\d{1,9},\\d{1,9}|-)");

	/** How the name of a merge with what another app stored begins. */
	public static final String STORED = "storage ";

	public static final Conflicts NONE = new Conflicts(List.of(), -1);

	// In the order of the text.
	private final List<Conflict> all;
	private final int left;

	private Conflicts(List<Conflict> all, int left) {
		this.all = all;
		this.left = left;
	}

	public static Conflicts of(Text text) {
		return of(text, "");
	}

	/**
	 * Only those of text that end with name, the commit being merged: no
	 * text shows these, whatever others belong to it. All where name is "".
	 */
	public static Conflicts of(Text text, String name) {
		return of(text, name, null);
	}

	/**
	 * The same where the app wrote the marks: own are the lines that look like
	 * one and belong to the text, and any other that is in no whole conflict is
	 * left of one. Null where that cannot be told.
	 */
	public static Conflicts of(Text text, String name, Set<String> own) {
		Conflicts found = find(text, name);
		if (own == null || found.left > -1) {
			return found;
		}
		int n = 0;
		Text.Cursor lines = text.cursor(0);
		do {
			if (mark(lines.line()) != 0 && !own.contains(lines.line()) &&
					found.at(n) < 0) {
				return new Conflicts(found.all, n);
			}
			++n;
		} while (lines.next());
		return found;
	}

	private static Conflicts find(Text text, String name) {
		boolean every = name.isEmpty();
		List<Conflict> all = new ArrayList<>();
		int left = -1;
		int start = -1;
		int base = -1;
		int middle = -1;
		// Whether the app wrote the first mark: it writes no base.
		boolean app = false;
		// Its middle one, where that says so, and whether another was found.
		String parts = "";
		boolean parted = false;
		boolean twice = false;
		Text.Cursor lines = text.cursor(0);
		int n = 0;
		do {
			switch (mark(lines.line())) {
				case '<' -> {
					if (every && start > -1) {
						left = left < 0 ? start : left;
					}
					start = n;
					base = middle = -1;
					app = APP.matcher(lines.line()).matches();
					parts = "=======" + lines.line().substring(7);
					parted = twice = false;
				}
				case '|' -> {
					if (start > -1 && app) {
						break;
					}
					if (base < 0 && middle < 0) {
						base = n;
					} else if (start > -1) {
						left = every && left < 0 ? start : left;
						start = -1;
					}
				}
				case '=' -> {
					if (start > -1 && app && lines.line().equals(parts)) {
						middle = n;
						twice = parted;
						parted = true;
					} else if (start > -1 && middle < 0) {
						middle = n;
					} else if (start > -1 && app) {
						// Text, if there is one that says it is the middle.
						twice |= !parted;
					} else if (start > -1) {
						left = every && left < 0 ? start : left;
						start = -1;
					}
				}
				case '>' -> {
					if (!every && !ends(lines.line(), name)) {
						start = -1;
						break;
					}
					if (start > -1 && middle > -1 && !twice) {
						all.add(new Conflict(start, base > -1 ? base : middle,
								middle, n));
					} else {
						if (every && start > -1) {
							left = left < 0 ? start : left;
						}
						left = left < 0 ? n : left;
					}
					start = -1;
				}
				default -> {
				}
			}
			++n;
		} while (lines.next());
		if (every && start > -1) {
			left = left < 0 ? start : left;
		}
		return new Conflicts(all, left);
	}

	/** Whether line ends a conflict of the merge of the commit name. */
	public static boolean ends(String line, String name) {
		return line.equals(">>>>>>> " + name);
	}

	/** The character of the mark that line is, as Git reads it, or 0. */
	public static char mark(String line) {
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

	public int count() {
		return all.size();
	}

	public Conflict get(int index) {
		return all.get(index);
	}

	/** The first line that begins or ends one that is not whole, or -1. */
	public int left() {
		return left;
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

	/** The lines of the text from from to to, exclusive, as a side has them. */
	public static List<String> side(Text text, int from, int to) {
		List<String> lines = new ArrayList<>(Math.max(0, to - from));
		for (int i = from; i < to; ++i) {
			String line = text.line(i);
			lines.add(i == from && hasBom(text, i)
					? line.substring(1)
					: line);
		}
		return lines;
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
	 * The caret goes where the first one was. A conflict that ends the text
	 * ends it without a line break where that side is cut.
	 */
	public void decide(Document document, int from, int to, Side side,
			boolean cut) {
		document.beginBatch();
		try {
			// From the last on, so that the places of the others stand.
			for (int i = to; i-- > from; ) {
				decide(document, all.get(i), side, cut);
			}
			int at = document.text().lineStart(Math.min(all.get(from).start(),
					document.text().lineCount() - 1));
			document.select(at, at);
		} finally {
			document.endBatch();
		}
	}

	/** As {@link #decide}, with kept in place of the conflict at index. */
	public void decide(Document document, int index, String kept,
			boolean cut) {
		document.beginBatch();
		try {
			put(document, all.get(index), Text.of(kept), cut);
			int at = document.text().lineStart(Math.min(
					all.get(index).start(), document.text().lineCount() - 1));
			document.select(at, at);
		} finally {
			document.endBatch();
		}
	}

	private static void decide(Document document, Conflict c, Side side,
			boolean cut) {
		Text text = document.text();
		Text ours = lines(text, c.start() + 1, c.base());
		Text theirs = lines(text, c.middle() + 1, c.end());
		Text kept = side == Side.OURS ? ours
				: side == Side.THEIRS ? theirs
				: ours.replace(ours.length(), ours.length(), theirs);
		put(document, c, kept, cut);
	}

	private static void put(Document document, Conflict c, Text kept,
			boolean cut) {
		Text text = document.text();
		int below = text.lineCount() - 1 - c.end();
		boolean last = below == 0 || cut && below == 1 &&
				text.line(c.end() + 1).isEmpty();
		if (last && kept.length() > 0) {
			// No line break behind the last mark: none behind the code.
			kept = kept.slice(0, kept.length() - 1);
		}
		document.replace(text.lineStart(c.start()), last
				? text.length()
				: text.lineStart(c.end() + 1), kept);
	}

	/**
	 * Whether line, the first of a side, begins with the byte order mark of
	 * the file: only in a conflict of Git's that begins the text. Elsewhere it
	 * is a character like any; what another app stored was read without it.
	 */
	public static boolean hasBom(Text text, int line) {
		if (!text.line(line).startsWith("\uFEFF") ||
				mark(text.line(0)) != '<') {
			return false;
		}
		for (int i = 1; i < text.lineCount(); ++i) {
			if (mark(text.line(i)) == '>') {
				return i > line && !text.line(i).startsWith(STORED, 8);
			}
		}
		return false;
	}

	// With the line break of the last one; there is always a line behind.
	// Git's mark stands before the byte order mark of a file. That would
	// begin the text now, which no file can hold.
	private static Text lines(Text text, int from, int to) {
		int start = text.lineStart(from);
		return text.slice(from < to && hasBom(text, from)
				? start + 1
				: start, text.lineStart(to));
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
