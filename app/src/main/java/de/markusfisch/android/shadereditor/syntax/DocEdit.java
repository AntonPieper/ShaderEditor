package de.markusfisch.android.shadereditor.syntax;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;

/**
 * Writing in a doc comment that stands set as a page: where in its lines a
 * caret can be, and what Enter, Backspace and a line that grew too long
 * change in them. All offsets are in the comment, whole lines of a text.
 * Nothing is changed but what an edit names.
 */
public final class DocEdit {
	/** What to replace, and where the caret is then. */
	public record Edit(int from, int to, String text, int caret) {
		/** Whether it changes nothing, and nothing else shall. */
		public boolean isNone() {
			return from == to && text.isEmpty();
		}
	}

	// The shortest line that is broken.
	static final int WIDTH = 40;
	private static final Pattern ITEM = Pattern.compile(
			"^([ \\t]*(?:[-*+]|(\\d{1,9})([.)]))(?:[ \\t]+|$))(.*)$");

	private enum Kind {
		BLANK, PARAGRAPH, ITEM, TAG, QUOTE, HEADING, CODE
	}

	private final String s;
	private final boolean block;
	private final int count;
	private final int[] start;
	private final int[] words;
	private final int[] end;
	// The lines with words, without the marks of a block that have a line of
	// their own.
	private final int first;
	private final int last;
	// Of each line its kind and where its paragraph or item starts.
	private final Kind[] kinds;
	private final int[] units;
	// Whether a fence is open behind a line.
	private final boolean[] fenced;

	public DocEdit(String comment) {
		s = comment;
		int lines = 1;
		for (int i = s.indexOf('\n'); i > -1; i = s.indexOf('\n', i + 1)) {
			++lines;
		}
		count = lines;
		start = new int[count];
		words = new int[count];
		end = new int[count];
		block = s.startsWith("/*", skip(0, s.length()));
		for (int n = 0, at = 0; n < count; ++n) {
			int to = s.indexOf('\n', at);
			to = to < 0 ? s.length() : to;
			start[n] = at;
			end[n] = to;
			words[n] = wordsOf(n, at, to);
			at = to + 1;
		}
		int from = 0;
		int until = count - 1;
		if (block) {
			end[until] = closer(words[until], end[until]);
			words[until] = Math.min(words[until], end[until]);
			if (until > 0 && isBlank(until) && !hasStar(until)) {
				--until;
			}
			if (until > 0 && isBlank(0)) {
				++from;
			}
		}
		first = Math.min(from, until);
		last = until;
		kinds = new Kind[count];
		units = new int[count];
		fenced = new boolean[count];
		readKinds();
	}

	/** Whether comment, whole lines, is one doc comment and nothing else. */
	public static boolean is(String comment) {
		int at = 0;
		while (at < comment.length() && comment.charAt(at) <= ' ') {
			++at;
		}
		if (comment.startsWith("/*", at)) {
			String all = comment.substring(at).trim();
			return DocComment.is(all, 0, all.length()) &&
					all.length() > 4 && all.indexOf("*/", 2) ==
							all.length() - 2;
		}
		for (int from = 0, to; from <= comment.length(); from = to + 1) {
			to = comment.indexOf('\n', from);
			to = to < 0 ? comment.length() : to;
			if (!isLine(comment.substring(from, to))) {
				return false;
			}
		}
		return true;
	}

	/** The same, but for what guard still parts. */
	public static boolean isNearly(String comment) {
		String all = comment.trim();
		if (!all.startsWith("/*")) {
			for (String line : all.split("\n")) {
				if (!line.trim().startsWith("///") &&
						!line.trim().startsWith("//!")) {
					return false;
				}
			}
			return is(all.split("\n")[0]);
		}
		return all.length() > 4 && all.endsWith("*/") &&
						DocComment.is(all, 0, all.length());
	}

