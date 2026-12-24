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
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** A level as the drawer shows it: what is in which group, and a tile. */
public class TilesTest {
	private static final Level FOLDER = Level.root("abcd1234");
	private static final byte[] PICTURE = {1};
	// Each word is its own name.
	private static final FolderListing.Words WORDS =
			(FolderListing.Words) Proxy.newProxyInstance(
					TilesTest.class.getClassLoader(),
					new Class<?>[]{FolderListing.Words.class},
					(proxy, method, args) ->
							method.getName().equals("shownOf")
									? "%1$d of %2$d"
									: method.getName().equals("locale")
									? Locale.US
									: method.getName());

	// Folders by name whatever the order, then shaders in the order
	// chosen, then the rest; a folder may be named like a shader.
	@Test
	public void foldersThenShadersThenTheRest() {
		List<Reading.Entry> entries = List.of(
				file("new.frag", 9), file("notes.md", 8), folder("b", 1),
				file("Old.frag", 2), folder("A.frag", 5), folder("c", 7),
				file("noise.glsl", 3));
		assertEquals(List.of("[folders 3]", "A.frag", "b", "c",
				"[shaders 2 ordered]", "new.frag", "Old.frag",
				"notes.md", "noise.glsl"),
				shown(entries, Order.CHANGED, Map.of(), false));
		assertEquals(List.of("[folders 3]", "A.frag", "b", "c",
				"[shaders 2 ordered]", "new.frag", "Old.frag",
				"noise.glsl", "notes.md"),
				shown(entries, Order.BY_NAME, Map.of(), false));
	}

	// The list keeps the order; in pictures the folder without one is a
	// row under the tiles of its section.
	@Test
	public void aFolderWithoutAPictureStandsUnderTheTiles() {
		List<Reading.Entry> entries = List.of(folder("a", 1),
				folder("b.frag", 1), folder("c", 1), file("x.frag", 1));
		Map<String, byte[]> pictures = Map.of("b.frag", PICTURE, "c",
				PICTURE);
		assertEquals(List.of("[folders 3]", "a", "b.frag", "c",
				"[shaders 1]", "x.frag"),
				shown(entries, Order.BY_NAME, pictures, false));
		assertEquals(List.of("[folders 3]", "<b.frag>", "<c>", "a",
				"[shaders 1]", "<x.frag>"),
				shown(entries, Order.BY_NAME, pictures, true));
	}

	@Test
	public void anEmptyLevelHasNoHeading() {
		assertEquals(List.of(), shown(List.of(), Order.CHANGED, Map.of(),
				true));
	}

	// The order is chosen at the files where there is no shader.
	@Test
	public void aLevelOfFilesIsRowsWithTheirOrder() {
		List<Reading.Entry> entries = List.of(file("a.png", 1),
				file("b.glsl", 2));
		assertEquals(List.of("[allFiles 2 ordered]", "b.glsl", "a.png"),
				shown(entries, Order.CHANGED, Map.of(), true));
	}

	// The number is of all, the rows come in pages.
	@Test
	public void threeHundredShadersAreCountedWhole() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < 300; ++i) {
			entries.add(file(i + ".frag", i + 1));
		}
		entries.add(folder("z", 1));
		List<String> shown = shown(entries, Order.CHANGED, Map.of(), true);
		assertEquals(List.of("[folders 1]", "z", "[shaders 300 ordered]",
				"<299.frag>"), shown.subList(0, 4));
		// Two headings, a page with the folder in it, and Show more.
		assertEquals(2 + Reading.PAGE + 1, shown.size());
		assertEquals("showMore", shown.get(shown.size() - 1));
	}

	// A folder that is one shader: main.frag first whatever the order,
	// and neither a heading nor an order.
	@Test
	public void aFolderThatIsOneShaderHasNoHeading() {
		List<Reading.Entry> entries = List.of(file("a.frag", 9),
				file("z.frag", 8), file("main.frag", 1), folder("lib", 1),
				file("README.md", 1));
		assertEquals(List.of("<main.frag>", "<a.frag>", "<z.frag>", "lib",
				"README.md"),
				shown(entries, Order.CHANGED, Map.of(), true));
		assertEquals(List.of("main.frag", "a.frag", "z.frag", "lib",
				"README.md"),
				shown(entries, Order.CHANGED, Map.of(), false));
	}

	// With a folder that has a picture in it the headings stand, and
	// there is still no order.
	@Test
	public void aFolderWithAPictureInItBringsTheHeadings() {
		assertEquals(List.of("[folders 1]", "<old>", "[shaders 2]",
				"<main.frag>", "<a.frag>"),
				shown(List.of(file("a.frag", 9), file("main.frag", 1),
						folder("old", 1)), Order.CHANGED,
						Map.of("old", PICTURE), true));
	}

	// main.frag stands first also where a page ends before its name.
	@Test
	public void mainIsNeverBehindShowMore() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < 300; ++i) {
			entries.add(file("a" + i + ".frag", 1));
		}
		entries.add(file("main.frag", 1));
		assertEquals("<main.frag>", shown(entries, Order.CHANGED, Map.of(),
				true).get(0));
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

	// The drawing's folder of 83 dp inside its frame: a quarter each, or
	// one large with squares of 25 dp beside it, all inside the frame.
	@Test
	public void thePicturesOfAFolder() {
		assertArrayEquals(new int[]{0, 0, 39, 39},
				Tiles.place(0, 1, false, 83, 4));
		assertArrayEquals(new int[]{43, 43, 39, 39},
				Tiles.place(3, 4, false, 83, 4));
		assertArrayEquals(new int[]{0, 0, 83, 83},
				Tiles.place(0, 1, true, 83, 4));
		assertArrayEquals(new int[]{0, 0, 54, 83},
				Tiles.place(0, 2, true, 83, 4));
		assertArrayEquals(new int[]{58, 58, 25, 25},
				Tiles.place(3, 4, true, 83, 4));
	}

	// In a folder that is one shader, whatever was read of its folders.
	@Test
	public void mainIsCalledTheMainShader() {
		Row main = items(List.of(file("main.frag", 1), file("a.frag", 1)),
				Order.CHANGED, Map.of()).get(0).row();
		assertEquals("mainShader", main.detail());
		assertEquals("mainShader", main.picture().under());
		assertNull(items(List.of(file("a.frag", 1)), Order.CHANGED,
				Map.of()).get(1).row().picture().under());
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
				Map.of()).get(1);
		assertTrue(item.tile());
		assertTrue(item.with(item.row()).tile());
		assertNull(item.heading());
		assertFalse(new Item(null, item.row(), false, Set.of(),
				Tap.NOTHING).tile());
	}

	private static List<String> shown(List<Reading.Entry> entries,
			Order order, Map<String, byte[]> pictures, boolean tiles) {
		List<Item> items = items(entries, order, pictures);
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
			Map<String, byte[]> pictures) {
		return Item.of(new Listing("", null, false, true, Listing.Bar.NEW,
				FolderListing.sections(new FolderListing.Facts(FOLDER, order,
						Reading.started().listed(entries), pictures, null,
						null, null, List.of(), List.of(), null,
						(key, name) -> null, true, Set.of(""), Set.of(),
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
