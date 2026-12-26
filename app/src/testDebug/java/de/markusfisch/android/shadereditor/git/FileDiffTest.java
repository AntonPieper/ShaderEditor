package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public class FileDiffTest {
	@Test
	public void changedLinesStandWhereTheyWere() {
		assertEquals(List.of("  1 a", "- 2 b", "+ 2 B", "+ 3 c", "  4 d"),
				lines("a\nb\nd\n", "a\nB\nc\nd\n"));
	}

	@Test
	public void aNewAndADeletedFile() {
		assertEquals(List.of("+ 1 a", "+ 2 b"), lines(null, "a\nb\n"));
		assertEquals(List.of("- 1 a", "- 2 b"), lines("a\nb\n", null));
		assertEquals(FileDiff.Note.NOTHING,
				of(null, "").note());
	}

	@Test
	public void onlyTheLastBreakIsSaid() {
		FileDiff.Lines lines = of("a\nb\n", "a\nb");
		assertEquals(FileDiff.Note.LAST_BREAK, lines.note());
		assertEquals(List.of("  1 a", "- 2 b", "+ 2 b"), shown(lines));
	}

	@Test
	public void onlyTheLineEndsAreSaid() {
		FileDiff.Lines lines = of("a\nb\n", "a\r\nb\r\n");
		assertEquals(FileDiff.Note.LINE_ENDS, lines.note());
		// Without the break, so they look alike, and the note says why.
		assertEquals(List.of("- 1 a", "- 2 b", "+ 1 a", "+ 2 b"),
				shown(lines));
	}

	@Test
	public void bytesAreNoText() {
		assertEquals(FileDiff.Note.NOT_TEXT, FileDiff.of(null,
				new byte[]{1, 0, 2}, () -> false).note());
		assertEquals(FileDiff.Note.NOT_TEXT, FileDiff.of(null,
				new byte[]{(byte) 0xff, (byte) 0xfe, 'a'}, () -> false)
				.note());
		assertTrue(FileDiff.of(null, new byte[]{0}, () -> false).lines()
				.isEmpty());
	}

	@Test
	public void umlautsAndALineOfTwentyThousandCharacters() {
		String line = "ä".repeat(20_000);
		FileDiff.Lines lines = of("ö\n", "ö\n" + line + "\n");
		assertEquals(20_000, lines.lines().get(1).text().length());
	}

	// Within a second: it is shown when this returns.
	@Test(timeout = 20_000)
	public void twentyThousandLinesAllChanged() {
		StringBuilder old = new StringBuilder();
		StringBuilder now = new StringBuilder();
		for (int i = 0; i < 20_000; ++i) {
			// Half of them are lines many others are too, as braces are.
			old.append(i % 2 == 0 ? "}" : "float a" + i + ";").append('\n');
			now.append(i % 2 == 0 ? "{" : "float b" + i + ";").append('\n');
		}
		long start = System.nanoTime();
		FileDiff.Lines lines = of(old.toString(), now.toString());
		long millis = (System.nanoTime() - start) / 1_000_000;
		System.out.println("20000 changed lines: " + millis + " ms");
		assertEquals(40_000, lines.lines().size());
		assertTrue(millis + " ms", millis < 1_000);
	}

	// A few lines over and over, in no order, as braces and blanks are.
	@Test(timeout = 20_000)
	public void twentyThousandLinesThatComeOverAndOver() {
		String[] common = {"}", "", "{", "return;", "break;", "else", "#endif",
				");"};
		java.util.Random random = new java.util.Random(1);
		StringBuilder old = new StringBuilder();
		StringBuilder now = new StringBuilder();
		for (int i = 0; i < 20_000; ++i) {
			old.append(common[random.nextInt(8)]).append('\n');
			now.append(common[random.nextInt(8)]).append('\n');
		}
		long start = System.nanoTime();
		of(old.toString(), now.toString());
		long millis = (System.nanoTime() - start) / 1_000_000;
		assertTrue(millis + " ms", millis < 1_000);
	}

	@Test
	public void cancelledGivesNothing() {
		assertNull(FileDiff.of("a".getBytes(StandardCharsets.UTF_8),
				"b".getBytes(StandardCharsets.UTF_8), () -> true));
	}

	private static FileDiff.Lines of(String before, String after) {
		return FileDiff.of(bytes(before), bytes(after), () -> false);
	}

	private static byte[] bytes(String text) {
		return text != null ? text.getBytes(StandardCharsets.UTF_8) : null;
	}

	private static List<String> lines(String before, String after) {
		return shown(of(before, after));
	}

	private static List<String> shown(FileDiff.Lines lines) {
		return lines.lines().stream().map(line -> (switch (line.kind()) {
			case SAME -> "  ";
			case ADDED -> "+ ";
			case REMOVED -> "- ";
		}) + line.number() + " " + line.text())
				.collect(Collectors.toCollection(ArrayList::new));
	}
}
