package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

// What Find shows for a query, as FindBar asks for it: from where the search
// began, which typing does not move.
public class SearchStartTest {
	private static final Search.Cancel GO_ON = () -> false;

	private static final String WORD = "smoothstep";
	// So that the lines before smoothstep are more than a key reads.
	private static final String FILLER = " ".repeat(40);
	// smo near the top; the rest of smoothstep beyond what a key reads.
	private static final String CODE = lines(0, 5) + "smo\n" +
			lines(6, 600) + "x = smoothstep(a, b, t);\n" + lines(601, 700) +
			"end";

	@Test
	public void shorteningAQueryGoesBackToItsFirstMatchFromWhereItBegan() {
		Find find = new Find(CODE, 0);
		for (int n = 1; n <= WORD.length(); ++n) {
			find.type(WORD.substring(0, n));
		}
		assertEquals(CODE.indexOf(WORD), find.selection());
		for (int n = WORD.length() - 1; n > 0; --n) {
			find.type(WORD.substring(0, n));
			assertEquals(WORD.substring(0, n), fresh(WORD.substring(0, n)),
					find.selection());
		}
		assertEquals(CODE.indexOf('s'), find.selection());
	}

	@Test
	public void theWayBackReadsNoMoreThanAKeyDoes() {
		Find find = new Find(CODE, 0);
		find.type(WORD);
		// Not found within what a key reads, but by the count.
		assertEquals(CODE.indexOf(WORD), find.selection());
		assertEquals(Search.UNKNOWN, Search.next(Text.of(CODE),
				new Search.Query(WORD, false, false), 0, main()));
		// The way back is a search of a key's size, from where it began.
		assertEquals(CODE.indexOf("smo"), Search.next(Text.of(CODE),
				new Search.Query("smo", false, false), find.origin.at(),
				main()));
	}

	@Test
	public void aQueryShowsTheSameMatchWhateverWasTypedBefore() {
		String[] typed = {"smooth", "x", "T", WORD, "st", "s", "se", "sm",
				"(a", "smo", "", "e", "end", "SMO"};
		for (int options = 0; options < 4; ++options) {
			boolean matchCase = (options & 1) != 0;
			boolean wholeWord = (options & 2) != 0;
			for (String query : typed) {
				int expected = fresh(query, matchCase, wholeWord);
				Find find = new Find(CODE, 0);
				find.matchCase = matchCase;
				find.wholeWord = wholeWord;
				for (String before : typed) {
					find.type(before);
					find.type(query);
					assertEquals(before + " then " + query + " " + options,
							expected, find.shown());
				}
			}
		}
	}

	@Test
	public void anEmptyQueryAfterAShorterOneAndTypingAgainChangeNothing() {
		Find find = new Find(CODE, 0);
		find.type("s");
		int first = find.selection();
		find.type(WORD);
		find.type("");
		// Nothing to show; the match stays selected.
		assertEquals(CODE.indexOf(WORD), find.selection());
		find.type("s");
		assertEquals(first, find.selection());
		find.type("");
		find.type("sm");
		assertEquals(CODE.indexOf("sm"), find.selection());
		find.type(WORD);
		find.type("");
		find.type("smoo");
		find.type("sm");
		assertEquals(CODE.indexOf("sm"), find.selection());
	}

	@Test
	public void nextAndATapBeginTheSearchWhereTheyGo() {
		Find find = new Find(CODE, 0);
		find.type("s");
		int second = find.next();
		assertEquals(CODE.indexOf("smoothstep"), second);
		// Shortened, a query shows the first match from there.
		find.type(WORD);
		find.type("smooth");
		assertEquals(second, find.selection());
		find.type("s");
		assertEquals(second, find.selection());
		// A tap in the code, and a query is looked for from there.
		int tap = CODE.indexOf("x = smoothstep") + 1;
		find.tap(tap);
		find.type("st");
		assertEquals(CODE.indexOf("st", tap), find.selection());
		find.type("s");
		assertEquals(CODE.indexOf("s", tap), find.selection());
	}

