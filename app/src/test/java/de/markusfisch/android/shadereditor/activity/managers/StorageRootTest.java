package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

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

// What the top level lists besides the files at the root of the app's own
// storage: the library in place of its folder, the built-in examples among
// the folders, and what was opened from elsewhere under its own heading.
public class StorageRootTest {
	private static final Level TOP = Level.root("storage0");
	private static final Row LIBRARY = StorageRoot.library("library0",
			"301 shaders", null);
	private static final Row EXAMPLES = StorageRoot.examples("examples",
			"Examples", "Built in \u00b7 24 examples", null);

	// The owner's note: the examples sort like any folder, and the library
	// takes the place and the time of its folder.
	@Test
	public void theLibraryAndTheExamplesSortLikeAnyFolder() {
		List<Reading.Entry> entries = List.of(
				new Reading.Entry("scratch.frag", false, 9),
				new Reading.Entry("Shaders", true, 3),
				new Reading.Entry("zebra", true, 2),
				new Reading.Entry("drafts", true, 5));

		assertEquals(List.of("drafts", "Examples", "Shaders", "zebra",
				"scratch.frag"), names(rest(Order.BY_NAME, entries)));
		// No time is known of the examples.
		List<Row> changed = rest(Order.CHANGED, entries);
		assertEquals(List.of("drafts", "Shaders", "zebra", "Examples",
				"scratch.frag"), names(changed));
		Row library = changed.get(1);
		assertEquals(Level.root("library0"), library.enters());
		assertEquals("301 shaders", library.detail());
		assertEquals(Set.of(Row.Action.NEW_HERE), library.actions());
		assertEquals(TOP.enter("drafts"), changed.get(0).enters());
		assertEquals(Set.of(Row.Action.RENAME, Row.Action.NEW_HERE,
				Row.Action.DELETE), changed.get(0).actions());
	}

	// A folder of the user's named like the built-in examples: both are
	// listed, each leads into its own level, and their lines, their menus
	// and their keys tell them apart.
	@Test
	public void aFolderNamedExamplesStandsBesideTheBuiltInOnes() {
		List<Reading.Entry> entries = List.of(
				new Reading.Entry("Examples", true, 5));

		List<Row> rows = rest(Order.BY_NAME, entries);

		Row builtIn = rows.get(0);
		Row own = rows.get(1);
		assertEquals(List.of("Examples", "Examples", "Shaders"), names(rows));
		assertEquals(Level.root("examples"), builtIn.enters());
		assertEquals("Built in \u00b7 24 examples", builtIn.detail());
		assertEquals(Set.of(), builtIn.actions());
		assertEquals(Set.of(Row.Mark.READ_ONLY), builtIn.marks());
		assertEquals(TOP.enter("Examples"), own.enters());
		assertEquals("changed 5", own.detail());
		assertEquals(Set.of(Row.Action.RENAME, Row.Action.NEW_HERE,
				Row.Action.DELETE), own.actions());
		assertEquals(Set.of(), own.marks());
		assertNotEquals(builtIn.key(), own.key());
		// Each comes back from its name, as after a rotation.
		assertEquals(own.enters(), Level.of(own.enters().name()));
		assertEquals(builtIn.enters(), Level.of(builtIn.enters().name()));

		// The file in the editor selects the one it is in.
		List<Item> inOwn = Item.of(listing(rows, null), TOP, Item.Place.file(
				"storage0", "Examples/Tilt.frag"), null, Set.of());
		assertEquals(List.of(false, true, false), selected(inOwn));
		List<Item> inBuiltIn = Item.of(listing(rows, null), TOP,
				Item.Place.file("examples", "Tilt.frag"), null, Set.of());
		assertEquals(List.of(true, false, false), selected(inBuiltIn));
	}

	// While the shaders move and the storage is read, both rows stand where
	// they will be.
	@Test
	public void bothStandThereBeforeAnythingIsRead() {
		Row moving = StorageRoot.library(null, "Moving", null);
		for (Reading reading : List.of(Reading.started(),
				Reading.started().failed("no space"))) {
			List<Listing.Section> sections = FolderListing.sections(
					facts(Order.BY_NAME, reading, "", Set.of(),
							List.of(moving, EXAMPLES)), WORDS);
			assertEquals(1, sections.size());
			assertEquals(List.of(EXAMPLES, moving), sections.get(0).rows());
		}
		assertNull(moving.enters());
		assertEquals(Set.of(), moving.actions());
	}

