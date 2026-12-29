package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectPath;

// What is listed while a folder is chosen to create in: which rows go in,
// which are only there to be recognised, and where the folder can be used.
public class FolderChoiceTest {
	private static final Level TOP = Level.root("storage0");
	private static final Recent SKETCHES = new Recent("sketches", false,
			"Sketches", "Local storage", 3, true, false);
	private static final Recent GONE = new Recent("gone", false, "Gone",
			"Drive", 2, false, true);
	private static final Recent WAVE = new Recent("wave", true, "wave.frag",
			"Downloads", 1, false, false);

	@Test
	public void foldersGoInAndFilesAreDimmed() {
		List<Item> items = choose(listing(false, null,
				rows(TOP, "lib/", "main.frag", "noise.glsl", "tile.png",
						"README.md", "clip.mov")));

		assertEquals(List.of("lib"), names(items, Tap.ENTER));
		assertEquals(TOP.enter("lib"), items.get(0).row().enters());
		assertEquals(List.of("main.frag", "noise.glsl", "tile.png",
				"README.md", "clip.mov"), names(items, Tap.NOTHING));
		assertEquals(names(items, Tap.NOTHING), dimmed(items));
		// No menu on any of them.
		for (Item item : items) {
			assertEquals(Set.of(), item.row().actions());
		}
	}

	@Test
	public void aPlaceGoesInUnlessNothingCanBeMadeThere() {
		List<Row> top = new ArrayList<>(rows(TOP, "drafts/"));
		top.add(mount("Shaders", "library0"));
		top.add(mount("Examples", "examples", Row.Mark.READ_ONLY));
		// Its shaders still move: it leads nowhere yet.
		top.add(mount("Moving", null));
		top.addAll(Recent.rows(List.of(SKETCHES, GONE, WAVE), Map.of(),
				"single file", "Cannot be opened"));

		List<Item> items = choose(listing(false, null, top));

		// What was lost is dimmed and goes in, to be chosen again there.
		assertEquals(List.of("drafts", "Shaders", "Sketches", "Gone"),
				names(items, Tap.ENTER));
		assertEquals(List.of("Examples", "Moving", "Gone", "wave.frag"),
				dimmed(items));
		for (Item item : items) {
			assertEquals(item.tap() == Tap.ENTER, item.row().enters() != null);
		}
		// Its line and its mark say what they say in the drawer.
		assertEquals("Cannot be opened \u00b7 Drive",
				items.get(5).row().detail());
		assertEquals(Set.of(Row.Mark.UNSAVED), items.get(4).marks());
	}

	// Nothing is moved or made in Explore: it is not in the chooser.
	@Test
	public void exploreIsNotInTheChooser() {
		List<Row> top = new ArrayList<>(rows(TOP, "drafts/"));
		top.add(0, Explore.block(Explore.COMMUNITY, "Community", "Shared",
				null, Level.root("examples"), List.of()));

		assertEquals(List.of("drafts"), names(choose(listing(false, null,
				top)), Tap.ENTER));
		assertEquals(1, choose(listing(false, null, top)).size());
	}

	@Test
	public void aHeadingStandsOnlyOverWhatFollows() {
		Listing listing = new Listing("ShaderEditor", null, false, true,
				Listing.Bar.NEW, List.of(
						new Listing.Section("Explore", List.of(Explore.block(
								Explore.COMMUNITY, "Community", "Shared", null,
								Level.root("examples"), List.of()))),
						new Listing.Section("My folders", rows(TOP, "a/")),
						new Listing.Section("Empty", List.of())), null);

		List<Item> items = FolderChoice.items(listing, TOP,
				FolderChoiceTest::find, "Another folder", null, null);
		assertEquals(3, items.size());
		assertEquals("My folders", items.get(0).heading());
		assertEquals("a", items.get(1).row().name());
		assertEquals(Tap.ELSEWHERE, items.get(2).tap());
	}

	// Only the row of a place can be lost, not a folder inside of it, which
	// is listed because it was read.
	@Test
	public void aFolderInAPlaceIsNotThePlace() {
		assertEquals(List.of(), dimmed(choose(listing(false, null,
				rows(Level.root("gone"), "lib/")))));
	}

	@Test
	public void noFolderOfAReadOnlyOneGoesIn() {
		List<Item> items = choose(listing(true, null,
				rows(TOP, "lib/", "main.frag")));
		assertEquals(List.of(), names(items, Tap.ENTER));
		assertEquals(List.of("lib", "main.frag"), dimmed(items));
	}

