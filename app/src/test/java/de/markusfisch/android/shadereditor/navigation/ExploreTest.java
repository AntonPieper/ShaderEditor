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
	private static final String EXAMPLE = "Example";

	@Test
	public void theBlockIsOneRowThatShowsThreePictures() {
		Row block = Explore.block("Explore", ROOT, List.of(1, 2, 3));
		assertTrue(Explore.isLine(block));
		assertEquals(ROOT, block.enters());
		assertEquals(3, block.picture().inside().shown().size());
		List<Item> items = Item.of(listing(List.of(block)), Level.TOP, null,
				null, java.util.Set.of());
		assertEquals(1, items.size());
		assertEquals(Tap.ENTER, items.get(0).tap());
		// The six subjects are the constant, in their order.
		assertEquals(List.of("Wallpapers", "Touch & tilt", "First steps",
				"Patterns", "3D", "Simulations"), Explore.SUBJECTS);
	}

	@Test
	public void theLineUnderThePathSaysWhatTheLevelIs() {
		assertEquals("Any", Explore.under("", "Any", EXAMPLE));
		assertNull(Explore.under("", null, EXAMPLE));
		assertNull(Explore.under("Wallpapers", "Any", EXAMPLE));
		assertEquals(EXAMPLE, Explore.under("Wallpapers/Rain", null, EXAMPLE));
		assertEquals(EXAMPLE, Explore.under("Patterns/Julia/passes", null,
				EXAMPLE));
		assertNull(Explore.under("textures/a", null, EXAMPLE));
	}

	@Test
	public void theRootListsFoldersThenAllThenWhatTheyShare() {
		List<Listing.Section> sections = Explore.level(root(), true,
				List.of(entry("Wallpapers/Horizon/main.frag"),
						entry("Patterns/Julia/main.frag"),
						entry("lib/color.frag")), Map.of(), "Folders", "All",
				EXAMPLE);
		assertEquals(List.of("Folders", "All", "Shared files"),
				sections.stream().map(Listing.Section::heading).toList());
		assertEquals(Explore.SUBJECTS, names(sections.get(0)));
		// Each example once, called by its folder; lib is none.
		assertEquals(List.of("Horizon", "Julia"), names(sections.get(1)));
		for (Row row : sections.get(1).rows()) {
			assertEquals(Row.Kind.SHADER, row.kind());
			assertEquals(EXAMPLE, row.picture().under());
		}
		assertEquals(List.of("lib", "textures"), names(sections.get(2)));
	}

	@Test
	public void allWaitsInItsPlaceUntilTheExamplesAreRead() {
		List<Listing.Section> sections = Explore.level(root(), true, null,
				Map.of(), "Folders", "All", EXAMPLE);
		assertEquals("All", sections.get(1).heading());
		assertEquals(Latest.FIRST, sections.get(1).rows().size());
		assertTrue(sections.get(1).rows().stream()
				.allMatch(row -> row.key().isEmpty()));
	}

	// A subject keeps its README's order and its examples run at a tap.
	@Test
	public void anExampleInASubjectIsOneShaderThatRuns() {
		Row shapes = folder("First steps/Shapes");
		Row loop = folder("First steps/Loop");
		byte[] png = {1};
		List<Listing.Section> sections = Explore.level(List.of(
				new Listing.Section(null, List.of(shapes, loop))), false,
				null, Map.of("First steps/Loop/main.frag", png), "Folders",
				"All", EXAMPLE);
		assertEquals(1, sections.size());
		List<Row> rows = sections.get(0).rows();
		assertEquals(List.of("Shapes", "Loop"), names(sections.get(0)));
		assertEquals("First steps/Shapes/main.frag", rows.get(0).key());
		assertEquals(Row.Kind.SHADER, rows.get(0).kind());
		assertEquals(EXAMPLE, rows.get(0).picture().under());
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
				new Listing.Section(null, List.of(deeper, lib))), false, null,
				Map.of(), "Folders", "All", EXAMPLE);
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

	private static List<Row> subjects() {
		return Explore.SUBJECTS.stream().map(name -> folder(name))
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
}
