package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.editor.AnalysisScheduler;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.LineCompletionTest;

/**
 * {@link ShaderTree#declarations} answers what the compiler sees at a
 * place as a walk of the steps the parser wrote, up to the step of
 * the name at that place, does: the scopes it has opened and not
 * closed, and the macros the #define and #undef lines before it left.
 * And every name an arm a driver may compile holds, before the place,
 * in the scope that is open there.
 */
public class DeclarationsTest {
	@Test
	public void answersWhatTheWalkOfTheStepsAnswers() {
		Random random = new Random(4);
		List<String> texts = TreeTexts.own();
		int places = 0;
		for (int round = 0; round < 400; ++round) {
			String text = round < texts.size() ? texts.get(round)
					: texts.get(random.nextInt(texts.size()));
			for (int i = round < texts.size() ? 0 : random.nextInt(4); i-- > 0; ) {
				text = TreeTexts.damaged(text, random);
			}
			if (round % 5 == 4) {
				text = TreeTexts.soup(random, 60);
			}
			ShaderTree tree = ShaderTree.read(text);
			List<Integer> names = new ArrayList<>();
			for (int k = 0; k < tree.pieces.length; ++k) {
				RawTokens raw = tree.pieces[k].raw;
				for (int r = 0; r < raw.size; ++r) {
					if (raw.kind[r] == RawTokens.NAME) {
						names.add(tree.starts[k] + raw.start[r]);
					}
				}
			}
			int step = Math.max(1, names.size() / 60);
			for (int i = 0; i < names.size(); i += step, ++places) {
				int at = names.get(i);
				assertEquals("at " + at + " of:\n" + text, walk(tree, at),
						CompletionOracle.visible(tree, "", at));
			}
		}
		assertTrue("places: " + places, places > 10000);
	}

	// While the analysis is of the text a few edits ago, the new
	// editor's strip offers no name the analysis of the text refuses at
	// the caret, but a name the edits wrote or deleted. And a word typed
	// a few keys ahead of the analysis offers what it will once the
	// text is analysed.
	@Test
	public void anOlderAnalysisOffersNoNameFromTheWrongScope() {
		Random random = new Random(5);
		List<String> texts = TreeTexts.own();
		String[] typing = {"z", "x", "in", "t", "_1", "float", "vec3", " ",
				"\n", " zz", "\n\tzz"};
		int asked = 0;
		int older = 0;
		int ahead = 0;
		for (int round = 0; round < 600; ++round) {
			String text = texts.get(random.nextInt(texts.size()));
			for (int i = random.nextInt(3); i-- > 0; ) {
				text = TreeTexts.damaged(text, random);
			}
			text = text.replace("\r\n", "\n").replace('\r', '\n');
			// Words typed one to three keys ahead.
			List<int[]> words = words(text, 0, text.length());
			for (int w = 0; round % 2 == 0 && w < 8 && !words.isEmpty(); ++w) {
				int[] word = words.get(random.nextInt(words.size()));
				int length = word[1] - word[0];
				if (length < 2) {
					continue;
				}
				// Behind blanks typed before it too.
				boolean blank = word[0] > 0 && random.nextBoolean() &&
						Character.isWhitespace(text.charAt(word[0] - 1));
				int k = blank ? 0 : 1 + random.nextInt(length - 1);
				int j = 1 + random.nextInt(Math.min(3, length - k));
				int from = blank ? word[0] - 1 : word[0] + k;
				int caret = word[0] + k + j;
				ahead += comparesAhead(text, from, word[0], caret, word[1]) ? 1 : 0;
			}
			if (round % 2 == 0) {
				continue;
			}
			Lagging lag = new Lagging(text);
			for (int i = 1 + random.nextInt(4); i-- > 0; ) {
				String now = lag.document.text().toString();
				int at = random.nextInt(now.length() + 1);
				int end = Math.min(now.length(), at + random.nextInt(3));
				if (random.nextInt(8) == 0) {
					lag.document.undo();
				} else if (random.nextBoolean()) {
					lag.document.replace(at, end, Text.of(
							typing[random.nextInt(typing.length)]));
				} else {
					lag.become(TreeTexts.damaged(now, random));
				}
			}
			String now = lag.document.text().toString();
			List<Integer> carets = new ArrayList<>();
			for (int[] word : words(now, 0, now.length())) {
				if (random.nextInt(4) == 0) {
					carets.add(word[0] + 1 + random.nextInt(word[1] - word[0]));
				}
			}
			int[] compared = compareOlder(lag, carets);
			asked += compared[0];
			older += compared[1];
		}
		assertTrue("asked: " + asked + ", older: " + older + ", ahead: " +
				ahead, asked > 10000 && older > 2500 && ahead > 1000);
	}

