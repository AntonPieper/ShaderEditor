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
import java.util.List;

/**
 * What the two sides of a conflict changed against the file both had, word
 * by word: which words, and the one text with both changes where they do
 * not touch. Git says nothing of the lines before a conflict, so they are
 * found by those of its sides. Anything but the main thread: a long line
 * takes a while.
 */
final class Words {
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

	// The lines of the three files; base is null where there was none.
	private final List<String> base;
	private final List<String> ours;
	private final List<String> theirs;
	private final EditList oursEdits;
	private final EditList theirsEdits;
	// Whether the file of both ends without a line break.
	final boolean cut;

	Words(@Nullable String base, @NonNull String ours,
			@NonNull String theirs) {
		this.base = lines(base != null ? base : "");
		this.ours = lines(ours);
		this.theirs = lines(theirs);
		oursEdits = diff(this.base, this.ours);
		theirsEdits = diff(this.base, this.theirs);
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
		return new Reckoned(combine(from, left, right),
				changed(from, left, sides.ours().size()),
				changed(from, right, sides.theirs().size()));
	}

	// The lines of base that the sides stand for, or null where they are not
	// found or could be one of several. A side that is not as its file has
	// it, typed in or with no line, leaves it to the other one.
	@Nullable
	private List<String> before(List<String> left, List<String> right) {
		List<int[]> a = places(ours, oursEdits, left);
		List<int[]> b = places(theirs, theirsEdits, right);
		List<String> found = null;
		for (int[] one : a.isEmpty() ? b : a) {
			for (int[] other : a.isEmpty() || b.isEmpty()
					? List.of(one)
					: b) {
				if (one[0] > other[1] || other[0] > one[1]) {
					continue;
				}
				List<String> lines = base.subList(
						Math.min(one[0], other[0]),
						Math.max(one[1], other[1]));
				if (found != null && !found.equals(lines)) {
					return null;
				}
				found = lines;
			}
		}
		return found;
	}

	// Where side stands in file, each as the lines of base there.
	private static List<int[]> places(List<String> file, EditList edits,
			List<String> side) {
		List<int[]> places = new ArrayList<>();
		for (int i = 0, n = side.size(); n > 0 && i + n <= file.size(); ++i) {
			if (file.subList(i, i + n).equals(side)) {
				places.add(new int[]{inBase(edits, i, false),
						inBase(edits, i + n, true)});
			}
		}
		return places;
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
				if (number || Character.isUnicodeIdentifierStart(c) ||
						c == '_') {
					while (end < line.length() &&
							(Character.isUnicodeIdentifierPart(
									line.charAt(end)) ||
									number && line.charAt(end) == '.')) {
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
	private static int[][] changed(Items base, Items side, int lines) {
		boolean[] changed = new boolean[side.size()];
		for (Edit edit : new HistogramDiff().diff(SAME, base, side)) {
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
