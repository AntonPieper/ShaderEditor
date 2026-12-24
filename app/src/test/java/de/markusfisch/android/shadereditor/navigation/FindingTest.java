package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What a search finds in the files and folders collected from the places.
public class FindingTest {
	private static final String KEY = "\u0000abcd1234/";

	@Test
	public void aFoundLibraryHasThePackageAndKeepsItsPath() {
		Finding finding = mine("lib/", "lib/glow/", "lib/glow/glow.glsl",
				"lib/glowing/", "lib/glowing/glow.glsl");
		Map<String, Row> found = new HashMap<>();
		for (Listing.Section section : finding.find("glow", 10, Set.of()).sections()) {
			for (Row row : section.rows()) {
				if (row.kind() == Row.Kind.FOLDER) {
					found.put(row.name(), row);
				}
			}
		}
		assertEquals(Row.Picture.Icon.LIBRARY,
				found.get("glow").picture().icon());
		assertEquals("in lib", found.get("glow").detail());
		assertEquals(Row.Picture.Icon.FOLDER,
				found.get("glowing").picture().icon());
	}

	@Test
	public void aNameOrAPathIsFoundWhateverItsCase() {
		Finding finding = mine("lib/", "lib/Noise.glsl", "main.frag");

		assertEquals(List.of("Noise.glsl"), names(finding, "noise"));
		assertEquals(List.of("Noise.glsl"), names(finding, "LIB/no"));
		assertEquals(List.of(), names(finding, "lib/main"));
	}

	// What Go to file found: an image, a Markdown file, a folder.
	@Test
	public void filesThatAreNoShaderAndFoldersAreFoundToo() {
		Finding finding = mine("textures/", "textures/stone.png",
				"docs/README.md", "docs/");

		assertEquals(List.of("stone.png"), names(finding, "stone"));
		assertEquals(List.of("README.md"), names(finding, "readme"));
		assertEquals(List.of("textures", "stone.png"),
				names(finding, "textures"));
		assertEquals("in textures", rows(finding, "stone").get(0).detail());
	}

	@Test
	public void wordsAreLookedForEachByItselfInAnyOrder() {
		Finding finding = explore("Wallpapers/Tram window/main.frag");
		finding.say(root(true, false), Map.of("Wallpapers/Tram window",
				"Rain on the glass, the city passes by"));

		assertEquals(List.of("Tram window"), names(finding, "rain glass"));
		assertEquals(List.of("Tram window"), names(finding, "GLASS rain"));
		assertEquals(List.of("Tram window"), names(finding, "tram  city"));
		assertEquals(List.of(), names(finding, "rain boat"));
	}

	@Test
	public void lettersWithAccentsAndCyrillicIgnoreCase() {
		Finding finding = mine("Café.frag", "Дождь.frag", "Ärger/x.frag");

		assertEquals(List.of("Café.frag"), names(finding, "CAFÉ"));
		assertEquals(List.of("Дождь.frag"), names(finding, "дождь"));
		assertEquals(List.of("x.frag"), names(finding, "ärg"));
		assertEquals(List.of(0, 1), flat(Finding.marks("Жук", "ж")));
	}

	@Test
	public void oneLetterFindsWhatHoldsIt() {
		Finding finding = mine("a.glsl", "bb.glsl", "cab.glsl");

		assertEquals(List.of("a.glsl", "cab.glsl"), names(finding, "a"));
	}

	@Test
	public void onlySpacesAreNoWords() {
		assertTrue(Finding.words("   ").isEmpty());
		assertEquals(List.of("rain", "glass"), Finding.words(" rain \t glass "));
	}

	@Test
	public void aWordInNameAndSentenceIsOneRowAndRanksByItsName() {
		Finding finding = explore("Wallpapers/Rain/main.frag",
				"Wallpapers/Window/main.frag");
		finding.say(root(true, false), Map.of("Wallpapers/Rain",
				"Rain falls", "Wallpapers/Window", "Look at the rain"));

		assertEquals(List.of("Rain", "Window"), names(finding, "rain"));
		assertEquals(2, finding.find("rain", 10, Set.of()).count());
	}

