package de.markusfisch.android.shadereditor.editor;

import de.markusfisch.android.shadereditor.editor.Document.Change;
import de.markusfisch.android.shadereditor.editor.Document.Selection;
import de.markusfisch.android.shadereditor.syntax.Indentation;

// The commands keys and gestures map to. Moves up and down aim at the column
// the first of them started from, until the selection, the text or the tab
// width changes. Deleting a character, a line break or an indentation at the
// caret is typing, for undo.
public final class EditCommands {
	private final Document document;
	private final Motion motion;
	private int tabWidth = 4;
	private Indentation indentation = Indentation.C;
	// Null but where something else is done.
	private Runnable enter;
	// The column of a run of vertical moves, while the selection is the
	// one the last of them made. The document makes a new selection for
	// every change, and undo, which restores an old one, a new revision.
	private int wantedColumn;
	private float wantedX;
	private Selection wantedSelection;
	// Null where each line is one row.
	private Rows rows;
	// Null where nothing is written in as something else.
	private Pages pages;
	private int wantedRevision;

	public EditCommands(Document document) {
		this(document, new Motion());
	}

	public EditCommands(Document document, Motion motion) {
		this.document = document;
		this.motion = motion;
	}

	public void setTabWidth(int tabWidth) {
		this.tabWidth = tabWidth;
		wantedSelection = null;
	}

	public void setRows(Rows rows) {
		this.rows = rows;
		wantedSelection = null;
	}

	public void setPages(Pages pages) {
		this.pages = pages;
	}

	public void setIndentation(Indentation indentation) {
		this.indentation = indentation;
	}

	// With a selection, to its start.
	public void moveBackward(boolean extend) {
		Selection selection = document.selection();
		moveTo(extend || selection.isEmpty()
				? motion.previousChar(document.text(), selection.head())
				: selection.start(), extend, false);
	}

	// With a selection, to its end.
	public void moveForward(boolean extend) {
		Selection selection = document.selection();
		moveTo(extend || selection.isEmpty()
				? motion.nextChar(document.text(), selection.head())
				: selection.end(), extend, true);
	}

	public void moveWordBackward(boolean extend) {
		moveTo(motion.previousWord(document.text(), head()), extend, false);
	}

	public void moveWordForward(boolean extend) {
		moveTo(motion.nextWord(document.text(), head()), extend, true);
	}

	// Past the first line to the start of the text, past the last to its end.
	public void moveLines(int count, boolean extend) {
		Text text = document.text();
		int head = head();
		boolean goesOn = document.selection() == wantedSelection &&
				document.revision() == wantedRevision;
		if (rows != null) {
			float x = goesOn ? wantedX : rows.x(head);
			int row = rows.row(head, count);
			moveTo(row > -1 ? rows.at(row, x) : count < 0 ? 0
					: text.length(), extend, count > 0);
			wantedX = x;
			wantedSelection = document.selection();
			wantedRevision = document.revision();
			return;
		}
		int column = goesOn
				? wantedColumn
				: motion.column(text, head, tabWidth);
		if (pages != null) {
			wantedX = goesOn ? wantedX : pages.x(head);
			int to = pages.beside(head, count, wantedX);
			if (to > -1) {
				wantedColumn = goesOn ? wantedColumn : pages.column(wantedX);
				moveTo(to, extend, count > 0);
				wantedSelection = document.selection();
				wantedRevision = document.revision();
				return;
			}
		}
		int line = document.lineAfter(text.lineOf(head), count);
		int target;
		if (line < 0) {
			target = 0;
		} else if (line >= text.lineCount()) {
			target = text.length();
		} else {
			target = motion.offsetAt(text, line, column, tabWidth);
		}
		moveTo(target, extend, count > 0);
		wantedColumn = column;
		wantedSelection = document.selection();
		wantedRevision = document.revision();
	}

	public void moveToLineStart(boolean extend) {
		int edge = pages != null ? pages.edge(head(), false) : -1;
		if (edge > -1) {
			moveTo(edge, extend, false);
			return;
		}
		moveTo(rows != null ? rows.row(head(), 0)
				: motion.lineStart(document.text(), head()), extend, false);
	}

