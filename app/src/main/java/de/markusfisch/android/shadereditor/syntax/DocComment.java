package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
import de.markusfisch.android.shadereditor.markdown.Traced;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tree.RawLine;

/**
 * A GLSL comment written to be read: a block that starts with two stars or
 * a star and "!", or a line that starts with three slashes or two and "!".
 * Its words are Markdown. One more star or slash makes it a rule, no text.
 * <p>
 * A line's state says that a doc comment goes on with values the lexer
 * never gives: both comment bits are a block, {@link #LINE} is a line. A
 * fence is not followed: its code has the colours of words.
 */
public final class DocComment {
	private static final int BLOCK =
			RawLine.BLOCK_COMMENT | RawLine.LINE_COMMENT;
	private static final int LINE = RawLine.LINE_COMMENT | RawLine.GOES_ON;
	// The most characters read as Markdown, whose search for closing marks
	// takes the square of the length: far more than any place shows.
	static final int LONGEST = 4_000;
	private static final Pattern MARKS = Pattern.compile(
			"^(?:/\\*[*!]*/?|//[/!]*)<?|^\\*(?=\\s|$)");
	private static final Pattern END = Pattern.compile("(?:\\*+/|\\\\)$");
	// Nd, not N: the web page runs this class too, and TeaVM has no \p{N}.
	static final Pattern TAG = Pattern.compile(
			"^[@\\\\](?:brief|(return)s?|param(?:\\[[a-z, ]*])?" +
					"(?:\\s+([\\p{L}\\p{Nd}_]+))?)(?![\\p{L}\\p{Nd}_])");

	/** Behind the name of a row of a table: no character of a comment. */
	public static final char ROW = '\u001f';

	private DocComment() {
	}

	/** Whether the comment of text from start to end is one. */
	public static boolean is(String text, int start, int end) {
		if (end - start < 3 || text.charAt(start) != '/') {
			return false;
		}
		char kind = text.charAt(start + 1);
		char mark = text.charAt(start + 2);
		// A block of two stars and a slash is empty.
		return mark == '!' || mark == kind && (end - start == 3 ||
				text.charAt(start + 3) != kind &&
						(kind == '/' || text.charAt(start + 3) != '/'));
	}

	/** The lexer's state of state. */
	static int raw(int state) {
		if ((state & BLOCK) == BLOCK) {
			return state & ~RawLine.LINE_COMMENT;
		}
		return state == LINE ? RawLine.LINE_COMMENT : state;
	}

	/**
	 * The state behind line, which the lexer read from state and left in
	 * the comment of its last token; next is the lexer's.
	 */
	static int state(String line, int state, RawLine raw, int next) {
		int last = raw.size() - 1;
		boolean goesOn = goesOn(state, last, last < 0 ? 0 : raw.start(last));
		if (goesOn ? !isDoc(state)
				: !is(line, raw.start(last), raw.end(last))) {
			return next;
		} else if ((next & RawLine.LINE_COMMENT) != 0) {
			return LINE;
		}
		return next | BLOCK;
	}

	/**
	 * Fills out with the colours of the comment that is token index of
	 * line; false if it is no doc comment.
	 */
	static boolean colour(LexedLine line, int index, LineTokens out) {
		String text = line.text();
		int start = line.start(index);
		int end = line.end(index);
		int state = line.state() & ~GlslSyntax.DOT;
		boolean goesOn = goesOn(state, index, start);
		if (goesOn ? !isDoc(state) : !is(text, start, end)) {
			return false;
		}
		boolean block = goesOn ? state != LINE
				: text.charAt(start + 1) == '*';
		int from = goesOn && !block ? start
				: body(text, start, end, !goesOn);
		int to = block && end - from >= 2 && text.startsWith("*/", end - 2)
				? end - 2 : end;
		// All stars before the slash are the mark.
		while (to < end && to > from && text.charAt(to - 1) == '*') {
			--to;
		}
		String s = text.substring(from, to);
		out.clear();
		Matcher tag = TAG.matcher(s);
		int words = 0;
		while (words < s.length() && s.charAt(words) <= ' ') {
			++words;
		}
		if (tag.region(words, s.length()).lookingAt()) {
			int name = tag.start(2);
			words = tag.end();
			out.add(tag.start(), name < 0 ? words : name, Style.KEYWORD);
			if (name > -1) {
				out.add(name, words, Style.STRING);
			}
			MarkdownSyntax.words(s, words, Style.DOC, out);
		} else {
			MarkdownSyntax.text(s, Style.DOC, out);
		}
		out.enclose(start, from, to, end, Style.COMMENT);
		return true;
	}

