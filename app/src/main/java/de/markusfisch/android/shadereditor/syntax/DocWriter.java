package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;

/**
 * The Markdown of one comment of a GLSL text, out of it and back into it.
 * What is read has a line for each paragraph, list item and quote. What is
 * written keeps the comment's marks and indentation, and the lines of each
 * paragraph that did not change; a changed one is broken anew.
 * <p>
 * One class, as reading and writing have to agree on the parts of a
 * comment and the units of its Markdown.
 */
public final class DocWriter {
	/** What to replace in the text the comment was read from. */
	public record Edit(int from, int to, String text) {
	}

	// The characters of Markdown in a line that is broken anew.
	private static final int WIDTH = 36;
	// The most pairs of units compared: a table of 4 MB.
	private static final int MOST_COMPARED = 1 << 20;
	private static final Pattern OPENER = Pattern.compile("^/\\*[*!]*<?");
	private static final Pattern SLASHES = Pattern.compile(
			"^//[/!]*<?[ ]?");
	private static final Pattern STAR = Pattern.compile(
			"^\\*+(?=[ \\t]|$)[ \\t]?");
	private static final Pattern ITEM = Pattern.compile(
			"^([ \\t]*(?:[-*+]|\\d{1,9}[.)])[ \\t]+)(.*)$");
	private static final Pattern QUOTE = Pattern.compile(
			"^ {0,3}>[ \\t]?");
	private static final Pattern VERSION = Pattern.compile(
			"#[ \\t]*version\\b[^\\n]*\\n?");

	private enum Kind {
		BLANK, PARAGRAPH, ITEM, TAG, QUOTE,
		// A line that stays as it is.
		LINE
	}

	// A line of a comment in its parts; indent null for the line that
	// starts behind what opens the comment; end its line break.
	private record Line(String indent, String mark, String words,
			String tail, String end, boolean kept) {
		private boolean isBlank() {
			return words.trim().isEmpty();
		}
	}

	// A paragraph, item or line of the Markdown, with the lines of the
	// comment it came from.
	private static final class Unit {
		private final Kind kind;
		private final StringBuilder text;
		private final List<Line> lines = new ArrayList<>();

		private Unit(Kind kind, String text) {
			this.kind = kind;
			this.text = new StringBuilder(text);
		}

		private boolean is(Unit other) {
			return kind == other.kind &&
					text.toString().contentEquals(other.text);
		}
	}

	// A comment in its parts: what opens and closes it, the blank lines
	// next to those, and what a new line begins with.
	private static final class Parts {
		private boolean block;
		private String opener = "";
		private String closer = "";
		private final List<Line> head = new ArrayList<>();
		private final List<Line> body = new ArrayList<>();
		private final List<Line> foot = new ArrayList<>();
		private String indent;
		private String mark;
	}

	private DocWriter() {
	}

	/** The Markdown of the comment from start to end of text. */
	public static String read(String text, int start, int end) {
		StringBuilder markdown = new StringBuilder();
		List<Unit> units = units(parts(text, start, end).body);
		for (int i = 0; i < units.size(); ++i) {
			markdown.append(i > 0 ? "\n" : "").append(units.get(i).text);
		}
		return markdown.toString();
	}

	/**
	 * What puts markdown in the place of the comment from start to end of
	 * text, which is removed if there are no words; null if nothing
	 * changes.
	 */
	public static Edit write(String text, int start, int end,
			String markdown) {
		List<Unit> units = units(markdown);
		Parts parts = parts(text, start, end);
		if (units.isEmpty()) {
			// A comment that had no words stays as it is.
			return parts.body.isEmpty() ? null : removal(text, start, end);
		}
		List<Unit> old = units(parts.body);
		boolean same = old.size() == units.size();
		for (int i = 0; same && i < units.size(); ++i) {
			same = old.get(i).is(units.get(i));
		}
		if (same) {
			return null;
		}
		keep(old, units);
		String written = join(parts, units, newline(text));
		return written.equals(text.substring(start, end))
				? null : new Edit(start, end, written);
	}