	// The walk's cases, cut down to what makes each one.
	@Test
	public void anOlderAnalysisIsComparedWhereTheTreeHoldsItsWord() {
		// A name in its own initializer.
		assertTrue(typed("void f() { float cell = 2. * [ce]lls; }"));
		assertTrue(typed("void f() { float cell = [ce]lls) == 1; }"));
		// What an arm declares, in the line of its #ifdef.
		assertTrue(typed("#ifdef [G]L_X\nGH x;\n#endif\n"));
		// The tree ends the function at a word that starts an item.
		assertFalse(typed("float one(float value) ) { return value; } " +
				"[v]ec4 get(float x) { return x; }"));
		assertFalse(edited("void f() { float q = 1.;", "", "in",
				" float a = 1.5 * (q); }"));
		assertFalse(edited("void f() { float q = 1.; q = 6", "u ", "in",
				"+ q; }"));
		assertFalse(edited("void f() { for (int i = 0; i < 4;", "", "in",
				" ++i) {} }"));
		assertFalse(edited("void f() { float max1 = 1.; q ", "", "= zz",
				" max(max1); }"));
		// The word ends a declarator that went on, or stands before
		// what an arm declares: it is offered less, never more.
		assertTrue(typed("void f() { float mx [m]in(1., 2.); }"));
		assertTrue(typed("#ifdef GL_X\n[p]r\nprecion highp float;\n#endif\n"));
		// The word goes on from the line before.
		assertTrue(typed("#ifdef GL_X\nprecision hig\\\n[h]p float;\n#endif\n"));
		// A bracket deleted behind the caret, in the arm the caret is in.
		Lagging arm = new Lagging("#ifdef GL_X\nf (g(fill)) }");
		arm.document.replace(21, 22, Text.of(""));
		assertEquals(0, compareOlder(arm, List.of(13))[0]);
	}

	// Compares the word of text whose start in brackets is typed.
	private static boolean typed(String text) {
		int from = text.indexOf('[');
		int caret = text.indexOf(']') - 1;
		text = text.replace("[", "").replace("]", "");
		return comparesAhead(text, from, from, caret,
				words(text, from, from).get(0)[1]);
	}

	// Compares behind the last name of a text where now replaced was.
	private static boolean edited(String head, String was, String now,
			String tail) {
		Lagging lag = new Lagging(head + was + tail);
		lag.document.replace(head.length(), head.length() + was.length(),
				Text.of(now));
		List<int[]> words = words(head + now + tail, 0, Integer.MAX_VALUE);
		return compareOlder(lag, List.of(words.get(words.size() - 1)[1]))[0] > 0;
	}

	// Asserts that the keys from from to caret in text, typed ahead of
	// the analysis of it without its word from start to end, get offered
	// what they will once analysed; false where that is not compared.
	private static boolean comparesAhead(String text, int from, int start,
			int caret, int end) {
		Lagging lag = new Lagging(text.substring(0, from) + text.substring(end));
		for (int i = from; i < caret; ++i) {
			lag.document.replace(i, i, Text.of(text.substring(i, i + 1)));
		}
		Set<String> was = lag.strip(caret, false);
		Set<String> is = lag.strip(caret, true);
		String now = lag.document.text().toString();
		ShaderTree tree = ShaderTree.read(now);
		if (was == null || is == null || startsItem(tree, from, caret)) {
			return false;
		}
		// But the word itself, as it was and as it is, with what a line
		// continuation joins to its front.
		int front = start;
		while (text.startsWith("\\\n", front - 2)) {
			List<int[]> joined = words(text, front - 2, front - 2);
			if (joined.isEmpty() || joined.get(0)[1] != front - 2) {
				break;
			}
			front = joined.get(0)[0];
		}
		for (int written : new int[]{Math.max(start, from), caret}) {
			String spelling = text.substring(front, written).replace("\\\n", "");
			was.remove(spelling);
			is.remove(spelling);
		}
		// In a text the compiler refuses, or an arm it may not read, the
		// word may make a name of what is none without it.
		if (tree.isBroken() || isUndecided(tree, caret)) {
			is.retainAll(was);
		}
		assertEquals(now + "@" + caret, is, was);
		return true;
	}

