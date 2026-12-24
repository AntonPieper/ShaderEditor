package de.markusfisch.android.shadereditor.git;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.EditList;
import org.eclipse.jgit.diff.HistogramDiff;
import org.eclipse.jgit.diff.Sequence;
import org.eclipse.jgit.diff.SequenceComparator;
import org.eclipse.jgit.merge.MergeAlgorithm;
import org.eclipse.jgit.merge.MergeChunk;
import org.eclipse.jgit.merge.MergeResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What the two sides of a conflict changed against the file both had, word
 * by word: which words, and the one text with both changes where they do
 * not touch. Git says nothing of the lines before a conflict, so they are
 * found by those of its sides. Anything but the main thread: a long line
 * takes a while.
 */
final class Words {
	// Of the three blocks together; above it nothing is said.
	static final int LIMIT = 15_000;

	/** The lines of a conflict's two sides. */
	record Sides(List<String> ours, List<String> theirs) {
	}

	/**
	 * The one text with both changes, or null where there is none; for each
	 * line of a side its changed words, each as its start and end in it.
	 */
	record Reckoned(@Nullable String combined, int[][] ours, int[][] theirs) {
		static final Reckoned NONE =
				new Reckoned(null, new int[0][], new int[0][]);
	}

	private static final class Items extends Sequence {
		final List<String> items;

		Items(List<String> items) {
			this.items = items;
		}

		@Override
		public int size() {
			return items.size();
		}
	}

	private static final SequenceComparator<Items> SAME =
			new SequenceComparator<>() {
				@Override
				public boolean equals(Items a, int i, Items b, int j) {
					return a.items.get(i).equals(b.items.get(j));
				}

				@Override
				public int hash(Items of, int i) {
					return of.items.get(i).hashCode();
				}
			};

	private record Conflict(List<String> ours, List<String> theirs,
			List<String> base) {
	}

	// The lines of the three files; base has none where there was no file.
	private final List<String> base;
	private final List<String> ours;
	private final List<String> theirs;
	private final List<Conflict> conflicts;
	// Whether the file of both ends without a line break.
	final boolean cut;

	Words(@Nullable String base, @NonNull String ours,
			@NonNull String theirs) {
		this.base = lines(base != null ? base : "");
		this.ours = lines(ours);
		this.theirs = lines(theirs);
		conflicts = conflicts();
		boolean was = cut(base != null ? base : "");
		cut = cut(ours) != was ? cut(ours) : cut(theirs);
	}

	private static boolean cut(String text) {
		return !text.isEmpty() && !text.endsWith("\n");
	}

	// As a side's lines are in the editor.
	private static List<String> lines(String text) {
		List<String> lines = new ArrayList<>(Arrays.asList(
				(text.startsWith("\uFEFF") ? text.substring(1) : text)
						.split("\n", -1)));
		if (lines.get(lines.size() - 1).isEmpty()) {
			lines.remove(lines.size() - 1);
		}
		return lines;
	}

	private static EditList diff(List<String> from, List<String> to) {
		return new HistogramDiff().diff(SAME, new Items(from), new Items(to));
	}

	Reckoned reckon(Sides sides) {
		List<String> before = before(sides.ours(), sides.theirs());
		if (before == null) {
			return Reckoned.NONE;
		}
		Items from = new Items(words(before));
		Items left = new Items(words(sides.ours()));
		Items right = new Items(words(sides.theirs()));
		// Where words repeat, the time grows with the square of their number.
		if (from.size() + left.size() + right.size() > LIMIT) {
			return Reckoned.NONE;
		}
		EditList ours = new HistogramDiff().diff(SAME, from, left);
		EditList theirs = new HistogramDiff().diff(SAME, from, right);
		return new Reckoned(mixes(from, ours, theirs)
				? null
				: combine(from, left, right),
				changed(ours, left, from, sides.ours().size()),
				changed(theirs, right, from, sides.theirs().size()));
	}