	// A name that begins with the word, one that holds it, a folder, a
	// sentence.
	@Test
	public void theOrderIsNameBeginningThenNameThenFolderThenSentence() {
		Finding finding = new Finding(words());
		finding.add(root(false, false), items("tide.frag", "Low tide.frag",
				"tide/a.frag", "z.frag"));
		finding.add(root(true, false), items("Wallpapers/Low/main.frag"));
		finding.say(root(true, false), Map.of("Wallpapers/Low",
				"Waits for the tide"));

		assertEquals(List.of("tide.frag", "Low tide.frag", "a.frag"),
				names(finding, "tide", "My shaders"));
		assertEquals(List.of("Low"), names(finding, "tide", "Examples"));
		Finding sorted = new Finding(words());
		sorted.add(root(false, false), items("a/x.frag", "b/tide.frag",
				"tide/c.frag"));
		assertEquals(List.of("tide.frag", "c.frag"), names(sorted, "tide"));
	}

	@Test
	public void twoHeadingsMineFirstWithTheWhyUnderEachName() {
		Finding finding = new Finding(words());
		finding.add(root(true, false), items("Wallpapers/Pond/main.frag"));
		finding.add(root(false, false), items("Water/Ripples.frag"));
		finding.say(root(true, false), Map.of("Wallpapers/Pond",
				"Touch the water; rings cross"));

		List<Listing.Section> sections = finding.find("water", 10, Set.of())
				.sections();
		assertEquals("My shaders", sections.get(0).heading());
		Row mine = sections.get(0).rows().get(0);
		assertEquals("Ripples.frag", mine.name());
		assertEquals("in Water", mine.detail());
		assertEquals("Examples", sections.get(1).heading());
		Row explore = sections.get(1).rows().get(0);
		assertEquals("Pond", explore.name());
		assertEquals("Touch the water; rings cross", explore.detail());
		assertEquals(KEY + "Water/Ripples.frag", mine.key());
	}

	// A project is one shader, called as its folder is.
	@Test
	public void aFolderWithAMainIsOneShader() {
		Finding finding = mine("Ink/", "Ink/main.frag", "Ink/seed.frag");

		assertEquals(List.of("Ink", "seed.frag"), names(finding, "ink"));
		assertEquals(KEY + "Ink/main.frag",
				rows(finding, "ink").get(0).key());
		assertEquals(List.of("Ink"), names(finding, "main"));
	}

	// An example is one shader whatever of it matches: its name, its
	// sentence, its folder, one of its files; with its picture and its
	// sentence.
	@Test
	public void anExampleIsOneShaderWhateverOfItMatches() {
		Finding finding = explore("Wallpapers/Rain/main.frag",
				"Wallpapers/Rain/glass.frag", "Wallpapers/Rain/lib/drop.glsl",
				"Wallpapers/Pond/main.frag", "Wallpapers/Pond/rain.glsl");
		finding.say(root(true, false), Map.of("Wallpapers/Rain",
				"Wipe the misted glass", "Wallpapers/Pond", "Still water"));

		assertEquals(List.of("Rain"), names(finding, "rain glass"));
		assertEquals(List.of("Rain"), names(finding, "glass"));
		assertEquals(List.of("Rain"), names(finding, "misted"));
		assertEquals(List.of("Rain"), names(finding, "drop"));
		assertEquals(List.of("Rain", "Pond"), names(finding, "rain"));
		assertEquals(List.of("Pond", "Rain"), names(finding, "wallpapers"));
		Row rain = rows(finding, "glass").get(0);
		assertEquals("\u0000explore/Wallpapers/Rain/main.frag", rain.key());
		assertEquals("Wipe the misted glass", rain.detail());
		assertEquals(0, rain.placeAt());
		// An exact path still goes to the file.
		assertEquals("\u0000explore/Wallpapers/Rain/glass.frag", finding.find(
				"Wallpapers/Rain/glass.frag", 10, Set.of()).exact().key());
	}

	// My own shaders stay as they are: there a file is what is looked for.
	@Test
	public void myOwnFilesAreFoundEachByItself() {
		Finding finding = mine("Rain/main.frag", "Rain/glass.frag");

		assertEquals(List.of("glass.frag"), names(finding, "glass"));
	}

	// The folder a file is in is said from where the path goes on, so that
	// the beginning can give way; marks stay out of "in ".
	@Test
	public void thePlaceIsSaidWhereItStartsAndMarksStayOutOfTheWordIn() {
		Finding finding = mine("Lakes/Water/Ripples.frag");

		Row row = rows(finding, "water").get(0);
		assertEquals("in Lakes/Water", row.detail());
		assertEquals(3, row.placeAt());
		assertEquals(List.of(), flat(Finding.marks("in Water", "in", 3)));
		assertEquals(List.of(3, 8), flat(Finding.marks("in Water", "in water",
				3)));
	}

