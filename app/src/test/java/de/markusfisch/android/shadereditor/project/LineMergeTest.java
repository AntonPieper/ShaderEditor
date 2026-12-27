package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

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
		assertEquals("<<<<<<< -\nnew\n=======\n}\na\nt\n>>>>>>> n\n",
				rebased(merged, merged));
		assertEquals("<<<<<<< -\nnew\n=======\n}\na\na\nt\n>>>>>>> n\n",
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
}