	/** Whether line is a doc comment of slashes from its start. */
	public static boolean isLine(String line) {
		String trimmed = line.trim();
		return trimmed.startsWith("//") &&
				DocComment.is(trimmed, 0, trimmed.length());
	}

	private int skip(int from, int to) {
		while (from < to && (s.charAt(from) == ' ' ||
				s.charAt(from) == '\t')) {
			++from;
		}
		return from;
	}

	private int wordsOf(int n, int from, int to) {
		int i = skip(from, to);
		if (!block || n == 0) {
			int marks = i;
			while (i < to && (s.charAt(i) == '/' && (!block || i == marks) ||
					s.charAt(i) == '!' ||
					block && s.charAt(i) == '*' && !s.startsWith("*/", i))) {
				++i;
			}
			if (i < to && s.charAt(i) == '<') {
				++i;
			}
		} else if (i < to && s.charAt(i) == '*' && (i + 1 == to ||
				s.charAt(i + 1) == ' ' || s.charAt(i + 1) == '\t')) {
			++i;
		} else {
			return i;
		}
		return i < to && (s.charAt(i) == ' ' || s.charAt(i) == '\t')
				? i + 1 : i;
	}

	// Where the mark that ends a block starts, and the blank before it.
	private int closer(int from, int to) {
		while (to > from && s.charAt(to - 1) <= ' ') {
			--to;
		}
		if (to == 0 || s.charAt(to - 1) != '/') {
			return to;
		}
		--to;
		while (to > from && s.charAt(to - 1) == '*') {
			--to;
		}
		return to > from && s.charAt(to - 1) <= ' ' ? to - 1 : to;
	}

	private boolean hasStar(int n) {
		int i = skip(start[n], words[n]);
		return i < words[n] && s.charAt(i) == '*';
	}

	private boolean isBlank(int n) {
		return s.substring(words[n], end[n]).trim().isEmpty();
	}

	private String line(int n) {
		return s.substring(words[n], end[n]);
	}

	private void readKinds() {
		String fence = null;
		boolean apart = false;
		for (int n = first; n <= last; ++n) {
			String line = line(n);
			String trimmed = line.trim();
			units[n] = n;
			boolean indented = apart && (line.startsWith("    ") ||
					line.startsWith("\t"));
			apart = false;
			if (fence != null) {
				kinds[n] = Kind.CODE;
				fence = trimmed.startsWith(fence) ? null : fence;
			} else if (trimmed.startsWith("```") ||
					trimmed.startsWith("~~~")) {
				kinds[n] = Kind.CODE;
				fence = trimmed.substring(0, 3);
			} else if (trimmed.isEmpty()) {
				kinds[n] = Kind.BLANK;
				apart = true;
			} else if (indented || trimmed.startsWith("|") ||
					trimmed.startsWith("<")) {
				kinds[n] = Kind.CODE;
				apart = indented;
			} else if (trimmed.startsWith(">")) {
				kinds[n] = Kind.QUOTE;
			} else if (ITEM.matcher(line).matches()) {
				kinds[n] = Kind.ITEM;
			} else if (DocComment.TAG.matcher(trimmed).lookingAt()) {
				kinds[n] = Kind.TAG;
			} else if (!MarkdownRender.goesOn(line)) {
				kinds[n] = Kind.HEADING;
			} else if (n > first && (kinds[n - 1] == Kind.PARAGRAPH ||
					kinds[n - 1] == Kind.ITEM || kinds[n - 1] == Kind.TAG)) {
				kinds[n] = kinds[n - 1];
				units[n] = units[n - 1];
			} else {
				kinds[n] = Kind.PARAGRAPH;
			}
			fenced[n] = fence != null;
		}
	}

	private int lineOf(int at) {
		int n = 0;
		while (n + 1 < count && start[n + 1] <= at) {
			++n;
		}
		return n;
	}