	@Test
	public void theWordsFoundAreMarkedAndOverlappingOnesAreOne() {
		assertEquals(List.of(0, 4, 12, 16), flat(Finding.marks(
				"Rain on the rain", "ra rain")));
		assertEquals(List.of(0, 2, 3, 5), flat(Finding.marks("ab cd", "ab cd")));
		assertEquals(List.of(0, 5), flat(Finding.marks("abcde", "abc cde")));
		assertEquals(List.of(), flat(Finding.marks("abc", "x")));
	}

	// What the place shown holds, where it lies elsewhere, comes first.
	@Test
	public void thePlaceShownComesBeforeTheRest() {
		Finding finding = new Finding(words());
		finding.add(root(false, false), items("noise.glsl"));
		Finding.Root here = new Finding.Root("ffff0000", "\u0000ffff0000/",
				Set.of(), Set.of(), Set.of(), null, item -> null, false, true, false);
		finding.add(here, items("deep/er/b_noise.glsl"));

		assertEquals(List.of("b_noise.glsl", "noise.glsl"),
				names(finding, "noise"));
	}

	// Nothing that stands moves while more comes in, for the same words.
	@Test
	public void whatStandsStaysWhileMoreIsRead() {
		Finding finding = new Finding(words());
		finding.add(root(false, false), items("x/b_noise.glsl"));
		assertEquals(List.of("b_noise.glsl"), names(finding.find("noise", 10, Set.of())));

		finding.add(root(false, false), items("noise.glsl", "a_noise.glsl"));
		assertEquals(List.of("b_noise.glsl", "noise.glsl", "a_noise.glsl"),
				names(finding.find("noise", 10, Set.of())));
		assertEquals(List.of("b_noise.glsl", "noise.glsl", "a_noise.glsl"),
				names(finding.find("noise", 10, Set.of())));
		// Other words rank anew.
		assertEquals(List.of("noise.glsl", "a_noise.glsl", "b_noise.glsl"),
				names(finding.find("noise.", 10, Set.of())));
	}

	// What Enter goes to: only what is there by exactly that path.
	@Test
	public void onlyAWholePathIsExact() {
		Finding finding = mine("lib/", "lib/noise.glsl",
				"old/lib/noise.glsl", "Ink/", "Ink/main.frag");

		assertEquals(KEY + "lib/noise.glsl",
				finding.find("lib/noise.glsl", 10, Set.of()).exact().key());
		assertEquals(Level.folder("abcd1234", "lib"),
				finding.find("lib/", 10, Set.of()).exact().enters());
		assertEquals(Level.folder("abcd1234", "Ink"),
				finding.find("Ink", 10, Set.of()).exact().enters());
		assertNull(finding.find("noise.glsl", 10, Set.of()).exact());
		assertNull(finding.find("lib/Noise.glsl", 10, Set.of()).exact());
	}

	@Test
	public void fiveThousandFilesAreFoundByTheirNames() {
		String[] paths = new String[5000];
		for (int i = 0; i < paths.length; ++i) {
			paths[i] = "d" + i % 50 + "/file" + i + ".frag";
		}
		Finding finding = mine(paths);

		Finding.Result result = finding.find("file12", 30, Set.of());
		assertEquals(111, result.count());
		assertEquals(31, result.sections().get(0).rows().size());
		assertEquals(Row.Kind.MORE, result.sections().get(0).rows().get(30)
				.kind());
	}

	// Beside the examples, under the same heading and by the same ranks:
	// by name, by who made it, by what they say of it.
	@Test
	public void shadersOfOtherPeopleAreFoundAmongTheExamples() {
		Finding finding = new Finding(words());
		Finding.Root explore = root(true, false);
		finding.add(explore, items("Wallpapers/Rain/main.frag"));
		finding.add(explore, Others.row("mira/Wet/Rainy day", "Rainy day",
				"by mira", true, true), "mira", "Umbrellas cross the street");
		finding.add(explore, Others.row("tomoko/Koi", "Koi", "by tomoko",
				true, false), "tomoko", "A pond in the rain");

		assertEquals(List.of("Rain"), names(finding, "rain", "Examples"));
		assertEquals(List.of("Rainy day", "Koi"),
				names(finding, "rain", "Community"));
		assertEquals(List.of("Rainy day"), names(finding, "MIRA"));
		assertEquals(List.of("Koi"), names(finding, "pond tomoko"));
		List<Row> rows = finding.find("rain", 10, Set.of()).sections().get(1).rows();
		// As an example does, each says its sentence, whatever found it.
		assertEquals("Umbrellas cross the street", rows.get(0).detail());
		assertEquals("Umbrellas cross the street",
				rows.get(0).picture().under());
		assertTrue(rows.get(0).picture().dim());
		assertEquals("A pond in the rain", rows.get(1).detail());
		// The row it is in Explore: a tap and its picture find it by its key.
		assertEquals("mira/Wet/Rainy day", Others.id(rows.get(0).key()));
		// One that says nothing of itself says who made it.
		finding.add(explore, Others.row("ben/Fog", "Fog", "by ben", true,
				false), "ben", "");
		assertEquals("by ben", finding.find("fog", 10, Set.of()).sections().get(0)
				.rows().get(0).detail());
	}