	/**
	 * What puts a new comment of markdown on the first line of text, or
	 * below its "#version"; null if there are no words.
	 */
	public static Edit create(String text, String markdown) {
		List<Unit> units = units(markdown);
		if (units.isEmpty()) {
			return null;
		}
		int at = text.startsWith("\uFEFF") ? 1 : 0;
		int code = at;
		List<CommentScan.Comment> comments = new CommentScan(text).comments;
		for (CommentScan.Comment comment : comments) {
			if (!text.substring(code, comment.start).trim().isEmpty()) {
				break;
			}
			code = comment.end;
		}
		while (code < text.length() && text.charAt(code) <= ' ') {
			++code;
		}
		Matcher version = VERSION.matcher(text).region(code, text.length());
		if (version.lookingAt()) {
			at = version.end();
			// Not into a comment that goes on from that line.
			for (CommentScan.Comment comment : comments) {
				if (comment.start < at && comment.end > at) {
					if (text.startsWith("/*", comment.start) &&
							!text.startsWith("*/", comment.end - 2)) {
						return null;
					}
					int next = text.indexOf('\n', comment.end);
					at = next < 0 ? text.length() : next + 1;
				}
			}
		}
		String newline = newline(text);
		// None of the typed lines is one of a comment.
		keep(new ArrayList<>(), units);
		Parts parts = new Parts();
		parts.indent = "";
		parts.mark = "/// ";
		StringBuilder comment = new StringBuilder();
		if (at > 0 && at == text.length() && text.charAt(at - 1) != '\n' &&
				text.charAt(at - 1) != '\uFEFF') {
			comment.append(newline);
		}
		String joined = join(parts, units, newline);
		// A rule alone says nothing, and no description would be found.
		if (DocComment.words(joined).isEmpty()) {
			return null;
		}
		comment.append(joined).append(newline);
		// An empty line below, so that it stands free.
		int end = text.indexOf('\n', at);
		if (at < text.length() &&
				!text.substring(at, end < 0 ? text.length() : end)
						.trim().isEmpty()) {
			comment.append(newline);
		}
		return new Edit(at, at, comment.toString());
	}

	// The comment's lines go, and of two empty lines around it one.
	private static Edit removal(String text, int start, int end) {
		int from = text.lastIndexOf('\n', start - 1) + 1;
		int to = text.indexOf('\n', end);
		to = to < 0 ? text.length() : to + 1;
		if (!text.substring(from, start).replace("\uFEFF", "").trim()
				.isEmpty() || !text.substring(end, to).trim().isEmpty()) {
			return new Edit(start, end, "");
		}
		from += text.startsWith("\uFEFF", from) ? 1 : 0;
		boolean emptyAbove = from <= 1 || text.substring(
				text.lastIndexOf('\n', from - 2) + 1, from).trim().isEmpty();
		int next = text.indexOf('\n', to);
		if (emptyAbove && next > -1 &&
				text.substring(to, next).trim().isEmpty()) {
			to = next + 1;
		}
		// A line that goes on must not take in the code below.
		int above = from - 2;
		above -= above > 0 && text.charAt(above) == '\r' ? 1 : 0;
		int below = text.indexOf('\n', to);
		boolean joins = above >= 0 && text.charAt(above) == '\\' &&
				to < text.length() && !text.substring(to,
				below < 0 ? text.length() : below).trim().isEmpty();
		return new Edit(from, to, joins ? newline(text) : "");
	}

	private static String newline(String text) {
		return text.contains("\r\n") ? "\r\n" : "\n";
	}

	private static Parts parts(String text, int start, int end) {
		Parts parts = new Parts();
		String comment = text.substring(start, end);
		Matcher opener = OPENER.matcher(comment);
		parts.block = opener.find();
		int from = 0;
		int to = comment.length();
		if (parts.block) {
			from = opener.end();
			to = closer(comment, from);
			parts.closer = comment.substring(to);
		}
		List<String> lines = new ArrayList<>();
		for (int at = from, next; at <= to; at = next) {
			next = comment.indexOf('\n', at);
			next = next < 0 || next >= to ? to + 1 : next + 1;
			lines.add(comment.substring(at, Math.min(next, to)));
		}
		boolean inline = true;
		if (parts.block) {
			parts.opener = comment.substring(0, from);
			if (lines.size() > 1 && lines.get(0).trim().isEmpty()) {
				parts.opener += lines.remove(0);
				inline = false;
			} else if (lines.get(0).startsWith(" ")) {
				parts.opener += " ";
				lines.set(0, lines.get(0).substring(1));
			}
			int last = lines.size() - 1;
			if (last > 0 && lines.get(last).trim().isEmpty()) {
				String above = lines.get(last - 1);
				int cut = above.length() - (above.endsWith("\r\n") ? 2 : 1);
				parts.closer = above.substring(cut) + lines.remove(last) +
						parts.closer;
				lines.set(last - 1, above.substring(0, cut));
			}
		}
		// What a block without stars is indented by, on all its lines.
		String base = null;
		boolean stars = false;
		for (int i = inline ? 1 : 0; parts.block && i < lines.size(); ++i) {
			String line = lines.get(i);
			String indent = indent(line);
			stars |= STAR.matcher(line.substring(indent.length()).trim())
					.lookingAt();
			if (!line.trim().isEmpty() && (base == null ||
					indent.length() < base.length())) {
				base = indent;
			}
		}
		for (int i = 0; i < lines.size(); ++i) {
			parts.body.add(line(lines.get(i), parts.block, stars, base,
					inline && i == 0));
		}
		while (!parts.body.isEmpty() && parts.body.get(0).isBlank()) {
			parts.head.add(parts.body.remove(0));
		}
		while (!parts.body.isEmpty() &&
				parts.body.get(parts.body.size() - 1).isBlank()) {
			parts.foot.add(0, parts.body.remove(parts.body.size() - 1));
		}
		begin(parts, indent(text.substring(
				text.lastIndexOf('\n', start - 1) + 1, start)), stars, base);
		return parts;
	}

