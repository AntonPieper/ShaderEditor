package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the first level lists as opened last. */
public class LastOpenedTest {
	private static final Level ROOT = Level.root("library1");

	private static Listing.Section section(List<LastOpened> opened,
			Contents.Entry... all) {
		Holdings holdings = new Holdings();
		holdings.put(new Latest(List.of(all)), Map.of(), true);
		holdings.setOpened(opened);
		Row mount = new Row("\u0000explore", Row.Kind.FOLDER,
				Face.of(Row.Kind.FOLDER, "Examples", null), "Examples", null,
				0, ROOT, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
		for (Listing.Section section : FolderListing.sections(
				new FolderListing.Facts(ROOT,
						Reading.started().listed(List.of()), Map.of(), null,
						null, null, List.of(), List.of(), null,
						(key, name) -> true, true, Set.of(""), Set.of(),
						Set.of(), Set.of(), Set.of(), Set.of(), List.of(mount),
						List.of(), holdings), Wording.AT_ZERO)) {
			if (section.leadsToAll()) {
				return section;
			}
		}
		return null;
	}

	private static Contents.Entry entry(String path, long changed) {
		return new Contents.Entry(path, false, changed);
	}

	private static List<String> names(Listing.Section section) {
		List<String> names = new ArrayList<>();
		for (Row row : section.rows()) {
			names.add(row.name());
		}
		return names;
	}

	@Test
	public void whereNothingWasOpenedTheLastChangedStandThere() {
		assertEquals(List.of("new.frag", "mid.frag", "old.frag"),
				names(section(List.of(), entry("Water/new.frag", 30),
						entry("mid.frag", 20), entry("old.frag", 10))));
	}

	// What came by an import and was not opened is not "Last opened".
	@Test
	public void onceOneWasOpenedOnlyTheOpenedStandThere() {
		Listing.Section section = section(List.of(
						new LastOpened("library1", "old.frag", null, null,
								null, 0),
						new LastOpened("examples", "cloth/wave.frag",
								"Examples", null, null, 0)),
				entry("Water/new.frag", 30), entry("mid.frag", 20),
				entry("old.frag", 10));
		assertEquals(List.of("old.frag", "wave.frag"), names(section));
		assertEquals("in Examples", section.rows().get(1).detail());
		Item.Place place = Item.Place.of(ROOT, section.rows().get(1).key(),
				List.of());
		assertEquals("examples", place.level().key());
		assertEquals("cloth/wave.frag", place.key());
	}

	@Test
	public void oneOfMineThatIsGoneIsLeftOut() {
		assertEquals(List.of("new.frag"), names(section(List.of(
						new LastOpened("library1", "gone.frag", null, null,
								null, 0)),
				entry("Water/new.frag", 30))));
	}

	@Test
	public void looseShadersAloneMakeTheBlockOnceOneWasOpened() {
		assertNull(section(List.of(), entry("a.frag", 1)));
		assertEquals(List.of("a.frag"), names(section(List.of(
						new LastOpened("library1", "a.frag", null, null,
								null, 0)),
				entry("a.frag", 1))));
	}

	@Test
	public void theRowBehindTheNameKeepsTheOrder() {
		Latest latest = new Latest(List.of(entry("Water/new.frag", 30),
				entry("old.frag", 10)));
		Item item = new Item(null, -1, false, new Row("old.frag",
				Row.Kind.TEXT, Face.of(Row.Kind.TEXT, "old.frag", null),
				"old.frag", null, 0, null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class)), false, false,
				EnumSet.noneOf(Row.Mark.class), Tap.OPEN, "All 2");
		OpenedFrom from = OpenedFrom.tapped(item, ROOT, List.of(), List.of(),
				latest, false, "", null, List.of(new LastOpened("library1",
						"old.frag", null, null, null, 0)));
		assertEquals(List.of(new OpenedFrom.Entry("library1", "old.frag")),
				from.entries());
	}
}
