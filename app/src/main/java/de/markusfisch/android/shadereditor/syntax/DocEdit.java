package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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

	/** A comment that is longer does not stand set. */
	public static final int LONGEST = DocComment.LONGEST;
	// The shortest line that is broken.
	static final int WIDTH = 40;
	private static final Pattern ITEM = Pattern.compile(
			"^([ \\t]*(?:[-*+]|(\\d{1,9})([.)]))(?:[ \\t]+|$))(.*)$");

	private static final Pattern MARKS = Pattern.compile("^[ \\t]*//[/!] ?");
	private static final Pattern QUOTE = Pattern.compile("^ {0,3}> ?");
	private static final Pattern TABLE_RULE = Pattern.compile(
			"^[ \\t]*\\|[ \\t|:-]*-[ \\t|:-]*$");
	// A tag that was just named.
	private static final Pattern NEW_TAG = Pattern.compile(
			"^[@\\\\](?:brief|returns?|param) *$");

	private enum Kind {
		BLANK, PARAGRAPH, ITEM, TAG, QUOTE, HEADING, CODE;

		// Whether its text goes on in the lines below.
		private boolean goesOn() {
			return this == PARAGRAPH || this == ITEM || this == TAG;
		}
	}

	// Of a line that is broken: where its first word can end, and what the
	// line behind the break begins with.
	private record Lead(int least, String further) {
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

	/** Whether the mark of a doc comment is in text. */
	public static boolean begins(String text) {
		return text.contains("///") || text.contains("//!") ||
				text.contains("/**") || text.contains("/*!");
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
		for (int n = first; n <= last; ++n) {
			String line = line(n);
			units[n] = n;
			if (fence != null) {
				kinds[n] = Kind.CODE;
				fence = MarkdownRender.closes(line, fence) ? null : fence;
			} else {
				fence = MarkdownRender.fence(line);
				kinds[n] = kindOf(line);
				if (kinds[n] == Kind.PARAGRAPH && n > first &&
						kinds[n - 1].goesOn()) {
					kinds[n] = kinds[n - 1];
					units[n] = units[n - 1];
				}
			}
			fenced[n] = fence != null;
		}
	}

	// Whether line n is between the lines that open and close a fence.
	private boolean isInFence(int n) {
		return n > first && fenced[n] && fenced[n - 1];
	}

	private boolean isRow(int n) {
		return n >= first && n <= last && kinds[n] == Kind.CODE &&
				!fenced[n] && (n == first || !fenced[n - 1]) &&
				line(n).trim().startsWith("|");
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
		return from == to ? from == first || to == last
				: (n > from || from == first) && (n < to || to == last);
	}

	/**
	 * Whether at is behind the last words of a block and before the end of
	 * its mark, to which the blank and the stars there belong.
	 */
	public boolean isAtMark(int at) {
		int n = lineOf(at);
		return block && n == last && at > end[n] && at <= s.lastIndexOf("*/");
	}

	// Whether at is between the halves of one character.
	private boolean isInside(int at) {
		return at > 0 && at < s.length() &&
				Character.isLowSurrogate(s.charAt(at)) &&
				Character.isHighSurrogate(s.charAt(at - 1));
	}

	/** at, or the next place of a caret on or back; -1 for none. */
	public int stop(int at, boolean forward) {
		at += !isInside(at) ? 0 : forward ? 1 : -1;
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
		int n = lineOf(at);
		if (takes(n)) {
			return Math.max(words[n], Math.min(isInside(at) ? at - 1 : at,
					end[n]));
		}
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

	/** Whether the line of at goes on the paragraph or quote above it. */
	public boolean goesOn(int at) {
		int n = lineOf(at);
		return units[n] < n || n > first && kinds[n] == Kind.QUOTE &&
				kinds[n - 1] == Kind.QUOTE;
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
		// Without stars as the nearest words are.
		int near = n;
		while (near > 0 && isBlank(near)) {
			--near;
		}
		for (int k = n + 1; near == 0 && k <= last; ++k) {
			near = isBlank(k) ? 0 : k;
		}
		return near > 0 ? s.substring(start[near], words[near])
				: s.substring(0, skip(0, s.length())) + " * ";
	}

	// What gives the mark that ends a block, if it is in line n, a line for
	// itself: beside no words it stands for none.
	private String apart(int n) {
		return block && n == count - 1
				? "\n" + s.substring(0, skip(0, s.length())) : "";
	}

	// prefix before words, of which a star would be the mark of the line in a
	// block without any: it gets one.
	private String before(String prefix, String words) {
		return block && !prefix.contains("*") && words.startsWith("*") &&
				(words.length() == 1 || words.charAt(1) <= ' ')
				? prefix + "* " : prefix;
	}

	// Whether words put at at would run into the mark of its line.
	private boolean joins(int at) {
		return at == words[lineOf(at)] && at > 0 && s.charAt(at - 1) > ' ';
	}

	// Where the words of line n start, or the blank before them, which does
	// not stay at the end of a line without any.
	private int beforeBlank(int n) {
		return words[n] - (words[n] > start[n] &&
				s.charAt(words[n] - 1) <= ' ' ? 1 : 0);
	}

	private static String bare(String prefix) {
		return prefix.substring(0, prefix.length() - (prefix.endsWith(" ") ||
				prefix.endsWith("\t") ? 1 : 0));
	}

	/**
	 * Text from elsewhere as text of the comment at at: each line with the
	 * marks of one, a long one broken, and nothing in it that would end the
	 * comment or take in the code below. What is too long to stand set is
	 * not broken.
	 */
	public String inserted(String text, int at) {
		int n = lineOf(at);
		String prefix = prefix(n);
		if (text.indexOf('\n') > -1 && is(text.trim())) {
			text = new DocEdit(text.trim()).unmarked();
		}
		// Whether the lines are code, and what ends it.
		boolean code = n > first && fenced[n - 1]
				? fenced[n] || at == words[n] : fenced[n] && at > words[n];
		String[] all = (code ? withoutFences(text, n, at) : text)
				.split("\n", -1);
		int width = widest();
		// Whether n has the ticks of a fence, which keep their line.
		boolean edge = !code && all.length > 1 &&
				fenced[n] != (n > first && fenced[n - 1]);
		String fence = null;
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < all.length; ++i) {
			String line = MARKS.matcher(all[i]).replaceFirst("");
			line = block ? line.replace("*/", "* /")
					: withoutBackslashes(line);
			String ticks = code || all.length == 1 ? null : fence != null
					? MarkdownRender.closes(line, fence) ? fence : null
					: MarkdownRender.fence(line);
			if (i == 0 && (ticks != null || edge && !line.isEmpty()) &&
					at > words[n]) {
				// A fence has a line of its own.
				sb.append('\n').append(prefix);
			} else if (i == 0 && !line.isEmpty() && joins(at)) {
				sb.append(' ');
			} else if (i == 0 && n > 0 && at == words[n] && all.length > 1) {
				sb.append(before(prefix, line).substring(prefix.length()));
			} else if (i > 0) {
				sb.append('\n').append(line.isEmpty() && i < all.length - 1
						? bare(prefix) : before(prefix, line));
			}
			boolean prose = !code && fence == null && ticks == null &&
					all.length > 1 && text.length() <= DocComment.LONGEST;
			if (ticks != null) {
				fence = fence == null ? ticks : null;
			}
			// Behind the words that are there.
			int column = i > 0 ? 0 : at - words[n];
			if (prose) {
				broken(line(n).substring(0, Math.max(0, column)) + line,
						Math.max(0, column), width, prefix, sb);
			} else {
				sb.append(line);
			}
			if (i == all.length - 1 && at < end[n] && (ticks != null ||
					edge && at == words[n] && !line.isEmpty())) {
				sb.append('\n').append(prefix);
			}
		}
		return sb.toString();
	}

	private String unmarked() {
		StringBuilder sb = new StringBuilder();
		for (int n = first; n <= last; ++n) {
			sb.append(n > first ? "\n" : "").append(line(n));
		}
		return sb.toString();
	}

	// text without the lines that open and close a fence in it, where they
	// would close the one around at, in line n, or run into its ticks.
	private String withoutFences(String text, int n, int at) {
		int opens = n;
		while (opens > first && fenced[opens - 1]) {
			--opens;
		}
		String around = MarkdownRender.fence(line(opens));
		String fence = null;
		boolean closes = false;
		StringBuilder sb = new StringBuilder();
		String[] all = text.split("\n", -1);
		for (int i = 0; i < all.length && all.length > 1; ++i) {
			String line = MARKS.matcher(all[i]).replaceFirst("");
			String ticks = fence != null
					? MarkdownRender.closes(line, fence) ? fence : null
					: MarkdownRender.fence(line);
			boolean ends = MarkdownRender.closes(line, around);
			closes |= ends || i == 0 && ticks != null && opens == n;
			if (ticks == null && ends || i == all.length - 1 &&
					line.isEmpty()) {
				continue;
			} else if (ticks == null) {
				sb.append(i > 0 && sb.length() == 0 && at > words[n]
						? "\n" : "").append(all[i]).append('\n');
			} else {
				fence = fence == null ? ticks : null;
			}
		}
		if (!closes) {
			// What ends the fence around keeps its line.
			return all.length > 1 && !fenced[n] && !text.endsWith("\n")
					? text + "\n" : text;
		}
		// Words behind at begin a line of their own.
		int length = sb.length() - (at < end[n] ? 0 : 1);
		return sb.substring(0, Math.max(0, length));
	}

	private static String withoutBackslashes(String line) {
		int to = line.length();
		while (to > 0 && (line.charAt(to - 1) == '\\' ||
				line.charAt(to - 1) <= ' ')) {
			--to;
		}
		return line.indexOf('\\', to) > -1 ? line.substring(0, to) : line;
	}

	// Appends line from from on to sb, broken where it is wider than width.
	private static void broken(String line, int from, int width,
			String prefix, StringBuilder sb) {
		Kind kind = kindOf(line);
		while (kind != Kind.CODE && kind != Kind.HEADING) {
			Lead lead = lead(line, kind, true);
			int gap = gap(line, Math.max(from, lead.least), width);
			if (gap < 0) {
				break;
			}
			sb.append(line, from, gap).append('\n').append(prefix);
			line = lead.further + line.substring(gap).trim();
			from = 0;
			// What follows an item or a tag is only text.
			kind = kind == Kind.QUOTE ? kind : Kind.PARAGRAPH;
		}
		sb.append(line, from, line.length());
	}

	/**
	 * What it says as Markdown without the marks of the comment, a paragraph
	 * one line wherever the comment breaks it, and of each character where it
	 * is in the comment; the last is where the text ends.
	 */
	public record Prose(String text, int[] at) {
		/** Where at of the comment is in text. */
		public int of(int at) {
			int i = 0;
			while (i < text.length() && this.at[i] < at) {
				++i;
			}
			return i;
		}
	}

	public Prose prose() {
		return prose(0, s.length());
	}

	private Prose prose(int from, int to) {
		StringBuilder sb = new StringBuilder();
		int[] at = new int[s.length() + 1];
		int begin = Math.max(first, lineOf(from));
		int until = Math.max(from, words[begin]);
		for (int n = begin; n <= last && start[n] <= to; ++n) {
			int a = Math.max(from, words[n]);
			int b = Math.max(a, Math.min(to, end[n]));
			boolean quote = n > begin && kinds[n] == Kind.QUOTE &&
					kinds[n - 1] == Kind.QUOTE;
			String between = "";
			if (n > begin && (quote || units[n] < n)) {
				if (quote) {
					Matcher mark = QUOTE.matcher(s.substring(a, b));
					a += mark.find() ? mark.end() : 0;
				}
				a = Math.min(b, a + skip(s.substring(a, b)));
				between = a == b || sb.length() == 0 ||
						sb.charAt(sb.length() - 1) <= ' ' ? "" : " ";
			} else if (n > begin) {
				between = "\n";
			}
			if (!between.isEmpty()) {
				at[sb.length()] = until;
				sb.append(between);
			}
			for (int i = a; i < b; ++i) {
				at[sb.length()] = i;
				sb.append(s.charAt(i));
			}
			until = b;
		}
		at[sb.length()] = until;
		return new Prose(sb.toString(), Arrays.copyOf(at, sb.length() + 1));
	}

	/** What is from from to to as prose() has it. */
	public String copied(int from, int to) {
		return prose(from, to).text();
	}

	/**
	 * Whether from to to is of words that can be marked: no code, and of a
	 * tag, such as a parameter, only what stands behind its name.
	 */
	public boolean isWords(int from, int to) {
		int begin = lineOf(from);
		for (int n = begin; n <= lineOf(to); ++n) {
			if (n < first || n > last || kinds[n] == Kind.CODE &&
					(from != to || !isEmptyBold(n, from)) ||
					kinds[n] == Kind.TAG && units[n] == n && (n > begin ||
							from < words[n] + lead(n).least)) {
				return false;
			}
		}
		return true;
	}

	// Whether at is in marks without words, which alone in a line read as a
	// rule until there is one.
	private boolean isEmptyBold(int n, int at) {
		return !fenced[n] && at == words[n] + 2 &&
				line(n).trim().equals("****");
	}

	/** Whether the line of at can be made a heading. */
	boolean takesHeading(int at) {
		Kind kind = kinds[lineOf(at)];
		return kind != Kind.TAG && kind != Kind.QUOTE;
	}

	/** Whether the lines from from to to can be made items. */
	boolean takesItems(int from, int to) {
		for (int n = lineOf(from); n <= lineOf(to); ++n) {
			if (!takesHeading(start[n]) || kinds[n] == Kind.HEADING) {
				return false;
			}
		}
		return true;
	}

	/** Whether it can stand set and takes in nothing of the code. */
	public boolean isWhole() {
		return s.length() <= DocComment.LONGEST && is(s) &&
				!s.endsWith("\\");
	}

	/** The blank an empty line lacks before a mark is put at at, or null. */
	Edit room(int at) {
		return joins(at) && isBlank(lineOf(at))
				? new Edit(at, at, " ", at + 1) : null;
	}

	/** Whether what is from from to to is all of items. */
	boolean isItems(int from, int to) {
		for (int n = units[lineOf(from)]; n <= lineOf(to); ++n) {
			if (kinds[n] != Kind.ITEM && !isBlank(n)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Empty lines, the last first, between what is from from to to and
	 * beside it: without its marks it would run together.
	 */
	List<Edit> parted(int from, int to) {
		List<Edit> edits = new ArrayList<>();
		int below = lineOf(to) + 1;
		while (below <= last && units[below] < below) {
			++below;
		}
		for (int n = Math.min(below, last);
				n > first && n >= units[lineOf(from)]; --n) {
			if (units[n] == n && kinds[n] != Kind.TAG && !isBlank(n) &&
					!isBlank(n - 1)) {
				edits.add(new Edit(end[n - 1], end[n - 1],
						"\n" + (prefix(n).trim().isEmpty() ? ""
								: bare(prefix(n))), end[n - 1]));
			} else if (kinds[n] == Kind.ITEM && units[n] == n - 1 &&
					countWords(line(n - 1), lead(n - 1).least) == 0) {
				// The mark stands alone, its text begins below.
				edits.add(joint(n));
			}
		}
		return edits;
	}

	/** The paragraph of at in one line, as a heading is; the last first. */
	List<Edit> inOneLine(int at) {
		List<Edit> edits = new ArrayList<>();
		int unit = units[lineOf(at)];
		int n = lineOf(at);
		while (n < last && units[n + 1] == unit) {
			++n;
		}
		for (; n > unit; --n) {
			edits.add(joint(n));
		}
		return edits;
	}

	/**
	 * The name behind a "@param", from start to end, which is empty while it
	 * is still to be typed; at is where the tag starts.
	 */
	public record Param(int at, int start, int end, String name) {
	}

	List<Param> params() {
		List<Param> params = new ArrayList<>();
		for (int n = first; n <= last; ++n) {
			String line = line(n);
			Matcher m = DocComment.TAG.matcher(line);
			if (!isParam(n) || !m.find()) {
				continue;
			}
			int start = m.start(2) < 0 ? m.end() : m.start(2);
			params.add(new Param(words[n] + m.start(), words[n] + start,
					words[n] + m.end(), line.substring(start, m.end())));
		}
		return params;
	}

	private boolean isTag(int n) {
		return kinds[n] == Kind.TAG && units[n] == n;
	}

	private boolean isParam(int n) {
		return isTag(n) && line(n).trim().startsWith("param", 1);
	}

	boolean hasReturn() {
		for (int n = first; n <= last; ++n) {
			if (isTag(n) && line(n).trim().startsWith("return", 1)) {
				return true;
			}
		}
		return false;
	}

	// The words of the line of at up to there, if they are all it has.
	String lineBefore(int at) {
		int n = lineOf(at);
		return n < first || n > last || at < words[n] || at > end[n] ||
				kinds[n] == Kind.CODE ||
				!s.substring(at, end[n]).trim().isEmpty() ? ""
				: s.substring(words[n], at);
	}

	// name in place of that of param, the caret where its words start.
	Edit renamed(Param param, String name) {
		int behind = skip(param.end, end[lineOf(param.at)]);
		String put = (s.charAt(param.start - 1) > ' ' ? " " : "") + name +
				(param.name.isEmpty() || behind == param.end ? " "
						: s.substring(param.end, behind));
		return new Edit(param.start, behind, put, param.start + put.length());
	}

	/**
	 * Puts tag, with the blank behind it, below the tags there are, a
	 * parameter above what is returned; without any in the empty paragraph
	 * of at if it is the last, or else behind all words.
	 */
	Edit tagged(String tag, int at) {
		boolean param = tag.startsWith("param", 1);
		int above = -1;
		int below = -1;
		for (int n = first; n <= last; ++n) {
			if (kinds[n] != Kind.TAG) {
				continue;
			} else if (!param || line(units[n]).trim()
					.startsWith("param", 1)) {
				above = n;
			} else if (below < 0 && line(n).trim().startsWith("return", 1)) {
				below = n;
			}
		}
		if (above < 0 && below > -1) {
			return new Edit(words[below], words[below],
					tag + "\n" + prefix(below), words[below] + tag.length());
		}
		int n = lineOf(at);
		if (above < 0 && n == last && isBlank(n)) {
			String put = (joins(words[n]) ? " " : "") + tag;
			return new Edit(words[n], end[n], put, words[n] + put.length());
		}
		int behind = above;
		int to = above;
		String between = "\n";
		if (above < 0) {
			behind = to = last;
			while (behind > first && isBlank(behind)) {
				--behind;
			}
			between += bare(prefix(behind)) + "\n";
		}
		between += prefix(behind) + tag;
		return new Edit(end[behind], end[to], between + apart(to),
				end[behind] + between.length());
	}

	// Line n behind the one above it.
	private Edit joint(int n) {
		int from = words[n - 1] + trimmed(line(n - 1));
		from -= s.charAt(from - 1) == '\\' ? 1 : 0;
		return new Edit(from, words[n] + skip(line(n)), " ", from + 1);
	}

	private static int skip(String line) {
		int i = 0;
		while (i < line.length() && line.charAt(i) <= ' ') {
			++i;
		}
		return i;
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
			if (above == first) {
				return removal();
			}
			int until = end[above - 1];
			// A backslash would take in the code.
			return new Edit(until, end[n], !block && s.charAt(until - 1) ==
					'\\' ? " " : "", -1);
		}
		if (isRow(n) && (isRow(n - 1) || isRow(n + 1))) {
			Edit row = enterInTable(n, at, from, to, prefix);
			if (row != null) {
				return row;
			}
		}
		prefix = before(prefix, s.substring(to, Math.max(to, end[n])));
		String between = "\n" + bare + "\n" + prefix;
		if (fenced[n]) {
			from = at;
			to = block && n == count - 1 && to == end[n] ? to : at;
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
						? "\n" + bare : apart(n);
				int cut = empty.isEmpty() ? words[n] : beforeBlank(n);
				return new Edit(cut, end[n], empty + below,
						cut + empty.length());
			}
			String marker = m.group(1);
			if (m.group(2) != null) {
				marker = marker.replace(m.group(2), String.valueOf(
						Long.parseLong(m.group(2)) + 1));
			}
			if (n == unit && at <= text) {
				// An empty item before this one.
				String empty = m.group(1) + "\n" +
						before(prefix, m.group(1));
				return new Edit(words[n], words[n], empty, words[n] +
						m.group(1).length());
			}
			between = "\n" + before(prefix, marker) + marker;
		} else if (kinds[n] == Kind.QUOTE && to < end[n]) {
			// What goes down is still one.
			Matcher m = QUOTE.matcher(line(n));
			String mark = m.find() ? m.group() : "";
			if (at < words[n] + mark.length()) {
				from = to = words[n];
			} else {
				between += mark;
			}
		}
		if (from == words[n] && !fenced[n]) {
			if (units[n] == n) {
				// An empty paragraph above.
				String empty = "\n" + bare + "\n" + prefix;
				if (block && n == 0 || n > first &&
						kinds[n - 1] != Kind.BLANK) {
					// Apart from what opens a block or stands above.
					int cut = beforeBlank(n);
					return new Edit(cut, words[n], "\n" + prefix + empty,
							cut + 1 + prefix.length());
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
				kinds[n + 1] != Kind.BLANK) {
			// What follows at once is parted from it too.
			between += "\n" + bare;
		} else if (to == end[n]) {
			between += apart(n);
		}
		return new Edit(from, to, between, caret);
	}

	// A row stays one, and what comes in is one: null for a paragraph before
	// the first or behind the last.
	private Edit enterInTable(int n, int at, int from, int to,
			String prefix) {
		boolean rule = isRule(n);
		if (to == end[n]) {
			// Nothing comes between the names of the columns and their rule.
			int above = isRule(n + 1) ? n + 1 : n;
			String row = "\n" + prefix + "| ";
			return above == n && !isRow(n + 1) && !rule ? null
					: new Edit(end[above], end[above], row,
							end[above] + row.length());
		} else if (from == words[n]) {
			return !isRow(n - 1) ? null : rule ? new Edit(at, at, "", at)
					: new Edit(from, from, "| \n" + prefix, from + 2);
		}
		String row = "\n" + prefix + "| ";
		return rule || isRule(n + 1) ? new Edit(at, at, "", at)
				: new Edit(from, to, row, from + row.length());
	}

	private boolean isRule(int n) {
		return isRow(n) && TABLE_RULE.matcher(line(n)).matches();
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
			if (kinds[n] == Kind.BLANK) {
				// The empty paragraph goes, and nothing is joined.
				int below = lineOf(next);
				int above = n;
				while (above >= first && kinds[above] == Kind.BLANK) {
					--above;
				}
				return above >= first && kinds[above] == Kind.TAG &&
						kinds[below] == Kind.TAG
						? new Edit(start[above + 1], start[below], "",
								start[above + 1] + next - start[below])
						: withoutLines(n, next);
			}
			Edit edit = erase(next - 1, next, true);
			return edit == null || edit.isNone()
					? new Edit(from, from, "", from) : edit;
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
					? withoutLines(n, words[stopLine(n)])
					: new Edit(to, to, "", to);
		}
		int above = n - 1;
		while (above >= first && kinds[above] == Kind.BLANK) {
			--above;
		}
		if (above < first) {
			return withoutLines(first, words[n]);
		} else if (kinds[n] == Kind.BLANK) {
			// Between two tags no line parts them.
			int until = isBetweenTags(above, n) ? n + 1 : n;
			return new Edit(end[above], end[until], "", end[above]);
		}
		if (above < n - 3 || above == n - 3 && takes(n - 2)) {
			// The empty paragraph above goes, not what parts the two others.
			int cut = start[above < n - 4 ? n - 1 : kinds[above] == Kind.TAG &&
					kinds[n] == Kind.TAG ? above + 1 : above + 2];
			return new Edit(cut, start[n], "", words[n] - start[n] + cut);
		}
		if (kinds[above] == Kind.CODE || kinds[n] == Kind.CODE) {
			return joinedCode(above, n);
		}
		boolean joins = kinds[above].goesOn();
		if (above < n - 1 && joins && kinds[n] == Kind.PARAGRAPH) {
			return new Edit(end[above], end[n - 1], "",
					words[n] - end[n - 1] + end[above]);
		}
		// Behind a blank that is typed there is none more to keep.
		String blank = above < n - 1 || !joins ? " " : "";
		return new Edit(end[above], words[n], blank,
				end[above] + blank.length());
	}

	// What starts at to comes up to line n, which is empty.
	private Edit withoutLines(int n, int to) {
		String blank = joins(words[n]) ? " " : "";
		return new Edit(words[n], to, blank, words[n] + blank.length());
	}

	// Code is joined with code: what opens and closes it, and a row of a table,
	// have their lines for themselves. There only the caret goes up.
	private Edit joinedCode(int above, int n) {
		if (isInFence(n) && (isInFence(above) || isBlank(n))) {
			String blank = !isBlank(n) && joins(end[above]) ? " " : "";
			return new Edit(end[above], isInFence(above) ? words[n] : end[n],
					blank, end[above] + blank.length());
		} else if (isInFence(above) && isBlank(above)) {
			return new Edit(start[above], start[n], "",
					words[n] - start[n] + start[above]);
		}
		return new Edit(end[above], end[above], "", end[above]);
	}

	// Whether above is one tag and the next but one line below n another.
	private boolean isBetweenTags(int above, int n) {
		return kinds[above] == Kind.TAG && n + 2 <= last &&
				kinds[n + 1] == Kind.BLANK && kinds[n + 2] == Kind.TAG;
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
		} else if (block && n > last && at <= end[n] &&
				before.count == count && before.last == n) {
			return new Edit(at, at, apart(n), at);
		}
		if (isAtMark(at)) {
			// What an edit left before the caret there is of the words.
			return new Edit(at, at, " ", at);
		}
		int mark = skip(start[n], end[n]) + 1;
		if (block && n > 0 && before.count == count && before.hasStar(n) &&
				!hasStar(n) && s.startsWith("**", mark - 1)) {
			// A star typed first is not one more in the mark.
			return new Edit(mark, mark, " ", at < mark ? at : at + 1);
		} else if (block && n > 0 && hasStar(n) && (at < mark ||
				s.length() < before.s.length()) &&
				!before.isMark(before.placeOf(mark - 1, this))) {
			// Nor is one that leads the line now, as what was beside it went.
			return new Edit(mark - 1, mark - 1, "* ", at + 2);
		}
		if (before.count == count && end[n] > before.words[n] &&
				before.joins(before.words[n]) &&
				(before.words[n] == before.end[n]
						? s.charAt(before.words[n]) > ' '
						: "/!*<".indexOf(s.charAt(before.words[n])) > -1)) {
			// No word runs into the mark of its line.
			return new Edit(before.words[n], before.words[n], " ", at + 1);
		}
		if (before.count != count || n < first || n > last ||
				kinds[n] != Kind.BLANK || before.kinds[n] == null ||
				before.kinds[n] == Kind.BLANK) {
			return null;
		} else if (before.units[n] < n) {
			// Right before the mark that ends a block, that needs one too.
			return new Edit(end[n - 1], end[n], block && n == last &&
					s.startsWith("*", end[n]) ? "  " : " ", end[n - 1] + 1);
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

	// Where at of now, which one edit made of this, was in this.
	private int placeOf(int at, DocEdit now) {
		int same = 0;
		while (same < at && same < s.length() &&
				s.charAt(same) == now.s.charAt(same)) {
			++same;
		}
		return same == at && at < s.length() &&
				s.charAt(at) == now.s.charAt(at) ? at
				: at + s.length() - now.s.length();
	}

	// Whether the star at at is the mark of its line.
	private boolean isMark(int at) {
		if (at < 0 || at >= s.length()) {
			return false;
		}
		int n = lineOf(at);
		return n > 0 && at < words[n] && s.charAt(at) == '*';
	}

	/** What keeps a comment apart from the code after any key, or null. */
	public Edit guard(int at) {
		if (block) {
			int slash = s.indexOf("*/", s.indexOf("/*") + 2) + 1;
			return slash > 0 && slash < s.lastIndexOf("*/") + 1
					? new Edit(slash, slash, " ", at < slash ? at : at + 1)
					: null;
		}
		// It would take in the code below.
		int n = count - 1;
		return end[n] > words[n] && s.charAt(end[n] - 1) == '\\'
				? new Edit(end[n], end[n], " ", at) : null;
	}

	/**
	 * What typing at at in was, or null, still needs once a word is whole,
	 * else null. A line wider than any other, and than wide, hands what is
	 * too much on to the next line of its paragraph, that one to the next,
	 * until one has room; the last begins a new one, with two words at least.
	 * For one word alone see fill. wide is what widest said before anything
	 * was typed.
	 */
	public Edit tidy(int at, int wide, DocEdit was) {
		int n = lineOf(at);
		if (n < first || n > last || at < words[n] || at > end[n]) {
			return null;
		}
		String line = line(n);
		if (isEmpty() && !block) {
			// The blank behind the slashes is there already.
			return line.length() == 1 && count == 1
					? new Edit(words[n], end[n], "", words[n]) : null;
		}
		if (kinds[n] == Kind.TAG && NEW_TAG.matcher(line).matches()) {
			// It stands right below the one above and above the one below.
			if (n - 2 >= first && kinds[n - 1] == Kind.BLANK &&
					kinds[n - 2] == Kind.TAG) {
				return new Edit(start[n - 1], start[n], "",
						at - start[n] + start[n - 1]);
			} else if (isBetweenTags(n, n)) {
				return new Edit(end[n], end[n + 1], "", at);
			}
		}
		if (kinds[n] == Kind.CODE || kinds[n] == Kind.HEADING ||
				kinds[n] == Kind.BLANK) {
			return null;
		}
		// Lines that came whole stay as they came.
		Edit edit = was != null && was.count == count ? fill(at, wide, was)
				: null;
		return edit != null ? edit
				: filled(n, false, at, Math.max(wide, width(n)));
	}

	/**
	 * What an edit at at of was still needs once a word is whole, else null:
	 * a line it left with one word takes in those of the next, or goes on the
	 * one above if it is the last. wide is as for tidy.
	 */
	public Edit fill(int at, int wide, DocEdit was) {
		int n = lineOf(at);
		if (n < first || n > last || at < words[n] || at > end[n] ||
				NEW_TAG.matcher(line(n)).matches() || !isOneWord(n) ||
				was.hadOneWord(n, this)) {
			return null;
		}
		int width = Math.max(wide, width(n));
		return flows(n) ? filled(n, true, at, width)
				: n > first && flows(n - 1)
				? filled(n - 1, true, at, width) : null;
	}

	private boolean isOneWord(int n) {
		return kinds[n] != null && kinds[n] != Kind.CODE &&
				kinds[n] != Kind.HEADING &&
				countWords(line(n), lead(n).least) == 1;
	}

	// Whether line n of now was one word already, or is one that was there,
	// above or below what was edited.
	private boolean hadOneWord(int n, DocEdit now) {
		String line = now.line(n).trim();
		int below = n + count - now.count;
		return n < count && line(n).trim().equals(line) ||
				below > -1 && below < count &&
						line(below).trim().equals(line) ||
				below == n && isOneWord(n);
	}

	private static int countWords(String line, int from) {
		String words = line.substring(Math.min(from, line.length())).trim();
		return words.isEmpty() ? 0 : words.split("\\s+").length;
	}

	private Lead lead(int n) {
		return lead(line(n), kinds[n], units[n] == n);
	}

	// Whether the text of line n goes on in the next line.
	private boolean flows(int n) {
		// A backslash is no text only at the end of its line.
		return n < last && !line(n).trim().endsWith("\\") &&
				(kinds[n].goesOn() && units[n + 1] == units[n] ||
				kinds[n] == Kind.QUOTE && kinds[n + 1] == Kind.QUOTE &&
						isQuoted(n) && isQuoted(n + 1));
	}

	// Whether there is only text behind the mark of a quote.
	private boolean isQuoted(int n) {
		return kindOf(line(n).substring(lead(n).least)) == Kind.PARAGRAPH;
	}

	// The lines from n on with no more in each than width has room for; with
	// joins the words of the one below come up to n first. Null for no change.
	private Edit filled(int n, boolean joins, int at, int width) {
		StringBuilder sb = new StringBuilder();
		String line = line(n);
		Lead lead = lead(n);
		int own = lineOf(at);
		int column = own == n ? at - words[n] : -1;
		int caret = at;
		int k = n;
		if (joins) {
			String below = line(++k).substring(lead(k).least);
			String above = joined(line, column, below);
			if (own == k) {
				column = above.length() - below.length() +
						Math.max(0, at - words[k] - lead(k).least);
			}
			line = above;
		}
		for (int gap; (gap = gap(line, lead.least, width)) > -1; ) {
			boolean flows = flows(k);
			gap = flows ? gap : withTwoWords(line, lead, gap, width);
			int next = gap;
			while (line.charAt(next) == ' ') {
				++next;
			}
			if (column > -1 && column <= gap) {
				caret = words[n] + sb.length() + column;
				column = -1;
			}
			String rest = line.substring(next);
			column = column < 0 ? -1 : Math.max(0, column - next);
			sb.append(line, 0, gap);
			String further = lead.further;
			if (flows) {
				String mark = s.substring(end[k], words[k + 1]);
				sb.append(mark).append(mark.endsWith(" ") ||
						mark.endsWith("\t") ? "" : " ");
				lead = lead(++k);
				further = line(k).substring(0, lead.least);
				rest = joined(rest, column, line(k).substring(lead.least));
			} else {
				sb.append("\n").append(prefix(n));
				lead = new Lead(further.length(), further);
			}
			line = further + rest;
			column += column < 0 ? 0 : further.length();
		}
		caret = column < 0 ? caret : words[n] + sb.length() + column;
		sb.append(line);
		return changed(words[n], end[k], sb.toString(), caret);
	}

	// Two lines as one. A caret behind a blank at the end of the first stays
	// behind it, and the next word typed there is still one by itself.
	private static String joined(String line, int column, String below) {
		boolean apart = !line.isEmpty() && line.charAt(line.length() - 1) <= ' ' &&
				column != line.length();
		return line + (apart || below.isEmpty() ? "" : " ") + below;
	}

	// gap, or the one before it where only one word would be behind.
	private static int withTwoWords(String line, Lead lead, int gap,
			int width) {
		int before = countWords(line, gap) > 1 ? -1
				: gap(line, lead.least, gap - 1);
		return before > -1 && before < gap &&
				countWords(line.substring(0, before), lead.least) > 1 &&
				lead.further.length() + line.substring(before).trim()
						.length() <= width ? before : gap;
	}

	// Only what differs of text in the place of what is from from to to.
	private Edit changed(int from, int to, String text, int caret) {
		int length = text.length();
		int head = 0;
		while (head < length && from + head < to &&
				s.charAt(from + head) == text.charAt(head)) {
			++head;
		}
		int tail = 0;
		while (tail < length - head && to - tail > from + head &&
				s.charAt(to - tail - 1) == text.charAt(length - tail - 1)) {
			++tail;
		}
		return head + tail == length && from + head == to - tail ? null
				: new Edit(from + head, to - tail,
						text.substring(head, length - tail), caret);
	}

	/** How wide a line may be: as the widest one is, and at least WIDTH. */
	public int widest() {
		return width(-1);
	}

	// The same, as the widest but n is.
	private int width(int n) {
		int width = WIDTH;
		for (int k = first; k <= last; ++k) {
			// A heading is one line, however long.
			width = k == n || kinds[k] == Kind.HEADING ? width
					: Math.max(width, trimmed(line(k)));
		}
		return width;
	}

	// The kind of a line by itself, not of one that goes on.
	private static Kind kindOf(String line) {
		String trimmed = line.trim();
		return trimmed.isEmpty() ? Kind.BLANK
				: Character.isLetter(trimmed.charAt(0)) ? Kind.PARAGRAPH
				: trimmed.startsWith("|") || trimmed.startsWith("<") ||
						MarkdownRender.fence(line) != null ||
						MarkdownRender.isRule(line) ? Kind.CODE
				: trimmed.startsWith(">") ? Kind.QUOTE
				: ITEM.matcher(line).matches() ? Kind.ITEM
				: DocComment.TAG.matcher(trimmed).lookingAt() ? Kind.TAG
				: MarkdownRender.goesOn(line) ? Kind.PARAGRAPH
				: Kind.HEADING;
	}

	private static Lead lead(String line, Kind kind, boolean begins) {
		Matcher m;
		if (kind == Kind.ITEM && begins &&
				(m = ITEM.matcher(line)).matches()) {
			return new Lead(m.end(1), m.group(1).replaceAll("[^\\t]", " "));
		} else if (kind == Kind.ITEM || kind == Kind.PARAGRAPH ||
				kind == Kind.TAG && !begins) {
			// Its indent, which one that goes on an item or a tag has.
			int least = skip(line);
			return new Lead(least, line.substring(0, least));
		} else if (kind == Kind.TAG &&
				(m = DocComment.TAG.matcher(line)).find()) {
			return new Lead(m.end() + 1, "");
		}
		if (kind == Kind.QUOTE && (m = QUOTE.matcher(line)).find()) {
			return new Lead(m.end(), m.group());
		}
		return new Lead(0, "");
	}

	private static int trimmed(String line) {
		int length = line.length();
		while (length > 0 && line.charAt(length - 1) <= ' ') {
			--length;
		}
		return length;
	}

	// Where line is broken so that what is before is at most width wide, or
	// else as early as it can be; behind least and before a word that begins
	// nothing else. -1 where it is not too wide or has no such place.
	private static int gap(String line, int least, int width) {
		int trimmed = trimmed(line);
		int gap = -1;
		for (int i = least + 1; trimmed > width && i < trimmed; ++i) {
			if (line.charAt(i) != ' ' || line.charAt(i - 1) == ' ' ||
					line.charAt(i - 1) == '\\') {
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
		return gap;
	}
}
