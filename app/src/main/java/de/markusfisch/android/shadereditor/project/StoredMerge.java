package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Unsaved text merged with what another app stored: what both have alike
 * stays, and where they differ stand Git's marks round the lines of each.
 * No text before both is kept, so every difference is a conflict. The first
 * mark and the last, which names the stored version, tell the merge's own
 * from others: as long as there is one, no save writes the text. They are
 * marks only in a text that was merged with that version: see
 * {@link FileRecord#merge}.
 */
public final class StoredMerge {
	private static final String END = ">>>>>>> ";
	// The line that begins each conflict.
	static final String BEGIN = "<<<<<<< yours";
	// Of the characters it changes. Undo drops steps beyond four million,
	// and has to lead back also once all is decided.
	private static final int MOST = 1_000_000;

	private StoredMerge() {
	}

	/** What ends the marks of a merge with the text stored at revision. */
	static String name(String revision) {
		// Whatever a store calls its revisions.
		return "storage " + ProjectFiles.revision(revision.getBytes(
				StandardCharsets.UTF_8)).substring(7, 19);
	}

	/** The lines of text that look like marks and are not of a merge here. */
	public static Set<String> own(Text text) {
		Set<String> own = new HashSet<>();
		Text.Cursor lines = text.cursor(0);
		do {
			String line = lines.line();
			if (Conflicts.mark(line) != 0 && !line.equals(BEGIN)) {
				own.add(line);
			}
		} while (lines.next());
		return own;
	}

	/** name while text has a mark of the merge it is of, else null. */
	static String open(Text text, String name) {
		return open(text, name, 0, text.lineCount() - 1);
	}

	/** The same of the lines from from to to, inclusive. */
	static String open(Text text, String name, int from, int to) {
		String end = END + name;
		Text.Cursor lines = text.cursor(from);
		do {
			String line = lines.line();
			if (line.equals(BEGIN) || line.equals(end)) {
				return name;
			}
		} while (from++ < to && lines.next());
		return null;
	}

	/**
	 * The changes, one after the other, that merge mine with stored, which
	 * is at revision. Of the merge before, null for none, what is decided
	 * stays and the rest is as our side has it, with the other's lines where
	 * somebody typed in them. Null where they are not merged: a mark stands
	 * where they differ or is left alone, so that nobody could tell the
	 * sides, or too much does.
	 */
	static List<Document.Change> changes(Text mine, FileRecord.Merge before,
			Text stored, String revision) {
		List<Document.Change> changes = new ArrayList<>();
		Document merged = new Document(mine);
		merged.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text was) {
				changes.add(change);
			}
		});
		if (before != null) {
			String name = name(before.revision());
			Set<List<String>> written = theirs(before.made(), name);
			Conflicts open = Conflicts.of(mine, name);
			for (int i = open.count(); i-- > 0; ) {
				Conflicts.Conflict one = open.get(i);
				open.decide(merged, i, i + 1, written.contains(
						Conflicts.side(mine, one.middle() + 1, one.end()))
						? Conflicts.Side.OURS
						: Conflicts.Side.BOTH, false);
			}
		}
		String name = name(revision);
		if (open(merged.text(), name) != null) {
			return null;
		}
		List<String> ours = lines(merged.text());
		List<String> theirs = lines(stored);
		List<LineMerge.Hunk> hunks = LineMerge.hunks(ours, theirs);
		if (hunks == null) {
			return null;
		}
		String end = END + name;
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

	// The other side of each conflict as the merge wrote it.
	private static Set<List<String>> theirs(Text made, String name) {
		Set<List<String>> all = new HashSet<>();
		Conflicts written = made != null
				? Conflicts.of(made, name)
				: Conflicts.NONE;
		for (int i = 0; i < written.count(); ++i) {
			all.add(Conflicts.side(made, written.get(i).middle() + 1,
					written.get(i).end()));
		}
		return all;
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
		lines.add(BEGIN);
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