	// Whether a caret can be in line n: in an empty one only where it is not
	// just what parts two paragraphs.
	private boolean takes(int n) {
		if (n < first || n > last) {
			return false;
		} else if (kinds[n] != Kind.BLANK) {
			return true;
		}
		int from = n;
		int to = n;
		while (from > first && kinds[from - 1] == Kind.BLANK) {
			--from;
		}
		while (to < last && kinds[to + 1] == Kind.BLANK) {
			++to;
		}
		return from == to ? from == first || to == last ||
				kinds[from - 1] == Kind.TAG && kinds[to + 1] == Kind.TAG
				: (n > from || from == first) && (n < to || to == last);
	}

	/** at, or the next place of a caret on or back; -1 for none. */
	public int stop(int at, boolean forward) {
		int n = lineOf(at);
		if (takes(n)) {
			if (at >= words[n] && at <= end[n]) {
				return at;
			} else if (forward && at < words[n]) {
				return words[n];
			} else if (!forward && at > end[n]) {
				return end[n];
			}
		}
		for (n += forward ? 1 : -1; n >= 0 && n < count;
				n += forward ? 1 : -1) {
			if (takes(n)) {
				return forward ? words[n] : end[n];
			}
		}
		return -1;
	}

	/** The place of a caret nearest at. */
	public int near(int at) {
		int stop = stop(at, false);
		stop = stop < 0 ? stop(at, true) : stop;
		return stop < 0 ? words[first] : stop;
	}

	/** Where the words of the line of at start. */
	public int wordsAt(int at) {
		return words[lineOf(at)];
	}

	/** Where they end. */
	public int endAt(int at) {
		return end[lineOf(at)];
	}

	/** Where the text of the item in the line of at starts, else -1. */
	public int itemAt(int at) {
		int n = lineOf(at);
		Matcher m = ITEM.matcher(line(n));
		return kinds[n] == Kind.ITEM && units[n] == n && m.matches()
				? words[n] + m.end(1) : -1;
	}

	/** How many items there are above the line of at. */
	public int itemsBefore(int at) {
		int items = 0;
		for (int k = first, n = lineOf(at); k < n; ++k) {
			items += kinds[k] == Kind.ITEM && units[k] == k ? 1 : 0;
		}
		return items;
	}

	/** Whether there are no words in it at all. */
	public boolean isEmpty() {
		for (int n = first; n <= last; ++n) {
			if (kinds[n] != Kind.BLANK) {
				return false;
			}
		}
		return true;
	}

	// What a line behind n begins with.
	private String prefix(int n) {
		if (!block) {
			String own = s.substring(start[n], words[n]);
			return own.endsWith(" ") || own.endsWith("\t") ? own : own + " ";
		}
		for (int k = 1; k < count; ++k) {
			if (hasStar(k)) {
				return s.substring(start[k], skip(start[k], words[k])) + "* ";
			}
		}
		return n > 0 && !isBlank(n) ? s.substring(start[n], words[n])
				: s.substring(0, skip(0, s.length())) + " * ";
	}

	private static String bare(String prefix) {
		return prefix.substring(0, prefix.length() - (prefix.endsWith(" ") ||
				prefix.endsWith("\t") ? 1 : 0));
	}

	/** Lines from elsewhere as lines of the comment at at. */
	public String inserted(String lines, int at) {
		String prefix = prefix(lineOf(at));
		StringBuilder sb = new StringBuilder();
		String[] all = lines.split("\n", -1);
		for (int i = 0; i < all.length; ++i) {
			String line = all[i].replaceFirst("^[ \\t]*//[/!] ?", "");
			line = block ? line.replace("*/", "* /")
					: line.replaceFirst("\\\\+[ \\t]*$", "");
			sb.append(i == 0 ? "" : "\n")
					.append(i == 0 ? "" : line.isEmpty() &&
							i < all.length - 1 ? bare(prefix) : prefix)
					.append(line);
		}
		return sb.toString();
	}

