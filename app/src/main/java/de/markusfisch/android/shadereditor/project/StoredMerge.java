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
 * {@link Journal.Header}.
 */
public final class StoredMerge {
	private static final String END = ">>>>>>> ";
	// The line that begins each conflict.
	static final String BEGIN = "<<<<<<< yours";
	// Of the characters it changes. The history keeps four million: all
	// decisions have to be in reach of Undo.
	private static final int MOST = 1_000_000;

	private StoredMerge() {
	}

	/** What ends the marks of a merge with the text stored at revision. */
	static String name(String revision) {
		// Whatever a store calls its revisions.
		return Conflicts.STORED + ProjectFiles.revision(revision.getBytes(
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

	/**
	 * Whether content is unsaved text with a mark of any such merge: it is for
	 * nobody to write into another file.
	 */
	static boolean isOpen(ProjectFiles.Content content) {
		for (String line : content.text() != null
				? content.text().toString().split("\n") : new String[0]) {
			// A place may follow, which says nothing here.
			if (line.equals(BEGIN) || line.startsWith(BEGIN + " ") ||
					line.startsWith(END + Conflicts.STORED)) {
				return true;
			}
		}
		return false;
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
	 * is at revision. Of the merge with before, null for none, which gave
	 * made, null where that is not known, what is decided stays and the rest
	 * is as our side has it, with the other's lines where somebody may have
	 * typed in them. Null where they are not merged: a mark stands
	 * where they differ or is left alone, so that nobody could tell the
	 * sides, or too much does.
	 */
	static List<Document.Change> changes(Text mine, String before,
			Text made, Text stored, String revision) {
		List<Document.Change> changes = new ArrayList<>();
		Document merged = new Document(mine);
		merged.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text was) {
				changes.add(change);
			}
		});
		if (before != null) {
			Conflicts open = Conflicts.of(mine, name(before));
			List<Sides> written = sides(made, name(before));
			List<Sides> now = sides(mine, name(before));
			for (int i = open.count(); i-- > 0; ) {
				open.decide(merged, i, i + 1, untouched(now, i, written)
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
		// Also those with nothing in their place, which are not searched for.
		int differ = 0;
		for (LineMerge.Hunk hunk : hunks) {
			differ += hunk.end() - hunk.start() + hunk.to() - hunk.from();
		}
		if (differ > LineMerge.MOST_CHANGES) {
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

	private record Sides(List<String> ours, List<String> theirs) {
	}

	private static List<Sides> sides(Text text, String name) {
		List<Sides> sides = new ArrayList<>();
		Conflicts all = text != null
				? Conflicts.of(text, name)
				: Conflicts.NONE;
		for (int i = 0; i < all.count(); ++i) {
			Conflicts.Conflict one = all.get(i);
			sides.add(new Sides(
					Conflicts.side(text, one.start() + 1, one.base()),
					Conflicts.side(text, one.middle() + 1, one.end())));
		}
		return sides;
	}

	// Whether the file's side of the conflict at at is as written. Those
	// decided are gone and the others in order, so it is one of a few; where
	// some have its other side, one of these. In doubt it is not.
	private static boolean untouched(List<Sides> now, int at,
			List<Sides> written) {
		Sides one = now.get(at);
		int last = at + written.size() - now.size();
		boolean known = false;
		for (int i = at; i <= last; ++i) {
			known |= written.get(i).ours().equals(one.ours());
		}
		for (int i = at; i <= last; ++i) {
			if ((!known || written.get(i).ours().equals(one.ours())) &&
					!written.get(i).theirs().equals(one.theirs())) {
				return false;
			}
		}
		return at <= last;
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
