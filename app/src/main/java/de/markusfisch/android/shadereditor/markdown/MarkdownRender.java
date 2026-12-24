package de.markusfisch.android.shadereditor.markdown;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * A Markdown file as blocks to show: paragraphs, ATX headings (deeper
 * ones as the third level), lists with "-", "*", "+" or "1." (nested
 * once, deeper as once), emphasis and strong, code spans, fenced code
 * blocks, links, pictures, block quotes and horizontal rules. Anything
 * else is shown as its text, never dropped; a line of a table or of
 * HTML keeps its line break, so that it reads as written.
 * <p>
 * A link or picture that is not on the web names a file relative to the
 * Markdown file's folder, resolved as {@link ProjectPath} does; one that
 * leaves the root, or goes anywhere else (an anchor, another scheme), is
 * its text. A fence of more than {@link #CODE_ROWS} lines comes as
 * several CODE blocks. Pure Java: nothing here needs Android.
 */
public final class MarkdownRender {
	/** How much of a Markdown file is shown, in bytes. */
	public static final int HEAD = 64 * 1024;
	/** The most lines of code in one block, so no row lays out many. */
	public static final int CODE_ROWS = 40;

	public enum Kind {
		HEADING, PARAGRAPH, ITEM, CODE, QUOTE, RULE, PICTURE
	}

	public enum Style {
		EMPHASIS, STRONG, CODE, LINK,
		// The site of a web link, after its text.
		SITE
	}

	/**
	 * Where a link or picture goes: an address on the web, or a path
	 * relative to the root of the Markdown file.
	 */
	public record Target(String path, boolean web) {
	}

	/** A style over text from start to end; a link has its target. */
	public record Mark(int start, int end, Style style, Target target) {
	}

	public record Text(String text, List<Mark> marks) {
	}

	/**
	 * A block of the page. level is a heading's (1 to 3) or an item's
	 * depth (0 or 1); marker is an ordered item's number, like "3.", and
	 * empty for a bullet. A piece of a long fence has level 1 when one
	 * goes before it and 2 when one follows, or both. A picture's text is
	 * its alt text, source where it is, and link the link it is in, or
	 * null.
	 */
	public record Block(Kind kind, int level, String marker, Text text,
			Target source, Target link) {
	}

	/** The blocks, and whether the file was cut at {@link #HEAD}. */
	public record Page(List<Block> blocks, boolean cut) {
	}

	static final Pattern FENCE = Pattern.compile(
			"^( {0,3})(`{3,}|~{3,})[^`]*$");
	static final Pattern HEADING = Pattern.compile(
			"^ {0,3}(#{1,6})(?:[ \\t]+(.*))?$");
	static final Pattern RULE = Pattern.compile(
			"^ {0,3}([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$");
	static final Pattern QUOTE = Pattern.compile("^ {0,3}> ?(.*)$");
	static final Pattern ITEM = Pattern.compile(
			"^([ \\t]*)(?:[-*+]|(\\d{1,9})[.)])(?:[ \\t]+(.*))?$");
	private static final String DESTINATION =
			"\\(\\s*(<[^>]*>|(?:[^()\\s]++|\\([^()\\s]*\\))*)" +
					"(?:\\s+\"[^\"]*\")?\\s*\\)";
	static final Pattern LINK_END = Pattern.compile(DESTINATION);
	// A paragraph that is one picture, maybe in a link.
	private static final Pattern PICTURE = Pattern.compile(
			"(\\[)?!\\[([^\\]]*)]" + DESTINATION + "(?:](" + DESTINATION +
					"))?");
	private static final Pattern WEB = Pattern.compile(
			"^(?:https?://|mailto:).*", Pattern.CASE_INSENSITIVE);
	private static final Pattern SITE = Pattern.compile(
			"^https?://(?:[^@/]*@)?([^/:?#]+)", Pattern.CASE_INSENSITIVE);
	static final String PUNCTUATION =
			"!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~";

	private MarkdownRender() {
	}

	/**
	 * The page of a Markdown file from its bytes, read up to one byte
	 * more than {@link #HEAD}: over that, its lines up to it.
	 */
	public static Page read(byte[] bytes, ProjectPath file) {
		boolean cut = bytes.length > HEAD;
		int end = bytes.length;
		if (cut) {
			// After the last whole line, so that nothing shows in half;
			// a first line longer than that is cut between characters.
			end = HEAD;
			while (end > 0 && bytes[end - 1] != '\n') {
				--end;
			}
			for (end = end > 0 ? end : HEAD;
					(bytes[end] & 0xc0) == 0x80; --end) {
				// Not inside a character of several bytes.
			}
		}
		String text = new String(bytes, 0, end, StandardCharsets.UTF_8);
		// A byte order mark is not text.
		return new Page(blocks(text.startsWith("\uFEFF")
				? text.substring(1)
				: text, file), cut);
	}

	/** The blocks of markdown; file null takes no link for a file. */
	public static List<Block> blocks(String markdown, ProjectPath file) {
		String[] lines = markdown.split("\r?\n", -1);
		List<Block> blocks = new ArrayList<>();
		List<String> paragraph = new ArrayList<>();
		// The last number of an ordered list at each depth; 0 for none.
		int[] numbers = new int[2];
		int listIndent = -1;
		for (int i = 0; i < lines.length; ++i) {
			String line = lines[i];
			Matcher m;
			boolean item = false;
			if (line.trim().isEmpty()) {
				flush(blocks, paragraph, file);
				continue;
			} else if ((m = FENCE.matcher(line)).matches()) {
				String fence = m.group(2);
				List<String> code = new ArrayList<>();
				for (++i; i < lines.length && !closes(lines[i], fence); ++i) {
					code.add(unindent(lines[i], m.group(1).length()));
				}
				for (int at = 0; at == 0 || at < code.size(); at += CODE_ROWS) {
					int end = Math.min(code.size(), at + CODE_ROWS);
					StringBuilder sb = new StringBuilder();
					for (int k = at; k < end; ++k) {
						sb.append(k > at ? "\n" : "").append(code.get(k));
					}
					add(blocks, paragraph, file, Kind.CODE,
							(at > 0 ? 1 : 0) | (end < code.size() ? 2 : 0),
							new Text(sb.toString(), new ArrayList<>()));
				}
			} else if ((m = HEADING.matcher(line)).matches()) {
				add(blocks, paragraph, file, Kind.HEADING,
						Math.min(3, m.group(1).length()), inline(heading(
								m.group(2) == null ? "" : m.group(2)), file));
			} else if (RULE.matcher(line).matches()) {
				add(blocks, paragraph, file, Kind.RULE, 0, inline("", file));
			} else if ((m = QUOTE.matcher(line)).matches()) {
				List<String> quoted = new ArrayList<>();
				quoted.add(m.group(1));
				while (i + 1 < lines.length &&
						(m = QUOTE.matcher(lines[i + 1])).matches()) {
					quoted.add(m.group(1));
					++i;
				}
				add(blocks, paragraph, file, Kind.QUOTE, 0,
						inline(join(quoted), file));
			} else if ((m = ITEM.matcher(line)).matches()) {
				item = true;
				int indent = m.group(1).replace("\t", "    ").length();
				listIndent = listIndent < 0 || indent < listIndent
						? indent
						: listIndent;
				int depth = indent >= listIndent + 2 ? 1 : 0;
				if (depth == 0) {
					numbers[1] = 0;
				}
				numbers[depth] = m.group(2) == null
						? 0
						: numbers[depth] > 0
						? numbers[depth] + 1
						: Integer.parseInt(m.group(2));
				List<String> text = new ArrayList<>();
				text.add(m.group(3) == null ? "" : m.group(3));
				// Lines that go on the item without a marker of their own.
				while (i + 1 < lines.length && goesOn(lines[i + 1])) {
					text.add(lines[++i]);
				}
				flush(blocks, paragraph, file);
				blocks.add(new Block(Kind.ITEM, depth, numbers[depth] > 0
						? numbers[depth] + "."
						: "", inline(join(text), file), null, null));
			} else {
				paragraph.add(line);
			}
			if (!item) {
				listIndent = -1;
				numbers[0] = 0;
			}
		}
		flush(blocks, paragraph, file);
		return blocks;
	}

	/**
	 * Where target, written in the Markdown file file, goes: the web, a
	 * path in file's root, or null for anything else, which is shown as
	 * its text.
	 */
	public static Target target(String target, ProjectPath file) {
		String t = target.trim();
		if (t.startsWith("<") && t.endsWith(">")) {
			t = t.substring(1, t.length() - 1).trim();
		}
		if (WEB.matcher(t).matches()) {
			return new Target(t, true);
		} else if (file == null) {
			return null;
		}
		String path = t.split("[?#]", -1)[0];
		try {
			path = URLDecoder.decode(path.replace("+", "%2B"), "UTF-8");
		} catch (UnsupportedEncodingException | IllegalArgumentException e) {
			// Taken as written: a "%" that starts no escape.
		}
		ProjectParseResult<ProjectPath> resolved = ProjectPath.resolve(file,
				path);
		return resolved.isSuccess()
				? new Target(resolved.value().toString(), false)
				: null;
	}

	/** The inline Markdown of s as text with its styles. */
	public static Text inline(String s, ProjectPath file) {
		StringBuilder sb = new StringBuilder();
		List<Mark> marks = new ArrayList<>();
		int n = s.length();
		for (int i = 0; i < n; ) {
			char c = s.charAt(i);
			int run = i;
			while (run < n && s.charAt(run) == c &&
					(c == '`' || run - i < 3)) {
				++run;
			}
			int close;
			Matcher m;
			if (c == '\\' && i + 1 < n &&
					PUNCTUATION.indexOf(s.charAt(i + 1)) > -1) {
				sb.append(s.charAt(i + 1));
				i += 2;
			} else if (c == '`' && (close = ticks(s, run, run - i)) > -1) {
				String code = s.substring(run, close);
				add(sb, marks, new Text(code.length() > 2 &&
						code.startsWith(" ") && code.endsWith(" ")
						? code.substring(1, code.length() - 1)
						: code, new ArrayList<>()), Style.CODE, null);
				i = close + run - i;
			} else if ((c == '[' || c == '!' && i + 1 < n &&
					s.charAt(i + 1) == '[') &&
					(close = bracket(s, c == '!' ? i + 1 : i)) > -1 &&
					(m = LINK_END.matcher(s).region(close + 1, n))
							.lookingAt()) {
				// A picture in a line of text is its alt text, or its
				// file's name, linked.
				Text label = inline(s.substring(c == '!' ? i + 2 : i + 1,
						close), file);
				String to = m.group(1);
				if (c == '!' && label.text().isEmpty()) {
					label = new Text(to.substring(to.lastIndexOf('/',
							to.length() - 2) + 1), new ArrayList<>());
				}
				Target target = target(to, file);
				add(sb, marks, label, target != null ? Style.LINK : null,
						target);
				if (target != null && target.web()) {
					Matcher site = SITE.matcher(target.path());
					if (site.find() && !label.text().contains(site.group(1))) {
						sb.append(" (");
						add(sb, marks, new Text(site.group(1).toLowerCase(
								Locale.ROOT), new ArrayList<>()), Style.SITE,
								null);
						sb.append(')');
					}
				}
				i = m.end();
			} else if ((c == '*' || c == '_') && run < n &&
					!Character.isWhitespace(s.charAt(run)) &&
					(c == '*' || i == 0 ||
							!Character.isLetterOrDigit(s.charAt(i - 1))) &&
					(close = closer(s, run, c, run - i)) > -1) {
				int start = sb.length();
				add(sb, marks, inline(s.substring(run, close), file),
						run - i == 1 ? Style.EMPHASIS : Style.STRONG, null);
				if (run - i == 3) {
					marks.add(new Mark(start, sb.length(), Style.EMPHASIS,
							null));
				}
				i = close + run - i;
			} else {
				sb.append(s, i, c == '*' || c == '_' || c == '`' ? run : i + 1);
				i = c == '*' || c == '_' || c == '`' ? run : i + 1;
			}
		}
		return new Text(sb.toString(), marks);
	}

	// Appends text to sb with its marks, and over it all style, if any.
	private static void add(StringBuilder sb, List<Mark> marks, Text text,
			Style style, Target target) {
		int start = sb.length();
		sb.append(text.text());
		for (Mark mark : text.marks()) {
			marks.add(new Mark(start + mark.start(), start + mark.end(),
					mark.style(), mark.target()));
		}
		if (style != null) {
			marks.add(new Mark(start, sb.length(), style, target));
		}
	}

	// The index of the "]" that closes the "[" at open, or -1.
	static int bracket(String s, int open) {
		int depth = 0;
		for (int j = open; j < s.length(); ++j) {
			char c = s.charAt(j);
			if (c == '\\') {
				++j;
			} else if (c == '[') {
				++depth;
			} else if (c == ']' && --depth == 0) {
				return j;
			}
		}
		return -1;
	}

	// The index of the run of exactly count c that closes emphasis
	// opened before from, outside code spans; -1 when none does.
	static int closer(String s, int from, char c, int count) {
		for (int j = from + 1; j < s.length(); ++j) {
			char at = s.charAt(j);
			if (at == '\\') {
				++j;
			} else if (at == '`') {
				int run = j;
				while (run < s.length() && s.charAt(run) == '`') {
					++run;
				}
				int end = ticks(s, run, run - j);
				j = end > -1 ? end + run - j - 1 : run - 1;
			} else if (at == c) {
				int run = j;
				while (run < s.length() && s.charAt(run) == c) {
					++run;
				}
				if (run - j == count &&
						!Character.isWhitespace(s.charAt(j - 1)) &&
						(c == '*' || run == s.length() ||
								!Character.isLetterOrDigit(s.charAt(run)))) {
					return j;
				}
				j = run - 1;
			}
		}
		return -1;
	}

	// Where a run of exactly count backticks starts, from from, or -1.
	static int ticks(String s, int from, int count) {
		for (int j = s.indexOf('`', from); j > -1; ) {
			int run = j;
			while (run < s.length() && s.charAt(run) == '`') {
				++run;
			}
			if (run - j == count) {
				return j;
			}
			j = s.indexOf('`', run);
		}
		return -1;
	}

	// A heading's name without its closing hashes.
	private static String heading(String name) {
		String t = name.trim();
		int end = t.length();
		while (end > 0 && t.charAt(end - 1) == '#') {
			--end;
		}
		return end == 0 ? "" : end < t.length() &&
				Character.isWhitespace(t.charAt(end - 1))
				? t.substring(0, end).trim()
				: t;
	}

	/** Whether line opens a fence. */
	public static boolean opens(String line) {
		return FENCE.matcher(line).matches();
	}

	/** Whether line closes the fence that fence opened. */
	public static boolean closes(String line, String fence) {
		String trimmed = line.trim();
		return trimmed.startsWith(fence) && trimmed.replace(
				fence.charAt(0), ' ').trim().isEmpty();
	}

	// A line that goes on the list item before it.
	private static boolean goesOn(String line) {
		return !line.trim().isEmpty() && !ITEM.matcher(line).matches() &&
				!HEADING.matcher(line).matches() &&
				!RULE.matcher(line).matches() &&
				!QUOTE.matcher(line).matches() &&
				!FENCE.matcher(line).matches();
	}

	private static void add(List<Block> blocks, List<String> paragraph,
			ProjectPath file, Kind kind, int level, Text text) {
		flush(blocks, paragraph, file);
		blocks.add(new Block(kind, level, "", text, null, null));
	}

	// The lines of a paragraph as a picture, when it is nothing else, or
	// as text.
	private static void flush(List<Block> blocks, List<String> lines,
			ProjectPath file) {
		if (lines.isEmpty()) {
			return;
		}
		String text = join(lines);
		lines.clear();
		Matcher m = PICTURE.matcher(text);
		Target source = m.matches() && (m.group(1) == null) ==
				(m.group(4) == null) ? target(m.group(3), file) : null;
		if (source != null) {
			String alt = inline(m.group(2), file).text();
			blocks.add(new Block(Kind.PICTURE, 0, "",
					new Text(alt, new ArrayList<>()), source,
					m.group(4) != null ? target(m.group(5), file) : null));
		} else {
			blocks.add(new Block(Kind.PARAGRAPH, 0, "", inline(text, file),
					null, null));
		}
	}

	// Lines joined as Markdown does, by a blank, but a line of a table or
	// of HTML keeps its line break.
	private static String join(List<String> lines) {
		StringBuilder sb = new StringBuilder();
		boolean own = false;
		for (String line : lines) {
			String trimmed = line.trim();
			boolean ownLine = trimmed.startsWith("|") ||
					trimmed.startsWith("<");
			boolean broken = sb.length() == 0 ||
					sb.charAt(sb.length() - 1) == '\n';
			sb.append(trimmed.isEmpty() || !broken && (own || ownLine)
					? "\n"
					: broken ? "" : " ").append(trimmed);
			own = ownLine;
		}
		return sb.toString().trim();
	}

	private static String unindent(String line, int indent) {
		int i = 0;
		while (i < indent && i < line.length() && line.charAt(i) == ' ') {
			++i;
		}
		return line.substring(i);
	}
}
