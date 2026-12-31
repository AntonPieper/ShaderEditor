package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Text;

public class LineMergeTest {
	// null: a clash.
	private static void check(String expected, String base, String ours,
			String theirs) {
		assertEquals(expected, merge(base, ours, theirs));
		assertEquals(expected, merge(base, theirs, ours));
	}

	private static String merge(String base, String ours, String theirs) {
		byte[] merged = LineMerge.merge(bytes(base), bytes(ours),
				bytes(theirs));
		return merged != null
				? new String(merged, StandardCharsets.UTF_8) : null;
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	@Test
	public void emptyFiles() {
		check("", "", "", "");
		check("a\n", "", "a\n", "");
		check("a\n", "", "a\n", "a\n");
		check(null, "", "a\n", "b\n");
		check("", "a\n", "", "a\n");
		check(null, "a\n", "", "b\n");
	}

	@Test
	public void noLineEndAtTheEnd() {
		check("A\nb\nc", "a\nb\nc", "A\nb\nc", "a\nb\nc");
		check("A\nb\nC", "a\nb\nc", "A\nb\nc", "a\nb\nC");
		// Adding a line after it changes the last line.
		check(null, "a\nb", "a\nB", "a\nb\nc\n");
	}

	@Test
	public void theEndingsStayAsTheyAre() {
		check("A\r\nb\r\nC\r\n", "a\r\nb\r\nc\r\n", "A\r\nb\r\nc\r\n",
				"a\r\nb\r\nC\r\n");
		// Every line differs where one side has other endings.
		check(null, "a\nb\n", "a\r\nb\r\n", "a\nB\n");
	}

	@Test
	public void theSameChangeOnBothSidesIsNoClash() {
		check("a\nB\nc\n", "a\nb\nc\n", "a\nB\nc\n", "a\nB\nc\n");
	}

	@Test
	public void changesAtBothEnds() {
		check("0\na\nb\nc\nd\n9\n", "a\nb\nc\nd\n", "0\na\nb\nc\nd\n",
				"a\nb\nc\nd\n9\n");
	}

	@Test
	public void neighbouringAndOverlappingLinesClash() {
		check(null, "a\nb\nc\n", "A\nb\nc\n", "a\nB\nc\n");
		check("A\nb\nC\n", "a\nb\nc\n", "A\nb\nc\n", "a\nb\nC\n");
		check(null, "a\nb\nc\n", "a\nx\nb\nc\n", "a\ny\nb\nc\n");
		check(null, "a\nb\nc\n", "a\nc\n", "a\nB\nc\n");
	}

	@Test
	public void whatIsNoTextIsNotMerged() {
		byte[] base = {1, 0, '\n', 2};
		assertNull(LineMerge.merge(base, new byte[]{3}, new byte[]{4}));
		assertNull(LineMerge.merge(bytes("a\n"), new byte[]{(byte) 0xff},
				bytes("b\n")));
	}

	// A shader may be 1 MiB.
	@Test(timeout = 20_000)
	public void aLongFile() {
		StringBuilder text = new StringBuilder();
		for (int i = 0; text.length() < 1 << 20; ++i) {
			text.append("float x").append(i).append(";\n");
		}
		String base = text.toString();
		String ours = base.replace("float x10;", "float a;");
		String theirs = base + "float z;\n";
		assertArrayEquals(bytes(ours + "float z;\n"), LineMerge.merge(
				bytes(base), bytes(ours), bytes(theirs)));
		// Nothing alike: given up, not worked out.
		assertNull(LineMerge.merge(bytes(base),
				bytes(base.replace("float", "int")), bytes(theirs)));
		assertNull(LineMerge.merge(bytes(base),
				bytes("y;\n".repeat(300_000)), bytes(theirs)));
	}

	// What both wrote alike is outside the marks, and the first says which
	// lines of the base the sides stand for.
	@Test
	public void aClashIsMarkedWithItsPlaceInTheBase() {
		assertEquals("a\n<<<<<<< 1,2\none\n=======\ntwo\n>>>>>>> n\nend\nz\n",
				marked("a\nb\nc\nz\n", "a\none\nend\nz\n",
						"a\ntwo\nend\nz\n"));
		assertEquals("a\n<<<<<<< 1,1\n=======\nc\n>>>>>>> n\n",
				marked("a\nb\n", "a\n", "a\nc"));
		assertEquals("one\nb\ntwo\n",
				marked("a\nb\nc\n", "one\nb\nc\n", "a\nb\ntwo\n"));
	}

	// The line of the first side stands above it as well.
	@Test
	public void aClashNobodyTypedInHasOnlyTheLinesOfTheOtherAsDecided() {
		String merged = marked("a\n", "a\n}\n", "}\na\nt\n");
		assertEquals("}\na\n<<<<<<< 1,0\n}\n=======\nt\n>>>>>>> n\n",
				merged);
		assertEquals("<<<<<<< -0,1\nnew\n=======\n}\na\nt\n>>>>>>> n\n",
				rebased(merged, merged));
		assertEquals("<<<<<<< -0,1\nnew\n=======\n}\na\na\nt\n>>>>>>> n\n",
				rebased(merged, merged.replace("1,0\n}\n", "1,0\na\n")));
	}

	private static String rebased(String merged, String decided) {
		return new String(LineMerge.rebased(bytes("a\n}\n"), bytes(merged),
				bytes(decided), bytes("new\n"), "n"), StandardCharsets.UTF_8);
	}

	private static String marked(String base, String ours, String theirs) {
		return new String(LineMerge.marked(bytes(base), bytes(ours),
				bytes(theirs), "n"), StandardCharsets.UTF_8);
	}

	// The user decides, types and changes the copy again and again: each line
	// typed or decided stands there once, whatever else has such a line.
	@Test
	public void noLineTypedIsLostHoweverOftenAConflictOpensAgain() {
		Random random = new Random(27);
		int typed = 0;
		int again = 0;
		for (int run = 0; run < 3_000; ++run) {
			int places = 1 + random.nextInt(5);
			String[] mine = new String[places];
			String[] base = new String[places];
			String[] its = new String[places];
			for (int i = 0; i < places; ++i) {
				base[i] = "base " + i + "\n";
				mine[i] = random.nextInt(4) == 0 ? "" : "mine " + i + "\n";
				its[i] = "its " + i + "\n" + (random.nextBoolean() ? "}\n" : "");
			}
			// Lines the copy has too, above all conflicts or below them.
			List<String> above = new ArrayList<>();
			List<String> below = new ArrayList<>();
			String of = text(above, mine, below);
			String draft = marked(text(List.of(), base, List.of()), of,
					text(List.of(), its, List.of()));
			Map<String, Integer> wanted = new HashMap<>();
			for (int round = 0; round < 6; ++round) {
				List<String> lines = new ArrayList<>(Arrays.asList(
						draft.split("\n")));
				Conflicts open = Conflicts.of(Text.of(draft), "n");
				for (int i = open.count(); i-- > 0; ) {
					Conflicts.Conflict one = open.get(i);
					String line = "typed " + run + " " + typed++;
					int what = random.nextInt(4);
					if (what == 0) {
						// Decided: all of both sides, without the marks.
						lines.remove(one.end());
						lines.set(one.middle(), line);
						lines.remove(one.start());
					} else if (what < 3) {
						lines.add(1 + (what == 1 ? one.start() + random.nextInt(
								one.middle() - one.start()) : one.middle()),
								line);
					} else {
						continue;
					}
					wanted.put(line, 1);
					if (random.nextInt(3) == 0) {
						// The same in the copy, in a place of its own.
						(random.nextBoolean() ? above : below).add(line + "\n");
						wanted.put(line, 2);
					}
				}
				for (int i = 0; i < places; ++i) {
					if (random.nextInt(3) == 0) {
						mine[i] = random.nextInt(5) == 0 ? "" : "mine " + i +
								" " + round + "\n" + (random.nextBoolean()
								? "}\n" : "");
					}
				}
				String is = text(above, mine, below);
				draft = new String(LineMerge.rebased(bytes(of),
						bytes(marked(text(List.of(), base, List.of()), of,
								text(List.of(), its, List.of()))),
						bytes(String.join("\n", lines) + "\n"), bytes(is),
						"n"), StandardCharsets.UTF_8);
				of = is;
				again += draft.split("<<<<<<< -", -1).length - 1;
				List<String> now = Arrays.asList(draft.split("\n"));
				for (Map.Entry<String, Integer> line : wanted.entrySet()) {
					assertEquals(run + "." + round + " " + line.getKey() +
							" in\n" + draft, (int) line.getValue(),
							Collections.frequency(now, line.getKey()));
				}
			}
		}
		assertTrue(typed + " " + again, typed > 20_000 && again > 20_000);
	}

	// Nor does a line of the copy stay once the user changed it there, where
	// nobody typed: the first side is the copy as it is.
	@Test
	public void noOldLineStaysHoweverOftenAConflictOpensAgain() {
		Random random = new Random(28);
		for (int run = 0; run < 3_000; ++run) {
			int places = 1 + random.nextInt(5);
			String[] mine = new String[places];
			String[] base = new String[places];
			String[] its = new String[places];
			for (int i = 0; i < places; ++i) {
				base[i] = "base " + i + "\n";
				mine[i] = "mine " + i + "\n";
				its[i] = "its " + i + "\n";
			}
			List<String> above = new ArrayList<>();
			String was = text(List.of(), base, List.of());
			String theirs = text(List.of(), its, List.of());
			String of = text(above, mine, List.of());
			String draft = marked(was, of, theirs);
			for (int round = 0; round < 6; ++round) {
				if (random.nextBoolean()) {
					above.add("mine " + round + "\n");
				}
				for (int i = 0; i < places; ++i) {
					if (random.nextInt(3) == 0) {
						mine[i] = "mine " + i + " " + round + "\n";
					}
				}
				String is = text(above, mine, List.of());
				draft = new String(LineMerge.rebased(bytes(of),
						bytes(marked(was, of, theirs)), bytes(draft),
						bytes(is), "n"), StandardCharsets.UTF_8);
				of = is;
				String sides = "(?s)<<<<<<< [^\n]*\n(.*?)=======\n" +
						"(.*?)>>>>>>> n\n";
				assertEquals(run + "." + round, is,
						draft.replaceAll(sides, "$1"));
				assertEquals(run + "." + round, theirs.replace("first\n",
						String.join("", above) + "first\n"),
						draft.replaceAll(sides, "$2"));
			}
		}
	}

	// Two lines of its own round each place, and one that is everywhere.
	private static String text(List<String> above, String[] places,
			List<String> below) {
		StringBuilder text = new StringBuilder("top\n");
		text.append(String.join("", above)).append("first\n");
		for (int i = 0; i < places.length; ++i) {
			text.append("{ ").append(i).append("\nsame\n").append(places[i])
					.append("same\n} ").append(i).append("\n");
		}
		return text + "last\n" + String.join("", below) + "bottom\n";
	}

	@Test
	public void whatIsTypedGoesIntoWhatIsThere() {
		assertEquals("0\na\nb\nz\n",
				LineMerge.typed("a\nb\n", "0\na\nb\n", "a\nb\nz\n"));
		assertEquals("what is there already stays once", "0\na\nb\n",
				LineMerge.typed("a\nb\n", "0\na\nb\n", "0\na\nb\n"));
		String both = LineMerge.typed("a\nb\n", "a\nmine\n", "a\nits\n");
		assertTrue(both, both.contains("its\n=======\nmine\n>>>>>>> typed"));
		String open = "<<<<<<< 0,1\nmine\n=======\nits\n>>>>>>> 2\n";
		assertEquals("an update given up", "0\nmine\n",
				LineMerge.typed(open, "0\n" + open, "mine\n"));
		assertEquals("marks that are text", "0\n" + open + "z\n",
				LineMerge.typed(open, "0\n" + open, open + "z\n"));
		String unknown = LineMerge.typed(null, "a\nä\n", "a\n");
		assertTrue(unknown, unknown.contains("=======\nä\n>>>>>>> typed"));
	}

	private static void assertPlace(String expected, String text,
			String other) {
		int at = LineMerge.place(text.replace("|", ""), other,
				text.indexOf('|'));
		assertEquals(expected, other.substring(0, at) + "|" +
				other.substring(at));
	}

	@Test
	public void aPlaceIsFoundInAnotherText() {
		assertPlace("a\nb|c\n", "a\nb|c\n", "a\nbc\n");
		assertPlace("0\na\nb|c\nd\n", "a\nb|c\n", "0\na\nbc\nd\n");
		assertPlace("a\n|", "a\n|", "a\n");
		assertPlace("a|", "a|", "a");
		assertPlace("a|\nb\n", "a|", "a\nb\n");
		assertPlace("a\nbx|\nc", "a\nbc|d\nc", "a\nbx\nc");
		assertPlace("a\n|c\n", "a\nb|b\nc\n", "a\nc\n");
		assertPlace("|", "a\nb|", "");
		assertPlace("a|", "|", "a");
		assertPlace("mi|ne\nz\n", "<<<<<<< 1\nmi|ne\n=======\nits\n" +
				">>>>>>> 2\nz\n", "mine\nz\n");
	}
}