	// In a row that another of its line follows, before its last character,
	// as in the platform's text fields: behind it is the next row.
	public void moveToLineEnd(boolean extend) {
		Text text = document.text();
		int edge = pages != null ? pages.edge(head(), true) : -1;
		if (edge > -1) {
			moveTo(edge, extend, true);
			return;
		}
		int next = rows != null ? rows.row(head(), 1) : -1;
		moveTo(next > -1 ? motion.previousChar(text, next)
				: motion.lineEnd(text, head()), extend, true);
	}

	public void moveToStart(boolean extend) {
		moveTo(0, extend, false);
	}

	public void moveToEnd(boolean extend) {
		moveTo(document.text().length(), extend, true);
	}

	public void selectAll() {
		document.select(0, document.text().length());
	}

	public void deleteBackward() {
		int head = head();
		if (!deleteSelection() && head > 0) {
			Text text = document.text();
			int from = motion.previousChar(text, head);
			if (!document.hides(from, head)) {
				document.type(from, motion.nextChar(text, from), Text.EMPTY);
			}
		}
	}

	public void deleteForward() {
		int head = head();
		if (!deleteSelection() && head < document.text().length()) {
			Text text = document.text();
			int to = motion.nextChar(text, head);
			if (!document.hides(head, to)) {
				document.type(motion.previousChar(text, to), to, Text.EMPTY);
			}
		}
	}

	public void deleteWordBackward() {
		int head = head();
		if (!deleteSelection()) {
			int from = motion.previousWord(document.text(), head);
			if (!document.hides(from, head)) {
				document.replace(from, head, Text.EMPTY);
			}
		}
	}

	public void deleteWordForward() {
		int head = head();
		if (!deleteSelection()) {
			int to = motion.nextWord(document.text(), head);
			if (!document.hides(head, to)) {
				document.replace(head, to, Text.EMPTY);
			}
		}
	}

	/** What Enter does in place of this, as in a text of prose. */
	public void setEnter(Runnable enter) {
		this.enter = enter;
	}

	public void enter() {
		if (enter != null) {
			enter.run();
			return;
		}
		if (document.entered() || document.makeRoom(Text.of("\n"))) {
			return;
		}
		Selection selection = document.selection();
		int start = selection.start();
		int end = selection.end();
		Change doc = AutoIndent.docBreak(document.text(), start, end,
				indentation);
		if (doc != null) {
			// Not typing, so that one undo takes back this alone.
			document.replace(doc.start(),
					doc.start() + doc.removed().length(), doc.inserted());
			return;
		}
		document.type(start, end, Text.of("\n" + AutoIndent.indentAfterBreak(
				document.text(), start, end, "\t", indentation)));
	}

	// A selection within a line is replaced by a level; one over several lines
	// indents each line, and an empty line stays empty.
	public void indent() {
		Text text = document.text();
		Selection selection = document.selection();
		int start = selection.start();
		if (text.lineOf(start) == text.lineOf(selection.end())) {
			document.type(start, selection.end(), Text.of("\t"));
			return;
		}
		shiftLines("\t");
	}

	// A key of the strip that opens a pair puts it around the selection,
	// which stays selected. A "{" around whole lines stands in a line of
	// its own before them, they go a level deeper, its "}" comes after
	// them at the first line's indent, and the caret stays before the "{".
	// False, and nothing done, without a selection or for another key.
	public boolean wrap(String key) {
		int pair = key.length() == 1 ? "{([".indexOf(key) : -1;
		Selection selection = document.selection();
		if (pair < 0 || selection.isEmpty()) {
			return false;
		}
		String close = "})]".substring(pair, pair + 1);
		Text text = document.text();
		int start = selection.start();
		int end = selection.end();
		int first = text.lineOf(start);
		int last = text.lineOf(end);
		if (last > first && end == text.lineStart(last)) {
			--last;
		}
		String line = text.line(first);
		int indent = 0;
		while (indent < line.length() && (line.charAt(indent) == ' ' ||
				line.charAt(indent) == '\t')) {
			++indent;
		}
		int lineStart = text.lineStart(first);
		document.beginBatch();
		if (pair == 0 && start <= lineStart + indent &&
				end >= text.lineStart(last) + text.line(last).length() &&
				!text.substring(start, end).isBlank()) {
			String white = line.substring(0, indent);
			shiftLines("\t");
			text = document.text();
			int after = text.lineStart(last) + text.line(last).length();
			document.replace(after, after, Text.of("\n" + white + close));
			document.replace(lineStart, lineStart,
					Text.of(white + key + "\n"));
			document.select(lineStart + indent, lineStart + indent);
		} else {
			document.replace(end, end, Text.of(close));
			document.replace(start, start, Text.of(key));
			document.select(selection.anchor() + 1, selection.head() + 1);
		}
		document.endBatch();
		return true;
	}

