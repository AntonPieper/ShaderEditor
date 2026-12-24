package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A level as the drawer shows it: what is in which group, and a tile. */
public class TilesTest {
	private static final Level FOLDER = Level.root("abcd1234");
	// Each word is its own name.
	private static final FolderListing.Words WORDS =
			(FolderListing.Words) Proxy.newProxyInstance(
					TilesTest.class.getClassLoader(),
					new Class<?>[]{FolderListing.Words.class},
					(proxy, method, args) ->
							method.getName().equals("shownOf")
									? "%1$d of %2$d"
									: method.getName());

	// Folders and shaders are one list from A to Z, then the rest; a folder
	// may be named like a shader.
	@Test
	public void foldersAndShadersAreOneList() {
		List<Reading.Entry> entries = List.of(
				file("new.frag", 9), file("notes.md", 8), folder("b", 1),
				file("Old.frag", 2), folder("A.frag", 5), folder("c", 7),
				file("noise.glsl", 3));
		assertEquals(List.of("<A.frag>", "<b>", "<c>", "<new.frag>",
				"<Old.frag>", "noise.glsl", "notes.md"),
				shown(entries, Order.BY_NAME, null, true));
		// By change the folders keep their place.
		assertEquals(List.of("A.frag", "b", "c", "new.frag", "Old.frag",
				"notes.md", "noise.glsl"),
				shown(entries, Order.CHANGED, null, false));
	}

	@Test
	public void anEmptyLevelListsNothing() {
		assertEquals(List.of(), shown(List.of(), Order.BY_NAME, null,
				true));
	}

	// All are ordered, the rows come in pages, and none is missed.
	@Test
	public void fiveHundredAndTwelveShaders() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 512; i > 0; --i) {
			entries.add(file("Aurora " + i + ".frag", i));
		}
		List<String> shown = shown(entries, Order.BY_NAME, null, true);
		assertEquals(Reading.PAGE + 1, shown.size());
		assertEquals(List.of("<Aurora 1.frag>", "<Aurora 2.frag>",
				"<Aurora 3.frag>"), shown.subList(0, 3));
		assertEquals("<Aurora 200.frag>", shown.get(199));
		assertEquals("showMore", shown.get(200));
	}

	// The main shader stands first, also where a page ends before its name
	// and where the manifest calls another one that.
	@Test
	public void theMainShaderIsFirst() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < 300; ++i) {
			entries.add(file("a" + i + ".frag", 1));
		}
		entries.add(file("main.frag", 1));
		entries.add(file("zoom.frag", 1));
		for (Order order : Order.values()) {
			for (String main : List.of("main.frag", "zoom.frag")) {
				assertEquals("<" + main + ">", shown(entries, order, main,
						true).get(0));
			}
		}
	}

	@Test
	public void threeToALineAndTwoAtLargeText() {
		for (float small : new float[]{0.85f, 1f, 1.15f, 1.3f}) {
			assertEquals(3, Tiles.perLine(small));
		}
		for (float large : new float[]{1.5f, 1.8f, 2f}) {
			assertEquals(2, Tiles.perLine(large));
		}
	}

	// A quarter each, all inside the frame.
	@Test
	public void thePicturesOfAFolder() {
		assertArrayEquals(new int[]{0, 0, 39, 50},
				Tiles.place(0, 83, 105, 4));
		assertArrayEquals(new int[]{43, 54, 39, 50},
				Tiles.place(3, 83, 105, 4));
	}

	@Test
	public void mainIsCalledTheMainShader() {
		Row main = items(List.of(file("main.frag", 1), file("a.frag", 1)),
				Order.CHANGED, "main.frag").get(0).row();
		assertEquals("mainShader", main.detail());
		assertEquals("mainShader", main.picture().under());
		assertNull(items(List.of(file("main.frag", 1)), Order.CHANGED,
				null).get(0).row().picture().under());
	}

	// Every tile of a line is as wide, whatever its place in it.
	@Test
	public void tilesOfALineAreAsWide() {
		for (int count : new int[]{2, 3}) {
			int[] first = Tiles.sides(0, count, 24, 12);
			int[] last = Tiles.sides(count - 1, count, 24, 12);
			assertEquals(24, first[0]);
			assertEquals(24, last[1]);
			for (int i = 1; i < count; ++i) {
				int[] before = Tiles.sides(i - 1, count, 24, 12);
				int[] at = Tiles.sides(i, count, 24, 12);
				assertEquals(first[0] + first[1], at[0] + at[1]);
				assertEquals(12, before[1] + at[0]);
			}
		}
		assertArrayEquals(new int[]{24, 0}, Tiles.sides(0, 3, 24, 12));
	}

	// The menu of a tile can insert it: it stays one.
	@Test
	public void aLineForAnotherRowStaysWhatItIs() {
		Item item = items(List.of(file("a.frag", 1)), Order.CHANGED,
				null).get(0);
		assertTrue(item.tile());
		assertTrue(item.with(item.row()).tile());
		assertNull(item.heading());
		assertFalse(new Item(null, item.row(), false, Set.of(),
				Tap.NOTHING).tile());
	}

	private static List<String> shown(List<Reading.Entry> entries,
			Order order, String main, boolean tiles) {
		List<Item> items = items(entries, order, main);
		List<String> shown = new ArrayList<>();
		for (Item item : tiles ? Tiles.arrange(items) : items) {
			shown.add(item.row() == null
					? "[" + item.heading() + " " + item.count() +
							(item.ordered() ? " ordered]" : "]")
					: tiles && item.tile()
					? "<" + item.row().name() + ">"
					: item.row().name());
		}
		return shown;
	}

	private static List<Item> items(List<Reading.Entry> entries, Order order,
			String main) {
		return Item.of(new Listing("", null, false, true, Listing.Bar.NEW,
				FolderListing.sections(new FolderListing.Facts(FOLDER, order,
						Reading.started().listed(NameOrder.sort(entries,
								Reading.Entry::name)), Map.of(), null,
						null, main, List.of(), List.of(),
						null, (key, name) -> null, true, Set.of(""), Set.of(),
						Set.of(), Set.of(), Set.of(), Set.of(), List.of(),
						List.of(), null), WORDS), null), FOLDER, null, null,
				Set.of());
	}

	private static Reading.Entry file(String name, long changed) {
		return new Reading.Entry(name, false, changed);
	}

	private static Reading.Entry folder(String name, long changed) {
		return new Reading.Entry(name, true, changed);
	}
}
