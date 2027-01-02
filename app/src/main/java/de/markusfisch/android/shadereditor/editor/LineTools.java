package de.markusfisch.android.shadereditor.editor;

import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document.Selection;

// What can be done to whole lines: those the selection touches, the caret's
// without one. A selection that ends at the start of a line does not take it,
// nor one from the end of a line to that of another the first.
// Every act replaces one block of lines, so it is one step for undo.
public final class LineTools {
	public enum Act {COMMENT, OUTDENT, INDENT, UP, DOWN}

	// What the row can offer for several lines. commentable is false for a
	// language without a line comment, and for blank lines alone.
	public record State(boolean commentable, boolean commented, boolean up,
			boolean down) {
	}

	private final Motion motion = new Motion();
	private final Document document;
	private final String sign;
	private final int tabWidth;

	// sign starts a line comment, null for none.
	public LineTools(Document document, String sign, int tabWidth) {
		this.document = document;
		this.sign = sign;
		this.tabWidth = tabWidth;
	}

	// Ctrl+/ comments the lines out and in, Alt+Up and Alt+Down move them;
	// null for another key.
	public static Act act(int keyCode, KeyEvent event) {
		if (event.isCtrlPressed()) {
			return !event.isAltPressed() &&
					(keyCode == KeyEvent.KEYCODE_SLASH ||
					event.getUnicodeChar(event.getMetaState() &
							KeyEvent.META_SHIFT_MASK) == '/')
					? Act.COMMENT : null;
		} else if (!event.isAltPressed() || event.isShiftPressed()) {
			return null;
		}
		return keyCode == KeyEvent.KEYCODE_DPAD_UP ? Act.UP
				: keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? Act.DOWN : null;
	}

	// What to say that act did; asked before it runs.
	public int said(Act act) {
		return switch (act) {
			case COMMENT -> commented() ? R.string.a11y_lines_commented_in
					: R.string.a11y_lines_commented_out;
			case OUTDENT -> R.string.a11y_lines_outdented;
			case INDENT -> R.string.a11y_lines_indented;
			case UP -> R.string.a11y_lines_moved_up;
			case DOWN -> R.string.a11y_lines_moved_down;
		};
	}

	// Null unless several lines of a text that can be edited are selected.
	public State state() {
		int first = first(), last = last();
		if (document.isReadOnly() || last == first) {
			return null;
		}
		Boolean commented = scan();
		return new State(commented != null, Boolean.TRUE.equals(commented),
				first > 0, last < document.text().lineCount() - 1);
	}

	public boolean commentable() {
		return scan() != null;
	}

	// Whether every line that says something is commented out.
	public boolean commented() {
		return Boolean.TRUE.equals(scan());
	}

	// Null where nothing can be commented. A doc comment's lines, "///",
	// are not commented out, so that they never come back as "/".
	private Boolean scan() {
		if (sign == null || document.isReadOnly()) {
			return null;
		}
		boolean any = false, docs = true;
		for (int line = first(), end = continued(); line <= end; ++line) {
			String s = document.text().line(line);
			int white = white(s);
			if (white == s.length()) {
				continue;
			} else if (!s.startsWith(sign, white)) {
				return false;
			}
			any = true;
			docs &= s.startsWith("///", white) && (s.length() == white + 3 ||
					"/*".indexOf(s.charAt(white + 3)) < 0);
		}
		return any ? !docs : null;
	}

	// Returns whether it changed the text.
	public boolean run(Act act) {
		Text text = document.text();
		int first = first();
		int last = act == Act.COMMENT ? continued() : last();
		if (document.isReadOnly() || act == Act.UP && first == 0 ||
				act == Act.DOWN && last == text.lineCount() - 1 ||
				act == Act.COMMENT && !commentable()) {
			return false;
		}
		int from = act == Act.UP ? first - 1 : first;
		int to = act == Act.DOWN ? last + 1 : last;
		List<String> old = block(from, to);
		List<String> lines = new ArrayList<>(old);
		switch (act) {
			case COMMENT -> lines = comment(old);
			case INDENT, OUTDENT -> {
				for (int i = 0; i < lines.size(); ++i) {
					String s = lines.get(i);
					lines.set(i, act == Act.OUTDENT
							? s.substring(upTo(s, tabWidth, true))
							: s.isEmpty() ? s : "\t" + s);
				}
			}
			case UP -> lines.add(lines.remove(0));
			case DOWN -> lines.add(0, lines.remove(lines.size() - 1));
		}
		int moved = act == Act.UP ? -1 : act == Act.DOWN ? 1 : 0;
		// Putting back the same text would still make a new selection, and
		// the handles of the one before would go.
		if (moved == 0 && lines.equals(old)) {
			return false;
		}
		int revision = document.revision();
		Selection selection = document.selection();
		replace(from, to, old, lines, moved, act);
		// Past an equal line only the selection moves.
		return revision != document.revision() ||
				!selection.equals(document.selection());
	}