	// A search looks through a place from its row, whose key therefore
	// begins that of every file found there. Only the row itself is drawn
	// as a place's row, which shows what no file has.
	@Test
	public void whatIsFoundInAPlaceIsNotTheRowOfThePlace() {
		Row place = Explore.heading(Explore.EXAMPLES, "Examples", "line");
		Finding finding = new Finding(words());
		finding.add(new Finding.Root("abcd1234", place.key() + "/", Set.of(),
				Set.of(), Set.of(), null, item -> null, true, false, false),
				items("Wallpapers/Rain/main.frag"));

		assertTrue(Explore.isLine(place));
		assertNotNull(place.picture().inside());
		List<Row> found = rows(finding, "rain");
		assertEquals(1, found.size());
		assertFalse(found.get(0).key(), Explore.isLine(found.get(0)));
	}

	// After a turn the drawer's folder, the examples', is searched before it
	// is known to be theirs, and then as theirs: the same files twice.
	@Test
	public void theExamplesSearchedAsThePlaceShownTooAreFoundOnce() {
		Finding finding = new Finding(words());
		finding.add(new Finding.Root("examples", "\u0000examples/", Set.of(),
				Set.of(), Set.of(), null, item -> null, false, true, false),
				items("Touch & tilt/Back camera/main.frag"));
		finding.add(root(true, true),
				items("Touch & tilt/Back camera/main.frag"));

		Finding.Result result = finding.find("Back camera", 10, Set.of());
		assertEquals(1, result.count());
		assertEquals("Examples", result.sections().get(0).heading());
		assertEquals(1, result.sections().size());
	}

	// As in its folder: an example found is a tile among tiles.
	@Test
	public void anExampleFoundIsATile() {
		Row example = rows(explore("Wallpapers/Night city/main.frag"),
				"night").get(0);

		assertTrue(Tiles.is(example));
		assertTrue(Tiles.is(rows(mine("Ink/", "Ink/main.frag"), "ink")
				.get(0)));
	}

	// A main.frag larger than the editor opens is not offered to run.
	@Test
	public void aMainTooLargeToOpenKeepsItsRowAndItsWords() {
		Finding finding = new Finding(words());
		finding.add(root(false, false), List.of(new OpenProject.Item(
				ProjectPath.parse("Ink/main.frag").value(), false,
				Face.LARGEST + 1, 0)));

		Row found = rows(finding, "ink").get(0);
		assertEquals(Row.Kind.OTHER, found.kind());
		assertEquals(Tap.SAY_WHY, Tap.of(found.kind(), false));
	}

	// The first copy by its rows, the others as a line that opens.
	@Test
	public void theCopiesOfALibraryAreOneLineUnderTheNearest() {
		Finding finding = mine("noise.frag", "Rain/noise.glsl");
		for (String shader : List.of("Cloth", "Fog", "Dunes")) {
			finding.add(root(false, false), copy(shader));
		}

		assertEquals(List.of("noise.frag", "noise.glsl", "noise", "noise.glsl",
				"LICENSE", "Also in 2"), names(finding, "noise"));
		Finding.Result found = finding.find("noise", 20, Set.of());
		assertEquals(11, found.count());
		Row line = found.sections().get(0).rows().get(5);
		assertEquals(Row.Kind.MORE, line.kind());
		assertEquals("in Cloth/lib",
				found.sections().get(0).rows().get(2).detail());

		found = finding.find("noise", 20, Set.of(line.key()));
		assertEquals(List.of("noise.frag", "noise.glsl", "noise", "noise.glsl",
				"LICENSE", "Also in 2", "noise", "noise", "noise.glsl",
				"noise.glsl", "LICENSE", "LICENSE"), names(found));
		assertEquals(Row.Picture.Icon.OPENED,
				found.sections().get(0).rows().get(5).picture().icon());
	}