	/** What is from from to to, without the marks of the comment. */
	public String copied(int from, int to) {
		StringBuilder sb = new StringBuilder();
		for (int n = lineOf(from); n < count && start[n] <= to; ++n) {
			int a = Math.max(from, words[n]);
			int b = Math.min(to, end[n]);
			sb.append(sb.length() > 0 || start[n] > from ? "\n" : "")
					.append(b > a ? s.substring(a, b) : "");
		}
		return sb.toString();
	}

	/**
	 * Enter at at. The caret of what it returns is -1 where it goes on in
	 * the code below.
	 */
	public Edit enter(int at) {
		int n = lineOf(at);
		String prefix = prefix(n);
		String bare = bare(prefix);
		int from = at;
		int to = at;
		while (from > words[n] && s.charAt(from - 1) <= ' ') {
			--from;
		}
		while (to < end[n] && s.charAt(to) <= ' ') {
			++to;
		}
		if (kinds[n] == Kind.BLANK) {
			if (n < last) {
				return new Edit(at, at, "", at);
			}
			int above = n;
			while (above > first && kinds[above - 1] == Kind.BLANK) {
				--above;
			}
			// Out, to the code below.
			return above == first ? removal()
					: new Edit(end[above - 1], end[n], "", -1);
		}
		String between = "\n" + bare + "\n" + prefix;
		if (fenced[n]) {
			from = to = at;
			between = "\n" + prefix;
		} else if (kinds[n] == Kind.ITEM) {
			int unit = units[n];
			Matcher m = ITEM.matcher(line(unit));
			int text = m.matches() ? words[unit] + m.end(1) : words[unit];
			if (n == unit && text >= end[n]) {
				// The list ends: this is an empty paragraph.
				String empty = n > first && kinds[n - 1] != Kind.BLANK
						? "\n" + prefix : "";
				String below = n < last && kinds[n + 1] != Kind.BLANK
						? "\n" + bare : "";
				return new Edit(words[n], end[n], empty + below,
						words[n] + empty.length());
			}
			String marker = m.group(1);
			if (m.group(2) != null) {
				marker = marker.replace(m.group(2), String.valueOf(
						Long.parseLong(m.group(2)) + 1));
			}
			if (n == unit && at <= text) {
				// An empty item before this one.
				String empty = m.group(1) + "\n" + prefix;
				return new Edit(words[n], words[n], empty, words[n] +
						m.group(1).length());
			}
			between = "\n" + prefix + marker;
		} else if (kinds[n] == Kind.TAG && to == end[n] &&
				(n == last || units[n + 1] != units[n] &&
						kinds[n + 1] == Kind.TAG)) {
			between = "\n" + prefix;
		}
		if (from == words[n] && !fenced[n]) {
			if (units[n] == n) {
				// An empty paragraph above.
				String empty = "\n" + bare + "\n" + prefix;
				if (block && n == 0 || n > first &&
						kinds[n - 1] != Kind.BLANK) {
					// Apart from what opens a block or stands above.
					return new Edit(words[n], words[n], "\n" + prefix + empty,
							words[n] + 1 + prefix.length());
				}
				return new Edit(words[n], words[n], empty, words[n]);
			}
			// Before the first word of a line that goes on.
			from = end[n - 1];
			to = words[n];
		} else if (to == end[n] && n < last && units[n + 1] == units[n] &&
				!fenced[n]) {
			to = words[n + 1];
		}
		int caret = from + between.length();
		if (!fenced[n] && kinds[n] != Kind.ITEM &&
				from + 1 > words[n] && to == end[n] && n < last &&
				kinds[n + 1] != Kind.BLANK &&
				!(kinds[n] == Kind.TAG && kinds[n + 1] == Kind.TAG)) {
			// What follows at once is parted from it too.
			between += "\n" + bare;
		}
		return new Edit(from, to, between, caret);
	}

	// The comment goes, with its lines.
	private Edit removal() {
		return new Edit(0, s.length() + 1, "", 0);
	}

