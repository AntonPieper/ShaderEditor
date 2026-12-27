package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Unsaved text merged with what another app stored: what both have alike
 * stays, and where they differ stand Git's marks round the lines of each.
 * No text before both is kept, so every difference is a conflict. The text
 * is the only state: the last mark names the stored version, and as long
 * as there is one, no save writes the text.
 */
public final class StoredMerge {
	private static final String END = ">>>>>>> ";
	private static final String MARK = END + "storage ";
	// Of the characters it changes. Undo drops steps beyond four million,
	// and has to lead back also once all is decided.
	private static final int MOST = 1_000_000;

	private StoredMerge() {
	}

	/** What ends the marks of a merge of text that is open, or null. */
	public static String open(Text text) {
		Text.Cursor lines = text.cursor(0);
		do {
			String line = lines.line();
			if (line.startsWith(MARK) && line.substring(MARK.length())
					.matches("[0-9a-f]{12}")) {
				return line.substring(END.length());
			}
		} while (lines.next());
		return null;
	}

	/** Whether changes are those of a merge, which bring its marks. */
	static boolean isMade(List<Document.Change> changes) {
		for (Document.Change change : changes) {
			if (open(change.inserted()) != null) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The changes, one after the other, that merge mine with stored, which
	 * is at revision. Of a merge that is open in mine, what is decided stays
	 * and the rest is as our side has it. Null where they are not merged: a
	 * mark stands where they differ, so that nobody could tell the sides, or
	 * too much does.
	 */
	static List<Document.Change> changes(Text mine, Text stored,
			String revision) {
		List<Document.Change> changes = new ArrayList<>();
		Document merged = new Document(mine);
		merged.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text before) {
				changes.add(change);
			}
		});
		for (String name; (name = open(merged.text())) != null; ) {
			Conflicts open = Conflicts.of(merged.text(), name);
			if (open.count() == 0) {
				return null;
			}
			open.decide(merged, 0, open.count(), Conflicts.Side.OURS, false);
		}
		List<String> ours = lines(merged.text());
		List<String> theirs = lines(stored);
		List<LineMerge.Hunk> hunks = LineMerge.hunks(ours, theirs);
		if (hunks == null) {
			return null;
		}
		// Whatever a store calls its revisions.
		String end = MARK + ProjectFiles.revision(revision.getBytes(
				StandardCharsets.UTF_8)).substring(7, 19);
		Collections.reverse(hunks);
		for (LineMerge.Hunk hunk : hunks) {
			// The last line has no end: a side without it would leave the one
			// before with one.
			int also = hunk.end() == ours.size() &&
					(hunk.start() == hunk.end() || hunk.from() == hunk.to())
					? 1 : 0;
			if (!mark(merged, ours.subList(hunk.start() - also, hunk.end()),
					theirs.subList(hunk.from() - also, hunk.to()),
					hunk.start() - also, end)) {
				return null;
			}
		}
		int size = 0;
		for (Document.Change change : changes) {
			size += change.removed().length() + change.inserted().length();
			if (size > MOST) {
				return null;
			}
		}
		return changes;
	}

	private static List<String> lines(Text text) {
		List<String> lines = new ArrayList<>(text.lineCount());
		Text.Cursor cursor = text.cursor(0);
		do {
			lines.add(cursor.line());
		} while (cursor.next());
		return lines;
	}

	// Put marks round ours, the lines from start on, and theirs behind.
	private static boolean mark(Document merged, List<String> ours,
			List<String> theirs, int start, String endMark) {
		List<String> lines = new ArrayList<>();
		lines.add("<<<<<<< yours");
		lines.addAll(ours);
		lines.add("=======");
		lines.addAll(theirs);
		lines.add(endMark);
		for (int i = 1; i < lines.size() - 1; ++i) {
			if (i != ours.size() + 1 && Conflicts.mark(lines.get(i)) != 0) {
				return false;
			}
		}
		Text text = merged.text();
		int end = start + ours.size();
		// Never put in between: at a caret in folded lines the document
		// would make room for it.
		if (at(text, start) == at(text, end)) {
			if (start > 0) {
				lines.add(0, text.line(--start));
			} else if (end < text.lineCount()) {
				lines.add(text.line(end++));
			}
		}
		if (end < text.lineCount()) {
			lines.add("");
		}
		return merged.replace(at(text, start), at(text, end),
				Text.ofLines(lines));
	}

	private static int at(Text text, int line) {
		return line < text.lineCount() ? text.lineStart(line) : text.length();
	}
}
