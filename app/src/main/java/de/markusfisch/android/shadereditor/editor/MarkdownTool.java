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
	private static final Pattern RULE = Pattern.compile(
			"^ {0,3}([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$");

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
		return around(document, parts(document)) != null;
	}

	public void apply(Document document) {
		document.beginBatch();
		try {
			if (this == HEADING) {
				heading(document);
			} else if (this == LIST) {
				list(document);
			} else {
				List<int[]> parts = parts(document);
				List<int[]> spans = around(document, parts);
				if (spans != null) {
					takeOff(document, spans);
				} else if (this == LINK) {
					link(document, parts);
				} else {
					wrap(document, parts);
				}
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

	/** What stands for an address that is still to be typed. */
	public static final String ADDRESS = "https://";

	/**
	 * Puts target, a file or ADDRESS, in the link at the caret, which goes
	 * behind the link, but where an address is still to be typed.
	 */
	public static void putTarget(Document document, String target) {
		int caret = document.selection().head();
		boolean address = target.equals(ADDRESS);
		String put = address ? target : target.replace("%", "%25")
				.replace(" ", "%20").replace("(", "%28").replace(")", "%29");
		document.beginBatch();
		try {
			document.replace(caret, caret, Text.of(put));
			int behind = caret + put.length() + (address ? 0 : 1);
			document.select(behind, behind);
		} finally {
			document.endBatch();
		}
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
			// Also right behind the marks that open one.
			if (isFenced(text, n) ^ (caret > start && isFence(line))) {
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

	/**
	 * Takes away the item without words at the end, as Enter leaves it for
	 * the next; one that before had, under the same line, stays.
	 */
	public static void dropEmptyItem(Document document, String before) {
		Text text = document.text();
		int n = text.lineCount() - 1;
		while (n >= 0 && text.line(n).trim().isEmpty()) {
			--n;
		}
		if (n < 0) {
			return;
		}
		String line = text.line(n);
		Matcher item = ITEM.matcher(line);
		// A "-" with no space behind it underlines a heading.
		if (!item.find() || item.end() != line.length() ||
				!line.endsWith(" ") && !line.endsWith("\t") ||
				isFenced(text, n)) {
			return;
		}
		String above = n > 0 ? text.line(n - 1) : null;
		String number = item.group(3);
		// A year at the end of a sentence is no item: a number is one only
		// where a list starts or goes on.
		if (number != null && !number.equals("1")) {
			Matcher last = ITEM.matcher(above != null ? above : "");
			if (!last.find() || last.group(3) == null ||
					!next(last).trim().equals(line.trim())) {
				return;
			}
		}
		String[] lines = before.split("\n", -1);
		for (int i = 0; i < lines.length; ++i) {
			if (lines[i].equals(line) && (i == 0
					? above == null : lines[i - 1].equals(above))) {
				return;
			}
		}
		int from = n > 0 ? text.lineStart(n) - 1 : 0;
		int to = text.lineStart(n) + line.length();
		String left = text.substring(0, from) +
				text.substring(to, text.length());
		// Where only the item was added, the lines at the end stay too.
		if (withoutBreaks(left).equals(withoutBreaks(before))) {
			document.replace(0, text.length(), Text.of(before));
		} else {
			document.replace(from, to, Text.EMPTY);
		}
	}

	private static String withoutBreaks(String s) {
		int end = s.length();
		while (end > 0 && s.charAt(end - 1) == '\n') {
			--end;
		}
		return s.substring(0, end);
	}

	private static boolean isFenced(Text text, int line) {
		boolean fenced = false;
		for (int n = 0; n < line; ++n) {
			fenced ^= isFence(text.line(n));
		}
		return fenced;
	}

	private static boolean isFence(String line) {
		String s = line.trim();
		return s.startsWith("```") || s.startsWith("~~~");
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
			// In place of the mark of an item, which would be its text.
			Matcher item = ITEM.matcher(text.line(text.lineOf(start)));
			change(document, List.of(new int[]{start,
					item.find() ? item.end() : 0}), "## ");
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

	// The span of this tool around each of parts, as offsets of the text:
	// its start and end and those of its words; null where one has none.
	private List<int[]> around(Document document, List<int[]> parts) {
		Document.Selection selection = document.selection();
		List<int[]> spans = new ArrayList<>();
		for (int[] part : parts) {
			// A selection is on up to the marks, a caret only between them.
			boolean caret = selection.isEmpty();
			int at = caret ? selection.start() : part[0];
			int end = caret ? at : part[1];
			Text text = document.text();
			int n = text.lineOf(at);
			int start = text.lineStart(n);
			Matcher m = span.matcher(text.line(n));
			int[] found = null;
			while (found == null && m.find()) {
				int from = at - start;
				int to = end - start;
				if (caret ? from > m.start() && to < m.end()
						: from >= m.start() && to <= m.end()) {
					found = new int[]{start + m.start(), start + m.end(),
							start + m.start(1), start + m.end(1)};
				}
			}
			if (found == null) {
				return null;
			}
			spans.add(found);
		}
		return spans.isEmpty() ? null : spans;
	}

	private void takeOff(Document document, List<int[]> spans) {
		Document.Selection selection = document.selection();
		int anchor = selection.anchor();
		int head = selection.head();
		for (int i = spans.size(); i-- > 0; ) {
			int[] at = spans.get(i);
			// Behind the words first, so the start keeps its place.
			for (int[] mark : new int[][]{{at[3], at[1]}, {at[0], at[2]}}) {
				int count = mark[1] - mark[0];
				document.replace(mark[0], mark[1], Text.EMPTY);
				anchor = moved(anchor, mark[0], count, 0);
				head = moved(head, mark[0], count, 0);
			}
		}
		document.select(anchor, head);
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

	// The words of each line of the selection, behind the marks of a list,
	// heading or quote: no span goes over a line. A link is one, so of the
	// first line only.
	private List<int[]> parts(Document document) {
		Text text = document.text();
		int[] words = words(document);
		List<int[]> parts = new ArrayList<>();
		if (words[0] == words[1]) {
			parts.add(words);
			return parts;
		}
		int first = text.lineOf(words[0]);
		boolean fenced = isFenced(text, first);
		for (int n = first; n <= text.lineOf(words[1]); ++n) {
			String line = text.line(n);
			// Code and rules take no marks.
			boolean fence = isFence(line);
			boolean bare = fenced || fence || RULE.matcher(line).find();
			fenced ^= fence;
			if (bare) {
				continue;
			}
			int from = Math.max(words[0],
					text.lineStart(n) + marksLength(line));
			int to = Math.min(words[1], text.lineStart(n) + line.length());
			if (to > from && !text.substring(from, to).trim().isEmpty()) {
				parts.add(new int[]{from, to});
				if (this == LINK) {
					break;
				}
			}
		}
		return parts;
	}

	/** Of all the marks a line starts with, one behind the other. */
	public static int marksLength(String line) {
		int length = 0;
		for (boolean found = true; found; ) {
			found = false;
			for (Pattern marks : new Pattern[]{MARKS, ITEM, QUOTE}) {
				Matcher m = marks.matcher(line.substring(length));
				if (m.find() && m.end() > 0) {
					length += m.end();
					found = true;
				}
			}
		}
		return length;
	}

	// Takes the marks of the spans out of each part, which grows to hold
	// those it only cuts into, so that one pair goes around it all.
	private void clear(Document document, List<int[]> parts) {
		for (int i = parts.size(); i-- > 0; ) {
			int[] part = parts.get(i);
			Text text = document.text();
			int n = text.lineOf(part[0]);
			int start = text.lineStart(n);
			List<int[]> inner = new ArrayList<>();
			Matcher m = span.matcher(text.line(n));
			while (m.find()) {
				if (start + m.start() < part[1] &&
						start + m.end() > part[0]) {
					part[0] = Math.min(part[0], start + m.start());
					part[1] = Math.max(part[1], start + m.end());
					inner.add(new int[]{start + m.start(), start + m.end(),
							start + m.start(1), start + m.end(1)});
				}
			}
			if (!inner.isEmpty()) {
				int removed = document.text().length();
				takeOff(document, inner);
				removed -= document.text().length();
				part[1] -= removed;
				for (int k = i + 1; k < parts.size(); ++k) {
					parts.get(k)[0] -= removed;
					parts.get(k)[1] -= removed;
				}
			}
		}
	}

	private void wrap(Document document, List<int[]> parts) {
		// Those that have it already keep the one.
		List<int[]> bare = new ArrayList<>();
		for (int[] part : parts) {
			if (around(document, List.of(part)) == null) {
				bare.add(part);
			}
		}
		if (!document.selection().isEmpty()) {
			clear(document, bare);
		}
		Document.Selection selection = document.selection();
		int anchor = selection.anchor();
		int head = selection.head();
		int length = around.length();
		for (int i = bare.size(); i-- > 0; ) {
			int[] part = bare.get(i);
			document.replace(part[1], part[1], Text.of(around));
			document.replace(part[0], part[0], Text.of(around));
		}
		int[] ends = {anchor, head};
		for (int k = 0; k < 2; ++k) {
			int offset = ends[k];
			int added = 0;
			for (int[] part : bare) {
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

	private static void link(Document document, List<int[]> parts) {
		if (parts.isEmpty()) {
			return;
		}
		int[] words = parts.get(0);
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