	@Test
	public void previousBeginsTheSearchWhereItGoes() {
		int line = CODE.indexOf("x = smoothstep");
		Find find = new Find(CODE, line);
		find.type("s");
		assertEquals(line + 4, find.selection());
		int before = find.previous();
		assertEquals(CODE.indexOf('s'), before);
		find.type("st");
		assertEquals(CODE.indexOf("st"), find.selection());
		find.type("s");
		assertEquals(before, find.selection());
	}

	@Test
	public void nextAfterShorteningFollowsTheMatchShown() {
		Find find = new Find(CODE, 0);
		find.type(WORD);
		find.type("s");
		assertEquals(CODE.indexOf("smo"), find.selection());
		assertEquals(CODE.indexOf("s", CODE.indexOf("smo") + 1), find.next());
	}

	@Test
	public void aSearchBegunBehindTheLastMatchGoesRoundTheEnd() {
		Find find = new Find(CODE, CODE.length());
		find.type("s");
		assertEquals(CODE.indexOf("smo"), find.selection());
		find.type(WORD);
		assertEquals(CODE.indexOf(WORD), find.selection());
		find.type("sm");
		assertEquals(CODE.indexOf("smo"), find.selection());
	}

	private static Search.Budget main() {
		return new Search.Budget(Search.MAIN_CHARS);
	}

	private static Search.Budget unlimited() {
		return new Search.Budget(Long.MAX_VALUE);
	}

	// The match a query shows, typed as the first.
	private static int fresh(String query) {
		return fresh(query, false, false);
	}

	private static int fresh(String query, boolean matchCase,
			boolean wholeWord) {
		Find find = new Find(CODE, 0);
		find.matchCase = matchCase;
		find.wholeWord = wholeWord;
		find.type(query);
		return find.shown();
	}

	private static String lines(int from, int to) {
		StringBuilder sb = new StringBuilder();
		for (int i = from; i < to; ++i) {
			sb.append("// ").append(i % 7).append(FILLER).append('\n');
		}
		return sb.toString();
	}

	// FindBar without its views: types a query, counts it, steps.
	private static final class Find {
		final Document document;
		final SearchStart origin = new SearchStart();
		Search.Query query = Search.Query.NONE;
		boolean matchCase;
		boolean wholeWord;
		// The match the last query showed, -1 for none.
		int shown = -1;

		Find(String code, int caret) {
			document = new Document(Text.of(code));
			document.select(caret, caret);
			origin.begin(caret);
			document.addListener(new Document.Listener() {
				@Override
				public void onUpdate() {
					Document.Selection s = document.selection();
					origin.selected(s.start(), s.end());
				}
			});
		}

		int selection() {
			return document.selection().start();
		}

		int shown() {
			return shown;
		}

		// A key: the match a few lines on, else the count's.
		void type(String text) {
			query = new Search.Query(text, matchCase, wholeWord);
			int at = Search.next(document.text(), query, origin.at(),
					main());
			if (at == Search.UNKNOWN) {
				Search.Matches matches = Search.all(document.text(), query,
						GO_ON);
				int i = matches.after(origin.at());
				at = matches.count() == 0
						? -1
						: matches.start(i < matches.count() ? i : 0);
			}
			shown = at;
			if (at >= 0) {
				select(at);
			}
		}

		int next() {
			int at = Search.next(document.text(), query,
					document.selection().end(), unlimited());
			select(at);
			origin.begin(at);
			return at;
		}

		int previous() {
			int at = Search.previous(document.text(), query,
					document.selection().start(), unlimited());
			select(at);
			origin.begin(at);
			return at;
		}

		void tap(int offset) {
			document.select(offset, offset);
		}

		private void select(int at) {
			origin.shows(at, at + query.text().length());
			document.select(at, at + query.text().length());
		}
	}
}
