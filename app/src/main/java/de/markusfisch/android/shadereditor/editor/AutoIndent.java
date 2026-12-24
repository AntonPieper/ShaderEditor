package de.markusfisch.android.shadereditor.editor;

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
		if (opens(s, caret, rules)) {
			indent.append(level);
		}
		return indent.toString();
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
				int behind = i + comment.length();
				// A doc comment stays one: its third character too.
				return behind < limit && DocComment.is(s, i, s.length())
						? behind + 1 : behind;
			}
			if (c != ' ' && c != '\t') {
				break;
			}
		}
		return i;
	}

	private static boolean opens(String s, int caret, Indentation rules) {
		int open = 0;
		boolean last = true;
		for (int i = caret; i-- > 0; ) {
			char c = s.charAt(i);
			if (c == ' ' || c == '\t') {
				continue;
			}
			if (last && rules.levelAfter().indexOf(c) > -1) {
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