	/**
	 * The words of a doc comment, or of several one below the other, as
	 * they read once rendered: a line for each block of its Markdown and
	 * for each tag. Of a long one, those of its first characters.
	 */
	public static String words(String comment) {
		Traced markdown = markdown(comment.substring(0,
				Math.min(LONGEST, comment.length())), "", ": ", "\u2192 ");
		StringBuilder words = new StringBuilder();
		for (MarkdownRender.Block block : MarkdownRender.blocks(markdown)) {
			String text = block.text().text();
			if (!text.isEmpty()) {
				words.append(words.length() > 0 ? "\n" : "")
						.append(block.kind() != MarkdownRender.Kind.ITEM ? ""
								: block.marker().isEmpty() ? "\u2022 "
								: block.marker() + " ")
						.append(text);
			}
		}
		return words.toString();
	}

	/**
	 * The blocks of a doc comment in file shown as a page of its own.
	 */
	public static List<MarkdownRender.Block> blocks(String comment,
			ProjectPath file) {
		return MarkdownRender.blocks(markdown(comment, "`", "`: ",
				"\u2192 "), file);
	}

	/**
	 * The Markdown of a doc comment for a page: a paragraph for each tag,
	 * with ROW behind the name of a parameter and "return".
	 */
	static Traced page(String comment) {
		return markdown(comment, "`", "`" + ROW, "`return`" + ROW);
	}

	// Without its marks; a parameter's name between before and behind, and
	// returns in the place of that tag.
	private static Traced markdown(String comment, String before,
			String behind, String returns) {
		Traced from = Traced.of(comment);
		Traced.Builder markdown = new Traced.Builder();
		boolean fence = false;
		for (int start = 0, end; start <= comment.length(); start = end + 1) {
			end = comment.indexOf('\n', start);
			end = end < 0 ? comment.length() : end;
			Traced line = from.sub(start, end).trim();
			Matcher mark = MARKS.matcher(line.text());
			int words = mark.find() ? mark.end() : 0;
			mark = END.matcher(line.text()).region(words, line.length());
			line = line.sub(words, mark.find() ? mark.start()
					: line.length());
			Traced trimmed = line.trim();
			boolean ticks = trimmed.text().startsWith("```");
			Matcher tag = TAG.matcher(trimmed.text());
			if (fence || ticks || !tag.lookingAt()) {
				markdown.append(line);
			} else {
				int at = trimmed.at(0);
				markdown.append("\n", at);
				if (tag.group(2) != null) {
					markdown.append(before, at)
							.append(trimmed, tag.start(2), tag.end(2))
							.append(behind, trimmed.at(tag.end(2) - 1));
				} else if (tag.group(1) != null) {
					markdown.append(returns, at);
				}
				markdown.append(trimmed.sub(tag.end(),
						trimmed.length()).trim());
			}
			fence ^= ticks;
			// No line break ends the last, so no place is beyond the comment.
			if (end < comment.length()) {
				markdown.append("\n", end);
			}
		}
		return markdown.build();
	}

