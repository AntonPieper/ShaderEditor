package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
import de.markusfisch.android.shadereditor.tree.RawLine;

/**
 * A GLSL comment written to be read: a block that starts with two stars or
 * a star and "!", or a line that starts with three slashes or two and "!".
 * Its words are Markdown. One more star or slash makes it a rule, no text.
 * <p>
 * A line's state says that a doc comment goes on with values the lexer
 * never gives: both comment bits are a block, {@link #LINE} is a line, and
 * in a block outside of directives the bits of a directive say which fence
 * is open.
 */
public final class DocComment {
	private static final int BLOCK =
			RawLine.BLOCK_COMMENT | RawLine.LINE_COMMENT;
	private static final int LINE = RawLine.LINE_COMMENT | RawLine.GOES_ON;
	private static final int FENCE = 0x60;
	private static final int GLSL_FENCE = 0x70;
	private static final String TICKS = "```";
	private static final Pattern MARKS = Pattern.compile(
			"^(?:/\\*[*!]?|//[/!]?)<?|^\\*(?=\\s|$)");
	private static final Pattern TAG = Pattern.compile(
			"^[@\\\\](?:brief|(return)s?|param(?:\\[[a-z, ]*])?" +
					"(?:\\s+(\\w+))?)(?!\\w)");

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
			return state & ~RawLine.LINE_COMMENT &
					~(fence(state) != 0 ? RawLine.DIRECTIVE : 0);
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
		next |= BLOCK;
		if ((next & RawLine.DIRECTIVE) != 0) {
			return next;
		}
		int fence = goesOn ? fence(state) : 0;
		int from = last < 0 ? 0 : body(line, raw.start(last), line.length(),
				!goesOn);
		int text = from;
		while (text < line.length() && line.charAt(text) <= ' ') {
			++text;
		}
		if (line.startsWith(TICKS, text)) {
			String s = line.substring(from);
			fence = fence != 0
					? MarkdownRender.closes(s, TICKS) ? 0 : fence
					: !MarkdownRender.opens(s) ? 0
					: s.trim().equalsIgnoreCase(TICKS + "glsl") ? GLSL_FENCE
					: FENCE;
		}
		return next | fence;
	}

	/**
	 * Fills out with the colours of the comment that is token index of
	 * line; false if it is no doc comment.
	 */
	static boolean colour(LexedLine line, int index, LineTokens out) {
		String text = line.text();
		int start = line.start(index);
		int end = line.end(index);
		int state = line.state();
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
		int fence = goesOn && block ? fence(state) : 0;
		String s = text.substring(from, to);
		out.clear();
		if (fence == 0 || MarkdownRender.closes(s, TICKS)) {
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
		} else if (fence == GLSL_FENCE) {
			GlslSyntax.INSTANCE.lexLine(s, false, Syntax.TEXT_START, out);
		} else {
			out.add(0, s.length(), Style.STRING);
		}
		out.enclose(start, from, to, end, Style.COMMENT);
		return true;
	}

	/**
	 * The words of a doc comment, or of several one below the other, as
	 * they read once rendered: a line for each block of its Markdown and
	 * for each tag.
	 */
	public static String words(String comment) {
		StringBuilder words = new StringBuilder();
		for (MarkdownRender.Block block : MarkdownRender.blocks(
				markdown(comment, "", ": ", "\u2192 "), null)) {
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
	 * The Markdown of a doc comment without its marks; each tag starts a
	 * paragraph: a parameter's name between before and behind, or returns.
	 */
	public static String markdown(String comment, String before,
			String behind, String returns) {
		StringBuilder markdown = new StringBuilder();
		for (String line : comment.split("\r\n|\r|\n")) {
			line = MARKS.matcher(line.trim()).replaceFirst("");
			if (line.endsWith("*/")) {
				line = line.substring(0, line.length() - 2);
			}
			String s = line.trim();
			Matcher tag = TAG.matcher(s);
			if (tag.lookingAt()) {
				line = "\n" + (tag.group(2) != null
						? before + tag.group(2) + behind
						: tag.group(1) != null ? returns : "") +
						s.substring(tag.end()).trim();
			}
			markdown.append(line).append('\n');
		}
		return markdown.toString();
	}

	/**
	 * The first and last line of each doc comment of text that has its
	 * lines for itself and an end; lines of three slashes one below the
	 * other are one. Reads all of the text: not on the main thread.
	 */
	public static List<int[]> find(Text text) {
		List<int[]> found = new ArrayList<>();
		LineTokens tokens = new LineTokens();
		int state = Syntax.TEXT_START;
		int open = -1;
		int slashes = -2;
		Text.Cursor line = text.cursor(0);
		for (int n = 0, count = text.lineCount(); n < count; ++n) {
			String s = line.line();
			int next = GlslSyntax.INSTANCE.lexLine(s, n < count - 1, state,
					tokens);
			boolean goesOn = (next & BLOCK) == BLOCK;
			boolean alone = tokens.size() == 1 &&
					tokens.style(0) == Style.COMMENT;
			if (open >= 0) {
				if (!goesOn) {
					if (alone) {
						found.add(new int[]{open, n});
					}
					open = -1;
				}
			} else if (alone && (state & BLOCK) == 0 &&
					is(s, tokens.start(0), tokens.end(0))) {
				if (goesOn) {
					open = n;
				} else if (s.charAt(tokens.start(0) + 1) == '*') {
					if (s.endsWith("*/")) {
						found.add(new int[]{n, n});
					}
				} else if (slashes == n - 1) {
					found.get(found.size() - 1)[1] = slashes = n;
				} else {
					found.add(new int[]{n, slashes = n});
				}
			}
			state = next;
			line.next();
		}
		return found;
	}

	private static boolean isDoc(int state) {
		return (state & BLOCK) == BLOCK || state == LINE;
	}

	private static int fence(int state) {
		int bits = state & RawLine.DIRECTIVE;
		return bits >= FENCE ? bits : 0;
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
