package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Merges two changes of a text line by line, as git merge-file does: a clash
 * is where the changes of both overlap or touch and differ. A clash has no
 * result, or Git's marks where they are asked for. A line keeps its ending,
 * so the bytes are those of one of the three.
 */
final class LineMerge {
	// Past this many lines inserted and deleted two texts are not compared,
	// which would take longer than it helps: a clash.
	static final int MOST_CHANGES = 4_000;
	// In the lines and marks of rebased alone: a byte is less.
	private static final String OWN = "\uffff";
	private static final Pattern PLACE = Pattern.compile(
			"<<<<<<< -(\\d{1,9}),(\\d{1,9})\n");

	// Lines start to end of the base are now from to to of the other text.
	record Hunk(int start, int end, int from, int to) {
	}

	/**
	 * What both changed otherwise: lines start to end of the base are lines
	 * from to to of ours and in to out of theirs.
	 */
	record Clash(int start, int end, int from, int to, int in,
			int out) {
	}

	/** The clashes of three texts by their lines, or null: too much. */
	static List<Clash> clashes(List<String> base, List<String> ours,
			List<String> theirs) {
		return clashes(base, ours, theirs, List.of(), List.of(),
				new ArrayList<>());
	}

	/**
	 * The same where it is known what became of some lines of base: mine in
	 * ours and its in theirs, each in their order. No line before or behind
	 * one of them is looked for beyond it. only gets what theirs alone
	 * changed, by lines of ours.
	 */
	static List<Clash> clashes(List<String> base, List<String> ours,
			List<String> theirs, List<Hunk> mine, List<Hunk> its,
			List<Hunk> only) {
		Map<String, Integer> ids = new HashMap<>();
		int[] b = ids(base, ids);
		List<Hunk> a = hunks(b, ids(ours, ids), mine);
		List<Hunk> c = hunks(b, ids(theirs, ids), its);
		if (a == null || c == null) {
			return null;
		}
		List<Clash> found = new ArrayList<>();
		for (int i = 0, j = 0; j < c.size(); ) {
			int start = i < a.size()
					? Math.min(a.get(i).start, c.get(j).start)
					: c.get(j).start;
			int end = start;
			int i0 = i;
			int j0 = j;
			while (true) {
				if (i < a.size() && a.get(i).start <= end) {
					end = Math.max(end, a.get(i++).end);
				} else if (j < c.size() && c.get(j).start <= end) {
					end = Math.max(end, c.get(j++).end);
				} else {
					break;
				}
			}
			if (i == i0) {
				Hunk one = c.get(j0);
				int by = i > 0 ? a.get(i - 1).to - a.get(i - 1).end : 0;
				only.add(new Hunk(one.start + by, one.end + by, one.from,
						one.to));
			}
			if (i == i0 || j == j0) {
				continue;
			}
			int from = a.get(i0).from - (a.get(i0).start - start);
			int to = a.get(i - 1).to + (end - a.get(i - 1).end);
			int in = c.get(j0).from - (c.get(j0).start - start);
			int out = c.get(j - 1).to + (end - c.get(j - 1).end);
			// What both wrote alike at its ends is no clash.
			while (from < to && in < out &&
					ours.get(from).equals(theirs.get(in))) {
				++from;
				++in;
			}
			while (from < to && in < out &&
					ours.get(to - 1).equals(theirs.get(out - 1))) {
				--to;
				--out;
			}
			if (from < to || in < out) {
				found.add(new Clash(start, end, from, to, in, out));
			}
		}
		return found;
	}

	/** How other differs from base, word by word or line by line. */
	static List<Hunk> hunks(List<String> base, List<String> other) {
		Map<String, Integer> ids = new HashMap<>();
		return hunks(ids(base, ids), ids(other, ids));
	}

	private LineMerge() {
	}

	/** Both changes in one, or null: a clash, or no text to merge. */
	static byte[] merge(byte[] base, byte[] ours, byte[] theirs) {
		return marked(base, ours, theirs, null);
	}

