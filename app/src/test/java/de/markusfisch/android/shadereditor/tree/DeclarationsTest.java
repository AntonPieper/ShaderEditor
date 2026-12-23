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
	// What a text of the app, or a damaged copy of it, is read as is drawn
	// from the text alone (TreeTexts.drawsOf), so a text that is added or
	// changed changes nothing for the others.
	@Test
	public void answersWhatTheWalkOfTheStepsAnswers() {
		int places = 0;
		for (String own : TreeTexts.own()) {
			Random random = TreeTexts.drawsOf(own, 4);
			for (int draw = 0; draw < DRAWS; ++draw) {
				String text = own;
				for (int i = draw == 0 ? 0 : random.nextInt(4); i-- > 0; ) {
					text = TreeTexts.damaged(text, random);
				}
				places += compareWalk(text);
			}
		}
		for (int soup = 0; soup < SOUPS; ++soup) {
			places += compareWalk(TreeTexts.soup(new Random(soup), 60));
		}
		assertTrue("places: " + places, places > 10000);
	}

	// What a construct the text leaves open declares is seen to the end
	// of the text: a function, a block, a loop with its head and a body
	// that is not finished, with or without braces, and what a text that
	// goes on behind the place leaves open as well. What is closed ends.
	@Test
	public void whatIsOpenAtTheEndOfTheTextIsInScope() {
		StringBuilder wrong = new StringBuilder();
		// A function, a plain block.
		sees(wrong, "float g;\nvoid f(float p) {\n\tfloat a = 1.;\n|", "g f p a");
		sees(wrong, "void f() {\n\tfloat a = 1.;\n\t{\n\t\tfloat b = 2.;\n|",
				"f a b");
		sees(wrong, "void f() {\n\t{\n\t\t|float b = 2.;\n\t\t|b = 3.;\n|",
				"f", "f b", "f b");
		sees(wrong, "void f() {\n\t{\n\t\tfloat b = 2.;\n\t}\n|", "f");
		// The head of a function is open until its ";" or its body.
		sees(wrong, "float f(float p)\n|", "f p");
		sees(wrong, "float f(float p);\n|", "f");
		sees(wrong, "float f(float p) {\n\treturn p;\n}\n|", "f");
		// A for, with and without braces.
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i) {\n\t\tfloat b;\n|",
				"f i b");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i) {\n\t\t|float b;\n"
				+ "\t\t|b = float(i);\n|", "f i", "f i b", "f i b");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i) {\n\t}\n|", "f");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i)\n|", "f i");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i)\n\t\tg += |",
				"f i");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i)\n\t\tg += float(i)|"
				, "f i");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i) g();\n|", "f");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4;|", "f i");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i)|", "f i");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i)\n\t\t|g += 1.;\n|",
				"f i", "f");
		// A while, with and without braces.
		sees(wrong, "void f() {\n\twhile (bool b = true) {\n|", "f b");
		sees(wrong, "void f() {\n\twhile (bool b = true)\n|", "f b");
		sees(wrong, "void f() {\n\twhile (bool b = true) {}\n|", "f");
		sees(wrong, "void f() {\n\twhile (bool b = true) g();\n|", "f");
		// An if and an else.
		sees(wrong, "void f() {\n\tif (true) {\n\t\tfloat t;\n|", "f t");
		sees(wrong, "void f() {\n\tif (true) {\n\t\tfloat t;\n\t} else {\n"
				+ "\t\tfloat u;\n|", "f u");
		sees(wrong, "void f() {\n\tif (true) {\n\t\tfloat t;\n\t} else\n|", "f");
		sees(wrong, "void f() {\n\tif (true) g(); else\n|", "f");
		// A for in a for, and a loop after another that is closed.
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i) {\n"
				+ "\t\tfor (int j = 0; j < 4; ++j) {\n|", "f i j");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i)\n"
				+ "\t\tfor (int j = 0; j < 4; ++j)\n|", "f i j");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i) {\n"
				+ "\t\tfor (int j = 0; j < 4; ++j) {}\n|", "f i");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i) {\n"
				+ "\t\tfor (int j = 0; j < 4; ++j) {\n\t\t\t|g += 1.;\n\t\t}\n"
				+ "\t\t|g += 1.;\n|", "f i j", "f i", "f i");
		sees(wrong, "void f() {\n\tfor (int i = 0; i < 4; ++i) {}\n"
				+ "\tfor (int j = 0; j < 4; ++j) {\n|", "f j");
		// And behind an arm that is off, to the end of the text: where
		// the compiled text ends in the loop.
		sees(wrong, "#ifndef A\n#define A\nfloat f(float p) {\n\tfloat sum = 0.;\n"
				+ "\tfor (int i = 0; i < 4; ++i) {\n#else\n|sum += p;\n|#endif\n|",
				"A f i p sum");
		// A word that only starts an item outside functions ends the
		// scopes where it ends: "in" while "int" is typed, at its start.
		String version = "#version 300 es\n";
		sees(wrong, version + "void f() {\n\tfloat a;\n\t{\n\t\t|in", "f a");
		sees(wrong, version + "void f() {\n\tfor (int i = 0; i < 4; ++i) {\n"
				+ "\t\t|in", "f i");
		sees(wrong, version + "void f() {\n\tfor (int i = 0; i < 4; ++i)\n"
				+ "\t\t|in", "f i");
		sees(wrong, version + "void f() {\n\tfor (int i = 0; i < 4;\n\t\t|in",
				"f i");
		assertEquals("", wrong.toString());
	}

	// Tells in wrong where the names declared at each "|" of marked, which
	// is not in the text, are not those of names in order (the last one
	// for the rest), as the tree says, or are not what the walk of its
	// steps says.
	private static void sees(StringBuilder wrong, String marked,
			String... names) {
		String text = marked.replace("|", "");
		ShaderTree tree = ShaderTree.read(text);
		int n = 0;
		for (int bar = marked.indexOf('|'); bar >= 0;
				bar = marked.indexOf('|', bar + 1), ++n) {
			int at = bar - n;
			Set<String> expected = new TreeSet<>(List.of(names[
					Math.min(n, names.length - 1)].split(" ")));
			Set<String> tells = new TreeSet<>(CompletionOracle.visible(tree, "", at));
			Set<String> walks = walk(tree, at);
			if (!expected.equals(tells) || !expected.equals(walks)) {
				wrong.append("\n").append(marked.replace("\n", "\\n"))
						.append("\n  place ").append(n).append(": ")
						.append(expected).append(", the tree ").append(tells)
						.append(", the walk ").append(walks);
			}
		}
		if (names.length > 1 && n != names.length) {
			wrong.append("\n").append(marked).append(" has ").append(n)
					.append(" places");
		}
	}

	// Draws of each text of the app: the text itself, and damaged copies.
	private static final int DRAWS = 6;
	// Texts of no order of pieces, from nothing.
	private static final int SOUPS = 64;

	// Asserts that the declarations are what the walk says at the names of
	// text; how many places that compared.
	private static int compareWalk(String text) {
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
		int places = 0;
		int step = Math.max(1, names.size() / 60);
		for (int i = 0; i < names.size(); i += step, ++places) {
			int at = names.get(i);
			assertEquals("at " + at + " of:\n" + text, walk(tree, at),
					CompletionOracle.visible(tree, "", at));
		}
		return places;
	}

	// What a text of the app is asked for: it draws rounds, a kind and
	// the other in turn, until it has this many cases of each, or MAX_ROUNDS
	// were drawn: a text with fewer words gives fewer cases.
	private static final int ASKED = 100;
	private static final int OLDER = 20;
	private static final int AHEAD = 20;
	private static final int MAX_ROUNDS = 30;

	// While the analysis is of the text a few edits ago, the new
	// editor's strip offers no name the analysis of the text refuses at
	// the caret, but a name the edits wrote or deleted. And a word typed
	// a few keys ahead of the analysis offers what it will once the
	// text is analysed.
	@Test
	public void anOlderAnalysisOffersNoNameFromTheWrongScope() {
		int[] all = new int[3];
		for (String own : TreeTexts.own()) {
			Random random = TreeTexts.drawsOf(own, 5);
			int[] has = new int[3];
			for (int round = 0; round < MAX_ROUNDS && (has[0] < ASKED ||
					has[1] < OLDER || has[2] < AHEAD); ++round) {
				int[] got = compareRound(own, round, random);
				for (int k = 0; k < 3; ++k) {
					has[k] += got[k];
				}
			}
			for (int k = 0; k < 3; ++k) {
				all[k] += has[k];
			}
		}
		// Only that it looked at some: each text gives what it has, and
		// a text that is added takes nothing from the others.
		assertTrue("asked: " + all[0] + ", older: " + all[1] + ", ahead: " +
				all[2], all[0] > 0 && all[1] > 0 && all[2] > 0);
	}

	// One round on a copy of own, damaged: an even round types words ahead
	// of the analysis, an odd one has it lag behind edits. Gives how many
	// carets were asked where the older analysis was compared, how many of
	// them were offered a word, and how many words typed ahead were compared.
	private static int[] compareRound(String own, int round, Random random) {
		String[] typing = {"z", "x", "in", "t", "_1", "float", "vec3", " ",
				"\n", " zz", "\n\tzz"};
		int[] got = new int[3];
		String text = own;
		for (int i = random.nextInt(3); i-- > 0; ) {
			text = TreeTexts.damaged(text, random);
		}
		text = text.replace("\r\n", "\n").replace('\r', '\n');
		if (round % 2 == 0) {
			// Words typed one to three keys ahead.
			List<int[]> words = words(text, 0, text.length());
			for (int w = 0; w < 8 && !words.isEmpty(); ++w) {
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
				got[2] += comparesAhead(text, from, word[0], caret, word[1])
						? 1 : 0;
			}
			return got;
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
		got[0] = compared[0];
		got[1] = compared[1];
		return got;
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
		// Behind a macro that may name a type, where the older analysis
		// tells no names at all.
		assertFalse(edited("#define P 1\nint a = 1", "", ";;",
				"\nconst int S = P ve"));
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
		List<Boolean> unknown = new ArrayList<>();
		for (int caret : carets) {
			offered.add(lag.strip(caret, false));
			// Whether a name behind a name is declared, only one who
			// knows the first can tell.
			unknown.add(lag.alike() < 0 && isBehindWord(now, caret));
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
					!unknown.get(c) && !isUndecided(tree, caret)) {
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

	// Whether the word that ends at caret follows another on its line.
	private static boolean isBehindWord(String text, int caret) {
		int i = caret;
		while (i > 0 && Character.isUnicodeIdentifierPart(text.charAt(i - 1))) {
			--i;
		}
		while (i > 0 && (text.charAt(i - 1) == ' ' ||
				text.charAt(i - 1) == '\t')) {
			--i;
		}
		return i > 0 && Character.isUnicodeIdentifierPart(text.charAt(i - 1));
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
				// A scope that does not end by itself goes on to the end of
				// the text, or to the end of the word that ends it.
				boolean cut = step == Names.CLOSE && a == Names.CUT;
				boolean word = cut && b + 1 < p.tokens.size;
				if (cut && !word && k == tree.pieces.length - 1) {
					continue;
				}
				if (step == Names.OPEN || step == Names.CLOSE) {
					if (step == Names.OPEN ? b > caret : (word ? b + 1 : b) >= caret) {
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
}
