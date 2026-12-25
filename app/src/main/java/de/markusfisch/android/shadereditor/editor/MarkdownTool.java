package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a tool does at the selection of a Markdown text, in one step of its
 * Undo; used again where it is on, it takes off what it put. The row at the
 * keyboard shows them in this order.
 */
public enum MarkdownTool {
	HEADING(null, ""),
	BOLD(Pattern.compile("\\*\\*([^*]*)\\*\\*"), "**"),
	LIST(null, ""),
	LINK(Pattern.compile("(?<!!)\\[([^\\]]*)\\]\\(([^)]*)\\)"), ""),
	CODE(Pattern.compile("`([^`]*)`"), "`");

	private static final Pattern MARKS = Pattern.compile(
			"^#{1,6}(?:[ \\t]+|$)");
	private static final Pattern ITEM = Pattern.compile(
			"^([ \\t]*)([-*+]|(\\d{1,9})([.)]))(?:[ \\t]+|$)");
	private static final Pattern QUOTE = Pattern.compile("^ {0,3}>[ \\t]?");

	// What it finds where it is on in a line, and what it puts around.
	private final Pattern span;
	private final String around;

	MarkdownTool(Pattern span, String around) {
		this.span = span;
		this.around = around;
	}

	public boolean isOn(Document document) {
		Text text = document.text();
		int line = text.lineOf(document.selection().start());
		if (this == HEADING) {
			return MARKS.matcher(text.line(line)).find();
		} else if (this == LIST) {
			return ITEM.matcher(text.line(line)).find();
		}
		return around(document) != null;
	}

	public void apply(Document document) {
		document.beginBatch();
		try {
			if (this == HEADING) {
				heading(document);
			} else if (this == LIST) {
				list(document);
			} else if (around(document) != null) {
				takeOff(document);
			} else if (this == LINK) {
				link(document);
			} else {
				wrap(document);
			}
		} finally {
			document.endBatch();
		}
	}

	/** Whether the caret stands in a link that has no target yet. */
	public static boolean asksTarget(Document document) {
		Text text = document.text();
		int caret = document.selection().head();
		return document.selection().isEmpty() && caret >= 2 &&
				caret < text.length() &&
				text.substring(caret - 2, caret + 1).equals("]()");
	}

	/** Enter: a new paragraph, the next item, or the end of the list. */
	public static void enter(Document document) {
		document.beginBatch();
		try {
			Document.Selection selection = document.selection();
			if (!selection.isEmpty()) {
				put(document, selection.start(), selection.end(), "");
			}
			int caret = document.selection().head();
			Text text = document.text();
			int n = text.lineOf(caret);
			int start = text.lineStart(n);
			String line = text.line(n);
			Matcher item = ITEM.matcher(line);
			Matcher quote = QUOTE.matcher(line);
			boolean isItem = item.find() && caret - start >= item.end();
			boolean isQuote = !isItem && quote.find() &&
					caret - start >= quote.end();
			if (isFenced(text, n)) {
				put(document, caret, caret, "\n");
			} else if (isItem || isQuote) {
				int marks = isItem ? item.end() : quote.end();
				if (line.substring(marks).trim().isEmpty()) {
					// The empty one goes, and an empty line stays above.
					boolean apart = n == 0 ||
							text.line(n - 1).trim().isEmpty();
					put(document, start, start + line.length(),
							apart ? "" : "\n");
				} else {
					put(document, caret, caret, "\n" + (isQuote
							? "> " : next(item)));
				}
			} else {
				int end = caret;
				while (end < start + line.length() &&
						text.substring(end, end + 1).equals(" ")) {
					++end;
				}
				put(document, caret, end,
						line.trim().isEmpty() ? "\n" : "\n\n");
			}
		} finally {
			document.endBatch();
		}
	}

	private static String next(Matcher item) {
		String number = item.group(3);
		return item.group(1) + (number == null
				? item.group(2)
				: Long.parseLong(number) + 1 + item.group(4)) + " ";
	}

	private static boolean isFenced(Text text, int line) {
		boolean fenced = false;
		for (int n = 0; n < line; ++n) {
			String s = text.line(n).trim();
			fenced ^= s.startsWith("```") || s.startsWith("~~~");
		}
		return fenced;
	}

	// Replaces and puts the caret behind.
	private static void put(Document document, int from, int to, String s) {
		document.replace(from, to, Text.of(s));
		int caret = from + s.length();
		document.select(caret, caret);
	}

