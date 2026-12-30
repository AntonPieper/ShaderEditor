package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Unsaved text merged with what another app stored: what only one of them
 * changed since the text both were made of is taken, and where both did stand
 * Git's marks round the lines of each. Without that text every difference is
 * a conflict. The first mark, which says where in the stored text the lines
 * of that side are, and the last, which names the stored version, tell the merge's own
 * from others: as long as there is one, no save writes the text. They are
 * marks only in a text that was merged with that version: see
 * {@link Journal.Header}.
 */
public final class StoredMerge {
	private static final String END = ">>>>>>> ";
	// The line that begins each conflict, with the first of the stored lines,
	// from 0, and how many behind it; one of before they were said has none.
	static final String BEGIN = "<<<<<<< yours";
	private static final Pattern PLACE = Pattern.compile(
			BEGIN + " (\\d{1,9}),(\\d{1,9})");
	// Of the characters it changes. The history keeps four million: all
	// decisions have to be in reach of Undo.
	private static final int MOST = 1_000_000;

	/** Reads what the sides of a merge's conflicts changed. */
	public interface Words {
		/** Off the main thread. */
		ConflictWords read();
	}

	private StoredMerge() {
	}

	/** What makes the merged text, and how many places are the file's. */
	record Merged(List<Document.Change> changes, int taken) {
	}

	// A place where ours, start to end, and theirs, from to to, differ.
	private record Place(LineMerge.Hunk lines, boolean taken) {
	}

