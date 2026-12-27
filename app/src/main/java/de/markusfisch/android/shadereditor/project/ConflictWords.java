package de.markusfisch.android.shadereditor.project;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the two sides of a conflict changed against the file both had, word
 * by word: which words, and the one text with both changes where they do
 * not touch. Git says nothing of the lines before a conflict, so they are
 * found by those of its sides; marks of the app's own say where they were.
 * Anything but the main thread: a long line takes a while.
 */
public final class ConflictWords {
	// Of the three blocks together; above it nothing is said.
	static final int LIMIT = 15_000;

	// Two words of these would give a+==b from a==b and a+=b.
	private static final String OPERATORS = " <<= >>= ++ -- << >> <= >= == " +
			"!= += -= *= /= %= &= |= ^= && || ^^ // /* */ ";

	// What the app writes behind the first mark, see LineMerge.marked.
	private static final Pattern PLACE = Pattern.compile(
			"(\\d{1,9}),(\\d{1,9})");

	/** The lines of a conflict's two sides, and what its first mark says. */
	public record Sides(List<String> ours, List<String> theirs,
			String mark) {
		public Sides(List<String> ours, List<String> theirs) {
			this(ours, theirs, "");
		}
	}

	/**
	 * The one text with both changes, or null where there is none; for each
	 * line of a side its changed words, each as its start and end in it.
	 */
	public record Reckoned(@Nullable String combined, int[][] ours,
			int[][] theirs) {
		public static final Reckoned NONE =
				new Reckoned(null, new int[0][], new int[0][]);
	}

	private record Conflict(List<String> ours, List<String> theirs,
			List<String> base, int start) {
	}

	// The lines of the three files; base has none where there was no file.
	private final List<String> base;
	private final List<String> ours;
	private final List<String> theirs;
	private final List<Conflict> conflicts;
	// Whether the marks say where in base the lines before both were.
	private final boolean placed;
	// Whether the file of both ends without a line break.
	public final boolean cut;

	public ConflictWords(@Nullable String base, @NonNull String ours,
			@NonNull String theirs) {
		this(base, ours, theirs, false);
	}

	/** placed: the marks are those of the app, which say the base's lines. */
	public ConflictWords(@Nullable String base, @NonNull String ours,
			@NonNull String theirs, boolean placed) {
		this.placed = placed;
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

	public Reckoned reckon(Sides sides) {
		List<String> before = placed ? at(sides.mark())
				: before(sides.ours(), sides.theirs());
		if (before == null) {
			return Reckoned.NONE;
		}
		List<String> from = new ArrayList<>();
		List<String> left = new ArrayList<>();
		List<String> right = new ArrayList<>();
		// Where words repeat, the time grows with the square of their number.
		if (!words(before, from, LIMIT) ||
				!words(sides.ours(), left, LIMIT - from.size()) ||
				!words(sides.theirs(), right,
						LIMIT - from.size() - left.size())) {
			return Reckoned.NONE;
		}
		List<LineMerge.Hunk> ours = LineMerge.hunks(from, left);
		List<LineMerge.Hunk> theirs = LineMerge.hunks(from, right);
		// Too much changed to be compared.
		if (ours == null || theirs == null) {
			return Reckoned.NONE;
		}
		return new Reckoned(mixes(from, ours, theirs)
				? null
				: combine(from, left, right),
				changed(ours, left, from, sides.ours().size()),
				changed(theirs, right, from, sides.theirs().size()));
	}

	// The lines of base that mark says, or null where it was typed over.
	@Nullable
	private List<String> at(String mark) {
		Matcher place = PLACE.matcher(mark);
		if (!place.matches()) {
			return null;
		}
		int from = Integer.parseInt(place.group(1));
		int to = from + Integer.parseInt(place.group(2));
		for (Conflict conflict : conflicts) {
			if (conflict.start() == from &&
					conflict.base().size() == to - from) {
				return conflict.base();
			}
		}
		return null;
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

	// Cut as git merge-file cuts them. Where JGit cuts a conflict elsewhere,
	// no lines before it are found, and nothing is said of it.
	private List<Conflict> conflicts() {
		List<Conflict> conflicts = new ArrayList<>();
		List<LineMerge.Clash> found = LineMerge.clashes(base, ours, theirs);
		if (found == null) {
			return conflicts;
		}
		for (LineMerge.Clash clash : found) {
			conflicts.add(new Conflict(
					ours.subList(clash.from(), clash.to()),
					theirs.subList(clash.in(), clash.out()),
					base.subList(clash.start(), clash.end()),
					clash.start()));
		}
		return conflicts;
	}

	// Adds the names, numbers, operators, runs of blanks and single other
	// characters of lines to words, and a line break behind each line. false
	// once they are more than most: those of a long file would fill the heap.
	private static boolean words(List<String> lines, List<String> words,
			int most) {
		for (String line : lines) {
			for (int i = 0, end; i < line.length(); i = end) {
				if (words.size() >= most) {
					return false;
				}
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
				} else if (operator(line, i, 3)) {
					end = i + 3;
				} else if (operator(line, i, 2)) {
					end = i + 2;
				}
				words.add(line.substring(i, end));
			}
			words.add("\n");
		}
		return words.size() <= most;
	}

	private static boolean operator(String line, int start, int length) {
		return start + length <= line.length() && OPERATORS.contains(
				" " + line.substring(start, start + length) + " ");
	}

	// Behind the number that begins at start: its digits and point, its
	// exponent with the sign, and its suffix.
	private static int number(String line, int start) {
		boolean hex = line.regionMatches(true, start, "0x", 0, 2);
		int end = start + Character.charCount(line.codePointAt(start));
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
	private static boolean mixes(List<String> base,
			List<LineMerge.Hunk> ours, List<LineMerge.Hunk> theirs) {
		boolean[] one = replaced(ours, base);
		boolean[] other = replaced(theirs, base);
		boolean names = false;
		boolean keptOne = false;
		boolean keptOther = false;
		boolean changedOne = false;
		boolean changedOther = false;
		for (int i = 0; i < base.size(); ++i) {
			String word = base.get(i);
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
	private static boolean[] replaced(List<LineMerge.Hunk> edits,
			List<String> base) {
		boolean[] replaced = new boolean[base.size()];
		for (LineMerge.Hunk edit : edits) {
			int at = edit.start();
			Arrays.fill(replaced, at, edit.end(), true);
			if (edit.start() == edit.end() && at < base.size() &&
					(at > 0 && !base.get(at - 1).equals("\n") ||
							!base.get(at).equals("\n"))) {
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
	private static String combine(List<String> base, List<String> ours,
			List<String> theirs) {
		String text = LineMerge.joined(base, ours, theirs);
		// Whole lines, as each side is.
		return text == null || text.isEmpty() || text.endsWith("\n")
				? text
				: null;
	}

	// The words of side that are not of base, by line; none where no word
	// of it is, as all of it is new then.
	private static int[][] changed(List<LineMerge.Hunk> edits,
			List<String> side, List<String> base, int lines) {
		boolean[] changed = new boolean[side.size()];
		for (LineMerge.Hunk edit : edits) {
			Arrays.fill(changed, edit.from(), edit.to(), true);
		}
		boolean kept = false;
		for (int i = 0; i < changed.length; ++i) {
			kept |= !changed[i] && !blank(side.get(i));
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
			String word = side.get(i);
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