	private static void heading(Document document) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		int start = text.lineStart(text.lineOf(selection.start()));
		Matcher marks = MARKS.matcher(text.line(text.lineOf(start)));
		if (marks.find()) {
			change(document, List.of(new int[]{start, marks.end()}), "");
		} else {
			change(document, List.of(new int[]{start, 0}), "## ");
		}
	}

	private static void list(Document document) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		int first = text.lineOf(selection.start());
		int last = text.lineOf(selection.end());
		List<int[]> off = new ArrayList<>();
		List<int[]> on = new ArrayList<>();
		for (int n = first; n <= last; ++n) {
			String line = text.line(n);
			Matcher item = ITEM.matcher(line);
			if (first != last && line.trim().isEmpty()) {
				continue;
			} else if (item.find()) {
				off.add(new int[]{text.lineStart(n), item.end()});
			} else {
				on.add(new int[]{text.lineStart(n), 0});
			}
		}
		if (on.isEmpty()) {
			change(document, off, "");
		} else {
			change(document, on, "- ");
		}
	}

	// Puts s where each of places starts, in place of its count of
	// characters; the selection stays with its words.
	private static void change(Document document, List<int[]> places,
			String s) {
		Document.Selection selection = document.selection();
		int anchor = selection.anchor();
		int head = selection.head();
		for (int i = places.size(); i-- > 0; ) {
			int from = places.get(i)[0];
			int count = places.get(i)[1];
			document.replace(from, from + count, Text.of(s));
			anchor = moved(anchor, from, count, s.length());
			head = moved(head, from, count, s.length());
		}
		document.select(anchor, head);
	}

	private static int moved(int offset, int from, int removed, int added) {
		return offset < from ? offset
				: offset >= from + removed ? offset - removed + added
				: from + added;
	}

	// The span of this tool around the selection, as offsets of the text:
	// its start and end and those of its words; null where there is none.
	private int[] around(Document document) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		int n = text.lineOf(selection.start());
		int start = text.lineStart(n);
		int from = selection.start() - start;
		int to = selection.end() - start;
		Matcher m = span.matcher(text.line(n));
		while (m.find()) {
			boolean whole = from == m.start() && to == m.end();
			if (whole || from > m.start() && to < m.end()) {
				return new int[]{start + m.start(), start + m.end(),
						start + m.start(1), start + m.end(1)};
			}
		}
		return null;
	}

	private void takeOff(Document document) {
		int[] at = around(document);
		Document.Selection selection = document.selection();
		int anchor = selection.anchor();
		int head = selection.head();
		document.replace(at[3], at[1], Text.EMPTY);
		document.replace(at[0], at[2], Text.EMPTY);
		int length = at[3] - at[2];
		document.select(
				at[0] + Math.max(0, Math.min(length, anchor - at[2])),
				at[0] + Math.max(0, Math.min(length, head - at[2])));
	}

	// The selection, or else the word at the caret.
	private static int[] words(Document document) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		int from = selection.start();
		int to = selection.end();
		if (from != to) {
			return new int[]{from, to};
		}
		int n = text.lineOf(from);
		int start = text.lineStart(n);
		String line = text.line(n);
		int a = from - start;
		int b = a;
		while (a > 0 && inWord(line, a - 1)) {
			--a;
		}
		while (b < line.length() && inWord(line, b)) {
			++b;
		}
		return new int[]{start + a, start + b};
	}

	// A "." between letters is one of a name, as in "eye.frag".
	private static boolean inWord(String s, int i) {
		char c = s.charAt(i);
		return Character.isLetterOrDigit(c) || c == '_' ||
				Character.isSurrogate(c) || c == '.' && i > 0 &&
				i + 1 < s.length() && Character.isLetterOrDigit(
				s.charAt(i - 1)) && Character.isLetterOrDigit(s.charAt(i + 1));
	}

	// Each line of the selection by itself, as no span goes over one.
	private void wrap(Document document) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		int[] words = words(document);
		int anchor = selection.anchor();
		int head = selection.head();
		int length = around.length();
		List<int[]> parts = new ArrayList<>();
		for (int n = text.lineOf(words[0]); n <= text.lineOf(words[1]); ++n) {
			int from = Math.max(words[0], text.lineStart(n));
			int to = Math.min(words[1], text.lineStart(n) +
					text.line(n).length());
			if (to > from || words[0] == words[1]) {
				parts.add(new int[]{from, to});
			}
		}
		for (int i = parts.size(); i-- > 0; ) {
			int[] part = parts.get(i);
			document.replace(part[1], part[1], Text.of(around));
			document.replace(part[0], part[0], Text.of(around));
		}
		int[] ends = {anchor, head};
		for (int k = 0; k < 2; ++k) {
			int offset = ends[k];
			int added = 0;
			for (int[] part : parts) {
				boolean end = offset == selection.end() &&
						!selection.isEmpty();
				if (offset > part[1] || offset == part[1] && !end &&
						part[1] > part[0]) {
					added += 2 * length;
				} else if (offset > part[0] || offset == part[0]) {
					added += length;
				}
			}
			ends[k] = offset + added;
		}
		document.select(ends[0], ends[1]);
	}

	private static void link(Document document) {
		int[] words = words(document);
		if (words[0] == words[1]) {
			put(document, words[0], words[0], "[]()");
			document.select(words[0] + 1, words[0] + 1);
		} else {
			document.replace(words[1], words[1], Text.of("]()"));
			document.replace(words[0], words[0], Text.of("["));
			document.select(words[1] + 3, words[1] + 3);
		}
	}
}
