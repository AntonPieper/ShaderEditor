package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

// Whatever the text looks like, all(), next(), previous() and the marks
// speak of the matches a naive search finds, and the main thread reads no
// more than it may. The texts are generated from fixed seeds.
public class SearchScanTest {
	private static final Search.Cancel GO_ON = () -> false;

	@Test
	public void linesOfAnyLengthMixed() {
		for (int seed = 0; seed < 5; ++seed) {
			Random random = new Random(100 + seed);
			StringBuilder sb = new StringBuilder();
			int[] lengths = {0, 1, 5, 80, 10_000};
			boolean huge = false;
			for (int i = 0, n = 30 + random.nextInt(30); i < n; ++i) {
				int length = lengths[random.nextInt(lengths.length)];
				if (!huge && random.nextInt(25) == 0) {
					length = 200_000;
					huge = true;
				}
				letters(sb, random, length, "aab AB_");
				sb.append('\n');
			}
			check(sb.toString(), random);
		}
	}

	@Test
	public void thousandsOfEmptyLinesInARow() {
		for (int seed = 0; seed < 4; ++seed) {
			Random random = new Random(200 + seed);
			StringBuilder sb = new StringBuilder();
			for (int i = 0, n = 5_000 + random.nextInt(15_000); i < n; ++i) {
				if (random.nextInt(2_000) == 0) {
					letters(sb, random, 1 + random.nextInt(6), "ab");
				}
				sb.append('\n');
			}
			letters(sb, random, 3, "ab");
			check(sb.toString(), random);
		}
	}

	@Test
	public void oneLineOnly() {
		int[] lengths = {1, 5, 80, 10_000, 200_000};
		for (int seed = 0; seed < lengths.length; ++seed) {
			Random random = new Random(300 + seed);
			StringBuilder sb = new StringBuilder();
			letters(sb, random, lengths[seed], "aab AB_");
			check(sb.toString(), random);
		}
	}

	@Test
	public void onlyLineBreaks() {
		for (int n : new int[]{0, 1, 2, 5_000, 40_000}) {
			Random random = new Random(400 + n);
			check("\n".repeat(n), random);
		}
	}

	@Test
	public void theSameLetterOverAndOver() {
		for (int seed = 0; seed < 6; ++seed) {
			Random random = new Random(500 + seed);
			StringBuilder sb = new StringBuilder();
			int[] runs = {1, 7, 100, 10_000, 200_000};
			for (int i = 0, n = 1 + random.nextInt(4); i < n; ++i) {
				sb.append("a".repeat(runs[random.nextInt(runs.length)]));
				sb.append(random.nextBoolean() ? "\n" : "b");
			}
			check(sb.toString(), random);
		}
	}

	@Test
	public void matchesAtBothEndsOfLinesAndOfTheText() {
		for (int seed = 0; seed < 5; ++seed) {
			Random random = new Random(600 + seed);
			String[] words = {"ab", "Ab", "abab", "a", "aa"};
			StringBuilder sb = new StringBuilder();
			for (int i = 0, n = 10 + random.nextInt(30); i < n; ++i) {
				String word = words[random.nextInt(words.length)];
				sb.append(word);
				letters(sb, random, random.nextInt(3) == 0
						? 0 : random.nextInt(2_000), " _b");
				sb.append(word).append('\n');
			}
			sb.append(words[random.nextInt(words.length)]);
			check(sb.toString(), random);
		}
	}

	@Test
	public void aSmallTextIsNeverBeyondTheMainThread() {
		for (int seed = 0; seed < 20; ++seed) {
			Random random = new Random(700 + seed);
			StringBuilder sb = new StringBuilder();
			letters(sb, random, 1 + random.nextInt(150), "ab A\n");
			String text = sb.toString();
			for (String q : new String[]{"a", "ab", "aa", "abab", "b A"}) {
				Search.Query query = new Search.Query(q, random.nextBoolean(),
						random.nextBoolean());
				for (int at = 0; at <= text.length(); ++at) {
					assertNotEquals(Search.UNKNOWN, Search.next(Text.of(text),
							query, at, main()));
					assertNotEquals(Search.UNKNOWN, Search.previous(
							Text.of(text), query, at, main()));
				}
			}
		}
	}

