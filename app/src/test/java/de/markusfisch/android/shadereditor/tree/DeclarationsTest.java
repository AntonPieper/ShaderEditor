package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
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
				String keys = text.substring(from, caret);
				Lagging lag = new Lagging(text.substring(0, from) +
						text.substring(word[1]));
				for (int i = 0; i < keys.length(); ++i) {
					lag.document.replace(from + i, from + i,
							Text.of(keys.substring(i, i + 1)));
				}
				Set<String> was = lag.strip(caret, false);
				Set<String> is = lag.strip(caret, true);
				if (was != null && is != null) {
					// But the word itself, as it was and as it is.
					for (String spelling : List.of(text.substring(word[0],
							word[0] + k), text.substring(word[0], caret))) {
						was.remove(spelling);
						is.remove(spelling);
					}
					assertEquals(lag.document.text() + "@" + caret, is, was);
					++ahead;
				}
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
			String before = lag.analysed;
			String now = lag.document.text().toString();
			// What the edits wrote or deleted: the words that overlap
			// the characters between what the texts begin and end with.
			int head = 0;
			int tail = 0;
			int n = Math.min(before.length(), now.length());
			while (head < n && before.charAt(head) == now.charAt(head)) {
				++head;
			}
			while (tail < n - head && before.charAt(before.length() - 1 -
					tail) == now.charAt(now.length() - 1 - tail)) {
				++tail;
			}
			Set<String> edited = new TreeSet<>();
			for (int[] word : words(before, head, before.length() - tail)) {
				edited.add(before.substring(word[0], word[1]));
			}
			for (int[] word : words(now, head, now.length() - tail)) {
				edited.add(now.substring(word[0], word[1]));
			}
			List<Integer> carets = new ArrayList<>();
			List<Set<String>> offered = new ArrayList<>();
			for (int[] word : words(now, 0, now.length())) {
				if (random.nextInt(4) == 0) {
					carets.add(word[0] + 1 + random.nextInt(word[1] - word[0]));
					offered.add(lag.strip(carets.get(carets.size() - 1), false));
				}
			}
			for (int c = 0; c < carets.size(); ++c) {
				int caret = carets.get(c);
				Set<String> was = offered.get(c);
				Set<String> is = lag.strip(caret, true);
				if (was != null && is != null) {
					older += !was.isEmpty() ? 1 : 0;
					was.removeAll(is);
					was.removeAll(edited);
					assertEquals(now + "@" + caret + " after:\n" + before,
							Set.of(), was);
					++asked;
				}
			}
		}
		assertTrue("asked: " + asked + ", older: " + older + ", ahead: " +
				ahead, asked > 10000 && older > 3000 && ahead > 1000);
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
			// The first compiled token at or behind the place.
			int caret = Integer.MAX_VALUE;
			for (int i = 0; i < p.tokens.size; ++i) {
				int r = p.tokens.raw[i] >= 0 ? p.tokens.raw[i] : p.tokens.via[i];
				if (r >= 0 && base + p.raw.start[r] >= at) {
					caret = i;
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
					maybe(p, m, scopes, always);
				}
				if (step == Names.OPEN || step == Names.CLOSE) {
					if (step == Names.OPEN ? b > caret
							: (missing(p, scopes.size() == 2 || block(p, i), b)
							? b + 1 : b) >= caret) {
						break walk;
					}
				} else if (step != Names.END && step != Names.EITHER &&
						step != Names.PARAMETERS && a >= caret) {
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
				maybe(p, m, scopes, always);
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

	// Adds the name of maybe pair m of p to what it is seen in.
	private static void maybe(Piece p, int m, List<List<String>> scopes,
			List<String> always) {
		int name = p.maybe[m + 1];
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