	// The lib/ of no project, or a file in lib/ itself, is no copy.
	@Test
	public void whatIsNoCopyKeepsItsRow() {
		Finding finding = mine("lib/noise/noise.glsl", "Old/lib/noise/noise.glsl",
				"Fog/main.frag", "Fog/lib/noise.glsl", "glow/noise.glsl");
		finding.add(root(false, false), copy("Cloth"));

		assertEquals(5, rows(finding, "noise.glsl").size());
		// Opened as a project, its own lib/ holds copies.
		Finding.Root opened = new Finding.Root("ffff0000", "\u0000ffff0000/",
				Set.of(), Set.of(), Set.of(), null, item -> null, false, true,
				true);
		finding.add(opened, items("main.frag", "lib/Noise/noise.glsl"));
		List<Row> rows = rows(finding, "/noise.glsl");
		assertEquals("in lib/Noise", rows.get(0).detail());
		assertEquals("Also in 1", rows.get(1).name());
		assertEquals("\u0000ffff0000/lib/Noise/noise.glsl",
				rows.get(0).key());
	}

	@Test
	public void theCopyThatStandsStaysWhileMoreAreRead() {
		Finding finding = mine();
		finding.add(root(false, false), copy("Fog"));
		assertEquals("in Fog/lib/noise",
				rows(finding, "noise.glsl").get(0).detail());

		finding.add(root(false, false), copy("Cloth"));
		List<Row> rows = rows(finding, "noise.glsl");
		assertEquals("in Fog/lib/noise", rows.get(0).detail());
		assertEquals("Also in 1", rows.get(1).name());
		assertEquals(2, rows.size());
	}

	private static List<OpenProject.Item> copy(String shader) {
		return items(shader + "/", shader + "/main.frag", shader + "/lib/",
				shader + "/lib/noise/", shader + "/lib/noise/LICENSE",
				shader + "/lib/noise/noise.glsl");
	}

	private static Finding.Root root(boolean explore, boolean near) {
		return new Finding.Root(explore ? "examples" : "abcd1234",
				explore ? "\u0000explore/" : KEY,
				Set.of(), Set.of(), Set.of(), null, item -> null, explore,
				near, false);
	}

	private static Finding.Words words() {
		return new Finding.Words("My shaders", "Examples", "Community", "Show more",
				"%1$d of %2$d", "in %s",
				shaders -> "Also in " + shaders);
	}

	private static List<OpenProject.Item> items(String... paths) {
		List<OpenProject.Item> items = new ArrayList<>();
		for (String path : paths) {
			items.add(new OpenProject.Item(ProjectPath.parse(path).value(),
					path.endsWith("/"), 0, 0));
		}
		return items;
	}

	private static Finding mine(String... paths) {
		Finding finding = new Finding(words());
		finding.add(root(false, false), items(paths));
		return finding;
	}

	private static Finding explore(String... paths) {
		Finding finding = new Finding(words());
		finding.add(root(true, false), items(paths));
		return finding;
	}

	private static List<Row> rows(Finding finding, String query) {
		List<Row> rows = new ArrayList<>();
		for (Listing.Section section : finding.find(query, 10, Set.of())
				.sections()) {
			rows.addAll(section.rows());
		}
		return rows;
	}

	private static List<String> names(Finding finding, String query) {
		return names(finding.find(query, 10, Set.of()));
	}

	private static List<String> names(Finding finding, String query,
			String heading) {
		for (Listing.Section section : finding.find(query, 10, Set.of())
				.sections()) {
			if (heading.equals(section.heading())) {
				return names(new Finding.Result(query, 0, List.of(section),
						null));
			}
		}
		return List.of();
	}

	private static List<String> names(Finding.Result result) {
		List<String> names = new ArrayList<>();
		for (Listing.Section section : result.sections()) {
			for (Row row : section.rows()) {
				names.add(row.name());
			}
		}
		return names;
	}

	private static List<Integer> flat(List<int[]> marks) {
		List<Integer> flat = new ArrayList<>();
		for (int[] mark : marks) {
			flat.add(mark[0]);
			flat.add(mark[1]);
		}
		return flat;
	}
}