	// Asserts that lag offers no name at carets that it does not once its
	// text is analysed; how many carets it compared, and how many of them
	// were offered a word before.
	private static int[] compareOlder(Lagging lag, List<Integer> carets) {
		String before = lag.analysed;
		String now = lag.document.text().toString();
		// What the edits wrote or deleted: the words that overlap the
		// characters between what the texts begin and end with.
		int head = 0;
		int tail = 0;
		int n = Math.min(before.length(), now.length());
		while (head < n && before.charAt(head) == now.charAt(head)) {
			++head;
		}
		while (tail < n - head && before.charAt(before.length() - 1 - tail) ==
				now.charAt(now.length() - 1 - tail)) {
			++tail;
		}
		Set<String> edited = new TreeSet<>();
		for (int[] word : words(before, head, before.length() - tail)) {
			edited.add(before.substring(word[0], word[1]));
		}
		for (int[] word : words(now, head, now.length() - tail)) {
			edited.add(now.substring(word[0], word[1]));
		}
		List<Set<String>> offered = new ArrayList<>();
		for (int caret : carets) {
			offered.add(lag.strip(caret, false));
		}
		ShaderTree tree = ShaderTree.read(now);
		int[] compared = new int[2];
		for (int c = 0; c < carets.size(); ++c) {
			int caret = carets.get(c);
			Set<String> was = offered.get(c);
			Set<String> is = lag.strip(caret, true);
			// Which names of an arm a driver may compile count depends on
			// all its brackets, also those behind the caret.
			if (was != null && is != null && !startsItem(tree, head, caret) &&
					!isUndecided(tree, caret)) {
				++compared[0];
				compared[1] += !was.isEmpty() ? 1 : 0;
				was.removeAll(is);
				was.removeAll(edited);
				assertEquals(now + "@" + caret + " after:\n" + before,
						Set.of(), was);
			}
		}
		return compared;
	}

	// Whether the word before caret is in an arm a driver may compile.
	private static boolean isUndecided(ShaderTree tree, int caret) {
		for (int k = 0; k < tree.pieces.length; ++k) {
			RawTokens raw = tree.pieces[k].raw;
			for (int r = 0; r < raw.size; ++r) {
				if (tree.starts[k] + raw.start[r] < caret &&
						caret <= tree.starts[k] + raw.end[r]) {
					return raw.is(r, RawTokens.UNDECIDED);
				}
			}
		}
		return false;
	}

	// Whether a word from from to to only starts an item outside functions,
	// as "in" does, or is the type of a function's head, as "r" in front
	// of "length(p)". The tree ends a function there that the compiler
	// refuses, and AnalysisScheduler.alike() does not see that.
	private static boolean startsItem(ShaderTree tree, int from, int to) {
		// The class of each name from from on, -1 for another token and
		// -2 for a "(", of either version, and where it starts.
		List<int[]> tokens = new ArrayList<>();
		for (int k = 0; k < tree.pieces.length; ++k) {
			RawTokens raw = tree.pieces[k].raw;
			for (int r = 0; r < raw.size; ++r) {
				int symbol = raw.symbol[r];
				if (tree.starts[k] + raw.end[r] >= from) {
					tokens.add(new int[]{raw.kind[r] == RawTokens.NAME ||
							raw.kind[r] == RawTokens.GLUED_NAME
							? Words.cls(symbol, 100) | Words.cls(symbol, 300)
							: symbol == Words.LEFT_PAREN ? -2 : -1,
							tree.starts[k] + raw.start[r]});
				}
			}
		}
		for (int i = 0; i < tokens.size() && tokens.get(i)[1] <= to; ++i) {
			int is = tokens.get(i)[0];
			if (is >= 0 && ((is & Words.TOP) != 0 || i + 2 < tokens.size() &&
					(is & ~Words.TYPE) == 0 && tokens.get(i + 1)[0] == 0 &&
					tokens.get(i + 2)[0] == -2)) {
				return true;
			}
		}
		return false;
	}