	// The first words of a README are no folder, and lead to its page.
	@Test
	public void whatTheReadmeSaysIsLeftOut() {
		Listing listing = new Listing("Aurora", null, false, true,
				Listing.Bar.NEW, new Listing.Intro("Ports.", "README.md"),
				List.of(new Listing.Section(null,
						rows(TOP, "lib/", "README.md"))), null);

		List<Item> shown = Item.of(listing, TOP, null, null, Set.of());
		assertEquals(List.of(Tap.READ_README, Tap.ENTER, Tap.OPEN),
				shown.stream().map(Item::tap).toList());
		assertEquals("Ports.", shown.get(0).heading());
		List<Item> items = choose(listing);
		assertEquals(List.of(Tap.ENTER, Tap.NOTHING),
				items.stream().map(Item::tap).toList());
		assertEquals(List.of("README.md"), dimmed(items));
	}

	@Test
	public void anotherFolderOfTheDeviceIsTheLastRowOfTheTop() {
		Listing listing = new Listing("ShaderEditor", null, false, true,
				Listing.Bar.NEW, List.of(
						new Listing.Section(null, rows(TOP, "a.frag")),
						new Listing.Section("Other places", Recent.rows(
								List.of(SKETCHES), Map.of(), "", ""))), null);

		List<Item> top = FolderChoice.items(listing, TOP,
				FolderChoiceTest::find, "Another folder", null, null);
		assertEquals(4, top.size());
		assertEquals("Other places", top.get(1).heading());
		assertEquals("Another folder", top.get(3).row().name());
		assertEquals(Tap.ELSEWHERE, top.get(3).tap());
		assertEquals(3, choose(listing).size());
	}

	@Test
	public void aFolderIsUsedOnlyWhereFilesCanBeCreated() {
		assertEquals(FolderChoice.Use.OFFERED, FolderChoice.use(null, true, TOP, null));
		assertEquals(FolderChoice.Use.REFUSED, FolderChoice.use(null, false, TOP, null));
		for (Notice.Kind kind : Notice.Kind.values()) {
			boolean read = kind == Notice.Kind.EMPTY ||
					kind == Notice.Kind.NO_SHADERS;
			Notice notice = new Notice(kind, null);
			assertEquals(read
					? FolderChoice.Use.OFFERED
					: FolderChoice.Use.UNKNOWN,
					FolderChoice.use(notice, true, TOP, null));
			assertEquals(read
					? FolderChoice.Use.REFUSED
					: FolderChoice.Use.UNKNOWN,
					FolderChoice.use(notice, false, TOP, null));
		}
	}

	// Seen from the top while a file of the library moves, and while one
	// of the storage does.
	@Test
	public void aFileMovesOnlyWithinItsProject() {
		List<Row> top = new ArrayList<>(rows(TOP, "drafts/", "a.frag"));
		top.add(mount("Shaders", "library0"));
		top.addAll(Recent.rows(List.of(SKETCHES), Map.of(), "", ""));
		Listing listing = listing(false, null, top);

		List<Item> items = FolderChoice.items(listing, TOP,
				FolderChoiceTest::find, null,
				moving(Level.root("library0").enter("fx")), null);
		assertEquals(List.of("Shaders"), names(items, Tap.ENTER));
		assertEquals(List.of("drafts", "a.frag", "Sketches"), dimmed(items));
		assertEquals(List.of("drafts"), names(FolderChoice.items(listing, TOP,
				FolderChoiceTest::find, null, moving(TOP), null), Tap.ENTER));
	}

	@Test
	public void aFileMovesToAnotherFolderOfItsProject() {
		Level lib = TOP.enter("lib");
		assertEquals(FolderChoice.Use.OFFERED,
				FolderChoice.use(null, true, lib.enter("sub"), moving(lib)));
		assertEquals(FolderChoice.Use.OFFERED,
				FolderChoice.use(null, true, TOP, moving(lib)));
		assertEquals(FolderChoice.Use.REFUSED,
				FolderChoice.use(null, false, TOP, moving(lib)));
		assertEquals(FolderChoice.Use.NOT_HERE,
				FolderChoice.use(null, true, TOP.enter("lib"), moving(lib)));
		assertEquals(FolderChoice.Use.NOT_HERE, FolderChoice.use(null, true,
				Level.root("library0"), moving(lib)));
		assertEquals(FolderChoice.Use.NOT_HERE,
				FolderChoice.use(null, true, Level.TOP, moving(lib)));
	}

