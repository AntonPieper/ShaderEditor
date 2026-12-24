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

/** A level as the drawer shows it: its one order, and what is a tile. */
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
									: method.getName());

	// Folders and shaders in one order, then the rest in the same; a
	// folder may be named like a shader.
	@Test
	public void foldersAndShadersMixedThenTheRest() {
		List<Reading.Entry> entries = List.of(
				file("new.frag", 9), file("notes.md", 8), folder("b", 1),
				file("Old.frag", 2), folder("A.frag", 5), folder("c", 7),
				file("noise.glsl", 30));
		assertEquals(List.of("new.frag", "c", "A.frag", "Old.frag", "b",
				"noise.glsl", "notes.md"),
				shown(entries, Order.CHANGED, Map.of(), false));
		assertEquals(List.of("<A.frag>", "<b>", "<c>", "<new.frag>",
				"<Old.frag>", "noise.glsl", "notes.md"),
				shown(entries, Order.BY_NAME, Map.of(), true));
	}

	// Names decide where times are the same, whatever the storage lists
	// first; what has no time is last, a clock that was ahead is first.
	@Test
	public void timesThatSayLittleStillGiveOneOrder() {
		List<Reading.Entry> entries = new ArrayList<>(List.of(
				file("b.frag", 5), folder("a", 5), file("C.frag", 5),
				file("none.frag", 0), folder("nor", -1),
				file("ahead.frag", Long.MAX_VALUE)));
		for (int i = 0; i < entries.size(); ++i) {
			java.util.Collections.rotate(entries, 1);
			assertEquals(List.of("ahead.frag", "a", "b.frag", "C.frag",
					"none.frag", "nor"),
					shown(entries, Order.CHANGED, Map.of(), false));
		}
	}

	@Test
	public void namesOfManyScriptsHaveOneOrder() {
		List<Reading.Entry> entries = new ArrayList<>(List.of(
				folder("\u6c34", 1), file("\u0412\u043e\u0434\u0430.frag", 2),
				folder("\u0645\u0627\u0621", 3), file("water.frag", 4),
				file("\u0432\u043e\u043b\u043d\u0430.frag", 5),
				file("\u706b.frag", 6)));
		for (int i = 0; i < entries.size(); ++i) {
			java.util.Collections.rotate(entries, 1);
			assertEquals(List.of("water.frag", "\u0412\u043e\u0434\u0430.frag",
					"\u0432\u043e\u043b\u043d\u0430.frag",
					"\u0645\u0627\u0621", "\u6c34", "\u706b.frag"),
					shown(entries, Order.BY_NAME, Map.of(), false));
		}
	}

	@Test
	public void noneAndOneHaveNoOrderToChoose() {
		assertEquals(List.of(), shown(List.of(), Order.CHANGED, Map.of(),
				true));
		assertFalse(listing(List.of(), Order.CHANGED, Map.of()).ordered());
		assertFalse(listing(List.of(file("a.frag", 1)), Order.CHANGED,
				Map.of()).ordered());
		// The main shader is first in any.
		assertFalse(listing(List.of(file("a.frag", 1), file("main.frag", 1)),
				Order.CHANGED, Map.of()).ordered());
		assertTrue(listing(List.of(folder("a", 1), file("b.md", 1)),
				Order.CHANGED, Map.of()).ordered());
	}

	@Test
	public void aLevelOfFilesIsRows() {
		List<Reading.Entry> entries = List.of(file("a.png", 1),
				file("b.glsl", 2));
		assertEquals(List.of("b.glsl", "a.png"),
				shown(entries, Order.CHANGED, Map.of(), true));
	}

	@Test
	public void threeHundredShadersComeInPages() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < 300; ++i) {
			entries.add(file(i + ".frag", i + 1));
		}
		entries.add(folder("z", 300));
		List<String> shown = shown(entries, Order.CHANGED, Map.of(), true);
		assertEquals(List.of("<299.frag>", "<z>", "<298.frag>"),
				shown.subList(0, 3));
		assertEquals(Reading.PAGE + 1, shown.size());
		assertEquals("showMore", shown.get(shown.size() - 1));
	}

	// A folder that is one shader: main.frag first, the rest in the order.
	@Test
	public void theMainShaderIsFirstInAnyOrder() {
		List<Reading.Entry> entries = List.of(file("a.frag", 7),
				file("z.frag", 8), file("main.frag", 1), folder("lib", 9),
				file("README.md", 1));
		assertEquals(List.of("<main.frag>", "<lib>", "<z.frag>", "<a.frag>",
				"README.md"),
				shown(entries, Order.CHANGED, Map.of(), true));
		assertEquals(List.of("main.frag", "a.frag", "lib", "z.frag",
				"README.md"),
				shown(entries, Order.BY_NAME, Map.of(), false));
		// Not a folder of that name.
		assertEquals(List.of("<a.frag>", "<main.frag>"), shown(List.of(
				folder("main.frag", 1), file("a.frag", 1)), Order.BY_NAME,
				Map.of(), true));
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
		// Any other says when it was changed.
		assertEquals("changed", items(List.of(file("a.frag", 1)),
				Order.CHANGED, Map.of()).get(0).row().picture().under());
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
				Map.of()).get(0);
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
		return Item.of(listing(entries, order, pictures), FOLDER, null, null,
				Set.of());
	}

	private static Listing listing(List<Reading.Entry> entries, Order order,
			Map<String, byte[]> pictures) {
		return new Listing("", null, false, true, Listing.Bar.NEW,
				FolderListing.sections(new FolderListing.Facts(FOLDER, order,
						Reading.started().listed(entries), pictures, null,
						null, main(FOLDER, entries), Readme.Links.NONE,
						List.of(), null, (key, name) -> null, true, Set.of(""), Set.of(),
						Set.of(), Set.of(), Set.of(), Set.of(), List.of(),
						List.of(), null), WORDS), null);
	}

	// The main shader of a level without a manifest.
	static String main(Level level, List<Reading.Entry> entries) {
		return entries.stream().anyMatch(entry -> !entry.folder() &&
				entry.name().equals("main.frag"))
				? level.path() == null || level.path().isEmpty()
						? "main.frag"
						: level.path() + "/main.frag"
				: null;
	}

	private static Reading.Entry file(String name, long changed) {
		return new Reading.Entry(name, false, changed);
	}

	private static Reading.Entry folder(String name, long changed) {
		return new Reading.Entry(name, true, changed);
	}
}