	// Where the words of text that overlap from to to start and end.
	private static List<int[]> words(String text, int from, int to) {
		List<int[]> words = new ArrayList<>();
		for (int i = 0; i < text.length(); ) {
			int start = i;
			while (i < text.length() && (Character.isLetterOrDigit(
					text.charAt(i)) || text.charAt(i) == '_')) {
				++i;
			}
			if (i > start && i >= from && start <= to) {
				words.add(new int[]{start, i});
			}
			i = Math.max(i, start + 1);
		}
		return words;
	}

	// A document whose analysis is held back until a strip is fresh.
	private static final class Lagging {
		final Document document;
		final String analysed;
		private final List<Runnable> tasks = new ArrayList<>();
		private final AnalysisScheduler scheduler;

		Lagging(String text) {
			analysed = text;
			document = new Document(Text.of(text));
			scheduler = new AnalysisScheduler(document,
					GlslSyntax.INSTANCE, 50, Runnable::run,
					new AnalysisScheduler.MainThread() {
						@Override
						public void post(Runnable task, long delayMillis) {
							tasks.add(task);
						}

						@Override
						public void cancel(Runnable task) {
							tasks.remove(task);
						}
					}, analysis -> {
			});
			drain();
		}

		int alike() {
			return scheduler.alike();
		}

		// Changes the text to text as a key does: what the two begin and
		// end with stays.
		void become(String text) {
			String now = document.text().toString();
			int head = 0;
			int tail = 0;
			int n = Math.min(now.length(), text.length());
			while (head < n && now.charAt(head) == text.charAt(head)) {
				++head;
			}
			while (tail < n - head && now.charAt(now.length() - 1 - tail) ==
					text.charAt(text.length() - 1 - tail)) {
				++tail;
			}
			document.replace(head, now.length() - tail,
					Text.of(text.substring(head, text.length() - tail)));
		}

		// The names the new editor offers at caret, from the latest
		// analysis, or once the text is analysed if fresh; null where
		// it offers as many as it may.
		Set<String> strip(int caret, boolean fresh) {
			document.select(caret, caret);
			if (fresh) {
				drain();
			}
			List<String> words = LineCompletionTest.strip(
					document.text().toString(), caret,
					scheduler.latest().reading(), scheduler.alike(),
					List.of());
			Set<String> names = new TreeSet<>(words);
			names.removeAll(GlslCompletion.KEYS);
			return words.size() < GlslCompletion.MAX_WORDS ? names : null;
		}

		private void drain() {
			while (!tasks.isEmpty()) {
				tasks.remove(0).run();
			}
		}
	}

