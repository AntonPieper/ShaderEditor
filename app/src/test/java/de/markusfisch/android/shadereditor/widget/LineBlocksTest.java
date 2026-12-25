package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

public class LineBlocksTest {
	private static final int HEIGHT = 20;

	@Test
	public void aBlockStandsInThePlaceOfItsLines() {
		LineBlocks blocks = blocks(2, 4, 50);
		LineGeometry lines = lines(blocks);
		assertEquals(20, lines.top(1), 0);
		assertEquals(40, lines.top(2), 0);
		assertEquals(90, lines.top(5), 0);
		assertEquals(10 * 20 - 10, lines.height(10), 0);
		assertEquals(1, lines.lineAt(39.9f, 10));
		assertEquals(2, lines.lineAt(40, 10));
		assertEquals(2, lines.lineAt(89.9f, 10));
		assertEquals(5, lines.lineAt(90, 10));
	}

	@Test
	public void itsFirstLineIsAtItsTopAndItsLastAtItsBottom() {
		LineGeometry lines = lines(blocks(2, 4, 100, 6, 6, 70));
		assertEquals(40, lines.top(2), 0);
		assertEquals(80, lines.top(3), 0);
		assertEquals(120, lines.top(4), 0);
		assertEquals(140, lines.top(5), 0);
		assertEquals(160, lines.top(6), 0);
		assertEquals(230, lines.top(7), 0);
	}

	@Test
	public void anOpenBlockShowsItsLines() {
		LineBlocks blocks = blocks(2, 4, 50, 5, 6, 90, 8, 8, 90);
		blocks.open(0, true);
		assertNull(blocks.hiding(3));
		assertSame(blocks.get(1), blocks.hiding(5));
		assertEquals(100, lines(blocks).top(5), 0);
		blocks.open(1, true);
		blocks.open(2, true);
		assertEquals(0, blocks.total());
		blocks.open(0, false);
		assertEquals(-10, blocks.total());
	}

	@Test
	public void aBlockWithALineToBeSeenShowsItsLines() {
		LineBlocks blocks = blocks(2, 4, 50, 5, 6, 90, 8, 8, 90);
		fail(blocks, 0, 7, 9);
		assertEquals(-10 + 50 + 70, blocks.total());
		fail(blocks, 1, 4, 8, 12);
		assertNull(blocks.hiding(2));
		assertNull(blocks.hiding(8));
		assertEquals(50, blocks.total());
		blocks.open(0, true);
		fail(blocks, 8);
		assertNull("open already", blocks.hiding(2));
		blocks.open(0, false);
		assertSame(blocks.get(0), blocks.hiding(2));
		fail(blocks);
		assertEquals(-10 + 50 + 70, blocks.total());
	}

	private static void fail(LineBlocks blocks, int... lines) {
		blocks.fail((from, to) -> {
			for (int line : lines) {
				if (line >= from && line <= to) {
					return true;
				}
			}
			return false;
		});
	}

	@Test
	public void anEditMovesTheBlocksBelowAndDropsTheOnesItTouches() {
		Document document = new Document(Text.of("a\n".repeat(12)));
		LineBlocks blocks = blocks(2, 4, 50, 5, 6, 90, 8, 8, 90);
		LineBlocks.Block last = blocks.get(2);
		blocks.open(2, true);
		edit(document, blocks, 0, 0, "x");
		assertEquals(3, blocks.size());
		// Line 1 goes on into a line of its own: nothing is touched.
		int end = document.text().lineStart(2) - 1;
		edit(document, blocks, end, end, "\n\n");
		assertEquals(4, blocks.get(0).from());
		assertEquals(6, blocks.get(0).to());
		assertEquals(10, last.from());
		// The break in front of a block joins its first line.
		int start = document.text().lineStart(7);
		edit(document, blocks, start - 1, start, "");
		assertEquals(1, blocks.size());
		assertSame(last, blocks.get(0));
		assertEquals(9, last.from());
		assertTrue(last.isOpened());
		blocks.open(0, false);
		assertEquals(70, blocks.total());
		edit(document, blocks, 0, document.text().length(), "");
		assertEquals(0, blocks.size());
		assertEquals(0, blocks.total());
	}

	@Test
	public void theRowUnderALineCountsBesidesTheBlocks() {
		LineGeometry lines = lines(blocks(2, 4, 50, 8, 9, 90));
		lines.setRow(6, 30);
		assertEquals(110, lines.top(6), 0);
		assertEquals(130, lines.rowTop(), 0);
		assertEquals(160, lines.top(7), 0);
		assertEquals(6, lines.lineAt(159, 20));
		assertEquals(7, lines.lineAt(160, 20));
		assertEquals(8, lines.lineAt(269, 20));
		assertEquals(10, lines.lineAt(270, 20));
		for (int y = 0; y < 400; ++y) {
			assertEquals(y, lines.placed(lines.plain(y)), 1);
		}
	}

