package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

public class ColumnsTest {
	private static final Syntax GLSL = GlslSyntax.INSTANCE;

	@Test
	public void tabsReachTheNextTabStop() {
		String line = "\ta\tbc\td";
		assertEquals(0, Columns.columnOf(line, 0, 4));
		assertEquals(4, Columns.columnOf(line, 1, 4));
		assertEquals(8, Columns.columnOf(line, 3, 4));
		assertEquals(12, Columns.columnOf(line, 6, 4));
		assertEquals(4, Columns.columnOf(line, 3, 2));
		assertEquals(8, Columns.columnOf(line, 6, 2));
		assertEquals(24, Columns.columnOf(line, 6, 8));
		assertEquals(25, Columns.columnOf(line, 99, 8));
	}

	@Test
	public void findsTheNearestOffsetToAColumn() {
		String line = "ab\tc";
		assertEquals(0, Columns.offsetAt(line, -3f, 4));
		assertEquals(0, Columns.offsetAt(line, .4f, 4));
		assertEquals(1, Columns.offsetAt(line, .6f, 4));
		// The tab spans columns 2 to 4.
		assertEquals(2, Columns.offsetAt(line, 2.9f, 4));
		assertEquals(3, Columns.offsetAt(line, 3.1f, 4));
		assertEquals(4, Columns.offsetAt(line, 40f, 4));
		for (int offset = 0; offset <= line.length(); ++offset) {
			assertEquals(offset, Columns.offsetAt(line,
					Columns.columnOf(line, offset, 4), 4));
		}
	}

	@Test
	public void marksCoverEveryMatchWithAPartInTheColumnsShown() {
		Random random = new Random(11);
		String alphabet = "ab\t ";
		for (int i = 0; i < 20_000; ++i) {
			StringBuilder sb = new StringBuilder();
			for (int n = random.nextInt(30); n > 0; --n) {
				sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
			}
			String line = sb.toString();
			int tabWidth = 1 + random.nextInt(8);
			// Edges anywhere, in the middle of a character too.
			float left = random.nextInt(400) / 10f - 5;
			float right = left + random.nextInt(300) / 10f;
			String query = "";
			for (int n = 1 + random.nextInt(3); n > 0; --n) {
				query += alphabet.charAt(random.nextInt(alphabet.length()));
			}
			int length = query.length();
			int from = Columns.markFrom(
					Columns.offsetAt(line, left, tabWidth), length);
			int to = Columns.markTo(
					Columns.offsetAt(line, right, tabWidth), line.length());
			for (int at = line.indexOf(query); at > -1;
					at = line.indexOf(query, at + 1)) {
				// Its columns: whether any shows between the edges.
				float start = Columns.columnOf(line, at, tabWidth);
				float end = Columns.columnOf(line, at + length, tabWidth);
				if (end > left && start < right) {
					assertTrue(line + " " + query + " at " + at + " " + left +
							".." + right, at >= from && at < to);
				}
			}
		}
	}

	@Test
	public void tellsPrintableAsciiFromTheRest() {
		assertTrue(Columns.isSimple("\tvec4 c = vec4(1.); // ~"));
		assertFalse(Columns.isSimple("// café"));
		assertFalse(Columns.isSimple("a\u0001"));
		String mixed = "a = 1; // \u041f\u0440 b";
		assertTrue(Columns.isSimple(mixed, 0, 10));
		assertFalse(Columns.isSimple(mixed, 0, 11));
		assertTrue(Columns.isSimple(mixed, 12, mixed.length()));
	}

	@Test
	public void drawsOneColourRunPerPieceWithoutTabsOrBlanks() {
		String line = "\tfloat a = 1.0;\t// x";
		LineStyles.Runs runs = new LineStyles(new Document(Text.of(line)), GLSL,
				200).runs(0);
		int[] colors = new int[Style.values().length];
		for (int i = 0; i < colors.length; ++i) {
			colors[i] = 100 + i;
		}
		colors[Style.OPERATOR.ordinal()] = 1;
		colors[Style.IDENTIFIER.ordinal()] = 1;
		int keyword = colors[Style.PRIMITIVE.ordinal()];
		int number = colors[Style.NUMBER.ordinal()];
		int comment = colors[Style.COMMENT.ordinal()];
		assertArrayEquals(new int[]{
				1, 6, 4, keyword,
				// "a =" and ";" are plain, the number between them not.
				7, 10, 10, 1,
				11, 14, 14, number,
				14, 15, 17, 1,
				16, 20, 20, comment,
		}, piecesOf(line, runs, colors, 1, 4, 0, line.length()).ints);
		assertArrayEquals(new int[]{1, 15, 4, 7, 16, 20, 20, 7},
				piecesOf(line, null, colors, 7, 4, 0, line.length()).ints);
	}

	@Test
	public void drawsWhatAnyLineShowsAndReadsOnlyWhatIsShown() {
		Random random = new Random(0);
		int[] colors = new int[Style.values().length];
		for (int i = 0; i < colors.length; ++i) {
			colors[i] = 100 + i;
		}
		int plain = 7;
		String pair = "\ud83d\ude00";
		for (int length : new int[]{0, 1, 80, 9_999, 10_001, 200_000}) {
			for (String kind : new String[]{"code", "operators", "token",
					"edges"}) {
				String line = generate(random, kind, length, pair);
				for (int tabWidth : new int[]{1, 4}) {
					LineStyles.Runs runs = new LineStyles(
							new Document(Text.of(line)), GLSL, 300_000)
							.runs(0);
					int[] marks = Columns.marks(line, tabWidth);
					for (int n = 0; n < 6; ++n) {
						int from = random.nextInt(line.length() + 1);
						int to = Math.min(line.length(),
								from + random.nextInt(120));
						if (n == 0) {
							from = 0;
						} else if (n == 1) {
							to = line.length();
							from = Math.max(0, to - 50);
						}
						check(line, runs, colors, plain, tabWidth, marks,
								from, to);
					}
				}
			}
		}
	}