	/**
	 * The first and last line of each doc comment that starts in the lines
	 * from from to to and can stand rendered: one with its lines for
	 * itself, an end and words, and not too long. Lines of three slashes
	 * one below the other are one. Of a comment open at from, one found
	 * may start before it.
	 */
	static List<int[]> find(Text text, int from, int to) {
		List<int[]> found = new ArrayList<>();
		LineTokens tokens = new LineTokens();
		int state = Syntax.TEXT_START;
		int count = text.lineCount();
		// Where the comment that goes on started, and the last run of
		// slashes, which may go on.
		int open = -1;
		int[] slashes = null;
		from = opening(text, from);
		Text.Cursor line = text.cursor(from);
		// One that goes on below to is read too, unless it is too long.
		for (int n = from; n < count && (n < to || n < to + LONGEST &&
				(open >= 0 || slashes != null && slashes[1] == n - 1));
				++n, line.next()) {
			String s = line.line();
			int before = state & ~GlslSyntax.DOT;
			boolean inside = isDoc(before);
			state = GlslSyntax.INSTANCE.lexLine(s, n < count - 1, state,
					tokens);
			boolean goesOn = isDoc(state & ~GlslSyntax.DOT);
			boolean alone = tokens.size() == 0 ? inside
					: tokens.size() == 1 && tokens.style(0) == Style.COMMENT;
			if (!inside) {
				// Also a plain comment may go on, with marks in it.
				open = alone && (before & BLOCK) == 0 &&
						is(s, tokens.start(0), tokens.end(0)) ? n : -1;
			}
			if (open < 0 || goesOn) {
				continue;
			}
			int first = open;
			open = -1;
			boolean block = isBlock(before) || !inside &&
					s.charAt(tokens.start(0) + 1) == '*';
			if (!alone || block && !s.trim().endsWith("*/")) {
				continue;
			} else if (block) {
				found.add(new int[]{first, n});
			} else if (slashes != null && slashes[1] == first - 1) {
				slashes[1] = n;
			} else {
				found.add(slashes = new int[]{first, n});
			}
		}
		List<int[]> kept = new ArrayList<>(found.size());
		for (int[] f : found) {
			if (hasWords(text, f[0], f[1])) {
				kept.add(f);
			}
		}
		return kept;
	}

	// The line of the first comment mark behind the last closed block before
	// line, else line: with it, a block open there is read from its start.
	private static int opening(Text text, int line) {
		int first = line;
		for (int n = line - 1; n >= 0; --n) {
			String s = text.line(n);
			int opens = s.lastIndexOf("/*");
			int closes = s.lastIndexOf("*/");
			if (opens > closes) {
				first = n;
			}
			if (closes > -1) {
				break;
			}
		}
		return first;
	}

	/** Whether find may find one: a look at each line, no reading. */
	static boolean maybe(Text text, int from, int to) {
		Text.Cursor line = text.cursor(from);
		for (int n = from; n < to && n < text.lineCount(); ++n, line.next()) {
			String s = line.line();
			for (int i = s.indexOf('/'); i > -1; i = s.indexOf('/', i + 1)) {
				if (is(s, i, s.length())) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean hasWords(Text text, int from, int to) {
		int length = text.lineStart(to) + text.line(to).length() -
				text.lineStart(from);
		for (int n = from; length <= LONGEST && n <= to; ++n) {
			String s = text.line(n);
			for (int i = 0; i < s.length(); ++i) {
				if (Character.isLetterOrDigit(s.charAt(i))) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean isBlock(int state) {
		return (state & BLOCK) == BLOCK;
	}

	private static boolean isDoc(int state) {
		return isBlock(state) || state == LINE;
	}

	// Whether token index, at start, goes on the comment of state.
	private static boolean goesOn(int state, int index, int start) {
		return (state & BLOCK) != 0 && index <= 0 && start == 0;
	}

	// Where the words start: behind the mark that opens the comment, or
	// the star that leads a further line of a block.
	private static int body(String s, int start, int end, boolean opens) {
		int i = start;
		if (opens) {
			i += 3;
			return i < end && s.charAt(i) == '<' ? i + 1 : i;
		}
		while (i < end && s.charAt(i) <= ' ') {
			++i;
		}
		return i < end && s.charAt(i) == '*' && (i + 1 == end ||
				s.charAt(i + 1) <= ' ') ? i + 1 : start;
	}
}
