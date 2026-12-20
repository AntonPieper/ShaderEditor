package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.LineTokens;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// Whatever the text looks like, the states are those of a lexing from the top,
// and one edit tokenizes no more characters than the budget and what is shown
// have. The texts are generated from fixed seeds.
public class LineStylesShapesTest {
	private static final String CODE = "vec3 c = f(a.xy, 1.0) * b; ";
	private static final String[] TYPED = {"/*", "*/", "//", "\n", "\\\n",
			"#define A ", "x", ";", "", "\n\n\n", "*/\n/*"};

	// GlslSyntax, counting the characters lexLine reads.
	private long lexed;
	private final Syntax counting = (Syntax) Proxy.newProxyInstance(
			Syntax.class.getClassLoader(), new Class<?>[]{Syntax.class},
			(proxy, method, args) -> {
				if (method.getName().equals("lexLine")) {
					lexed += ((CharSequence) args[0]).length() + 1;
				}
				return method.invoke(GlslSyntax.INSTANCE, args);
			});

	@Test
	public void linesOfAnyLengthMixed() {
		int[] lengths = {0, 1, 5, 80, 10_000};
		for (int seed = 0; seed < 3; ++seed) {
			Random random = new Random(100 + seed);
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < 60; ++i) {
				line(sb, i == 30 ? 200_000
						: lengths[random.nextInt(lengths.length)]);
			}
			check("mixed", sb.toString(), random);
		}
	}

	@Test
	public void longLinesOnly() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 60; ++i) {
			line(sb, 5_000);
		}
		check("long lines", sb.toString(), new Random(200));
	}

	@Test
	public void thousandsOfEmptyLinesInARow() {
		StringBuilder sb = new StringBuilder();
		line(sb, 80);
		sb.append("\n".repeat(20_000));
		line(sb, 10_000);
		line(sb, 5);
		check("empty lines", sb.toString(), new Random(300));
	}

	@Test
	public void oneLineOnly() {
		for (int length : new int[]{0, 1, 80, 10_000, 200_000}) {
			StringBuilder sb = new StringBuilder();
			line(sb, length);
			sb.setLength(length);
			check("one line", sb.toString(), new Random(400 + length));
		}
	}

	@Test
	public void onlyLineBreaks() {
		for (int n : new int[]{1, 5_000, 40_000}) {
			check("line breaks", "\n".repeat(n), new Random(500 + n));
		}
	}

	@Test
	public void theShownLineIsKeptAndWhatItWasBeforeEachKeyIsNot() {
		StringBuilder sb = new StringBuilder();
		line(sb, 200_000);
		Document document = new Document(Text.of(sb));
		LineStyles styles = new LineStyles(document, counting,
				LineStyles.BUDGET);
		frame(styles);
		drain(styles);
		for (int i = 0; i < 50; ++i) {
			document.type(100 + i, 100 + i, Text.of("x"));
			frame(styles);
			assertTrue(styles.cachedChars() <= LineStyles.CACHE_CHARS +
					2 * document.text().length());
			lexed = 0;
			frame(styles);
			assertEquals(0, lexed);
		}
	}

	private void check(String shape, String content, Random random) {
		// The second starts inside a comment nothing closes.
		for (String start : new String[]{"", "/*"}) {
			Document document = new Document(Text.of(content));
			lexed = 0;
			LineStyles styles = new LineStyles(document, counting,
					LineStyles.BUDGET);
			assertTrue(shape, lexed <= LineStyles.BUDGET);
			drain(styles);
			int from = 0;
			int to = 0;
			List<LineStyles.Result> late = new ArrayList<>();
			for (int i = 0; i < 40; ++i) {
				Text text = document.text();
				if (random.nextInt(3) == 0) {
					from = random.nextInt(text.lineCount());
					to = from + random.nextInt(40);
					lexed = 0;
					styles.show(from, to);
					assertLexed(shape, document.text(), from, to);
				}
				int at = i == 0 ? 0 : random.nextInt(3) == 0
						? text.lineStart(Math.min(from, text.lineCount() - 1))
						: random.nextInt(text.length() + 1);
				int end = Math.min(text.length(), at + random.nextInt(3));
				lexed = 0;
				document.type(at, i == 0 ? at : end, Text.of(i == 0 ? start
						: TYPED[random.nextInt(TYPED.length)]));
				assertLexed(shape, document.text(), from, to);
				LineStyles.Continuation continuation = styles.continuation();
				if (continuation != null && random.nextInt(2) == 0) {
					late.add(continuation.run(1 + random.nextInt(100_000)));
				}
				if (!late.isEmpty() && random.nextInt(2) == 0 &&
						!styles.apply(late.get(0))) {
					late.remove(0);
				}
				assertStates(shape, styles, document.text());
			}
			drain(styles);
			assertNull(styles.continuation());
			assertEquals(document.text().lineCount(), styles.staleFrom());
			assertStates(shape, styles, document.text());
		}
	}

	private void assertLexed(String shape, Text text, int from, int to) {
		long most = LineStyles.BUDGET + chars(text, from, to);
		assertTrue(shape + ": " + lexed + " of " + most, lexed <= most);
	}

	private static void assertStates(String shape, LineStyles styles,
			Text text) {
		LineTokens tokens = new LineTokens();
		int state = Syntax.TEXT_START;
		for (int n = 0, lines = text.lineCount(); n < styles.staleFrom();
				++n) {
			assertEquals(shape + " line " + n, state, styles.startState(n));
			state = GlslSyntax.INSTANCE.lexLine(text.line(n), n < lines - 1,
					state, tokens);
		}
	}

	// Shows the first line.
	private static void frame(LineStyles styles) {
		styles.show(0, 1);
		styles.runs(0);
	}

	private static void drain(LineStyles styles) {
		for (LineStyles.Continuation c; (c = styles.continuation()) != null; ) {
			int staleFrom = styles.staleFrom();
			LineStyles.Result result = c.run(1 << 16);
			while (styles.apply(result)) {
				// The next part of it.
			}
			assertTrue(styles.staleFrom() > staleFrom);
		}
	}

	// With a line break each.
	private static long chars(Text text, int from, int to) {
		long chars = 0;
		for (int n = from; n < Math.min(to, text.lineCount()); ++n) {
			chars += text.line(n).length() + 1;
		}
		return chars;
	}

	private static void line(StringBuilder sb, int length) {
		int end = sb.length() + length;
		while (sb.length() < end) {
			sb.append(CODE);
		}
		sb.setLength(end);
		sb.append('\n');
	}
}
