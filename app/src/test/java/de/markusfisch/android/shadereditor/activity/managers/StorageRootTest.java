package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.FolderListing;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Order;
import de.markusfisch.android.shadereditor.navigation.Reading;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Wording;

// What the top level, the library's root, lists besides its files: the
// block Explore first, and what was opened from elsewhere among the
// user's folders and shaders.
public class StorageRootTest {
	private static final Level TOP = Level.root("library0");
	private static final List<Row> BLOCK = List.of(
			Explore.block(Explore.EXAMPLES, "Examples", "Official", null,
					Level.root("examples"), List.of()),
			Explore.block(Explore.COMMUNITY, "Community", "Shared", null,
					Level.root("examples"), List.of()));
	private static final List<Row> PLACES = Recent.rows(List.of(
			new Recent("a", false, "Sketches", "Local storage", 1, false,
					false),
			new Recent("b", true, "wave.frag", "Drive", 2, false, false)),
			Map.of(), "single file", "Cannot be opened");

	@Test
	public void otherFoldersStandAroundTheUsersOwn() {
		List<Reading.Entry> entries = List.of(
				new Reading.Entry("scratch.frag", false, 9),
				new Reading.Entry("zebra", true, 2),
				new Reading.Entry("aurora", true, 5));

		// Those from elsewhere by when they were opened: no more is known.
		Map<Order, List<String>> orders = Map.of(Order.CHANGED,
				withBlock("scratch.frag", "aurora", "wave.frag", "zebra",
						"Sketches"), Order.BY_NAME,
				withBlock("aurora", "scratch.frag", "Sketches", "wave.frag",
						"zebra"), Order.FOLDERS,
				withBlock("aurora", "Sketches", "wave.frag", "zebra",
						"scratch.frag"));
		for (Order order : Order.values()) {
			List<Row> rows = rest(order, entries);
			assertEquals(orders.get(order), names(rows));
			// Their place is their line, and they can be removed.
			int at = names(rows).indexOf("Sketches");
			assertEquals("Local storage", rows.get(at).detail());
			assertEquals(Set.of(Row.Action.REMOVE), rows.get(at).actions());
			assertEquals(Level.root("a"), rows.get(at).enters());
		}
	}

	// A folder of the user's named like the block: both are listed, each
	// leads into its own level, and their keys tell them apart.
	@Test
	public void aFolderNamedExploreStandsBesideTheBlock() {
		List<Row> rows = rest(Order.BY_NAME, List.of(
				new Reading.Entry("Explore", true, 5)));

		Row block = rows.get(0);
		Row own = rows.get(BLOCK.size());
		assertEquals("Examples", block.name());
		assertEquals("Explore", own.name());
		assertEquals(Level.root("examples").enter(Explore.EXAMPLES),
				block.enters());
		assertEquals(TOP.enter("Explore"), own.enters());
		assertEquals(Set.of(Row.Action.RENAME, Row.Action.NEW_HERE,
				Row.Action.DELETE), own.actions());
		assertNotEquals(block.key(), own.key());

		// The file in the editor selects the one it is in.
		assertEquals(Boolean.TRUE, selected(Item.of(listing(rows, null), TOP,
				Item.Place.file("library0", "Explore/Tilt.frag"), null,
				Set.of())).get(BLOCK.size()));
	}

	@Test
	public void theyStandThereBeforeAnythingIsRead() {
		for (Reading reading : List.of(Reading.started(),
				Reading.started().failed("no space"))) {
			List<Listing.Section> sections = FolderListing.sections(
					facts(TOP, Order.BY_NAME, reading, ""), Wording.AT_ZERO);
			assertEquals(withBlock("Sketches", "wave.frag"),
					names(rows(sections)));
		}
	}

	@Test
	public void theRowThatShowsMoreStaysLast() {
		for (boolean folders : new boolean[]{false, true}) {
			List<Reading.Entry> entries = new ArrayList<>();
			for (int i = 0; i < Reading.PAGE + 5; ++i) {
				entries.add(new Reading.Entry("z" + i, folders, 1));
			}
			List<Row> rows = rest(Order.BY_NAME, entries);
			assertEquals(Reading.PAGE + 3 + BLOCK.size(), rows.size());
			assertEquals("Examples", rows.get(0).name());
			assertEquals(Row.Kind.MORE, rows.get(rows.size() - 1).kind());
		}
	}

	// Under Explore, one list without a name. A main.frag there is one
	// shader of many.
	@Test
	public void theFirstLevelIsOneListUnderExplore() {
		List<Reading.Entry> entries = List.of(
				new Reading.Entry("aurora", true, 5),
				new Reading.Entry("a.frag", false, 9),
				new Reading.Entry("notes.md", false, 20),
				new Reading.Entry("main.frag", false, 1));
		List<Listing.Section> sections = FolderListing.sections(facts(TOP,
				Order.CHANGED, Reading.started().listed(entries), ""), Wording.AT_ZERO);
		assertEquals(2, sections.size());
		assertEquals("Explore", sections.get(0).heading());
		assertTrue(sections.get(0).listed());
		assertEquals(Listing.Section.LINE, sections.get(1).heading());
		assertTrue(sections.get(1).ordered());
		assertEquals(List.of("a.frag", "aurora", "wave.frag", "main.frag",
				"Sketches", "notes.md"), names(sections.get(1).rows()));
	}

