package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

// How Explore stands on the first level and lists its examples: which
// level a tap leads to, the order, what All holds, lib at the end.
public class ExploreTest {
	private static final Level ROOT = Level.root("examples");

	@Test
	public void eachPlaceIsOneRowThatLeadsIntoItsLevel() {
		Row block = Explore.block(Explore.EXAMPLES, "Examples", "Official",
				"All 3", ROOT, List.of(Explore.picture(1),
						Explore.picture(2)));
		assertTrue(Explore.isLine(block));
		assertEquals(ROOT.enter("Examples"), block.enters());
		assertEquals("All 3", block.picture().under());
		List<Item> items = Item.of(listing(List.of(block)), Level.TOP, null,
				null, java.util.Set.of());
		assertEquals(Tap.ENTER, items.get(0).tap());
		// Rows of places stay where they stand among tiles.
		Item tile = Item.of(listing(List.of(Others.row("a/One", "One",
				"by a", false, false))), Level.TOP, null, null,
				java.util.Set.of()).get(0);
		assertEquals(List.of(items.get(0), tile, items.get(0)),
				Tiles.arrange(List.of(items.get(0), tile, items.get(0))));
		assertEquals(List.of("Wallpapers", "Touch & tilt", "First steps",
				"Patterns", "3D", "Simulations"), Explore.SUBJECTS);
	}

	// A level says by its path which place it is in; the files of the
	// examples, and levels an older version kept, lie in theirs.
	@Test
	public void aLevelOfTheExamplesLiesInTheirPlace() {
		Level examples = ROOT.enter("Examples");
		assertEquals(examples.enter("Wallpapers"),
				Explore.shown(ROOT.enter("Wallpapers"), "examples"));
		assertEquals(examples.enter("Patterns").enter("Julia"), Explore.shown(
				ROOT.enter("Patterns").enter("Julia"), "examples"));
		assertEquals(ROOT, Explore.shown(ROOT, "examples"));
		Level community = ROOT.enter("Community").enter("3D");
		assertEquals(community, Explore.shown(community, "examples"));
		Level own = Level.root("library").enter("Wallpapers");
		assertEquals(own, Explore.shown(own, "examples"));
		assertEquals(Level.of(community.name()), community);
		assertEquals("Community", Explore.place(community.path()));
		assertEquals("3D", Explore.below(community.path()));
		assertEquals("", Explore.below(examples.path()));
		assertNull(Explore.place(ROOT.path()));
		assertNull(Explore.place("Examples of mine"));
	}

	@Test
	public void theRootListsFoldersThenAllThenWhatTheyShare() {
		List<Listing.Section> sections = Explore.level(root(), List.of(), true,
				List.of(entry("Wallpapers/Horizon/main.frag"),
						entry("Patterns/Julia/main.frag"),
						entry("lib/color.frag")), Map.of(), "Folders", "All");
		assertEquals(List.of("Folders", "All", "Shared files"),
				sections.stream().map(Listing.Section::heading).toList());
		assertEquals(Explore.SUBJECTS, names(sections.get(0)));
		// Each example once, called by its folder; lib is none.
		assertEquals(List.of("Horizon", "Julia"), names(sections.get(1)));
		for (Row row : sections.get(1).rows()) {
			assertEquals(Row.Kind.SHADER, row.kind());
			assertNull(row.picture().under());
		}
		assertEquals(List.of("lib", "textures"), names(sections.get(2)));
	}

	@Test
	public void allWaitsInItsPlaceUntilTheExamplesAreRead() {
		List<Listing.Section> sections = Explore.level(root(), List.of(), true, null,
				Map.of(), "Folders", "All");
		assertEquals("All", sections.get(1).heading());
		assertEquals(Latest.FIRST, sections.get(1).rows().size());
		assertTrue(sections.get(1).rows().stream()
				.allMatch(row -> row.key().isEmpty()));
	}

	// The examples of a subject run at a tap; what lies beside them is
	// under them.
	@Test
	public void anExampleInASubjectIsOneShaderThatRuns() {
		Row shapes = folder("First steps/Shapes");
		Row loop = folder("First steps/Loop");
		byte[] png = {1};
		List<Listing.Section> sections = Explore.level(List.of(
				new Listing.Section(null, List.of(shapes, folder("lib"), loop))), List.of(), false,
				null, Map.of("First steps/Loop/main.frag", png), "Folders",
				"All");
		assertEquals(2, sections.size());
		assertEquals(List.of("lib"), names(sections.get(1)));
		List<Row> rows = sections.get(0).rows();
		assertEquals(List.of("Shapes", "Loop"), names(sections.get(0)));
		assertEquals("First steps/Shapes/main.frag", rows.get(0).key());
		assertEquals(Row.Kind.SHADER, rows.get(0).kind());
		assertNull(rows.get(0).picture().under());
		assertEquals(png, rows.get(1).picture().png());
		assertEquals(Tap.OPEN_AND_RUN, Item.of(new Listing("Explore", null,
				true, true, Listing.Bar.NEW_SHADER, sections, null),
				ROOT.enter("First steps"), null, null, java.util.Set.of())
				.get(0).tap());
	}