	// Where the stars that end the comment and the blanks before them
	// start, else its length. Searched from the end: a pattern takes the
	// square of a long run.
	private static int closer(String comment, int from) {
		int i = comment.length() - 1;
		if (i < from || comment.charAt(i) != '/') {
			return comment.length();
		}
		while (i > from && comment.charAt(i - 1) == '*') {
			--i;
		}
		if (i == comment.length() - 1) {
			return comment.length();
		}
		while (i > from && (comment.charAt(i - 1) == ' ' ||
				comment.charAt(i - 1) == '\t')) {
			--i;
		}
		return i;
	}

	// What a new line begins with: as the first further line with words,
	// else as any further line.
	private static void begin(Parts parts, String outer, boolean stars,
			String base) {
		List<Line> lines = new ArrayList<>(parts.body);
		lines.addAll(parts.head);
		lines.addAll(parts.foot);
		for (boolean blank : new boolean[]{false, true}) {
			for (Line line : lines) {
				if (line.indent() != null && (blank || !line.isBlank()) &&
						(parts.block ? !stars || line.mark().startsWith("*")
								: !line.mark().isEmpty())) {
					parts.indent = line.indent();
					parts.mark = line.mark();
					return;
				}
			}
		}
		if (parts.block) {
			parts.indent = stars || base == null ? outer + " " : base;
			parts.mark = "* ";
		} else {
			parts.indent = outer;
			parts.mark = lines.get(0).mark();
		}
	}