	private static String generate(Random random, String kind, int length,
			String pair) {
		StringBuilder sb = new StringBuilder();
		if (kind.equals("edges") && length > 4) {
			sb.append(pair);
		}
		String[] words = {"float", "vec4", "x", "1.0", "//", "\t", " ",
				"(", ")", "+"};
		while (sb.length() < length) {
			switch (kind) {
				case "operators":
					sb.append(random.nextBoolean() ? "+" : "a");
					break;
				case "token":
					sb.append('a');
					break;
				default:
					sb.append(words[random.nextInt(words.length)]);
			}
		}
		sb.setLength(Math.max(0, length - (kind.equals("edges") &&
				length > 4 ? 2 : 0)));
		if (kind.equals("edges") && length > 4) {
			sb.append(pair);
		}
		return sb.toString();
	}

	private static void check(String line, LineStyles.Runs runs, int[] colors,
			int plain, int tabWidth, int[] marks, int from, int to) {
		Collected got = piecesOf(line, runs, colors, plain, tabWidth, marks,
				from, to);
		// A naive walk over all the runs: the colour and column of each
		// character that is drawn.
		int[] color = new int[line.length()];
		java.util.Arrays.fill(color, plain);
		for (int r = 0; r < runs.size(); ++r) {
			for (int i = runs.start(r); i < runs.end(r) &&
					i < line.length(); ++i) {
				color[i] = colors[runs.style(r).ordinal()];
			}
		}
		int[] column = new int[line.length() + 1];
		for (int i = 0; i < line.length(); ++i) {
			column[i + 1] = Columns.next(line.charAt(i), column[i], tabWidth);
		}
		boolean[] drawn = new boolean[line.length()];
		for (int p = 0; p < got.ints.length; p += 4) {
			for (int i = got.ints[p]; i < got.ints[p + 1]; ++i) {
				char c = line.charAt(i);
				assertFalse(c == '\t');
				if (c == ' ') {
					continue;
				}
				assertFalse("twice " + i, drawn[i]);
				drawn[i] = true;
				assertEquals("colour " + i, color[i], got.ints[p + 3]);
				assertEquals("column " + i, column[i],
						got.ints[p + 2] + i - got.ints[p]);
			}
		}
		for (int i = 0; i < line.length(); ++i) {
			char c = line.charAt(i);
			boolean shown = i >= from && i < to;
			if (shown && c != ' ' && c != '\t') {
				assertTrue("missing " + i, drawn[i]);
			}
			// Nothing far outside is drawn: one surrogate and a piece's
			// spaces at most.
			if (drawn[i]) {
				assertTrue("outside " + i, i >= from - 1 && i < to + 1);
			}
		}
		// Never half a pair.
		for (int p = 0; p < got.ints.length; p += 4) {
			int end = got.ints[p + 1];
			assertFalse(end < line.length() &&
					Character.isLowSurrogate(line.charAt(end)));
			assertFalse(Character.isLowSurrogate(line.charAt(got.ints[p])));
		}
		// What is read: the runs that touch the window, and a few more.
		int touching = 0;
		for (int r = 0; r < runs.size(); ++r) {
			if (runs.end(r) > from - 1 && runs.start(r) < to + 1) {
				++touching;
			}
		}
		assertTrue(got.read + " runs read, " + touching + " shown",
				got.read <= touching + 2);
	}

	private static Collected piecesOf(String line, LineStyles.Runs runs,
			int[] colors, int plain, int tabWidth, int from, int to) {
		return piecesOf(line, runs, colors, plain, tabWidth,
				Columns.marks(line, tabWidth), from, to);
	}

	private static Collected piecesOf(String line, LineStyles.Runs runs,
			int[] colors, int plain, int tabWidth, int[] marks, int from,
			int to) {
		java.util.List<Integer> out = new java.util.ArrayList<>();
		int read = Columns.pieces(line, runs, colors, plain, tabWidth, marks,
				from, to, (start, end, column, color) -> {
					out.add(start);
					out.add(end);
					out.add(column);
					out.add(color);
				});
		Collected c = new Collected();
		c.ints = out.stream().mapToInt(Integer::intValue).toArray();
		c.read = read;
		return c;
	}

	private static final class Collected {
		private int[] ints;
		private int read;
	}

	@Test
	public void marksFindColumnsAndOffsetsLikeTheWalk() {
		Random random = new Random(1);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 3_000; ++i) {
			sb.append(random.nextInt(5) == 0 ? '\t' : 'a');
		}
		String line = sb.toString();
		for (int tabWidth : new int[]{1, 4, 8}) {
			int[] marks = Columns.marks(line, tabWidth);
			for (int i = 0; i < 2_000; ++i) {
				int offset = random.nextInt(line.length() + 5);
				assertEquals(Columns.columnOf(line, offset, tabWidth),
						Columns.columnOf(line, offset, tabWidth, marks));
				float column = random.nextInt(30_000) / 10f - 3;
				assertEquals(Columns.offsetAt(line, column, tabWidth),
						Columns.offsetAt(line, column, tabWidth, marks));
			}
		}
		for (String plainLine : new String[]{"", "abc"}) {
			for (float column : new float[]{-1, 0, .4f, .5f, 1.4f, 2.5f, 9}) {
				assertEquals(Columns.offsetAt(plainLine, column, 4),
						Columns.offsetAt(plainLine, column, 4, null));
			}
		}
	}
}
