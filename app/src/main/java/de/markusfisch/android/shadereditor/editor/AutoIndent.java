package de.markusfisch.android.shadereditor.editor;

import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Document.Change;
import de.markusfisch.android.shadereditor.syntax.DocComment;
import de.markusfisch.android.shadereditor.syntax.Indentation;
import de.markusfisch.android.shadereditor.syntax.Style;

// The indentation of a new line: the white space that starts the line, the line
// comment inside a commented line, and one more level after a character that
// opens one, for C '{', an operator or a parenthesis.
public final class AutoIndent {
	// The characters of the longest block a typed closer finds the start of,
	// line breaks among them: some 400 lines of code.
	static final int BLOCK = 1 << 14;

	private static final Pattern COMMENT = Pattern.compile(
			"//.*|/\\*.*?(\\*/|$)");

	private AutoIndent() {
	}

	public static String indentAfterBreak(Text text, int from, int to,
			String level, Indentation rules) {
		int line = text.lineOf(from);
		int start = text.lineStart(line);
		String s = text.line(line);
		int caret = from - start;
		StringBuilder indent = new StringBuilder();
		indent.append(s, 0, copiedEnd(s, caret, to - start,
				rules.lineComment()));
		// What a comment says is no code.
		String code = s.substring(0, caret);
		if (opens(rules.lineComment() == null ? code
				: COMMENT.matcher(code).replaceAll(""), rules)) {
			indent.append(level);
		}
		return indent.toString();
	}

	// What a line break typed over from to to does in a doc comment, or null
	// if there is none before from: the next line starts with the marks of
	// this one, and a line without words loses its marks instead.
	public static Change docBreak(Text text, int from, int to,
			Indentation rules) {
		int line = text.lineOf(from);
		int start = text.lineStart(line);
		String s = text.line(line);
		int white = indentEnd(s);
		int marks = white + 3;
		String mark;
		boolean opener = false;
		if (rules.lineComment() == null) {
			return null;
		} else if (DocComment.is(s, white, s.length())) {
			opener = s.charAt(white + 1) == '*';
			mark = opener ? " *" : s.substring(white, marks);
		} else if (goesOnBlock(text, line, s, white)) {
			marks = white + 1;
			mark = "*";
		} else {
			return null;
		}
		int caret = from - start;
		if (caret < marks || (!mark.startsWith("/") &&
				s.substring(0, caret).contains("*/"))) {
			return null;
		}
		if (from == to && !opener && s.substring(marks).trim().isEmpty()) {
			return new Change(start + white,
					text.slice(start + white, start + s.length()), Text.EMPTY);
		}
		boolean spaced = to < text.length() &&
				" \t".contains(text.substring(to, to + 1));
		return new Change(from, text.slice(from, to), Text.of("\n" +
				s.substring(0, white) + mark + (spaced ? "" : " ")));
	}

	// Whether s, a line, starts with the star of a doc comment's block, as all
	// lines between it and the one that opens the block do.
	private static boolean goesOnBlock(Text text, int line, String s,
			int star) {
		if (!s.startsWith("*", star) || (star + 1 < s.length() &&
				s.charAt(star + 1) > ' ')) {
			return false;
		}
		while (line-- > 0) {
			String above = text.line(line).trim();
			if (above.contains("*/") || !above.startsWith("*")) {
				return above.startsWith("/*") && !above.contains("*/") &&
						DocComment.is(above, 0, above.length());
			}
		}
		return false;
	}

	// The change that gives the closer typed at offset at, the first thing
	// in its line, the indent of the line its opener stands in, or null:
	// the indent is right, the character closes nothing, or it or the
	// opener is in a comment or a string. The opener is searched upwards,
	// no further than BLOCK characters, so that a key costs the same in any
	// length of text, and only the lines that hold one of the pair are
	// lexed.
	public static Change closingIndent(Text text, int at, LineStyles styles) {
		String blocks = styles.syntax().indentation().blocks();
		int line = text.lineOf(at);
		int start = text.lineStart(line);
		String s = text.line(line);
		int column = at - start;
		int pair = column < s.length() ? blocks.indexOf(s.charAt(column)) : -1;
		if (pair < 1 || (pair & 1) == 0 || indentEnd(s) != column ||
				quoted(styles.runs(line), 0, column)) {
			return null;
		}
		char open = blocks.charAt(pair - 1);
		char close = blocks.charAt(pair);
		int depth = 0;
		for (int n = line, left = BLOCK; n-- > 0; ) {
			String t = text.line(n);
			left -= t.length() + 1;
			if (left < 0) {
				return null;
			}
			if (t.indexOf(open) < 0 && t.indexOf(close) < 0) {
				continue;
			}
			LineStyles.Runs runs = styles.runs(n);
			for (int i = t.length(), run = runs.size(); i-- > 0; ) {
				char c = t.charAt(i);
				if (c != open && c != close) {
					continue;
				}
				// The last run that starts at or before i.
				while (run > 0 && (run == runs.size() || runs.start(run) > i)) {
					--run;
				}
				if (quoted(runs, run, i)) {
					continue;
				}
				if (c == close) {
					++depth;
				} else if (depth-- == 0) {
					String indent = t.substring(0, indentEnd(t));
					String had = s.substring(0, column);
					return had.equals(indent) ? null : new Change(start,
							Text.of(had), Text.of(indent));
				}
			}
		}
		return null;
	}

	private static int indentEnd(String s) {
		int i = 0;
		while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) {
			++i;
		}
		return i;
	}

	// Whether the character at i, in no run before run, is in a comment or
	// a string.
	private static boolean quoted(LineStyles.Runs runs, int run, int i) {
		// The runs of a doc comment have the colours of its words.
		int token = runs.line().indexAt(i);
		if (token > -1 && runs.line().style(token) == Style.COMMENT) {
			return true;
		}
		for (int j = run; j < runs.size() && runs.start(j) <= i; ++j) {
			if (i < runs.end(j)) {
				Style style = runs.style(j);
				return style == Style.COMMENT || style == Style.STRING;
			}
		}
		return false;
	}

	// Returns the end of the start of s that the new line repeats.
	private static int copiedEnd(String s, int caret, int limit,
			String comment) {
		int end = Math.min(limit, s.length());
		int i = 0;
		for (; i < end; ++i) {
			char c = s.charAt(i);
			if (comment != null && caret < s.length() &&
					s.startsWith(comment, i) &&
					i + comment.length() <= limit) {
				return i + comment.length();
			}
			if (c != ' ' && c != '\t') {
				break;
			}
		}
		return i;
	}

	private static boolean opens(String s, Indentation rules) {
		int open = 0;
		boolean last = true;
		for (int i = s.length(); i-- > 0; ) {
			char c = s.charAt(i);
			if (c == ' ' || c == '\t') {
				continue;
			}
			// The slash that ends a comment of lines before is no operator.
			if (last && rules.levelAfter().indexOf(c) > -1 &&
					!s.startsWith("*/", i - 1)) {
				++open;
			}
			last = false;
			if (rules.opening().indexOf(c) > -1) {
				++open;
			} else if (rules.closing().indexOf(c) > -1) {
				--open;
			}
		}
		return open > 0;
	}
}
