package de.markusfisch.android.shadereditor.markdown;

import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Indentation;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.LexedLine;
import de.markusfisch.android.shadereditor.syntax.LineTokens;
import de.markusfisch.android.shadereditor.syntax.PlainSyntax;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * Markdown as the editor colours it: what {@link MarkdownRender} renders,
 * read with its patterns, one line at a time. So emphasis or a link that
 * goes on over a line end has no colour. In a file of its own the marks of
 * headings and emphasis are pale beside their words; in a comment both have
 * one colour. Only fences cross lines; the
 * state of a line says which one is open.
 */
public final class MarkdownSyntax implements Syntax {
	public static final MarkdownSyntax INSTANCE = new MarkdownSyntax();

	// A longer line keeps the colour of its block, and nothing in it: the
	// search for closing marks takes more than the square of the length.
	static final int LONG = 1024;
	// A state of this bit is a ``` fence of GLSL, with GlslSyntax's state
	// below it. Others are 1 + its character + 2 * (its length - 3).
	private static final int GLSL = 0x80;
	private static final int LONGEST_FENCE = 64;
	// Deep, so that a link to a folder above is one, as it mostly is.
	private static final ProjectPath FILE = ProjectPath.parse(
			"a/b/c/d/e/f/g/h.md").value();

	private static final Style HEADING = Style.KEYWORD;
	private static final Style MARK = Style.KEYWORD;
	private static final Style STRESS = Style.CONTROL_FLOW;
	private static final Style CODE = Style.STRING;
	private static final Style LINK = Style.BUILTIN_FUNCTION;
	private static final Style ADDRESS = Style.COMMENT;
	private static final Style QUOTE = Style.COMMENT;
	private static final Style FENCE_LINE = Style.COMMENT;

	private MarkdownSyntax() {
	}

	@Override
	public int lexLine(CharSequence line, boolean breakFollows, int state,
			LineTokens out) {
		String s = line.toString();
		if (s.endsWith("\r")) {
			s = s.substring(0, s.length() - 1);
		}
		out.clear();
		int next = state == TEXT_START ? text(s, null, out) : fenced(s, state, out);
		return breakFollows ? next : TEXT_START;
	}

	private static int fenced(String s, int state, LineTokens out) {
		boolean glsl = (state & GLSL) != 0;
		char c = !glsl && ((state - 1) & 1) != 0 ? '~' : '`';
		int length = glsl ? 3 : ((state - 1) >> 1) + 3;
		StringBuilder fence = new StringBuilder();
		while (fence.length() < length) {
			fence.append(c);
		}
		if (MarkdownRender.closes(s, fence.toString())) {
			add(out, 0, s.length(), FENCE_LINE);
			return TEXT_START;
		}
		if (!glsl) {
			add(out, 0, s.length(), CODE);
			return state;
		}
		// Its "." before a line break is not kept: there is no bit for it.
		return GLSL | (GlslSyntax.INSTANCE.lexLine(s, true,
				state & ~GLSL, out) & ~GLSL);
	}

	/**
	 * Adds the colours of s, a line outside of fences, tried as
	 * MarkdownRender.blocks does; base is that of plain words, null for
	 * none. Returns the state behind it.
	 */
	public static int text(String s, Style base, LineTokens out) {
		// A byte order mark is not text.
		int from = s.startsWith("\uFEFF") ? 1 : 0;
		String t = s.substring(from);
		int n = s.length();
		Matcher m;
		if ((m = MarkdownRender.FENCE.matcher(t)).matches()) {
			add(out, from, n, FENCE_LINE);
			String fence = m.group(2);
			if (fence.equals("```") && t.substring(m.end(2)).trim()
					.equalsIgnoreCase("glsl")) {
				return GLSL;
			}
			return 1 + (fence.charAt(0) == '~' ? 1 : 0) +
					2 * (Math.min(LONGEST_FENCE, fence.length()) - 3);
		} else if ((m = MarkdownRender.HEADING.matcher(t)).matches()) {
			boolean comment = base == Style.DOC;
			int words = comment ? from : m.start(2) < 0 ? n
					: from + m.start(2);
			add(out, from, words, Style.MARKUP);
			inline(s, words, comment ? HEADING : Style.HEADING, true,
					comment, out);
		} else if (n <= LONG && MarkdownRender.RULE.matcher(t).matches()) {
			add(out, from, n, MARK);
		} else if ((m = MarkdownRender.QUOTE.matcher(t)).matches()) {
			add(out, from, from + m.start(1), QUOTE);
			inline(s, from + m.start(1), QUOTE, false,
					base == Style.DOC, out);
		} else if ((m = MarkdownRender.ITEM.matcher(t)).matches()) {
			int marker = from + m.end(1);
			int end = marker;
			while (end < n && s.charAt(end) != ' ' && s.charAt(end) != '\t') {
				++end;
			}
			add(out, marker, end, base == Style.DOC ? MARK : Style.BULLET);
			inline(s, end, base, false, base == Style.DOC, out);
		} else {
			inline(s, from, base, false, base == Style.DOC, out);
		}
		return TEXT_START;
	}