	// The lines of base that the sides stand for: those of the conflict of
	// the files that has them. A side that is in no lines of its file was
	// typed in and leaves it to the other one; one typed to what stands there
	// does not. null where there is none, or they could be one of several.
	@Nullable
	private List<String> before(List<String> left, List<String> right) {
		boolean typedLeft = Collections.indexOfSubList(ours, left) < 0;
		boolean typedRight = Collections.indexOfSubList(theirs, right) < 0;
		if (typedLeft && typedRight) {
			return null;
		}
		List<String> found = null;
		for (Conflict conflict : conflicts) {
			if ((typedLeft || conflict.ours().equals(left)) &&
					(typedRight || conflict.theirs().equals(right))) {
				if (found != null && !found.equals(conflict.base())) {
					return null;
				}
				found = conflict.base();
			}
		}
		return found;
	}

	// Those of the three files, as Git marks them; what it reckons the lines
	// before them does not tell, so these are read off the changes.
	private List<Conflict> conflicts() {
		List<Conflict> conflicts = new ArrayList<>();
		EditList one = diff(base, ours);
		EditList other = diff(base, theirs);
		MergeChunk first = null;
		for (MergeChunk chunk : new MergeAlgorithm().merge(SAME,
				new Items(base), new Items(ours), new Items(theirs))) {
			switch (chunk.getConflictState()) {
				case FIRST_CONFLICTING_RANGE -> first = chunk;
				case NEXT_CONFLICTING_RANGE -> conflicts.add(new Conflict(
						ours.subList(first.getBegin(), first.getEnd()),
						theirs.subList(chunk.getBegin(), chunk.getEnd()),
						base.subList(
								Math.min(inBase(one, first.getBegin(), false),
										inBase(other, chunk.getBegin(), false)),
								Math.max(inBase(one, first.getEnd(), true),
										inBase(other, chunk.getEnd(), true)))));
				default -> {
				}
			}
		}
		return conflicts;
	}

	// The line of base at line of a side; an edit that reaches it is taken
	// whole, up to its end or from its start.
	private static int inBase(EditList edits, int line, boolean end) {
		int shift = 0;
		for (Edit edit : edits) {
			if (edit.getBeginB() > line) {
				break;
			}
			if (edit.getEndB() >= line) {
				return end ? edit.getEndA() : edit.getBeginA();
			}
			shift = edit.getEndA() - edit.getEndB();
		}
		return line + shift;
	}

	// The names, numbers, runs of blanks and single other characters, and a
	// line break behind each line.
	private static List<String> words(List<String> lines) {
		List<String> words = new ArrayList<>();
		for (String line : lines) {
			for (int i = 0, end; i < line.length(); i = end) {
				int c = line.codePointAt(i);
				end = i + Character.charCount(c);
				boolean number = Character.isDigit(c) || c == '.' &&
						end < line.length() &&
						Character.isDigit(line.charAt(end));
				if (number) {
					end = number(line, i);
				} else if (Character.isUnicodeIdentifierStart(c) || c == '_') {
					while (end < line.length() &&
							Character.isUnicodeIdentifierPart(
									line.charAt(end))) {
						++end;
					}
				} else if (c == ' ' || c == '\t') {
					while (end < line.length() && (line.charAt(end) == ' ' ||
							line.charAt(end) == '\t')) {
						++end;
					}
				}
				words.add(line.substring(i, end));
			}
			words.add("\n");
		}
		return words;
	}

	// Behind the number that begins at start: its digits and point, its
	// exponent with the sign, and its suffix.
	private static int number(String line, int start) {
		boolean hex = line.regionMatches(true, start, "0x", 0, 2);
		int end = start + 1;
		for (; end < line.length(); ++end) {
			char c = line.charAt(end);
			boolean sign = !hex && (c == '+' || c == '-') &&
					(line.charAt(end - 1) == 'e' ||
							line.charAt(end - 1) == 'E');
			if (!sign && c != '.' && !Character.isLetterOrDigit(c)) {
				break;
			}
		}
		return end;
	}

