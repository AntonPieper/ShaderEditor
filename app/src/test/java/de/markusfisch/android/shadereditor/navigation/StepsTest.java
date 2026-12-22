package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class StepsTest {
	private static OpenedFrom.Entry entry(String path) {
		return new OpenedFrom.Entry("lib", path);
	}

	private static Contents contents(String... filesAndTimes) {
		List<OpenProject.Item> items = new ArrayList<>();
		Set<String> folders = new HashSet<>();
		for (String file : filesAndTimes) {
			String[] parts = file.split(" ");
			for (int at = parts[0].indexOf('/'); at > 0;
					at = parts[0].indexOf('/', at + 1)) {
				if (folders.add(parts[0].substring(0, at))) {
					items.add(new OpenProject.Item(ProjectPath.parse(
							parts[0].substring(0, at)).value(), true, 0, 0));
				}
			}
			items.add(new OpenProject.Item(
					ProjectPath.parse(parts[0]).value(), false, 100,
					Long.parseLong(parts[1])));
		}
		return new Contents("", items);
	}

	// A row needs another shader left beside the open one, and the open
	// one must be the one that runs: while a part is edited, nothing
	// steps; and where all the others went, there is no row of one.
	@Test
	public void theNameOpensARowOnlyWithAnotherShaderLeftAndTheRunningOne() {
		List<OpenedFrom.Entry> two = List.of(entry("a.frag"),
				entry("b.frag"));

		assertTrue(Steps.canStep(two, entry("a.frag"), true));
		assertFalse(Steps.canStep(two, entry("a.frag"), false));
		assertFalse(Steps.canStep(List.of(entry("a.frag")), entry("a.frag"),
				true));
		assertFalse(Steps.canStep(List.of(), entry("a.frag"), true));
	}

	// A shader opened from no list has the shaders lying in its folder, as
	// the drawer lists them, by name or by last change; a shader with
	// parts counts once, and what lies deeper does not count.
	@Test
	public void aShaderOpenedFromNoListHasItsFolder() {
		Contents known = contents("Water/waves.frag 5",
				"Water/Ripple.frag 9", "Water/Lantern/main.frag 7",
				"Water/Lantern/pass.frag 7", "Water/Deep/Rain.frag 1",
				"Other.frag 3");
		OpenedFrom.Entry open = entry("Water/waves.frag");

		OpenedFrom byName = Steps.ofFolder("lib", known, open, "Lib",
				true);
		OpenedFrom byTime = Steps.ofFolder("lib", known, open, "Lib",
				false);

		assertEquals("Water", byName.label());
		assertEquals(List.of(entry("Water/Lantern/main.frag"),
				entry("Water/Ripple.frag"), entry("Water/waves.frag")),
				byName.entries());
		assertEquals(List.of(entry("Water/Ripple.frag"),
				entry("Water/Lantern/main.frag"),
				entry("Water/waves.frag")), byTime.entries());
		// A shader with parts has the shaders beside its folder.
		assertEquals(byName.entries(), Steps.ofFolder("lib", known,
				entry("Water/Lantern/main.frag"), "Lib", true).entries());
		assertEquals("Lib", Steps.ofFolder("lib", contents("a.frag 1",
				"b.frag 2"), entry("a.frag"), "Lib", true).label());
	}

	// Alone in its folder, or where nothing was read, there is none.
	@Test
	public void aShaderAloneOrNotReadHasNoFolderList() {
		assertNull(Steps.ofFolder("lib", contents("W/a.frag 1", "b.frag 2"),
				entry("W/a.frag"), "Lib", true));
		assertNull(Steps.ofFolder("lib", null, entry("a.frag"), "Lib",
				true));
		assertNull(Steps.ofFolder("lib", contents("a.frag 1", "b.frag 2"),
				entry("gone.frag"), "Lib", true));
	}

	// My Rain/main.frag and Explore's are two tiles, and only the open
	// one is selected.
	@Test
	public void sameNamesInOtherFoldersAreOtherTiles() {
		OpenedFrom.Entry mine = new OpenedFrom.Entry("lib",
				"Rain/main.frag");
		OpenedFrom.Entry examples = new OpenedFrom.Entry("ex",
				"Rain/main.frag");

		List<Item> items = Steps.items(List.of(mine, examples), examples,
				Map.of(), Map.of(), "in %s", false);

		assertEquals(2, items.size());
		assertNotEquals(items.get(0), items.get(1));
		assertNotEquals(items.get(0).row().key(), items.get(1).row().key());
		assertFalse(items.get(0).selected());
		assertTrue(items.get(1).selected());
		assertEquals("Rain", items.get(0).row().name());
		// The place is said for every tile, and seen only where asked.
		OpenedFrom.Entry deep = entry("Water/Rain/main.frag");
		Item said = Steps.items(List.of(deep), deep, Map.of(),
				Map.of(), "in %s", false).get(0);
		assertEquals("in Water", said.row().detail());
		assertNull(said.row().picture().under());
		assertEquals("in Water", Steps.items(List.of(deep), deep, Map.of(),
				Map.of(), "in %s", true).get(0).row().picture().under());
	}

	// A shader of somebody else stands as it does in Explore, and is the
	// one selected while what was fetched of it runs.
	@Test
	public void aShaderOfSomebodyElseIsATileAmongExamples() {
		OpenedFrom.Entry example = new OpenedFrom.Entry("ex",
				"Water/Rain/main.frag");
		OpenedFrom.Entry other = new OpenedFrom.Entry(Others.PLACE,
				"mira/tide");
		Row row = Others.row("mira/tide", "Low tide", "by mira", true,
				false);

		List<Item> items = Steps.items(List.of(example, other), other,
				Map.of(), Map.of(other, row), "in %s", true);

		assertEquals("in Water", items.get(0).row().picture().under());
		assertEquals(row, items.get(1).row());
		assertTrue(items.get(1).selected());
		assertEquals(Tap.OPEN_AND_RUN, items.get(1).tap());
	}

	// Only a touch on the code closes it: the picture's touch is the
	// shader's, and one on the row is the row's.
	@Test
	public void onlyATouchOnTheCodeCloses() {
		assertTrue(Steps.closesOnTouch(false, true));
		assertFalse(Steps.closesOnTouch(false, false));
		assertFalse(Steps.closesOnTouch(true, true));
		assertFalse(Steps.closesOnTouch(true, false));
	}

	// A shader with parts is called, and lies, as its folder does.
	@Test
	public void aShaderWithPartsIsNamedByItsFolder() {
		OpenedFrom.Entry parts = entry("Water/Lantern walk/main.frag");

		assertEquals("Lantern walk", parts.name());
		assertEquals("Water", parts.folder());
		assertEquals("Water/Lantern walk", parts.parent());
		assertEquals("a.frag", entry("a.frag").name());
		assertEquals("", entry("a.frag").folder());
	}
}