	@Test
	public void aPlaceHoldsOverOtherHeights() {
		LineBlocks blocks = blocks(2, 5, 100, 8, 9, 60);
		LineGeometry lines = lines(blocks);
		int line7 = lines.plain(Math.round(lines.top(7)));
		assertEquals(140, line7);
		int half = lines.plain(40 + 50);
		assertEquals(4 * 20, half);
		blocks = blocks(2, 5, 300, 8, 9, 60);
		lines.setBlocks(blocks);
		assertEquals(40 + 150, lines.placed(half));
		assertEquals(lines.top(7), lines.placed(line7), 0);
		assertEquals(0, lines.placed(0));
		lines.setBlocks(null);
		assertEquals(140, lines.placed(line7));
	}

	@Test
	public void heightsGoWithTheSizeOfTheText() {
		LineGeometry lines = lines(blocks(2, 4, 50, 8, 8, 20));
		lines.setLineHeight(40);
		assertEquals(80, lines.top(2), 0);
		assertEquals(180, lines.top(5), 0);
		assertEquals(40, lines.top(9) - lines.top(8), 0);
	}

	// Against a list of the heights of all lines.
	@Test
	public void anyBlocksAreWhereTheirHeightsPutThem() {
		Random random = new Random(7);
		for (int round = 0; round < 300; ++round) {
			Document document = new Document(Text.of("ab\n".repeat(
					20 + random.nextInt(60))));
			List<LineBlocks.Block> made = new ArrayList<>();
			for (int n = random.nextInt(5); n + 8 <
					document.text().lineCount(); ) {
				int to = n + random.nextInt(6);
				made.add(new LineBlocks.Block(n, to,
						HEIGHT + random.nextInt(200)));
				n = to + 1 + random.nextInt(4);
			}
			LineBlocks blocks = new LineBlocks(made, HEIGHT);
			LineGeometry lines = lines(blocks);
			for (int step = 0; step < 12; ++step) {
				if (random.nextBoolean()) {
					int at = random.nextInt(document.text().length() + 1);
					edit(document, blocks, at, Math.min(at +
									random.nextInt(9),
							document.text().length()),
							"\n".repeat(random.nextInt(4)));
				} else if (blocks.size() > 0) {
					blocks.open(random.nextInt(blocks.size()),
							random.nextBoolean());
				}
				compare(blocks, lines, document.text().lineCount());
			}
		}
	}

	private static void compare(LineBlocks blocks, LineGeometry lines,
			int count) {
		float y = 0;
		int at = 0;
		for (int n = 0; n < count; ) {
			LineBlocks.Block b = at < blocks.size() ? blocks.get(at) : null;
			boolean starts = b != null && b.from() == n;
			boolean hidden = starts && !b.isOpened();
			assertEquals(y, lines.top(n), 0);
			float height = hidden ? b.height() : HEIGHT;
			assertEquals(n, lines.lineAt(y, count));
			assertEquals(n, lines.lineAt(y + height - .5f, count));
			assertSame(hidden ? b : null, blocks.hiding(n));
			y += height;
			int next = hidden ? b.to() + 1 : n + 1;
			if (b != null && b.to() < next) {
				++at;
			}
			n = next;
		}
		assertEquals(y, lines.height(count), 0);
	}

	// A line before or after one, but none that joins it, leaves it.
	@Test
	public void aLineBesideABlockLeavesItAndOneJoinedDoesNot() {
		Object[][] edits = {{0, 0, "\n", 2}, {0, 0, "x", 1}, {0, 0, "x\n", 2},
				{5, 5, "\n", 2}, {5, 5, "\nx", 2}, {5, 5, "x", 1},
				{5, 6, "", 1}, {5, 6, "\n\n", 2}, {2, 3, "", 1}};
		for (Object[] edit : edits) {
			Document document = new Document(Text.of("aa\nbb\ncc\ndd"));
			LineBlocks blocks = blocks(0, 1, 50, 3, 3, 40);
			edit(document, blocks, (int) edit[0], (int) edit[1],
					(String) edit[2]);
			assertEquals(edit[2] + " at " + edit[0],
					edit[3], blocks.size());
		}
	}

	private static void edit(Document document, LineBlocks blocks, int from,
			int to, String text) {
		Text before = document.text();
		blocks.change(new Document.Change(from, before.slice(from, to),
				Text.of(text)), before, before.replace(from, to,
				Text.of(text)));
		document.replace(from, to, Text.of(text));
	}

	// Each as its first and last line and its height.
	private static LineBlocks blocks(int... of) {
		List<LineBlocks.Block> blocks = new ArrayList<>();
		for (int i = 0; i < of.length; i += 3) {
			blocks.add(new LineBlocks.Block(of[i], of[i + 1], of[i + 2]));
		}
		return new LineBlocks(blocks, HEIGHT);
	}

	private static LineGeometry lines(LineBlocks blocks) {
		LineGeometry lines = new LineGeometry();
		lines.setLineHeight(HEIGHT);
		lines.setBlocks(blocks);
		return lines;
	}
}