	// Sheet-01: what comes is shown plain, and the shader stays.
	@Test
	public void aLibraryChosenShowsWhatComes() {
		List<Item> items = FolderChoice.items(listing(false, null,
				rows(TOP, "lib/", "main.frag", "a.glsl")), TOP,
				FolderChoiceTest::find, null, null, "Stays here");
		assertEquals(List.of(), dimmed(items));
		assertEquals("Stays here", items.stream()
				.filter(item -> item.row().name().equals("main.frag"))
				.findFirst().get().row().detail());
	}

	@Test
	public void aNoticeOffersOnlyToReadOrChooseAgain() {
		assertNull(FolderChoice.notice(null, null, List.of()));
		assertEquals(List.of(Notice.Action.CHOOSE_AGAIN), FolderChoice.notice(
				new Notice(Notice.Kind.LOST_FOLDER, "gone"), null, List.of()).actions());
		assertEquals(List.of(), FolderChoice.notice(
				new Notice(Notice.Kind.NO_SHADERS, null), null, List.of()).actions());
		assertEquals(new Notice(Notice.Kind.READING, null), FolderChoice.notice(
				new Notice(Notice.Kind.READING, null), null, List.of()));
		// A moving file has no other folder to choose.
		assertEquals(List.of(), FolderChoice.notice(new Notice(
				Notice.Kind.LOST_FOLDER, "gone"), moving(TOP), List.of()).actions());
	}

	// NAVIGATION 6.7 says the library has no shader to one who browses it;
	// a chooser that lists its folders has nothing to say under them.
	@Test
	public void noSentenceOfNoShadersInAChooser() {
		Notice none = new Notice(Notice.Kind.NO_SHADERS, null);
		assertNull(FolderChoice.notice(none, null, choose(listing(false,
				null, rows(TOP, "lib/")))));
		assertEquals(Notice.Kind.EMPTY, FolderChoice.notice(none, null,
				List.of()).kind());
		assertEquals(Notice.Kind.EMPTY, FolderChoice.notice(none, null,
				FolderChoice.items(listing(false, null, List.of()), TOP,
						FolderChoiceTest::find, "Another folder", null,
						null)).kind());
	}

	private static List<Item> choose(Listing listing) {
		return FolderChoice.items(listing, TOP, FolderChoiceTest::find, null,
				null, null);
	}

	private static Recent find(String key) {
		for (Recent place : List.of(SKETCHES, GONE, WAVE)) {
			if (place.key().equals(key)) {
				return place;
			}
		}
		return null;
	}

	// Folders end with a slash.
	private static List<Row> rows(Level level, String... names) {
		List<Reading.Entry> entries = new ArrayList<>();
		for (String name : names) {
			boolean folder = name.endsWith("/");
			entries.add(new Reading.Entry(folder
					? name.substring(0, name.length() - 1)
					: name, folder, 1,
					name.endsWith(".mov") ? Face.LARGEST + 1 : 1));
		}
		List<Row> rows = new ArrayList<>();
		for (Row row : Reading.started().listed(entries).rows(level, "More",
				"%1$d of %2$d",
				null, Set.of())) {
			rows.add(new Row(row.key(), row.kind(), row.picture(), row.name(),
					null, 1, row.enters(), row.marks(),
					EnumSet.of(Row.Action.RENAME)));
		}
		return rows;
	}

	private static Row mount(String name, String session, Row.Mark... marks) {
		return new Row(name, Row.Kind.FOLDER,
				Face.of(Row.Kind.FOLDER, name, null), name, null, 0,
				session != null ? Level.root(session) : null, Set.of(marks),
				Set.of(Row.Action.RENAME));
	}

	private static Listing listing(boolean readOnly, Notice notice,
			List<Row> rows) {
		return new Listing("ShaderEditor", null, readOnly, true,
				Listing.Bar.NEW, List.of(new Listing.Section(null, rows)),
				notice);
	}

	private static List<String> names(List<Item> items, Tap tap) {
		return items.stream().filter(item -> item.tap() == tap)
				.map(item -> item.row().name()).toList();
	}

	private static List<String> dimmed(List<Item> items) {
		return items.stream().filter(item -> item.row().picture().dim())
				.map(item -> item.row().name()).toList();
	}

	// A file in level.
	private static FolderChoice.Moving moving(Level level) {
		return new FolderChoice.Moving(level.key(), List.of(ProjectPath.of(
				(level.path() != null ? level.path() + "/" : "") +
						"moved.frag")));
	}
}