	/**
	 * The same with Git's marks round each clash, or null: no texts, or too
	 * much changed. The first mark says where in the base its lines were, the
	 * first from 0 and how many, as in "<<<<<<< 12,3", and so does the middle
	 * one where a side has a line like it; the last ends with name.
	 */
	static byte[] marked(byte[] base, byte[] ours, byte[] theirs,
			String name) {
		if (!isText(base) || !isText(ours) || !isText(theirs)) {
			return null;
		}
		String joined = joined(lines(base), lines(ours), lines(theirs),
				name == null ? null : new String(name.getBytes(
						StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
		return joined == null ? null
				: joined.getBytes(StandardCharsets.ISO_8859_1);
	}

	/**
	 * mine, typed over base, in there: with marks round what both changed, or
	 * where base is null round all that differs. mine where too much does. Of
	 * conflicts that there has not, as those of an update given up, both have
	 * the user's side.
	 */
	static String typed(String base, String mine, String there) {
		byte[] ours = there.getBytes(StandardCharsets.UTF_8);
		byte[] both = null;
		if (base != null) {
			both = merge(base.getBytes(StandardCharsets.UTF_8), ours,
					mine.getBytes(StandardCharsets.UTF_8));
		}
		if (both == null) {
			String typed = yours(mine);
			both = base != null
					? marked(yours(base).getBytes(StandardCharsets.UTF_8), ours,
							typed.getBytes(StandardCharsets.UTF_8), "typed")
					: apart(ours, typed.getBytes(StandardCharsets.UTF_8),
							"typed");
		}
		return both != null ? new String(both, StandardCharsets.UTF_8) : mine;
	}

	/** Where offset of text is in other: at the same place of its line. */
	static int place(String text, String other, int offset) {
		if (text.equals(other)) {
			return offset;
		}
		List<String> lines = lines(text);
		List<Hunk> hunks = hunks(lines, lines(other));
		if (hunks == null) {
			return Math.min(offset, other.length());
		}
		int line = 0;
		int column = offset;
		while (line < lines.size() && column >= lines.get(line).length() &&
				lines.get(line).endsWith("\n")) {
			column -= lines.get(line++).length();
		}
		int to = line;
		for (Hunk hunk : hunks) {
			if (hunk.start > line) {
				break;
			} else if (line < hunk.end) {
				// Its line is another there, or gone.
				to = Math.min(hunk.from + line - hunk.start, hunk.to);
				column = to < hunk.to ? column : 0;
				break;
			}
			to = hunk.to + line - hunk.end;
		}
		List<String> there = lines(other);
		int start = 0;
		for (int i = 0; i < to; ++i) {
			start += there.get(i).length();
		}
		String its = to < there.size() ? there.get(to) : "";
		return start + Math.min(column,
				its.length() - (its.endsWith("\n") ? 1 : 0));
	}

	private static String yours(String text) {
		Document decided = new Document(Text.of(text));
		Conflicts open = Conflicts.of(decided.text());
		if (open.count() > 0) {
			open.decide(decided, 0, open.count(), Conflicts.Side.OURS, false);
		}
		return decided.text().toString();
	}

	/**
	 * Both texts, of which none before both is known: what they have alike
	 * once, and round each place where they differ the marks of rebased. Null:
	 * no texts, too much is other, or they differ and name is null.
	 */
	static byte[] apart(byte[] ours, byte[] theirs, String name) {
		if (!isText(ours) || !isText(theirs)) {
			return null;
		}
		List<String> one = ended(lines(ours));
		List<String> two = ended(lines(theirs));
		List<Hunk> hunks = hunks(one, two);
		if (hunks == null || name == null && !hunks.isEmpty()) {
			return null;
		}
		boolean ruled = isRuled(one) || isRuled(two);
		StringBuilder text = new StringBuilder();
		int done = 0;
		for (Hunk hunk : hunks) {
			String at = " -" + hunk.start + "," + (hunk.end - hunk.start);
			append(text, one, done, hunk.start);
			text.append("<<<<<<<").append(at).append("\n");
			append(text, one, hunk.start, hunk.end);
			text.append("=======").append(ruled ? at : "").append("\n");
			append(text, two, hunk.from, hunk.to);
			text.append(">>>>>>> ").append(name).append("\n");
			done = hunk.end;
		}
		append(text, one, done, one.size());
		return text.toString().getBytes(StandardCharsets.ISO_8859_1);
	}

	/** Whether file, or a line of it, is not in other; null: no file. */
	static boolean adds(byte[] file, byte[] other) {
		if (other == null || same(file, other)) {
			return other == null;
		} else if (!isText(file) || !isText(other)) {
			return true;
		}
		List<Hunk> hunks = hunks(ended(lines(plain(other))),
				ended(lines(plain(file))));
		for (Hunk hunk : hunks != null ? hunks : List.<Hunk>of()) {
			if (hunk.to > hunk.from) {
				return true;
			}
		}
		return hunks == null;
	}

	/**
	 * decided, the text of marks made of the file of, for is, what that file
	 * is now; marked is how the merge wrote it, or null. A mark of its own is
	 * round each place that both changed, with the lines of is first; a clash
	 * nobody decided counts as one place there, and as the lines of its second
	 * side, behind those of its first where something was typed there. The
	 * first mark says where in is its lines were, as in "<<<<<<< -12,3", for
	 * the next time. name ends all marks.
	 */
	static byte[] rebased(byte[] of, byte[] marked, byte[] decided,
			byte[] is, String name) {
		String end = new String(name.getBytes(StandardCharsets.UTF_8),
				StandardCharsets.ISO_8859_1);
		List<String> all = lines(decided);
		List<String> lines = new ArrayList<>();
		// Each open one as one line, which no text can hold.
		List<List<String>> open = new ArrayList<>();
		Conflicts marks = Conflicts.of(Text.of(new String(decided,
				StandardCharsets.UTF_8)), name);
		List<String> was = ended(lines(of));
		List<Hunk> moved = hunks(lines(of), lines(is));
		Map<String, List<String>> wrote = firsts(marked, name);
		boolean ruled = isRuled(lines(is));
		int done = 0;
		for (int i = 0; i < marks.count(); ++i) {
			Conflicts.Conflict one = marks.get(i);
			lines.addAll(all.subList(done, one.start()));
			lines.add(OWN + open.size() + "\n");
			done = Math.min(all.size(), one.end() + 1);
			String mark = all.get(one.start());
			int[] place = place(mark, was.size());
			List<String> same = new ArrayList<>(
					all.subList(one.start(), done));
			if (place != null) {
				String now = moved(place, moved);
				same.set(0, "<<<<<<<" + now);
				int middle = one.middle() - one.start();
				if (same.get(middle).equals("=======" + mark.substring(7))) {
					same.set(middle, "=======" + now);
				}
			}
			open.add(same);
			List<String> first = all.subList(one.start() + 1, one.base());
			List<String> there = place != null
					? was.subList(place[0], place[0] + place[1])
					: wrote.get(mark);
			List<String> second = new ArrayList<>();
			// Of a mark that says nothing any line may be typed.
			if (there == null ||
					Collections.indexOfSubList(there, first) < 0) {
				second.addAll(first);
			}
			second.addAll(all.subList(one.middle() + 1, one.end()));
			open.add(second);
			ruled |= isRuled(second);
		}
		lines.addAll(all.subList(done, all.size()));
		ruled |= isRuled(lines);
		String joined = joined(lines(of), lines(is), lines, OWN);
		StringBuilder text = new StringBuilder();
		boolean both = false;
		String at = "";
		for (String line : joined != null
				? lines(joined)
				// Too much changed: all of both.
				: whole(lines(is), lines)) {
			if (line.startsWith("<<<<<<< ") && line.endsWith(OWN + "\n")) {
				both = true;
				at = line.substring(7, line.length() - 2);
				text.append("<<<<<<<").append(at).append("\n");
			} else if (line.equals("=======" + OWN + "\n")) {
				text.append("=======").append(ruled ? at : "").append("\n");
			} else if (line.equals(">>>>>>> " + OWN + "\n")) {
				both = false;
				text.append(">>>>>>> ").append(end).append("\n");
			} else if (line.startsWith(OWN)) {
				append(text, open.get(Integer.parseInt(line.trim()
						.substring(OWN.length())) +
						(both ? 1 : 0)));
			} else {
				text.append(line);
			}
		}
		return text.toString().getBytes(StandardCharsets.ISO_8859_1);
	}

	// Where in the file of before its lines were, and how many, as a mark of
	// rebased says; null for any other, or none that can be.
	private static int[] place(String mark, int size) {
		Matcher own = PLACE.matcher(mark);
		if (!own.matches()) {
			return null;
		}
		int from = Integer.parseInt(own.group(1));
		int count = Integer.parseInt(own.group(2));
		return from + count <= size ? new int[]{from, count} : null;
	}

	// What a mark says for place in the file that hunks lead to.
	private static String moved(int[] place, List<Hunk> hunks) {
		int by = 0;
		for (Hunk hunk : hunks != null ? hunks : List.<Hunk>of()) {
			if (hunk.end <= place[0]) {
				by = hunk.to - hunk.end;
			} else if (hunk.start < place[0] + place[1]) {
				// Changed, yet not where the conflict stands now.
				return " -\n";
			}
		}
		return " -" + (place[0] + by) + "," + place[1] + "\n";
	}

	// The first side of each clash in marked by its first mark, which says
	// where in the base it is; none for null.
	private static Map<String, List<String>> firsts(byte[] marked,
			String name) {
		Map<String, List<String>> firsts = new HashMap<>();
		if (marked != null) {
			List<String> lines = lines(marked);
			Conflicts marks = Conflicts.of(Text.of(new String(marked,
					StandardCharsets.UTF_8)), name);
			for (int i = 0; i < marks.count(); ++i) {
				Conflicts.Conflict one = marks.get(i);
				firsts.put(lines.get(one.start()), lines.subList(
						one.start() + 1, one.base()));
			}
		}
		return firsts;
	}

	private static List<String> ended(List<String> lines) {
		int last = lines.size() - 1;
		if (last >= 0 && !lines.get(last).endsWith("\n")) {
			lines.set(last, lines.get(last) + "\n");
		}
		return lines;
	}

	// Whether one of lines looks like the mark between two sides.
	private static boolean isRuled(List<String> lines) {
		for (String line : lines) {
			if (line.startsWith("=======") &&
					Conflicts.mark(line.trim()) == '=') {
				return true;
			}
		}
		return false;
	}

	private static List<String> whole(List<String> one, List<String> two) {
		StringBuilder text = new StringBuilder();
		mark(text, 0, 0, 0, one, two, OWN);
		return lines(text.toString());
	}

	/** The one text with the changes of both, or null: a clash. */
	static String joined(List<String> was, List<String> mine,
			List<String> its) {
		return joined(was, mine, its, null);
	}

	// name: what ends the marks of a clash, or null for no result then.
	private static String joined(List<String> was, List<String> mine,
			List<String> its, String name) {
		Map<String, Integer> ids = new HashMap<>();
		int[] b = ids(was, ids);
		List<Hunk> a = hunks(b, ids(mine, ids));
		List<Hunk> c = hunks(b, ids(its, ids));
		if (a == null || c == null) {
			return null;
		}
		StringBuilder merged = new StringBuilder();
		int done = 0;
		for (int i = 0, j = 0; i < a.size() || j < c.size(); ) {
			int start = i < a.size() && (j >= c.size() ||
					a.get(i).start <= c.get(j).start)
					? a.get(i).start : c.get(j).start;
			int end = start;
			int i0 = i;
			int j0 = j;
			// Every change that overlaps or touches those before.
			while (true) {
				if (i < a.size() && a.get(i).start <= end) {
					end = Math.max(end, a.get(i++).end);
				} else if (j < c.size() && c.get(j).start <= end) {
					end = Math.max(end, c.get(j++).end);
				} else {
					break;
				}
			}
			append(merged, was, done, start);
			List<String> one = i > i0 ? side(was, mine, a, i0, i, start, end)
					: null;
			List<String> two = j > j0 ? side(was, its, c, j0, j, start, end)
					: null;
			if (one != null && two != null && !one.equals(two)) {
				if (name == null) {
					return null;
				}
				mark(merged, start, end, a.get(i0).from -
						(a.get(i0).start - start), one, two, name);
			} else {
				append(merged, one != null ? one : two);
			}
			done = end;
		}
		append(merged, was, done, was.size());
		return merged.toString();
	}

	// Cut as clashes cuts them: what both wrote alike at the ends is outside.
	// from: where one is in its text, which the marks of rebased say.
	private static void mark(StringBuilder merged, int start, int end,
			int from, List<String> one, List<String> two, String name) {
		int most = Math.min(one.size(), two.size());
		int first = 0;
		while (first < most && one.get(first).equals(two.get(first))) {
			++first;
		}
		int last = 0;
		while (last < most - first && one.get(one.size() - 1 - last)
				.equals(two.get(two.size() - 1 - last))) {
			++last;
		}
		append(merged, one.subList(0, first));
		if (name.equals(OWN)) {
			merged.append("<<<<<<< -").append(from + first).append(",")
					.append(one.size() - first - last).append(OWN);
		} else {
			merged.append("<<<<<<< ").append(start).append(",")
					.append(end - start);
		}
		merged.append("\n");
		append(merged, one.subList(first, one.size() - last));
		endLine(merged);
		// It says which it is where a side has such a line of its own.
		merged.append("=======").append(name.equals(OWN) ? OWN
				: isRuled(one) || isRuled(two)
				? " " + start + "," + (end - start) : "").append("\n");
		append(merged, two.subList(first, two.size() - last));
		endLine(merged);
		merged.append(">>>>>>> ").append(name).append("\n");
		append(merged, one.subList(one.size() - last, one.size()));
	}

	private static void append(StringBuilder to, List<String> lines) {
		append(to, lines, 0, lines.size());
	}

	// The last line of a file may have no end.
	private static void endLine(StringBuilder text) {
		if (text.charAt(text.length() - 1) != '\n') {
			text.append("\n");
		}
	}

	/**
	 * A text as the editor has it, with neither its line ends nor a byte
	 * order mark; any other file as it is.
	 */
	static byte[] plain(byte[] file) {
		return file == null || !isText(file) ? file
				: SourceText.decode(file).getBytes(StandardCharsets.UTF_8);
	}

	/** Whether two files say the same, whatever their line ends are. */
	static boolean same(byte[] one, byte[] other) {
		return Arrays.equals(one, other) ||
				Arrays.equals(plain(one), plain(other));
	}

	/** The plain text with line ends as the first of as is. */
	static byte[] ended(byte[] plain, byte[] as) {
		int end = 0;
		while (end < as.length && as[end] != '\n') {
			++end;
		}
		return end == 0 || end == as.length || as[end - 1] != '\r' ? plain
				: new String(plain, StandardCharsets.UTF_8)
						.replace("\n", "\r\n")
						.getBytes(StandardCharsets.UTF_8);
	}

	static boolean isText(byte[] bytes) {
		for (byte one : bytes) {
			if (one == 0) {
				return false;
			}
		}
		return SourceText.decode(bytes) != null;
	}

	// One byte to a char, so nothing is lost on the way back.
	private static List<String> lines(byte[] bytes) {
		return lines(new String(bytes, StandardCharsets.ISO_8859_1));
	}

	private static List<String> lines(String text) {
		List<String> lines = new ArrayList<>();
		for (int start = 0; start < text.length(); ) {
			int end = text.indexOf('\n', start) + 1;
			if (end == 0) {
				end = text.length();
			}
			lines.add(text.substring(start, end));
			start = end;
		}
		return lines;
	}

	private static int[] ids(List<String> lines, Map<String, Integer> ids) {
		int[] out = new int[lines.size()];
		for (int i = 0; i < out.length; ++i) {
			Integer id = ids.get(lines.get(i));
			if (id == null) {
				id = ids.size();
				ids.put(lines.get(i), id);
			}
			out[i] = id;
		}
		return out;
	}

	private static void append(StringBuilder to, List<String> lines,
			int from, int end) {
		for (int i = from; i < end; ++i) {
			to.append(lines.get(i));
		}
	}

	// What lines start to end of the base are in the text of hunks from to
	// to, which all lie within.
	private static List<String> side(List<String> base, List<String> text,
			List<Hunk> hunks, int from, int to, int start, int end) {
		Hunk first = hunks.get(from);
		Hunk last = hunks.get(to - 1);
		return text.subList(first.from - (first.start - start),
				last.to + (end - last.end));
	}

	// The same with the hunks of kept, and what lies between them compared.
	private static List<Hunk> hunks(int[] base, int[] other,
			List<Hunk> kept) {
		List<Hunk> all = new ArrayList<>();
		int start = 0;
		int from = 0;
		for (int i = 0; i <= kept.size(); ++i) {
			Hunk next = i < kept.size() ? kept.get(i) : new Hunk(base.length,
					base.length, other.length, other.length);
			List<Hunk> between = hunks(
					Arrays.copyOfRange(base, start, next.start),
					Arrays.copyOfRange(other, from, next.from));
			if (between == null) {
				return null;
			}
			for (Hunk hunk : between) {
				all.add(new Hunk(start + hunk.start, start + hunk.end,
						from + hunk.from, from + hunk.to));
			}
			if (i < kept.size()) {
				all.add(next);
				start = next.end;
				from = next.to;
			}
		}
		return all;
	}

	// How other differs from base, or null where that is too much.
	private static List<Hunk> hunks(int[] base, int[] other) {
		boolean[] gone = new boolean[base.length + 1];
		boolean[] came = new boolean[other.length + 1];
		if (!new Diff(base, other, gone, came).run(0, base.length, 0,
				other.length)) {
			return null;
		}
		compact(base, gone, came);
		compact(other, came, gone);
		List<Hunk> hunks = new ArrayList<>();
		for (int i = 0, j = 0; i < base.length || j < other.length; ) {
			if (gone[i] || came[j]) {
				int start = i;
				int from = j;
				while (gone[i]) {
					++i;
				}
				while (came[j]) {
					++j;
				}
				hunks.add(new Hunk(start, i, from, j));
			} else {
				++i;
				++j;
			}
		}
		return hunks;
	}

	// The shortest script of Myers, in linear space.
	private static final class Diff {
		private final int[] a;
		private final int[] b;
		private final boolean[] gone;
		private final boolean[] came;
		private final int[] forth = new int[2 * MOST_CHANGES + 3];
		private final int[] back = new int[2 * MOST_CHANGES + 3];

		Diff(int[] a, int[] b, boolean[] gone, boolean[] came) {
			this.a = a;
			this.b = b;
			this.gone = gone;
			this.came = came;
		}

		boolean run(int al, int ah, int bl, int bh) {
			while (al < ah && bl < bh && a[al] == b[bl]) {
				++al;
				++bl;
			}
			while (al < ah && bl < bh && a[ah - 1] == b[bh - 1]) {
				--ah;
				--bh;
			}
			if (al == ah || bl == bh) {
				for (int i = al; i < ah; ++i) {
					gone[i] = true;
				}
				for (int i = bl; i < bh; ++i) {
					came[i] = true;
				}
				return true;
			}
			int n = ah - al;
			int m = bh - bl;
			int delta = n - m;
			boolean odd = (delta & 1) != 0;
			int most = Math.min((n + m + 1) / 2, MOST_CHANGES / 2);
			int o = MOST_CHANGES + 1;
			forth[o + 1] = 0;
			back[o + 1] = 0;
			// The furthest points of both ends, until they meet.
			for (int d = 0; d <= most; ++d) {
				// From the top, as git does, so that the same is found.
				for (int k = d; k >= -d; k -= 2) {
					int x = k == -d || k != d && forth[o + k - 1] <
							forth[o + k + 1]
							? forth[o + k + 1] : forth[o + k - 1] + 1;
					int y = x - k;
					while (x < n && y < m && a[al + x] == b[bl + y]) {
						++x;
						++y;
					}
					forth[o + k] = x;
					int other = delta - k;
					if (odd && other >= 1 - d && other <= d - 1 &&
							x <= n && y >= 0 && y <= m &&
							x + back[o + other] >= n) {
						return run(al, al + x, bl, bl + y) &&
								run(al + x, ah, bl + y, bh);
					}
				}
				for (int k = -d; k <= d; k += 2) {
					int x = k == -d || k != d && back[o + k - 1] <
							back[o + k + 1]
							? back[o + k + 1] : back[o + k - 1] + 1;
					int y = x - k;
					while (x < n && y < m && a[ah - 1 - x] == b[bh - 1 - y]) {
						++x;
						++y;
					}
					back[o + k] = x;
					int other = delta - k;
					if (!odd && other >= -d && other <= d &&
							x <= n && y >= 0 && y <= m &&
							x + forth[o + other] >= n) {
						return run(al, ah - x, bl, bh - y) &&
								run(ah - x, ah, bh - y, bh);
					}
				}
			}
			return false;
		}
	}

	// A run of changed lines that can lie in several places goes where git
	// puts it: beside a change of the other text, else as low as it can.
	private static void compact(int[] lines, boolean[] changed,
			boolean[] others) {
		Group group = new Group(changed);
		Group other = new Group(others);
		do {
			if (group.end == group.start) {
				continue;
			}
			int size;
			int earliest;
			int matching;
			do {
				size = group.end - group.start;
				matching = -1;
				while (group.up(lines)) {
					other.previous();
				}
				earliest = group.end;
				if (other.end > other.start) {
					matching = group.end;
				}
				while (group.down(lines)) {
					other.next();
					if (other.end > other.start) {
						matching = group.end;
					}
				}
			} while (size != group.end - group.start);
			if (group.end != earliest && matching != -1) {
				while (other.end == other.start) {
					group.up(lines);
					other.previous();
				}
			}
		} while (group.next() && other.next());
	}

	// The changed lines between two unchanged ones, perhaps none.
	private static final class Group {
		private final boolean[] changed;
		// The last of changed is beyond the text and never set.
		private final int count;
		int start;
		int end;

		Group(boolean[] changed) {
			this.changed = changed;
			count = changed.length - 1;
			while (changed[end]) {
				++end;
			}
		}

		boolean next() {
			if (end == count) {
				return false;
			}
			start = end + 1;
			for (end = start; changed[end]; ++end) {
			}
			return true;
		}

		boolean previous() {
			if (start == 0) {
				return false;
			}
			end = start - 1;
			for (start = end; start > 0 && changed[start - 1]; --start) {
			}
			return true;
		}

		boolean down(int[] lines) {
			if (end >= count || lines[start] != lines[end]) {
				return false;
			}
			changed[start++] = false;
			changed[end++] = true;
			while (changed[end]) {
				++end;
			}
			return true;
		}

		boolean up(int[] lines) {
			if (start == 0 || lines[start - 1] != lines[end - 1]) {
				return false;
			}
			changed[--start] = true;
			changed[--end] = false;
			while (start > 0 && changed[start - 1]) {
				--start;
			}
			return true;
		}
	}
}
