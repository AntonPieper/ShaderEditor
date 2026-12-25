package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

public class RowHeightsTest {
	private static final int LINE = 20;

	@Test
	public void aLineUnknownTakesWhatItsCharactersFill() {
		RowHeights heights = of("a".repeat(99) + "\n" + "b\n".repeat(9));
		assertEquals(0, heights.top(0));
		assertEquals(LINE + 100 * LINE / 10, heights.top(1));
		assertFalse(heights.knows(0));
	}

	@Test
	public void aHeightMovesWhatIsBelow() {
		RowHeights heights = of("a\nb\nc\nd");
		int below = heights.top(3) - heights.top(2);
		assertTrue(heights.set(1, 77));
		assertFalse(heights.set(1, 77));
		assertEquals(77, heights.top(2) - heights.top(1));
		assertEquals(77, heights.height(1));
		assertEquals(below, heights.top(3) - heights.top(2), 1);
		assertEquals(1, heights.lineAt(heights.top(1)));
		assertEquals(1, heights.lineAt(heights.top(2) - 1));
		assertEquals(2, heights.lineAt(heights.top(2)));
		assertEquals(0, heights.lineAt(-5));
		assertEquals(3, heights.lineAt(1e9f));
	}

	@Test
	public void anEmptyTextHasALine() {
		RowHeights heights = of("");
		assertEquals(0, heights.lineAt(100));
		heights.set(0, LINE);
		assertEquals(LINE, heights.top(1));
	}

	// Against a list with a height, or null, for each line.
	@Test
	public void keepsWhatItKnowsThroughAnyEdit() {
		Random random = new Random(5);
		Document document = new Document(Text.of("ab\n".repeat(300)));
		RowHeights heights = new RowHeights(document.text(), LINE, 10);
		List<Integer> model = new ArrayList<>();
		for (int i = 0; i < document.text().lineCount(); ++i) {
			model.add(null);
		}
		document.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text before) {
				int line = before.lineOf(change.start());
				for (int i = 1; i < change.removed().lineCount(); ++i) {
					model.remove(line + 1);
				}
				for (int i = 1; i < change.inserted().lineCount(); ++i) {
					model.add(line + 1, null);
				}
				heights.change(change, document.text());
			}
		});
		for (int round = 0; round < 3000; ++round) {
			Text text = document.text();
			if (random.nextBoolean()) {
				int line = random.nextInt(text.lineCount());
				int height = 1 + random.nextInt(200);
				heights.set(line, height);
				model.set(line, height);
			} else {
				int from = random.nextInt(text.length() + 1);
				int to = Math.min(text.length(), from + random.nextInt(12));
				document.replace(from, to, Text.of(
						"x\nyz\n\n1234\n5".substring(random.nextInt(12))));
			}
			text = document.text();
			assertEquals(text.lineCount(), model.size());
			int line = random.nextInt(text.lineCount());
			assertEquals(model.get(line) != null, heights.knows(line));
			long chars = 0;
			int top = 0;
			for (int i = 0; i < line; ++i) {
				if (model.get(i) != null) {
					top += model.get(i);
				} else {
					top += LINE;
					chars += text.line(i).length() + 1;
				}
			}
			assertEquals(top + chars * LINE / 10, heights.top(line));
			if (model.get(line) != null) {
				assertEquals((int) model.get(line), heights.height(line));
			}
			assertEquals(line, heights.lineAt(heights.top(line)));
		}
	}

	private static RowHeights of(String text) {
		return new RowHeights(Text.of(text), LINE, 10);
	}
}