	// Only a folder two levels down, in a subject, is an example.
	@Test
	public void otherFoldersAreLeftAlone() {
		Row deeper = folder("Patterns/Julia/passes");
		Row lib = folder("lib");
		List<Listing.Section> sections = Explore.level(List.of(
				new Listing.Section(null, List.of(deeper, lib))), List.of(), false, null,
				Map.of(), "Folders", "All");
		assertEquals(List.of(deeper, lib), sections.get(0).rows());
	}

	// Somebody without a shader of their own starts in Explore; anybody
	// else where they were.
	@Test
	public void aStartOpensExploreOnlyForSomebodyWithoutAShader() {
		Level library = Level.root("library");
		assertEquals(ROOT, Explore.start(true, "examples", library));
		assertEquals(library, Explore.start(false, "examples", library));
		// Until the examples are known there is nowhere else to stand.
		assertEquals(library, Explore.start(true, null, library));
	}

	private static List<Listing.Section> root() {
		return List.of(new Listing.Section(null, subjects()),
				new Listing.Section("Shared files", List.of(
						folder("lib"), folder("textures"))));
	}

	// In the order of the drawer, which is not theirs.
	private static List<Row> subjects() {
		return Explore.SUBJECTS.stream().sorted().map(name -> folder(name))
				.toList();
	}

	private static Row folder(String key) {
		return new Row(key, Row.Kind.FOLDER, Face.of(Row.Kind.FOLDER, key,
				null), key.substring(key.lastIndexOf('/') + 1), null, 0,
				ROOT.enter(key), EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	private static Contents.Entry entry(String path) {
		return new Contents.Entry(path, false, 0);
	}

	private static List<String> names(Listing.Section section) {
		return section.rows().stream().map(Row::name).toList();
	}

	private static Listing listing(List<Row> rows) {
		return new Listing("ShaderEditor", null, false, true, Listing.Bar.NEW,
				List.of(Listing.Section.listed(null, rows)), null);
	}
	// Kept before the places: a shader of somebody else, tapped in
	// Explore / Wallpapers. It lies in Community / Wallpapers now, also
	// while the list that would say so is not read yet.
	@Test
	public void anOldSubjectDoesNotListAShaderOfSomebodyElse() {
		Level old = Level.folder("examples", "Wallpapers");
		assertEquals(Level.folder("examples", "Community/Wallpapers"),
				Explore.listsOthers(old, "examples"));
		// Explore itself holds none.
		assertNull(Explore.listsOthers(Level.root("examples"), "examples"));
		Level community = Level.folder("examples", "Community/Wallpapers");
		assertEquals(community,
				Explore.listsOthers(community, "examples"));
		Level own = Level.folder("library", "Water");
		assertEquals(own, Explore.listsOthers(own, "examples"));
	}

	@Test
	public void theHeadingOfAPlaceLeadsNowhere() {
		Row heading = Explore.heading(Explore.COMMUNITY, "Community",
				"Shared by people");
		assertTrue(Explore.isLine(heading));
		assertNull(heading.enters());
		assertEquals(Row.Kind.OTHER, heading.kind());
	}

	@Test
	public void aLineSaysOnlyWhatItHas() {
		Row row = Explore.block(Explore.KEPT, "On this phone", null, "3",
				ROOT, List.of());
		assertEquals(List.of("folder", "On this phone", "3"),
				Explore.spoken("folder", row));
		assertEquals(List.of("Community", "Shared"), Explore.spoken(null,
				Explore.heading(Explore.COMMUNITY, "Community", "Shared")));
	}

	@Test
	public void whatIsOnThePhoneIsALineOfCommunity() {
		Level community = Level.folder("examples", Explore.COMMUNITY);
		Row row = Explore.block(Explore.KEPT, "On this phone", null, "3",
				community, List.of());
		assertTrue(Explore.isLine(row));
		assertEquals(Row.Picture.Icon.KEPT, row.picture().icon());
		assertEquals("Community/Kept", row.enters().path());
	}

}