	@Test
	public void theCountIsCancelledByTheCharactersItReadsNotTheLines() {
		String lines = "\n".repeat(100_000);
		String line = "a".repeat(200_000);
		for (String text : new String[]{lines, line}) {
			int[] looks = {0};
			Search.all(Text.of(text), new Search.Query("b", false, false),
					() -> {
						++looks[0];
						return false;
					});
			// About one look per 4,096 characters, never one per line or
			// none in a long one.
			assertTrue(text.length() + " " + looks[0],
					looks[0] >= text.length() / 5_000 &&
							looks[0] <= text.length() / 2_000);
		}
	}

	private static void check(String text, Random random) {
		Text t = Text.of(text);
		for (Search.Query query : queries(text, random)) {
			List<Integer> expected = naive(text, query);
			checkAll(t, query, expected);
			checkSteps(t, text, query, expected, random);
			checkMarks(text, query, expected, random);
		}
	}

	private static List<Search.Query> queries(String text, Random random) {
		List<Search.Query> queries = new ArrayList<>();
		String[] some = {"a", "ab", "aa", "abab", "B", "a b", "_a", "aaa"};
		String[] sampled = new String[2];
		for (int i = 0; i < sampled.length; ++i) {
			int at = random.nextInt(text.length() + 1);
			int end = text.indexOf('\n', at);
			end = end < 0 ? text.length() : end;
			int length = new int[]{1, 2, 5, 40}[random.nextInt(4)];
			sampled[i] = text.substring(at, Math.min(end, at + length));
		}
		String[] texts = {some[random.nextInt(some.length)],
				some[random.nextInt(some.length)], sampled[0], sampled[1],
				// Longer than most lines.
				"ab".repeat(60), "a".repeat(100)};
		for (String q : texts) {
			if (!q.isEmpty()) {
				queries.add(new Search.Query(q, random.nextBoolean(),
						random.nextBoolean()));
			}
		}
		return queries;
	}

	private static void checkAll(Text t, Search.Query query,
			List<Integer> expected) {
		Search.Matches all = Search.all(t, query, GO_ON);
		int count = Math.min(expected.size(), Search.MAX);
		assertEquals(describe(query), count, all.count());
		assertEquals(expected.size() > Search.MAX, all.more());
		for (int i = 0; i < count; ++i) {
			assertEquals(describe(query) + " #" + i, (int) expected.get(i),
					all.start(i));
		}
	}

	private static void checkSteps(Text t, String text,
			Search.Query query, List<Integer> expected, Random random) {
		List<Integer> offsets = new ArrayList<>();
		offsets.add(0);
		offsets.add(text.length());
		for (int i = 0; i < 10; ++i) {
			offsets.add(random.nextInt(text.length() + 1));
		}
		for (int i = 0; i < 3 && !expected.isEmpty(); ++i) {
			int start = expected.get(random.nextInt(expected.size()));
			offsets.add(start);
			offsets.add(start + 1);
			offsets.add(Math.min(text.length(),
					start + query.text().length()));
		}
		int newline = text.indexOf('\n');
		if (newline >= 0) {
			offsets.add(newline);
			offsets.add(newline + 1);
		}
		for (int offset : offsets) {
			String what = describe(query) + " at " + offset;
			int next = nextOf(expected, offset);
			int previous = previousOf(expected, offset);
			assertEquals("next " + what, next, Search.next(t, query, offset,
					new Search.Budget(Long.MAX_VALUE)));
			assertEquals("previous " + what, previous, Search.previous(t,
					query, offset, new Search.Budget(Long.MAX_VALUE)));
			Search.Budget budget = main();
			int found = Search.next(t, query, offset, budget);
			assertTrue("next " + what, found == Search.UNKNOWN ||
					found == next);
			assertTrue(budget.read() <= Search.MAIN_CHARS);
			found = Search.previous(t, query, offset, budget = main());
			assertTrue("previous " + what, found == Search.UNKNOWN ||
					found == previous);
			assertTrue(budget.read() <= Search.MAIN_CHARS);
		}
	}