	// The white space before the first tab stop of each line.
	public void unindent() {
		shiftLines(null);
	}

	// A word offered replaces what was typed of it, so it is heard whole, and
	// the rest of the name behind the caret, as on keyboards; no "(" before
	// one. False, and nothing done, unless typed before an empty selection.
	public boolean complete(String word, int typed) {
		Selection selection = document.selection();
		Text text = document.text();
		int head = selection.head(), start = head - typed;
		if (typed < 1 || start < 0 || !selection.isEmpty() ||
				!word.startsWith(text.substring(start, head))) {
			return false;
		}
		String rest = text.substring(head, motion.lineEnd(text, head));
		int end = nameEnd(rest, 0);
		document.replace(start, head + end, Text.of(rest.startsWith("(", end)
				? word.replace("(", "") : word));
		return true;
	}

	// Where the run of name characters from offset on ends.
	public static int nameEnd(CharSequence s, int offset) {
		while (offset < s.length() && (s.charAt(offset) == '_' ||
				Character.isLetterOrDigit(s.charAt(offset)))) {
			++offset;
		}
		return offset;
	}

	// Unindents if level is null. An end of the selection at the start of a
	// line stays there; one inside a line moves with its text.
	private void shiftLines(String level) {
		Text text = document.text();
		Selection selection = document.selection();
		int first = text.lineOf(selection.start());
		int last = text.lineOf(selection.end());
		if (last > first && selection.end() == text.lineStart(last)) {
			--last;
		}
		int anchorLine = text.lineOf(selection.anchor());
		int headLine = text.lineOf(selection.head());
		int anchor = selection.anchor() - text.lineStart(anchorLine);
		int head = selection.head() - text.lineStart(headLine);
		StringBuilder shifted = new StringBuilder();
		boolean changed = false;
		for (int line = first; line <= last; ++line) {
			String s = text.line(line);
			if (line > first) {
				shifted.append('\n');
			}
			int added;
			if (level != null) {
				added = s.isEmpty() ? 0 : level.length();
				shifted.append(added > 0 ? level : "").append(s);
			} else {
				added = -leadingLevel(s);
				shifted.append(s, -added, s.length());
			}
			changed |= added != 0;
			if (line == anchorLine) {
				anchor = shift(anchor, added);
			}
			if (line == headLine) {
				head = shift(head, added);
			}
		}
		if (!changed) {
			return;
		}
		document.beginBatch();
		if (document.replace(text.lineStart(first),
				text.lineStart(last) + text.line(last).length(),
				Text.of(shifted))) {
			text = document.text();
			document.select(text.lineStart(anchorLine) + anchor,
					text.lineStart(headLine) + head);
		}
		document.endBatch();
	}

	// Returns the length of the white space before the first tab stop.
	private int leadingLevel(String s) {
		int i = 0;
		for (int column = 0; i < s.length() && column < tabWidth; ++i) {
			char c = s.charAt(i);
			if (c == '\t') {
				column = tabWidth;
			} else if (c == ' ') {
				++column;
			} else {
				break;
			}
		}
		return i;
	}

	private static int shift(int column, int added) {
		return column == 0 ? 0 : Math.max(0, column + added);
	}
	private boolean deleteSelection() {
		Selection selection = document.selection();
		if (selection.isEmpty()) {
			return false;
		}
		document.replace(selection.start(), selection.end(), Text.EMPTY);
		return true;
	}

	private int head() {
		return document.selection().head();
	}

	private void moveTo(int offset, boolean extend, boolean forward) {
		document.move(extend ? document.selection().anchor() : offset,
				offset, forward);
	}
}