	// The names a walk of the steps of tree sees before the name at.
	private static Set<String> walk(ShaderTree tree, int at) {
		List<List<String>> scopes = new ArrayList<>();
		scopes.add(new ArrayList<>());
		List<Integer> fields = new ArrayList<>();
		Map<String, Boolean> macros = new HashMap<>();
		// What arms with unmatched braces may declare for all that follows.
		List<String> always = new ArrayList<>();
		walk:
		for (int k = 0; k < tree.pieces.length; ++k) {
			Piece p = tree.pieces[k];
			int base = tree.starts[k];
			for (Macro d : p.definitions) {
				if (base + p.raw.start[d.nameAt()] < at &&
						(d.isDefined() || !d.guess())) {
					macros.put(p.symbols.name(d.name()), d.isDefined());
				}
			}
			if (base > at) {
				break;
			}
			// The first compiled token at or behind the place, and
			// whether the place is before it, in a directive or an arm.
			int caret = Integer.MAX_VALUE;
			boolean between = false;
			for (int i = 0; i < p.tokens.size; ++i) {
				int r = p.tokens.raw[i] >= 0 ? p.tokens.raw[i] : p.tokens.via[i];
				if (r >= 0 && base + p.raw.start[r] >= at) {
					caret = i;
					between = base + p.raw.start[r] > at;
					break;
				}
			}
			int m = 0;
			for (int i = 0; i < p.names.size; ++i) {
				byte step = p.names.step[i];
				int a = p.names.a[i];
				int b = p.names.b[i];
				int token = step == Names.OPEN || step == Names.CLOSE ? b
						: step == Names.END || step == Names.EITHER ||
						step == Names.PARAMETERS ? -1 : a;
				for (; m < p.maybe.length && p.maybe[m] <= Math.min(token,
						caret); m += 2) {
					maybe(p, m, at - base, scopes, always);
				}
				if (step == Names.OPEN || step == Names.CLOSE) {
					if (step == Names.OPEN ? b > caret
							: (missing(p, scopes.size() == 2 || block(p, i), b)
							? b + 1 : b) >= caret) {
						break walk;
					}
				} else if (step != Names.END && step != Names.EITHER &&
						step != Names.PARAMETERS && (a >= caret ||
						step == Names.VARIABLE && declaratorEnd(p, a) >
						(between ? caret - 1 : caret))) {
					break walk;
				}
				List<String> scope = scopes.get(scopes.size() - 1);
				switch (step) {
					case Names.OPEN -> scopes.add(new ArrayList<>());
					case Names.CLOSE -> scopes.remove(scopes.size() - 1);
					case Names.VARIABLE -> scope.add(p.spelling(a));
					case Names.FUNCTION -> scopes.get(0).add(p.spelling(a));
					case Names.STRUCT, Names.BLOCK -> {
						fields.clear();
						if (step == Names.STRUCT && a >= 0) {
							scope.add(p.spelling(a));
						}
					}
					case Names.FIELD -> fields.add(a);
					case Names.END -> {
						for (int f : b == 1 ? fields : List.<Integer>of()) {
							scope.add(p.spelling(f));
						}
					}
					default -> {
					}
				}
			}
			for (; m < p.maybe.length && p.maybe[m] <= caret; m += 2) {
				maybe(p, m, at - base, scopes, always);
			}
		}
		Set<String> seen = new TreeSet<>(always);
		for (List<String> scope : scopes) {
			seen.addAll(scope);
		}
		for (Map.Entry<String, Boolean> macro : macros.entrySet()) {
			if (macro.getValue()) {
				seen.add(macro.getKey());
			}
		}
		return seen;
	}

	// The token behind the declarator of token a with its initializer.
	private static int declaratorEnd(Piece p, int a) {
		for (int j = 0; j < p.nodes.size; ++j) {
			if (p.nodes.kind[j] == Nodes.DECLARATOR && p.nodes.first[j] == a) {
				return p.nodes.end[j];
			}
		}
		return a + 1;
	}

	// Adds the name of maybe pair m of p to what it is seen in.
	private static void maybe(Piece p, int m, int at,
			List<List<String>> scopes, List<String> always) {
		int name = p.maybe[m + 1];
		int before = p.maybe[m] - 1;
		int r = before < 0 ? 0 : 1 + Math.max(p.tokens.raw[before],
				p.tokens.via[before]);
		while (r < p.raw.size - 1 && (p.raw.is(r, RawTokens.DIRECTIVE) ||
				!p.raw.is(r, RawTokens.UNDECIDED))) {
			++r;
		}
		if (p.raw.start[r] > at) {
			// In the line of the #if that the arm is behind.
			return;
		}
		if (Math.min(name, ~name) != Preprocessor.ANYTHING) {
			(name < 0 ? always : scopes.get(scopes.size() - 1)).add(
					p.symbols.name(name < 0 ? ~name : name));
		}
	}

	// Whether the scope that step close of p closes opens at a "{".
	private static boolean block(Piece p, int close) {
		int i = close;
		while (p.names.step[i] != Names.OPEN || p.names.a[i] != close) {
			--i;
		}
		int open = p.names.b[i];
		return open < p.tokens.size &&
				p.tokens.symbol[open] == Words.LEFT_BRACE;
	}

	// Whether a function or a block (body) that compiled token close of p
	// ends is missing its "}" and goes on over the next token: a word
	// that only starts an item outside functions, or the type of a
	// function's head.
	private static boolean missing(Piece p, boolean body, int close) {
		int[] symbol = p.tokens.symbol;
		int v = p.versionAfter;
		int next = close + 1;
		return body && symbol[close] != Words.RIGHT_BRACE &&
				next < p.tokens.size &&
				((Words.cls(symbol[next], v) & Words.TOP) != 0 ||
						(next + 2 < p.tokens.size &&
								(Words.cls(symbol[next], v) & ~Words.TYPE) == 0 &&
								Words.cls(symbol[next + 1], v) == 0 &&
								symbol[next + 2] == Words.LEFT_PAREN));
	}
}
