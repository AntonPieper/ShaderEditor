package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import java.util.EnumSet;
import java.util.List;

import org.junit.Test;

public class SelectedAtTest {
	private static Item item(Row.Kind kind, boolean selected) {
		Row row = new Row("k", kind, Row.Picture.of(Row.Picture.Icon.FOLDER),
				"n", null, 0, null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
		return new Item(null, row, selected, row.marks(), Tap.ENTER);
	}

	// Explore: the subject tile that holds the file stands at the top,
	// the file's own row far below it.
	@Test
	public void theFileWinsOverTheFolderThatHoldsIt() {
		List<Item> items = List.of(item(Row.Kind.FOLDER, false),
				item(Row.Kind.FOLDER, true), item(Row.Kind.SHADER, false),
				item(Row.Kind.SHADER, false), item(Row.Kind.SHADER, true));
		assertEquals(4, Item.selectedAt(items));
	}

	@Test
	public void aFolderStandsInForAFileThatIsNotListed() {
		List<Item> items = List.of(item(Row.Kind.SHADER, false),
				item(Row.Kind.FOLDER, true));
		assertEquals(1, Item.selectedAt(items));
		assertEquals(-1, Item.selectedAt(List.of(
				item(Row.Kind.SHADER, false))));
	}
}
