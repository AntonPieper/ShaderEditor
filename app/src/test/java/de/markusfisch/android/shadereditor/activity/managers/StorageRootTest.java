package de.markusfisch.android.shadereditor.activity.managers;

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

// What the top level, the library's root, lists besides its files: the
// built-in examples first, and what was opened from elsewhere between the
// user's folders and files.
public class StorageRootTest {
	private static final Level TOP = Level.root("library0");
	private static final Row EXAMPLES = StorageRoot.examples("examples",
			"Examples", "Built in \u00b7 24 examples", null);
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

		for (Order order : Order.values()) {
			List<Row> rows = rest(order, entries);
			assertEquals(List.of("Examples", "aurora", "zebra", "wave.frag",
					"Sketches", "scratch.frag"), names(rows));
			// Their place is their line, and they can be removed.
			assertEquals("Local storage", rows.get(4).detail());
			assertEquals(Set.of(Row.Action.REMOVE), rows.get(4).actions());
			assertEquals(Level.root("a"), rows.get(4).enters());
		}
	}

	// A folder of the user's named like the built-in examples: both are
	// listed, each leads into its own level, and their lines, their menus
	// and their keys tell them apart.
	@Test
	public void aFolderNamedExamplesStandsBesideTheBuiltInOnes() {
		List<Row> rows = rest(Order.BY_NAME, List.of(
				new Reading.Entry("Examples", true, 5))).subList(0, 2);

		Row builtIn = rows.get(0);
		Row own = rows.get(1);
		assertEquals(List.of("Examples", "Examples"), names(rows));
		assertEquals(Level.root("examples"), builtIn.enters());
		assertEquals("Built in \u00b7 24 examples", builtIn.detail());
		assertEquals(Set.of(), builtIn.actions());
		assertEquals(Set.of(Row.Mark.READ_ONLY), builtIn.marks());
		assertEquals(TOP.enter("Examples"), own.enters());
		assertEquals("changed 5", own.detail());
		assertEquals(Set.of(Row.Action.RENAME, Row.Action.NEW_HERE,
				Row.Action.DELETE), own.actions());
		assertNotEquals(builtIn.key(), own.key());

		// The file in the editor selects the one it is in.
		assertEquals(List.of(false, true), selected(Item.of(
				listing(rows, null), TOP, Item.Place.file("library0",
						"Examples/Tilt.frag"), null, Set.of())));
		assertEquals(List.of(true, false), selected(Item.of(
				listing(rows, null), TOP, Item.Place.file("examples",
						"Tilt.frag"), null, Set.of())));
	}

	@Test
	public void theyStandThereBeforeAnythingIsRead() {
		for (Reading reading : List.of(Reading.started(),
				Reading.started().failed("no space"))) {
			List<Listing.Section> sections = FolderListing.sections(
					facts(TOP, Order.BY_NAME, reading, ""), WORDS);
			assertEquals(List.of("Examples", "wave.frag", "Sketches"),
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
			assertEquals(Reading.PAGE + 4, rows.size());
			assertEquals("Examples", rows.get(0).name());
			assertEquals(Row.Kind.MORE, rows.get(rows.size() - 1).kind());
		}
	}

	// The first level names its groups for what is the user's, and counts
	// what was opened from elsewhere among the folders. The examples stay
	// a row above them.
	@Test
	public void theFirstLevelNamesItsGroups() {
		List<Reading.Entry> entries = List.of(
				new Reading.Entry("aurora", true, 5),
				new Reading.Entry("a.frag", false, 2),
				new Reading.Entry("main.frag", false, 1));
		List<Listing.Section> sections = FolderListing.sections(facts(TOP,
				Order.CHANGED, Reading.started().listed(entries), ""), WORDS);
		assertNull(sections.get(0).heading());
		assertTrue(sections.get(0).listed());
		assertEquals("My folders", sections.get(1).heading());
		assertEquals(3, sections.get(1).count());
		assertFalse(sections.get(1).ordered());
		assertEquals("Not in a folder", sections.get(2).heading());
		assertEquals(2, sections.get(2).count());
		// A main.frag there is one shader of many.
		assertTrue(sections.get(2).ordered());
		assertEquals(List.of("a.frag", "main.frag"),
				names(sections.get(2).rows()));

		sections = FolderListing.sections(new FolderListing.Facts(TOP,
				Order.CHANGED, Reading.started().listed(entries.subList(1, 3)),
				Map.of(), null, null, null, List.of(), List.of(), null,
				(key, name) -> null, true, Set.of(""), Set.of(), Set.of(),
				Set.of(), Set.of(), Set.of(), List.of(EXAMPLES), List.of(),
				null),
				WORDS);
		assertEquals(2, sections.size());
		assertEquals("My shaders", sections.get(1).heading());
	}

	// A README that orders every file of the root hides no other folder.
	@Test
	public void aReadmeLeavesThemInTheRest() {
		List<Listing.Section> sections = FolderListing.sections(facts(TOP,
				Order.BY_NAME, Reading.started().listed(List.of(
						new Reading.Entry("fx", true, 3))),
				"## Mine\n- [All](fx/) What I keep\n"), WORDS);
		assertEquals(List.of("Examples"), names(sections.get(0).rows()));
		assertEquals("Mine", sections.get(1).heading());
		assertEquals(List.of("wave.frag", "Sketches"),
				names(sections.get(2).rows()));
	}

	@Test
	public void aFolderOfTheLibraryListsOnlyItsOwn() {
		assertEquals(List.of("a.frag"), names(FolderListing.sections(
				facts(TOP.enter("fx"), Order.BY_NAME, Reading.started()
						.listed(List.of(new Reading.Entry("a.frag", false,
								3))), ""), WORDS).get(0).rows()));
	}

	// A library without a shader says so beside what else the top lists;
	// it is never chosen again nor removed, as a lost folder is.
	@Test
	public void theTopSaysThatItHasNoShaderAndIsNeverRemoved() {
		LibraryRoot root = new LibraryRoot(null, new StorageRoot(null), null,
				null, null);
		List<Row> rows = new ArrayList<>(List.of(EXAMPLES));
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

	private static List<Row> rest(Order order, List<Reading.Entry> entries) {
		List<Listing.Section> sections = FolderListing.sections(facts(TOP,
				order, Reading.started().listed(entries), ""), WORDS);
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
				null, null, Readme.sections(readme, names), List.of(), null,
				(key, name) -> null, true, Set.of(""), Set.of(), Set.of(),
				Set.of(), Set.of(), Set.of(), List.of(EXAMPLES), PLACES, null);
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

	private static final FolderListing.Words WORDS =
			new FolderListing.Words() {
				@Override
				public String recent() {
					return "Recent";
				}

				@Override
				public String allLink(int count) {
					return "All " + count;
				}

				@Override
				public long now() {
					return 0;
				}

				@Override
				public java.util.TimeZone zone() {
					return java.util.TimeZone.getTimeZone("UTC");
				}

				@Override
				public java.util.Locale locale() {
					return java.util.Locale.US;
				}

				@Override
				public String today() {
					return "Today";
				}

				@Override
				public String thisWeek() {
					return "This week";
				}

				@Override
				public String lastWeek() {
					return "Last week";
				}

				@Override
				public String undated() {
					return "No date";
				}

				@Override
				public String in(String folder) {
					return "in " + folder;
				}

				@Override
				public String datePattern() {
					return "MMM d";
				}

				@Override
				public String holdsShaders(int count) {
					return count + " shaders";
				}

				@Override
				public String holdsFiles(int count) {
					return count + " files";
				}

				@Override
				public String holdsNothing() {
					return "Empty";
				}

				@Override
				public String mainShader() {
					return "Main shader";
				}

				@Override
				public String myFolders() {
					return "My folders";
				}

				@Override
				public String inNoFolder() {
					return "Not in a folder";
				}

				@Override
				public String myShaders() {
					return "My shaders";
				}

				@Override
				public String folders() {
					return "Folders";
				}

				@Override
				public String shaders() {
					return "Shaders";
				}

				@Override
				public String allFiles() {
					return "All files";
				}

				@Override
				public String otherFiles() {
					return "Other files";
				}

				@Override
				public String readmeOrders() {
					return "Orders this list";
				}

				@Override
				public String showMore() {
					return "Show more";
				}

				@Override
				public String shownOf() {
					return "%1$d of %2$d";
				}

				@Override
				public String cannotOpen(long bytes) {
					return "Cannot be opened here";
				}

				@Override
				public String runs(String entry) {
					return "Runs " + entry;
				}

				@Override
				public String defaultShader() {
					return "Default shader";
				}

				@Override
				public String defaultShaderLine() {
					return "Tap to run it";
				}

				@Override
				public String notInFolder() {
					return "Not in this folder";
				}

				@Override
				public String changed(long time) {
					return "changed " + time;
				}
			};
}