	private static boolean begins(String line) {
		return line.equals(BEGIN) || PLACE.matcher(line).matches();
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
			if (Conflicts.mark(line) != 0 && !begins(line)) {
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
			if (begins(line) || line.startsWith(END + Conflicts.STORED)) {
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
			if (line.equals(end) || begins(line)) {
				return name;
			}
		} while (from++ < to && lines.next());
		return null;
	}

	/**
	 * Merge mine with stored, which is at revision. was is the text both were
	 * made of, or null where that is not known, and placed whether it is the
	 * one stored at before: the revision mine was merged with already, or
	 * null. What is decided in that merge stays, and what is open is asked
	 * again, with the file's lines on our side where somebody typed in them
	 * or nobody can tell, as where the file has none there. Null where they
	 * are not merged: a mark stands where they differ or is left alone, so
	 * that nobody could tell the sides, too much does, or there is no room
	 * for all of it.
	 */
	static Merged merge(Text mine, String before, boolean placed, Text was,
			Text stored, String revision) {
		List<Document.Change> changes = new ArrayList<>();
		Document merged = new Document(mine);
		merged.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text was) {
				changes.add(change);
			}
		});
		List<String> base = was != null ? lines(was) : null;
		// Whole, also where the places in base are lost.
		List<String> read = was != null ? lines(was) : null;
		if (before != null) {
			Conflicts open = Conflicts.of(mine, name(before));
			for (int i = open.count(), below = Integer.MAX_VALUE; i-- > 0; ) {
				Conflicts.Conflict one = open.get(i);
				Matcher place = PLACE.matcher(mine.line(one.start()));
				boolean said = placed && read != null && place.matches();
				int from = said ? Integer.parseInt(place.group(1)) : 0;
				int to = said ? from + Integer.parseInt(place.group(2)) : 0;
				// A deletion leaves no line that would hold its place.
				boolean known = said && base != null && from < to &&
						to <= Math.min(below, base.size());
				open.decide(merged, i, i + 1, said && to <= read.size() &&
						read.subList(from, to).equals(Conflicts.side(mine,
								one.middle() + 1, one.end()))
						? Conflicts.Side.OURS
						: Conflicts.Side.BOTH, false);
				if (known) {
					// A line that is in no text: both sides changed it.
					base.subList(from, to).clear();
					base.add(from, "\n" + i);
					below = from;
				} else {
					base = null;
				}
			}
		}
		String name = name(revision);
		if (open(merged.text(), name) != null || before != null &&
				open(merged.text(), name(before)) != null) {
			return null;
		}
		List<String> ours = lines(merged.text());
		List<String> theirs = lines(stored);
		List<Place> places = places(base, ours, theirs);
		if (places == null) {
			return null;
		}
		// Also those with nothing in their place, which are not searched for.
		int differ = 0;
		int taken = 0;
		for (Place place : places) {
			LineMerge.Hunk hunk = place.lines();
			differ += hunk.end() - hunk.start() + hunk.to() - hunk.from();
			taken += place.taken() ? 1 : 0;
		}
		if (differ > LineMerge.MOST_CHANGES) {
			return null;
		}
		for (Place place : places) {
			LineMerge.Hunk hunk = place.lines();
			// The last line has no end: a side without it would leave the one
			// before with one.
			int also = hunk.end() == ours.size() &&
					(hunk.start() == hunk.end() || hunk.from() == hunk.to())
					? 1 : 0;
			int start = hunk.start() - also;
			int from = hunk.from() - also;
			List<String> side = theirs.subList(from, hunk.to());
			List<String> lines = place.taken() ? new ArrayList<>(side)
					: marked(ours.subList(start, hunk.end()), side,
							BEGIN + " " + from + "," + side.size(), END + name);
			if (lines == null || place.taken() && !side.isEmpty() &&
					open(Text.ofLines(side), name) != null) {
				return null;
			}
			if (!put(merged, start, hunk.end(), lines)) {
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
		return new Merged(changes, taken);
	}

	// The last first; all of them asked where nobody knows what was before.
	private static List<Place> places(List<String> base, List<String> ours,
			List<String> theirs) {
		List<Place> places = new ArrayList<>();
		List<LineMerge.Hunk> only = new ArrayList<>();
		List<LineMerge.Clash> clashes = base != null
				? LineMerge.clashes(base, ours, theirs, only)
				: null;
		if (clashes == null) {
			List<LineMerge.Hunk> hunks = LineMerge.hunks(ours, theirs);
			if (hunks == null) {
				return null;
			}
			for (LineMerge.Hunk hunk : hunks) {
				places.add(new Place(hunk, false));
			}
		} else {
			for (LineMerge.Clash clash : clashes) {
				places.add(new Place(new LineMerge.Hunk(clash.from(),
						clash.to(), clash.in(), clash.out()), false));
			}
			for (LineMerge.Hunk hunk : only) {
				places.add(new Place(hunk, true));
			}
		}
		Collections.sort(places, (a, b) -> Integer.compare(
				b.lines().start(), a.lines().start()));
		return places;
	}

	/**
	 * The words of the conflicts of marked, whose marks end with name: was is
	 * the text before both, stored that of the file, null where not known.
	 */
	static ConflictWords words(Text was, Text marked, String name,
			Text stored) {
		if (was == null || stored == null) {
			return new ConflictWords(null, "", "");
		}
		Document ours = new Document(marked);
		Conflicts open = Conflicts.of(marked, name);
		if (open.count() > 0) {
			open.decide(ours, 0, open.count(), Conflicts.Side.OURS, false);
		}
		return new ConflictWords(was.toString(), ours.text().toString(),
				stored.toString());
	}

	private static List<String> lines(Text text) {
		List<String> lines = new ArrayList<>(text.lineCount());
		Text.Cursor cursor = text.cursor(0);
		do {
			lines.add(cursor.line());
		} while (cursor.next());
		return lines;
	}

	// Null where a line of a side looks like a mark.
	private static List<String> marked(List<String> ours,
			List<String> theirs, String begin, String end) {
		List<String> lines = new ArrayList<>();
		lines.add(begin);
		lines.addAll(ours);
		lines.add("=======");
		lines.addAll(theirs);
		lines.add(end);
		for (int i = 1; i < lines.size() - 1; ++i) {
			if (i != ours.size() + 1 && Conflicts.mark(lines.get(i)) != 0) {
				return null;
			}
		}
		return lines;
	}

	// In place of the lines from start to end; false where they do not fit.
	private static boolean put(Document merged, int start, int end,
			List<String> lines) {
		Text text = merged.text();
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