	// The marks of a few stretches of lines, as a frame draws them.
	private static void checkMarks(String text,
			Search.Query query, List<Integer> expected, Random random) {
		String[] lines = text.split("\n", -1);
		int length = query.text().length();
		int[] starts = new int[lines.length];
		for (int i = 1; i < lines.length; ++i) {
			starts[i] = starts[i - 1] + lines[i - 1].length() + 1;
		}
		for (int i = 0; i < 8; ++i) {
			int n = random.nextInt(lines.length);
			String line = lines[n];
			int from = Math.max(0, random.nextInt(line.length() + 1) -
					random.nextInt(3) * length);
			int to = Math.min(line.length(), from +
					new int[]{1, 20, 80, 300}[random.nextInt(4)]);
			if (to <= from) {
				continue;
			}
			int lo = Math.max(0, from - length + 1);
			List<Integer> all = new ArrayList<>();
			for (int start : expected) {
				if (start >= starts[n] + lo && start < starts[n] + to) {
					all.add(start - starts[n]);
				}
			}
			String what = describe(query) + " line " + n + " " + lo + ".." +
					to;
			List<Integer> marked = new ArrayList<>();
			assertTrue(Search.marks(line, lo, to, query,
					new Search.Budget(Long.MAX_VALUE), marked::add));
			assertEquals(what, all, marked);
			marked.clear();
			Search.Budget budget = new Search.Budget(
					Search.marksBudget(lo, to, length));
			boolean complete = Search.marks(line, lo, to, query, budget,
					marked::add);
			assertTrue(what, budget.read() <=
					Search.marksBudget(lo, to, length));
			// Whatever it marks is right, and all of them when it can.
			assertEquals(what, all.subList(0, marked.size()), marked);
			if (complete) {
				assertEquals(what, all, marked);
			}
		}
	}

	private static int nextOf(List<Integer> expected, int offset) {
		for (int start : expected) {
			if (start >= offset) {
				return start;
			}
		}
		return expected.isEmpty() ? -1 : expected.get(0);
	}

	private static int previousOf(List<Integer> expected, int offset) {
		for (int i = expected.size(); i-- > 0; ) {
			if (expected.get(i) < offset) {
				return expected.get(i);
			}
		}
		return expected.isEmpty() ? -1 : expected.get(expected.size() - 1);
	}

	// The matches of a naive search: from the start, each the first from
	// the end of the one before.
	private static List<Integer> naive(String text, Search.Query query) {
		List<Integer> starts = new ArrayList<>();
		String q = query.text();
		int length = q.length();
		for (int i = 0; i + length <= text.length(); ) {
			boolean occurs = text.regionMatches(!query.matchCase(), i, q, 0,
					length) &&
					(!query.wholeWord() ||
							(i == 0 || !word(text.charAt(i - 1))) &&
									(i + length == text.length() ||
											!word(text.charAt(i + length))));
			if (occurs) {
				starts.add(i);
				i += length;
			} else {
				++i;
			}
		}
		return starts;
	}

	private static boolean word(char c) {
		return c == '_' || Character.isLetterOrDigit(c);
	}

	private static void letters(StringBuilder sb, Random random, int length,
			String alphabet) {
		for (int i = 0; i < length; ++i) {
			sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
		}
	}

	private static Search.Budget main() {
		return new Search.Budget(Search.MAIN_CHARS);
	}

	private static String describe(Search.Query query) {
		String q = query.text();
		return "\"" + (q.length() > 12 ? q.substring(0, 12) + "..." +
				q.length() : q) + "\"" + (query.matchCase() ? " case" : "") +
				(query.wholeWord() ? " word" : "");
	}
}