	private static String indent(String line) {
		int i = 0;
		while (i < line.length() &&
				(line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
			++i;
		}
		return line.substring(0, i);
	}

	private static Line line(String raw, boolean block, boolean stars,
			String base, boolean first) {
		int length = raw.length();
		while (length > 0 && (raw.charAt(length - 1) == '\n' ||
				raw.charAt(length - 1) == '\r')) {
			--length;
		}
		String end = raw.substring(length);
		String s = raw.substring(0, length);
		String indent = first ? "" : indent(s);
		if (block && !first && !stars && base != null &&
				indent.startsWith(base)) {
			indent = base;
		}
		s = s.substring(indent.length());
		Matcher mark = (block ? STAR : SLASHES).matcher(s);
		int words = !(block && first) && mark.find() ? mark.end() : 0;
		int to = withoutBackslashes(s, words);
		return new Line(first ? null : indent, s.substring(0, words),
				s.substring(words, to), s.substring(to), end, true);
	}

	// Where s ends without the blanks and backslashes behind from.
	private static int withoutBackslashes(String s, int from) {
		int to = s.length();
		while (to > from && (s.charAt(to - 1) <= ' ' ||
				s.charAt(to - 1) == '\\')) {
			--to;
		}
		return to;
	}

	// The units of what was typed, without empty lines around them.
	private static List<Unit> units(String markdown) {
		List<Line> lines = new ArrayList<>();
		for (String line : markdown.split("\r\n?|\n")) {
			lines.add(new Line("", "", line, "", "", false));
		}
		List<Unit> units = units(lines);
		while (!units.isEmpty() && units.get(0).kind == Kind.BLANK) {
			units.remove(0);
		}
		while (!units.isEmpty() &&
				units.get(units.size() - 1).kind == Kind.BLANK) {
			units.remove(units.size() - 1);
		}
		return units;
	}

	private static List<Unit> units(List<Line> lines) {
		List<Unit> units = new ArrayList<>();
		String fence = null;
		// Whether the line before is empty or indented code.
		boolean apart = false;
		for (Line line : lines) {
			String s = line.words();
			s = s.substring(0, withoutBackslashes(s, 0));
			String trimmed = s.trim();
			Unit last = units.isEmpty() ? null : units.get(units.size() - 1);
			Matcher quote = QUOTE.matcher(s);
			boolean indented = apart &&
					(s.startsWith("    ") || s.startsWith("\t"));
			apart = false;
			Unit unit;
			if (fence != null) {
				unit = new Unit(Kind.LINE, s);
				fence = trimmed.startsWith(fence) && trimmed.replace(
						fence.charAt(0), ' ').trim().isEmpty() ? null : fence;
			} else if (trimmed.startsWith("```") ||
					trimmed.startsWith("~~~")) {
				unit = new Unit(Kind.LINE, s);
				int ticks = 0;
				while (ticks < trimmed.length() &&
						trimmed.charAt(ticks) == trimmed.charAt(0)) {
					++ticks;
				}
				fence = trimmed.substring(0, ticks);
			} else if (trimmed.isEmpty()) {
				unit = new Unit(Kind.BLANK, "");
				apart = true;
			} else if (indented || trimmed.startsWith("|") ||
					trimmed.startsWith("<")) {
				unit = new Unit(Kind.LINE, s);
				apart = indented;
			} else if (quote.find()) {
				String quoted = s.substring(quote.end()).trim();
				if (last != null && last.kind == Kind.QUOTE &&
						!quoted.isEmpty() && (last.lines.size() > 1 ||
						!last.text.toString().trim().equals(">"))) {
					last.text.append(' ').append(quoted);
					last.lines.add(line);
					continue;
				}
				unit = new Unit(Kind.QUOTE, s);
			} else if (ITEM.matcher(s).matches() || trimmed.matches("[-*+]")) {
				unit = new Unit(Kind.ITEM, s);
			} else if (DocComment.TAG.matcher(trimmed).lookingAt()) {
				unit = new Unit(Kind.TAG, trimmed);
			} else if (!MarkdownRender.goesOn(s)) {
				unit = new Unit(Kind.LINE, s);
			} else if (last != null && (last.kind == Kind.PARAGRAPH ||
					last.kind == Kind.ITEM || last.kind == Kind.TAG)) {
				last.text.append(' ').append(trimmed);
				last.lines.add(line);
				continue;
			} else {
				unit = new Unit(Kind.PARAGRAPH, trimmed);
			}
			unit.lines.add(line);
			units.add(unit);
		}
		return units;
	}

	// Gives each unit that did not change the lines it had: those alike at
	// both ends, and between them the longest run of units, in their
	// order, that both have. The others get none.
	private static void keep(List<Unit> old, List<Unit> units) {
		for (Unit unit : units) {
			unit.lines.clear();
		}
		int from = 0;
		int length = Math.min(old.size(), units.size());
		while (from < length && old.get(from).is(units.get(from))) {
			units.get(from).lines.addAll(old.get(from++).lines);
		}
		int i = old.size();
		int k = units.size();
		while (i > from && k > from && old.get(i - 1).is(units.get(k - 1))) {
			units.get(--k).lines.addAll(old.get(--i).lines);
		}
		old = old.subList(from, i);
		units = units.subList(from, k);
		if ((long) old.size() * units.size() > MOST_COMPARED) {
			// Too many to compare: only those at the ends are kept.
			return;
		}
		int[][] same = new int[old.size() + 1][units.size() + 1];
		for (i = old.size() - 1; i >= 0; --i) {
			for (k = units.size() - 1; k >= 0; --k) {
				same[i][k] = old.get(i).is(units.get(k))
						? same[i + 1][k + 1] + 1
						: Math.max(same[i + 1][k], same[i][k + 1]);
			}
		}
		for (i = 0, k = 0; i < old.size() && k < units.size(); ) {
			if (old.get(i).is(units.get(k))) {
				units.get(k++).lines.addAll(old.get(i++).lines);
			} else if (same[i + 1][k] >= same[i][k + 1]) {
				++i;
			} else {
				++k;
			}
		}
	}

	private static String join(Parts parts, List<Unit> units,
			String newline) {
		List<Line> lines = new ArrayList<>(parts.head);
		for (Unit unit : units) {
			if (unit.lines.isEmpty()) {
				broken(parts, unit, lines);
			} else {
				lines.addAll(unit.lines);
			}
		}
		lines.addAll(parts.foot);
		boolean inline = !parts.block || !parts.opener.endsWith("\n");
		StringBuilder comment = new StringBuilder(parts.opener);
		for (int i = 0; i < lines.size(); ++i) {
			Line line = lines.get(i);
			boolean first = i == 0 && inline;
			boolean moved = !first && line.indent() == null;
			String indent = first ? "" : moved ? parts.indent : line.indent();
			String mark = first && parts.block ? ""
					: moved && parts.block ? parts.mark : line.mark();
			String words = line.words();
			// A continued line needs no slashes; after another one it does,
			// but for an empty one at the end.
			if (!parts.block && mark.isEmpty() && i > 0 &&
					(!words.isEmpty() || i < lines.size() - 1) &&
					!lines.get(i - 1).tail().contains("\\")) {
				indent = parts.indent;
				mark = parts.mark;
			}
			// A line kept in its place stays as it was.
			boolean asItWas = line.kept() && first == (line.indent() == null);
			if (!asItWas && words.isEmpty() && line.tail().isEmpty()) {
				mark = mark.trim();
				indent = mark.isEmpty() ? "" : indent;
			}
			// No mark may run into the words.
			boolean space = !asItWas && !words.isEmpty() &&
					"/*!<".indexOf(words.charAt(0)) > -1 && (first && parts.block
					? !parts.opener.endsWith(" ")
					: !mark.isEmpty() && !mark.endsWith(" ") &&
							!mark.endsWith("\t"));
			boolean last = i == lines.size() - 1;
			// A backslash that no line follows any more would take in
			// the code below.
			String tail = last && !parts.block && !line.end().isEmpty()
					? line.tail().replace("\\", "") : line.tail();
			comment.append(indent).append(mark).append(space ? " " : "")
					.append(words).append(tail);
			if (!last) {
				comment.append(line.end().isEmpty() ? newline : line.end());
			}
		}
		// One line that grew opens to a block.
		boolean opens = parts.block && inline && lines.size() > 1 &&
				parts.body.size() + parts.head.size() + parts.foot.size() == 1 &&
				!parts.closer.contains("\n");
		return comment.append(opens
				? newline + parts.indent + parts.closer.trim()
				: parts.closer).toString();
	}

	// The lines of a changed or new unit.
	private static void broken(Parts parts, Unit unit, List<Line> lines) {
		String text = unit.text.toString();
		if (parts.block) {
			text = text.replace("*/", "* /");
		}
		String start = "";
		String further = "";
		Matcher m;
		if (unit.kind == Kind.ITEM && (m = ITEM.matcher(text)).matches()) {
			start = m.group(1);
			further = start.replaceAll(".", " ");
			text = m.group(2);
			// In a block without stars, a star that leads a line is lost.
			if (parts.block && !parts.mark.startsWith("*")) {
				start = start.replace('*', '-');
			}
		} else if (unit.kind == Kind.QUOTE &&
				(m = QUOTE.matcher(text)).find()) {
			start = further = "> ";
			text = text.substring(m.end());
		}
		List<String> broken = new ArrayList<>();
		if (unit.kind == Kind.BLANK || unit.kind == Kind.LINE) {
			broken.add(text);
		} else {
			StringBuilder line = new StringBuilder(start);
			int prefix = start.length();
			for (String word : text.trim().split("\\s+")) {
				if (line.length() > prefix &&
						line.length() + 1 + word.length() > WIDTH &&
						isWord(word)) {
					broken.add(line.toString());
					line = new StringBuilder(further);
					prefix = further.length();
				}
				line.append(line.length() > prefix ? " " : "").append(word);
			}
			broken.add(line.toString());
		}
		for (String words : broken) {
			String kept = words.substring(0, withoutBackslashes(words, 0));
			if (!kept.isEmpty() || unit.kind == Kind.BLANK) {
				lines.add(new Line(parts.indent, parts.mark, kept, "", "",
						false));
			}
		}
	}

	// Whether a line may start with word and go on as the same paragraph.
	private static boolean isWord(String word) {
		String line = word + " x";
		return MarkdownRender.goesOn(word) && MarkdownRender.goesOn(line) &&
				!word.matches("[-*_=]+|[|<].*|~~~.*|```.*") &&
				!DocComment.TAG.matcher(word).lookingAt();
	}
}