	@Test
	public void theRowThatShowsMoreStaysLast() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < Reading.PAGE + 5; ++i) {
			// After "Show more" by name.
			entries.add(new Reading.Entry("z" + i + ".frag", false, 1));
		}

		List<Row> rows = rest(Order.BY_NAME, entries);

		assertEquals(Reading.PAGE + 3, rows.size());
		assertEquals(List.of("Examples", "Shaders"),
				names(rows.subList(0, 2)));
		assertEquals(Row.Kind.MORE, rows.get(rows.size() - 1).kind());
	}

	// A README at the root may order the library's folder too; it appears
	// once, and still leads into the library.
	@Test
	public void aReadmeThatLinksTheLibraryHasItsRow() {
		List<Listing.Section> sections = FolderListing.sections(
				facts(Order.BY_NAME, Reading.started().listed(List.of(
								new Reading.Entry("Shaders", true, 3),
								new Reading.Entry("README.md", false, 3))),
						"## Mine\n- [All](Shaders/) What I keep\n", Set.of(),
						List.of(LIBRARY, EXAMPLES)), WORDS);

		assertEquals("Mine", sections.get(0).heading());
		Row library = sections.get(0).rows().get(0);
		assertEquals(Level.root("library0"), library.enters());
		assertEquals("What I keep", library.detail());
		assertEquals(Set.of(Row.Action.NEW_HERE), library.actions());
		assertEquals(List.of("Examples", "README.md"),
				names(sections.get(1).rows()));
	}

	// Unsaved text the old project of the root has for a file of the
	// library: no row leads to that file from here, so the top lists it.
	@Test
	public void unsavedTextForAFileOfTheLibraryIsInReach() {
		List<Listing.Section> sections = FolderListing.sections(
				facts(Order.BY_NAME, Reading.started().listed(List.of(
								new Reading.Entry("Shaders", true, 3),
								new Reading.Entry("a.frag", false, 3))),
						"", Set.of("Shaders/Aurora/main.frag", "a.frag",
								"Shaders before redo/b.frag"),
						List.of(LIBRARY, EXAMPLES)), WORDS);

		assertEquals("Not in this folder", sections.get(0).heading());
		List<Row> rows = sections.get(0).rows();
		assertEquals(List.of("Shaders/Aurora/main.frag"), names(rows));
		assertEquals(Set.of(Row.Mark.UNSAVED), rows.get(0).marks());
		// Its name changes only in the library.
		assertEquals(Set.of(Row.Action.RUN), rows.get(0).actions());
	}

	@Test
	public void otherPlacesHasItsHeadingOnlyWithSomethingUnderIt() {
		Listing own = listing(List.of(LIBRARY, EXAMPLES), null);
		assertEquals(own, StorageRoot.withPlaces(TOP, own, "Other places",
				List.of()));

		List<Row> places = Recent.rows(List.of(new Recent("a", false,
				"Sketches", "Local storage", 1, false, false)), Map.of(),
				"single file", "Cannot be opened");
		List<Listing.Section> sections = StorageRoot.withPlaces(TOP, own,
				"Other places", places).sections();
		assertEquals(2, sections.size());
		assertNull(sections.get(0).heading());
		assertEquals("Other places", sections.get(1).heading());
		assertEquals(Set.of(Row.Action.REMOVE),
				sections.get(1).rows().get(0).actions());
	}

	// A folder of the storage has its own entries and nothing of the top's.
	@Test
	public void aFolderOfTheStorageListsOnlyItsOwn() {
		Level folder = TOP.enter("sketches");
		List<Listing.Section> sections = FolderListing.sections(
				facts(folder, Order.BY_NAME, Reading.started().listed(List.of(
								new Reading.Entry("Shaders", true, 3))),
						"", Set.of(), List.of(LIBRARY, EXAMPLES)), WORDS);
		assertEquals(1, sections.size());
		assertEquals(List.of("Shaders"), names(sections.get(0).rows()));
		assertEquals(folder.enter("Shaders"),
				sections.get(0).rows().get(0).enters());

		Listing own = listing(sections.get(0).rows(), null);
		assertEquals(own, StorageRoot.withPlaces(folder, own, "Other places",
				List.of(EXAMPLES)));
	}

	// What is lost is chosen again or removed from the list; the app's own
	// storage is neither, so that its session always stays.
	@Test
	public void theStorageIsNeverRemovedNorEmpty() {
		Notice lost = StorageRoot.withPlaces(TOP, listing(List.of(), new Notice(
						Notice.Kind.LOST_FOLDER, "no space")), "", List.of())
				.notice();
		assertEquals(new Notice(Notice.Kind.FAILED, "no space"), lost);
		assertEquals(List.of(Notice.Action.TRY_AGAIN), lost.actions());
		assertNull(StorageRoot.withPlaces(TOP, listing(List.of(EXAMPLES),
						new Notice(Notice.Kind.EMPTY, null)), "", List.of())
				.notice());
		Notice reading = new Notice(Notice.Kind.READING, null);
		assertEquals(reading, StorageRoot.withPlaces(TOP, listing(List.of(),
				reading), "", List.of()).notice());
	}

	private static List<Row> rest(Order order, List<Reading.Entry> entries) {
		List<Listing.Section> sections = FolderListing.sections(facts(order,
				Reading.started().listed(entries), "", Set.of(),
				List.of(LIBRARY, EXAMPLES)), WORDS);
		assertEquals(1, sections.size());
		assertNull(sections.get(0).heading());
		return sections.get(0).rows();
	}

	private static FolderListing.Facts facts(Order order, Reading reading,
			String readme, Set<String> unsaved, List<Row> mounts) {
		return facts(TOP, order, reading, readme, unsaved, mounts);
	}

	private static FolderListing.Facts facts(Level level, Order order,
			Reading reading, String readme, Set<String> unsaved,
			List<Row> mounts) {
		Set<String> names = new HashSet<>();
		for (Reading.Entry entry : reading.entries()) {
			names.add(entry.name());
		}
		return new FolderListing.Facts(level, order, reading, Map.of(), null,
				null, null, Readme.sections(readme, names), List.of(), null,
				(key, name) -> null, true, Set.of(""), Set.of(), unsaved, Set.of(),
				Set.of(), Set.of(), mounts);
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