	// Past the page shown, one stands at its end, and where it belongs
	// once that is shown.
	@Test
	public void onePastThePageIsNotBehindShowMore() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < Reading.PAGE + 5; ++i) {
			entries.add(new Reading.Entry("a" + i, true, 1));
		}
		Reading reading = Reading.started().listed(entries);
		List<Row> rows = rows(FolderListing.sections(facts(TOP,
				Order.BY_NAME, reading, ""), Wording.AT_ZERO));
		int end = BLOCK.size() + Reading.PAGE;
		assertEquals(List.of("Sketches", "wave.frag"),
				names(rows.subList(end, end + 2)));
		rows = rows(FolderListing.sections(facts(TOP,
				Order.BY_NAME, reading.more(), ""), Wording.AT_ZERO));
		assertEquals(List.of("Sketches", "wave.frag"),
				names(rows.subList(end + 5, rows.size())));
	}

	// A README that orders every file of the root hides no other folder.
	@Test
	public void aReadmeLeavesThemInTheRest() {
		List<Listing.Section> sections = FolderListing.sections(facts(TOP,
				Order.BY_NAME, Reading.started().listed(List.of(
						new Reading.Entry("fx", true, 3))),
				"## Mine\n- [All](fx/) What I keep\n"), Wording.AT_ZERO);
		assertEquals(withBlock(), names(sections.get(0).rows()));
		assertEquals("Mine", sections.get(1).heading());
		assertEquals(List.of("Sketches", "wave.frag"),
				names(sections.get(2).rows()));
	}

	@Test
	public void aFolderOfTheLibraryListsOnlyItsOwn() {
		assertEquals(List.of("a.frag"), names(FolderListing.sections(
				facts(TOP.enter("fx"), Order.BY_NAME, Reading.started()
						.listed(List.of(new Reading.Entry("a.frag", false,
								3))), ""), Wording.AT_ZERO).get(0).rows()));
	}

	// A library without a shader says so beside what else the top lists;
	// it is never chosen again nor removed, as a lost folder is.
	@Test
	public void theTopSaysThatItHasNoShaderAndIsNeverRemoved() {
		LibraryRoot root = new LibraryRoot(null, new StorageRoot(null), null,
				null, null);
		List<Row> rows = new ArrayList<>(BLOCK);
		rows.addAll(PLACES);
		assertEquals(Notice.Kind.NO_SHADERS, root.decorate(TOP, listing(rows,
				new Notice(Notice.Kind.EMPTY, null))).notice().kind());
		rows.addAll(rest(Order.BY_NAME, List.of(
				new Reading.Entry("a.frag", false, 1))));
		assertNull(root.decorate(TOP, listing(rows, null)).notice());

		Notice lost = root.decorate(TOP, listing(List.of(), new Notice(
				Notice.Kind.LOST_FOLDER, "no space"))).notice();
		assertEquals(new Notice(Notice.Kind.FAILED, "no space"), lost);
		assertEquals(List.of(Notice.Action.TRY_AGAIN), lost.actions());
	}

	// Explore's places, then names.
	private static List<String> withBlock(String... names) {
		List<String> all = new ArrayList<>(names(BLOCK));
		all.addAll(List.of(names));
		return all;
	}

	@Test
	public void theRowsOfThePlacesLeadIntoThem() {
		assertEquals(List.of("Examples", "Community"), names(BLOCK));
		assertEquals(Level.root("examples").enter(Explore.EXAMPLES),
				BLOCK.get(0).enters());
		// Not known yet: it leads nowhere, and a tap waits for it.
		assertNull(Explore.block(Explore.EXAMPLES, "Examples", "Official",
				null, null, List.of()).enters());
	}

	// Nothing is read for its three pictures: the first example of each of
	// the first three subjects, from the resources that come with the app.
	@Test
	public void theLineShowsThreePicturesFromThreeSubjects() {
		List<Integer> shown = StorageRoot.resources();
		assertEquals(3, shown.size());
		assertEquals(3, new HashSet<>(shown).size());
	}

	private static List<Row> rest(Order order, List<Reading.Entry> entries) {
		List<Listing.Section> sections = FolderListing.sections(facts(TOP,
				order, Reading.started().listed(entries), ""), Wording.AT_ZERO);
		return rows(sections);
	}

	private static List<Row> rows(List<Listing.Section> sections) {
		List<Row> rows = new ArrayList<>();
		for (Listing.Section section : sections) {
			rows.addAll(section.rows());
		}
		return rows;
	}

	private static FolderListing.Facts facts(Level level, Order order,
			Reading reading, String readme) {
		Set<String> names = new HashSet<>();
		for (Reading.Entry entry : reading.entries()) {
			names.add(entry.name());
		}
		return new FolderListing.Facts(level, order, reading, Map.of(), null,
				null, null, Readme.links(readme, names), List.of(), null,
				(key, name) -> null, true, Set.of(""), Set.of(), Set.of(),
				Set.of(), Set.of(), Set.of(), level.path() == null ? BLOCK : List.of(), PLACES, null);
	}

	private static Listing listing(List<Row> rows, Notice notice) {
		return new Listing("ShaderEditor", null, false, true, Listing.Bar.NEW,
				List.of(new Listing.Section(null, rows)), notice);
	}

	private static List<String> names(List<Row> rows) {
		return rows.stream().map(Row::name).toList();
	}

	private static List<Boolean> selected(List<Item> items) {
		return items.stream().map(Item::selected).toList();
	}
}