	/**
	 * What to do in the place of erasing from from to to, a character or
	 * more next to the caret, which was behind it for Backspace: null for
	 * just that.
	 */
	public Edit erase(int from, int to, boolean backward) {
		int n = lineOf(backward ? to : from);
		if (from >= words[n] && to <= end[n]) {
			int item = itemAt(from);
			// The mark of an item goes as one with its blank.
			return backward && item > from && to == item
					? item(n, item) : null;
		}
		if (!backward) {
			int next = stop(to, true);
			if (next < 0 || from < words[n]) {
				return new Edit(from, from, "", from);
			}
			Edit edit = erase(next - 1, next, true);
			return edit == null ? new Edit(from, from, "", from) : edit;
		}
		if (to < words[n]) {
			return new Edit(to, to, "", to);
		} else if (from < start[n] - 1 && stop(from, false) > -1 &&
				from >= words[lineOf(from)] && from <= end[lineOf(from)]) {
			// Over lines: what is between them goes too.
			return new Edit(from, to, "", from);
		} else if (to > words[n]) {
			// A word and what stands before it.
			return new Edit(words[n], to, "", words[n]);
		}
		if (n <= first) {
			if (isEmpty()) {
				return removal();
			}
			return kinds[n] == Kind.BLANK && n < last
					? new Edit(words[n], words[stopLine(n)], "", words[n])
					: new Edit(to, to, "", to);
		}
		int above = n - 1;
		while (above >= first && kinds[above] == Kind.BLANK) {
			--above;
		}
		if (above < first) {
			return new Edit(words[first], words[n], "", words[first]);
		} else if (kinds[n] == Kind.BLANK) {
			return new Edit(end[above], end[n], "", end[above]);
		}
		boolean joins = kinds[above] == Kind.PARAGRAPH ||
				kinds[above] == Kind.ITEM || kinds[above] == Kind.TAG;
		if (above < n - 1 && joins && kinds[n] == Kind.PARAGRAPH) {
			return new Edit(end[above], end[n - 1], "",
					words[n] - end[n - 1] + end[above]);
		}
		// Behind a blank that is typed there is none more to keep.
		String blank = above < n - 1 || !joins ? " " : "";
		return new Edit(end[above], words[n], blank,
				end[above] + blank.length());
	}

	private int stopLine(int n) {
		while (n < last && kinds[n] == Kind.BLANK) {
			++n;
		}
		return n;
	}

	// An item without its mark goes on the one before it.
	private Edit item(int n, int text) {
		return new Edit(words[n], text, "", words[n]);
	}

	/**
	 * What erasing at at, in what was before, still needs, else null: a line
	 * of a paragraph that lost its last word parts nothing.
	 */
	public Edit mend(DocEdit before, int at) {
		int n = lineOf(at);
		if (block && n < first && at >= words[n]) {
			// What opens a block has its line for itself then.
			return new Edit(at, at, "\n" + prefix(n), at + 1 +
					prefix(n).length());
		}
		if (before.count == count && n < before.count &&
				before.words[n] == before.end[n] &&
				end[n] > before.words[n] &&
				s.charAt(before.words[n]) > ' ' &&
				s.charAt(before.words[n] - 1) > ' ') {
			// No word runs into the mark of its line.
			return new Edit(before.words[n], before.words[n], " ", at + 1);
		}
		if (before.count != count || n < first || n > last ||
				kinds[n] != Kind.BLANK || before.kinds[n] == null ||
				before.kinds[n] == Kind.BLANK ||
				before.kinds[n] == Kind.CODE) {
			return null;
		} else if (before.units[n] < n) {
			return new Edit(end[n - 1], end[n], " ", end[n - 1] + 1);
		}
		if (n < last && before.units[n + 1] == n &&
				before.kinds[n + 1] != Kind.BLANK) {
			return new Edit(words[n], words[n + 1], "", words[n]);
		} else if (takes(n)) {
			return null;
		}
		// An empty paragraph stands apart from what is above and below.
		String bare = bare(prefix(n));
		String above = n > first && kinds[n - 1] != Kind.BLANK
				? bare + "\n" : "";
		String below = n < last && kinds[n + 1] != Kind.BLANK
				? "\n" + bare : "";
		return new Edit(start[n], end[n], above +
				s.substring(start[n], end[n]) + below,
				words[n] + above.length());
	}