	// Whether one side keeps no name and no number of a line that the other
	// changes: the other's operator would end up in what it wrote instead.
	private static boolean mixes(Items base, EditList ours, EditList theirs) {
		boolean[] one = replaced(ours, base);
		boolean[] other = replaced(theirs, base);
		boolean names = false;
		boolean keptOne = false;
		boolean keptOther = false;
		boolean changedOne = false;
		boolean changedOther = false;
		for (int i = 0; i < base.size(); ++i) {
			String word = base.items.get(i);
			changedOne |= one[i];
			changedOther |= other[i];
			if (word.equals("\n")) {
				if (names && (!keptOne && changedOther ||
						!keptOther && changedOne)) {
					return true;
				}
				names = keptOne = keptOther = changedOne = changedOther = false;
			} else if (name(word)) {
				names = true;
				keptOne |= !one[i];
				keptOther |= !other[i];
			}
		}
		return false;
	}

	// The words of base that edits take away, or add something before or
	// between; whole lines added are of no line.
	private static boolean[] replaced(EditList edits, Items base) {
		boolean[] replaced = new boolean[base.size()];
		for (Edit edit : edits) {
			int at = edit.getBeginA();
			Arrays.fill(replaced, at, edit.getEndA(), true);
			if (edit.getLengthA() == 0 && at < base.size() &&
					(at > 0 && !base.items.get(at - 1).equals("\n") ||
							!base.items.get(at).equals("\n"))) {
				replaced[at] = true;
			}
		}
		return replaced;
	}

	private static boolean name(String word) {
		int c = word.codePointAt(0);
		return c == '_' || Character.isLetterOrDigit(c) ||
				c == '.' && word.length() > 1;
	}

	@Nullable
	private static String combine(Items base, Items ours, Items theirs) {
		MergeResult<Items> merge = new MergeAlgorithm().merge(SAME, base,
				ours, theirs);
		if (merge.containsConflicts()) {
			return null;
		}
		StringBuilder text = new StringBuilder();
		for (MergeChunk chunk : merge) {
			Items of = merge.getSequences().get(chunk.getSequenceIndex());
			for (String word : of.items.subList(chunk.getBegin(),
					chunk.getEnd())) {
				text.append(word);
			}
		}
		// Whole lines, as each side is.
		return text.length() == 0 || text.charAt(text.length() - 1) == '\n'
				? text.toString()
				: null;
	}

	// The words of side that are not of base, by line; none where no word
	// of it is, as all of it is new then.
	private static int[][] changed(EditList edits, Items side, Items base,
			int lines) {
		boolean[] changed = new boolean[side.size()];
		for (Edit edit : edits) {
			Arrays.fill(changed, edit.getBeginB(), edit.getEndB(), true);
		}
		boolean kept = false;
		for (int i = 0; i < changed.length; ++i) {
			kept |= !changed[i] && !blank(side.items.get(i));
		}
		int[][] marked = new int[lines][];
		if (!kept) {
			return marked;
		}
		// The start and end of each in its line; open while the next word
		// still belongs to the last one.
		List<Integer> spans = new ArrayList<>();
		boolean open = false;
		int line = 0;
		int column = 0;
		for (int i = 0; i < changed.length; ++i) {
			String word = side.items.get(i);
			if (word.equals("\n")) {
				if (!spans.isEmpty()) {
					marked[line] = new int[spans.size()];
					for (int j = 0; j < marked[line].length; ++j) {
						marked[line][j] = spans.get(j);
					}
					spans.clear();
				}
				++line;
				column = 0;
				open = false;
				continue;
			}
			if (!changed[i]) {
				open = false;
			} else if (!blank(word)) {
				if (open) {
					spans.set(spans.size() - 1, column + word.length());
				} else {
					spans.add(column);
					spans.add(column + word.length());
					open = true;
				}
			}
			column += word.length();
		}
		return marked;
	}

	private static boolean blank(String word) {
		char c = word.charAt(0);
		return c == ' ' || c == '\t' || c == '\n';
	}
}