	/** Adds the colours of the words of s from from on, no block. */
	public static void words(String s, int from, Style base,
			LineTokens out) {
		inline(s, from, base, false, base == Style.DOC, out);
	}

	// The inline Markdown of s from from on. base colours what has no
	// colour of its own, null for none; fixed keeps it for emphasis too.
	private static void inline(String s, int from, Style base, boolean fixed,
			boolean comment, LineTokens out) {
		if (s.length() > LONG) {
			add(out, from, s.length(), base);
		} else {
			scan(s.substring(from), from, base, fixed, comment, out);
		}
	}

	// As MarkdownRender.inline reads s, which starts at offset of the line.
	private static void scan(String s, int offset, Style base, boolean fixed,
			boolean comment, LineTokens out) {
		int n = s.length();
		// Where base is coloured up to.
		int done = 0;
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
					MarkdownRender.PUNCTUATION.indexOf(s.charAt(i + 1)) > -1) {
				i += 2;
			} else if (c == '`' && (close = MarkdownRender.ticks(s, run,
					run - i)) > -1) {
				add(out, offset + done, offset + i, base);
				int end = close + run - i;
				add(out, offset + i, offset + end, CODE);
				done = i = end;
			} else if ((c == '[' || c == '!' && i + 1 < n &&
					s.charAt(i + 1) == '[') &&
					(close = MarkdownRender.bracket(s,
							c == '!' ? i + 1 : i)) > -1 &&
					(m = MarkdownRender.LINK_END.matcher(s)
							.region(close + 1, n)).lookingAt()) {
				int label = c == '!' ? i + 2 : i + 1;
				boolean linked = MarkdownRender.target(m.group(1), FILE) !=
						null;
				add(out, offset + done, offset + i, base);
				add(out, offset + i, offset + label,
						linked ? ADDRESS : base);
				scan(s.substring(label, close), offset + label,
						linked ? LINK : base, linked || fixed, comment, out);
				add(out, offset + close, offset + m.end(),
						linked ? ADDRESS : base);
				done = i = m.end();
			} else if ((c == '*' || c == '_') && run < n &&
					!Character.isWhitespace(s.charAt(run)) &&
					(c == '*' && !comment || i == 0 ||
							!Character.isLetterOrDigit(s.charAt(i - 1))) &&
					(close = MarkdownRender.closer(s, run, c, run - i,
							comment)) > -1) {
				Style style = fixed ? base
						: comment || run - i == 1 ? STRESS : Style.STRONG;
				Style mark = comment ? style : Style.MARKUP;
				add(out, offset + done, offset + i, base);
				add(out, offset + i, offset + run, mark);
				scan(s.substring(run, close), offset + run, style, fixed,
						comment, out);
				int end = close + run - i;
				add(out, offset + close, offset + end, mark);
				done = i = end;
			} else {
				i = c == '*' || c == '_' || c == '`' ? run : i + 1;
			}
		}
		add(out, offset + done, offset + n, base);
	}

	private static void add(LineTokens out, int start, int end, Style style) {
		if (style != null && start < end) {
			out.add(start, end, style);
		}
	}

	@Override
	public void complete(LexedLine line, int column, int lineStart,
			Knowledge known, boolean current, List<String> extraWords,
			Offer offer) {
		offer.offer(Collections.emptyList(), 0);
	}

	@Override
	public boolean wraps() {
		return true;
	}

	@Override
	public Indentation indentation() {
		return PlainSyntax.INSTANCE.indentation();
	}
}