	// Puts lines in the place of old, those from from to to, and keeps the
	// same selected: moved by lines, else shifted with their text.
	private void replace(int from, int to, List<String> old,
			List<String> lines, int moved, Act act) {
		Text text = document.text();
		Selection selection = document.selection();
		int[] ends = {selection.anchor(), selection.head()};
		int[] line = new int[2];
		int[] column = new int[2];
		for (int i = 0; i < 2; ++i) {
			line[i] = text.lineOf(ends[i]);
			column[i] = ends[i] - text.lineStart(line[i]);
			if (moved != 0 && line[i] < first()) {
				// In the line before, which does not go along.
				line[i] = first();
				column[i] = 0;
			}
			if (moved != 0 || line[i] < from || line[i] > to) {
				continue;
			}
			String is = lines.get(line[i] - from);
			int was = column[i];
			column[i] = shifted(old.get(line[i] - from), is, was, act);
			// The end of a selection of several lines does not come to the
			// start of its line, which would leave that out.
			if (was > 0 && ends[i] == selection.end() &&
					line[i] > text.lineOf(selection.start())) {
				column[i] = Math.max(Math.min(1, is.length()), column[i]);
			}
		}
		StringBuilder joined = new StringBuilder(lines.get(0));
		for (int i = 1; i < lines.size(); ++i) {
			joined.append('\n').append(lines.get(i));
		}
		document.beginBatch();
		boolean put = document.replace(text.lineStart(from),
				text.lineStart(to) + text.line(to).length(), Text.of(joined));
		text = document.text();
		for (int i = 0; put && i < 2; ++i) {
			int at = line[i] + moved;
			ends[i] = at < text.lineCount()
					? text.lineStart(at) + column[i] : text.length();
		}
		if (put) {
			document.select(ends[0], ends[1]);
		}
		document.endBatch();
	}

	// Where column of was is in is.
	private static int shifted(String was, String is, int column, Act act) {
		int same = 0;
		while (act == Act.COMMENT && same < was.length() && same < is.length() &&
				was.charAt(same) == is.charAt(same)) {
			++same;
		}
		int by = is.length() - was.length();
		if (column < same || column == same && (by < 0 || column == 0)) {
			return column;
		}
		return Math.max(same, column + by);
	}

	// Puts the sign at the least indent of the lines, or takes it from
	// each, which is the exact way back.
	private List<String> comment(List<String> lines) {
		boolean out = !commented();
		int least = Integer.MAX_VALUE;
		for (String s : lines) {
			if (!blank(s)) {
				least = Math.min(least, column(s, white(s)));
			}
		}
		List<String> changed = new ArrayList<>();
		for (String s : lines) {
			int at = out ? upTo(s, least, false) : white(s);
			changed.add(blank(s) ? s : s.substring(0, at) + (out
					? sign + (oneSlash(s, at) ? " " : "") + s.substring(at)
					: s.substring(behindSign(s, at))));
		}
		return changed;
	}

	// Where the line goes on behind the sign at at, past the blank that
	// comment out put before a single '/'.
	private int behindSign(String s, int at) {
		int behind = at + sign.length();
		return s.startsWith(" ", behind) && oneSlash(s, behind)
				? behind + 1
				: behind;
	}

	// Whether a single '/' comes after the blanks at at: without a blank
	// before it, the sign and it would be read as a doc comment's.
	private static boolean oneSlash(String s, int at) {
		while (s.startsWith(" ", at) || s.startsWith("\t", at)) {
			++at;
		}
		return s.startsWith("/", at) && !s.startsWith("//", at) &&
				!s.startsWith("/*", at);
	}

	private List<String> block(int from, int to) {
		List<String> lines = new ArrayList<>();
		for (int line = from; line <= to; ++line) {
			lines.add(document.text().line(line));
		}
		return lines;
	}

	private int first() {
		Text text = document.text();
		Selection selection = document.selection();
		int start = selection.start(), end = selection.end();
		int first = text.lineOf(start), last = text.lineOf(end);
		// Between two empty lines it is the first that is taken.
		return last > first && start == motion.lineEnd(text, start) &&
				end == motion.lineEnd(text, end) &&
				(start > text.lineStart(first) || end > text.lineStart(last))
				? first + 1 : first;
	}

	private int last() {
		Text text = document.text();
		Selection selection = document.selection();
		int last = text.lineOf(selection.end());
		return !selection.isEmpty() && last > first() &&
				selection.end() == text.lineStart(last) ? last - 1 : last;
	}

	// The last line with those a '\' at its end takes along.
	private int continued() {
		Text text = document.text();
		int last = last();
		while (last + 1 < text.lineCount() && text.line(last).endsWith("\\")) {
			++last;
		}
		return last;
	}

	private static int white(String s) {
		int i = 0;
		while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) {
			++i;
		}
		return i;
	}

	private static boolean blank(String s) {
		return white(s) == s.length();
	}

	// The column after the first count characters of white space.
	private int column(String s, int count) {
		int column = 0;
		for (int i = 0; i < count; ++i) {
			column += s.charAt(i) == '\t' ? tabWidth - column % tabWidth : 1;
		}
		return column;
	}

	// How much of the white space of s reaches column; a tab that goes past
	// it is taken if past says so.
	private int upTo(String s, int column, boolean past) {
		int i = 0;
		for (int at = 0, end = white(s); i < end && at < column; ++i) {
			at += s.charAt(i) == '\t' ? tabWidth - at % tabWidth : 1;
			if (at > column && !past) {
				break;
			}
		}
		return i;
	}
}