	/** What keeps a comment apart from the code after any key, or null. */
	public Edit guard(int at) {
		int n = lineOf(at);
		String line = line(n);
		int closes = block ? line.indexOf("*/") : -1;
		if (closes > -1) {
			int slash = words[n] + closes + 1;
			return new Edit(slash, slash, " ", at < slash ? at : at + 1);
		}
		// It would take in the code below.
		return !block && n == count - 1 && line.endsWith("\\")
				? new Edit(end[n], end[n], " ", at) : null;
	}

	/**
	 * What typing at at still needs once a word is whole, else null: a line
	 * wider than any other, and than WIDTH, is broken before a word of it.
	 */
	public Edit tidy(int at) {
		int n = lineOf(at);
		if (n < first || n > last || at < words[n] || at > end[n]) {
			return null;
		}
		String line = line(n);
		int inLine = at - words[n];
		if (isEmpty() && !block) {
			// The blank behind the slashes is there already.
			return line.length() == 1 && count == 1
					? new Edit(words[n], end[n], "", words[n]) : null;
		}
		if (n > first && kinds[n - 1] == Kind.TAG && kinds[n] == Kind.TAG &&
				units[n] < n && line.trim().length() == 1 &&
				!line.startsWith("@") && !line.startsWith("\\")) {
			// Not a word of that parameter: it was begun anew.
			String empty = bare(prefix(n)) + "\n";
			return new Edit(start[n], start[n], empty, at + empty.length());
		}
		if (kinds[n] == Kind.CODE || kinds[n] == Kind.HEADING ||
				kinds[n] == Kind.BLANK) {
			return null;
		}
		int width = WIDTH;
		for (int k = first; k <= last; ++k) {
			width = k == n ? width : Math.max(width, line(k).length());
		}
		int trimmed = line.length();
		while (trimmed > 0 && line.charAt(trimmed - 1) <= ' ') {
			--trimmed;
		}
		if (trimmed <= width) {
			return null;
		}
		int least = 0;
		String further = "";
		Matcher m = ITEM.matcher(line);
		if (units[n] == n && kinds[n] == Kind.ITEM && m.matches()) {
			least = m.end(1);
			further = m.group(1).replaceAll("[^\\t]", " ");
		} else if (kinds[n] == Kind.ITEM) {
			least = skip(words[n], end[n]) - words[n];
			further = line.substring(0, least);
		} else if (kinds[n] == Kind.TAG && units[n] == n) {
			Matcher tag = DocComment.TAG.matcher(line);
			least = tag.find() ? tag.end() + 1 : 0;
		} else if (kinds[n] == Kind.QUOTE) {
			least = 2;
			further = "> ";
		}
		int gap = -1;
		for (int i = least + 1; i < trimmed; ++i) {
			if (line.charAt(i) != ' ' || line.charAt(i - 1) == ' ') {
				continue;
			} else if (i > width && gap > -1) {
				break;
			}
			int next = i;
			while (next < trimmed && line.charAt(next) == ' ') {
				++next;
			}
			int to = line.indexOf(' ', next);
			if (DocWriter.isWord(line.substring(next,
					to < 0 ? line.length() : to))) {
				gap = i;
			}
		}
		if (gap < 0) {
			return null;
		}
		int next = gap;
		while (line.charAt(next) == ' ') {
			++next;
		}
		String text = "\n" + prefix(n) + further;
		int shift = text.length() - (next - gap);
		return new Edit(words[n] + gap, words[n] + next, text,
				inLine <= gap ? at : inLine < next
						? words[n] + gap + text.length() : at + shift);
	}
}
