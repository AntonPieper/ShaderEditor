package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.EnumSet;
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
		for (Listing.Section section : finding.find("glow", 10, Map.of()).sections()) {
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

	// The English sentence finds too; the row says the reader's, and marks
	// nothing the word is not in.
	@Test
	public void theEnglishSentenceFindsAndTheReadersIsShown() {
		Finding finding = explore("Wallpapers/Rain/main.frag");
		finding.say(root(true, false), Map.of("Wallpapers/Rain",
				"Regen an Lichtern vorbei"));
		finding.also(root(true, false), Map.of("Wallpapers/Rain",
				"Drops run past the lights"));

		assertEquals(List.of("Rain"), names(finding, "regen"));
		assertEquals(List.of("Rain"), names(finding, "rain drops"));
		assertEquals("Regen an Lichtern vorbei",
				rows(finding, "drops").get(0).detail());
		assertEquals(List.of(), Finding.marks(
				rows(finding, "drops").get(0).detail(), "drops"));
		assertEquals(List.of(), names(finding, "drops boat"));
	}

	// By its own name, by what its folder is called and by that folder's name.
	@Test
	public void anExampleIsFoundByWhatItsFolderIsCalled() {
		Finding finding = explore("Simulations/Sand/main.frag",
				"Patterns/Julia/main.frag");
		finding.say(root(true, false), Map.of("Simulations/Sand",
				"Сыплется песок"));
		finding.call(root(true, false), Map.of("Simulations", "Симуляции"));

		assertEquals(List.of("Sand"), names(finding, "симул"));
		assertEquals(List.of("Sand"), names(finding, "simul"));
		assertEquals(List.of("Sand"), names(finding, "sand песок"));
		assertEquals("Сыплется песок",
				rows(finding, "sand").get(0).detail());
		assertTrue(rows(finding, "sand").get(0).picture().said());
	}

	// In one's own folders by either name, and both are shown.
	@Test
	public void aFolderCalledSomethingElseIsFoundAndShownByBothNames() {
		Finding finding = mine("Sketches/", "Sketches/Old/",
				"Sketches/Old/a.frag", "Sketches/b.frag");
		finding.call(root(false, false), Map.of("Sketches", "Skizzen"));

		assertEquals(List.of("Skizzen (Sketches)", "b.frag", "Old", "a.frag"),
				names(finding, "skizz"));
		assertEquals(names(finding, "skizz"), names(finding, "sketch"));
		assertTrue(rows(finding, "a.frag").get(0).detail()
				.contains("Skizzen (Sketches)/Old"));
		assertEquals(List.of("a.frag"), names(finding, "skizzen a.fr"));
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
		assertEquals(2, finding.find("rain", 10, Map.of()).count());
	}

	// A name that begins with the word, one that holds it, a folder, a
	// sentence.
	@Test
	public void theOrderIsNameBeginningThenNameThenFolderThenSentence() {
		Finding finding = new Finding(words());
		finding.add(root(false, false), items("tide.frag", "Low tide.frag",
				"tide/a.frag", "z.frag"), Map.of());
		finding.add(root(true, false), items("Wallpapers/Low/main.frag"), Map.of());
		finding.say(root(true, false), Map.of("Wallpapers/Low",
				"Waits for the tide"));

		assertEquals(List.of("tide.frag", "Low tide.frag", "a.frag"),
				names(finding, "tide", "My shaders"));
		assertEquals(List.of("Low"), names(finding, "tide", "Examples"));
		Finding sorted = new Finding(words());
		sorted.add(root(false, false), items("a/x.frag", "b/tide.frag",
				"tide/c.frag"), Map.of());
		assertEquals(List.of("tide.frag", "c.frag"), names(sorted, "tide"));
	}

	@Test
	public void twoHeadingsMineFirstWithTheWhyUnderEachName() {
		Finding finding = new Finding(words());
		finding.add(root(true, false), items("Wallpapers/Pond/main.frag"), Map.of());
		finding.add(root(false, false), items("Water/Ripples.frag"), Map.of());
		finding.say(root(true, false), Map.of("Wallpapers/Pond",
				"Touch the water; rings cross"));

		List<Listing.Section> sections = finding.find("water", 10, Map.of())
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
				"Wallpapers/Rain/glass.frag", 10, Map.of()).exact().key());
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
		finding.add(root(false, false), items("noise.glsl"), Map.of());
		Finding.Root here = new Finding.Root("ffff0000", "\u0000ffff0000/",
				Set.of(), Set.of(), Set.of(), null, item -> null, false, "", false);
		finding.add(here, items("deep/er/b_noise.glsl"), Map.of());

		assertEquals(List.of("b_noise.glsl", "noise.glsl"),
				names(finding, "noise"));
	}

	// Nothing that stands moves while more comes in, for the same words.
	@Test
	public void whatStandsStaysWhileMoreIsRead() {
		Finding finding = new Finding(words());
		finding.add(root(false, false), items("x/b_noise.glsl"), Map.of());
		assertEquals(List.of("b_noise.glsl"), names(finding.find("noise", 10, Map.of())));

		finding.add(root(false, false), items("noise.glsl", "a_noise.glsl"), Map.of());
		assertEquals(List.of("b_noise.glsl", "noise.glsl", "a_noise.glsl"),
				names(finding.find("noise", 10, Map.of())));
		assertEquals(List.of("b_noise.glsl", "noise.glsl", "a_noise.glsl"),
				names(finding.find("noise", 10, Map.of())));
		// Other words rank anew.
		assertEquals(List.of("noise.glsl", "a_noise.glsl", "b_noise.glsl"),
				names(finding.find("noise.", 10, Map.of())));
	}

	// Neither mine found after the examples, nor a tile found after a row,
	// comes above what is seen; and it is seen again as it stood.
	@Test
	public void whatComesLaterIsSeenBelowInPicturesToo() {
		Finding finding = new Finding(words());
		finding.add(root(false, false), items("a.frag", "b.frag",
				"water.glsl", "c.frag"), Map.of());
		finding.tag(root(false, false), Map.of("a.frag", Set.of("water")));
		finding.add(root(true, false), items("Wallpapers/Water/main.frag"),
				Map.of());
		finding.hold(true);
		assertEquals(List.of("[My shaders]", "<a.frag>", "water.glsl"),
				seen(finding));
		finding.tag(root(false, false), Map.of("b.frag", Set.of("water")));
		List<String> mine = List.of("[My shaders]", "<a.frag>", "water.glsl",
				"<b.frag>");
		assertEquals(mine, seen(finding));

		finding.hold(false);
		List<String> all = new ArrayList<>(mine);
		all.addAll(List.of("[Examples]", "<Water>"));
		assertEquals(all, seen(finding));
		finding.tag(root(false, false), Map.of("c.frag", Set.of("water")));
		all.addAll(List.of("[My shaders]", "<c.frag>"));
		assertEquals(all, seen(finding));
		assertEquals(all, seen(finding));

		// Other words rank anew.
		names(finding, "a");
		assertEquals(List.of("[My shaders]", "<a.frag>", "<b.frag>",
				"<c.frag>", "water.glsl", "[Examples]", "<Water>"),
				seen(finding));
	}

	private static List<String> seen(Finding finding) {
		List<String> seen = new ArrayList<>();
		for (Item item : Tiles.arrange(Item.of(new Listing("", null, false,
				false, null, finding.find("water", 30, Map.of()).sections(),
				null), Level.TOP, null, null, Set.of()))) {
			seen.add(item.row() == null ? "[" + item.heading() + "]"
					: item.tile() ? "<" + item.row().name() + ">"
					: item.row().name());
		}
		return seen;
	}

	// What Enter goes to: only what is there by exactly that path.
	@Test
	public void onlyAWholePathIsExact() {
		Finding finding = mine("lib/", "lib/noise.glsl",
				"old/lib/noise.glsl", "Ink/", "Ink/main.frag");

		assertEquals(KEY + "lib/noise.glsl",
				finding.find("lib/noise.glsl", 10, Map.of()).exact().key());
		assertEquals(Level.folder("abcd1234", "lib"),
				finding.find("lib/", 10, Map.of()).exact().enters());
		assertEquals(Level.folder("abcd1234", "Ink"),
				finding.find("Ink", 10, Map.of()).exact().enters());
		assertNull(finding.find("noise.glsl", 10, Map.of()).exact());
		assertNull(finding.find("lib/Noise.glsl", 10, Map.of()).exact());
	}

	@Test
	public void fiveThousandFilesAreFoundByTheirNames() {
		String[] paths = new String[5000];
		for (int i = 0; i < paths.length; ++i) {
			paths[i] = "d" + i % 50 + "/file" + i + ".frag";
		}
		Finding finding = mine(paths);

		Finding.Result result = finding.find("file12", 30, Map.of());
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
		finding.add(explore, items("Wallpapers/Rain/main.frag"), Map.of());
		finding.add(explore, Others.row("mira/Wet/Rainy day", "Rainy day",
				"by mira", true, true), "mira", "Umbrellas cross the street",
				List.of());
		finding.add(explore, Others.row("tomoko/Koi", "Koi", "by tomoko",
				true, false), "tomoko", "A pond in the rain", List.of());

		assertEquals(List.of("Rain"), names(finding, "rain", "Examples"));
		assertEquals(List.of("Rainy day", "Koi"),
				names(finding, "rain", "Community"));
		assertEquals(List.of("Rainy day"), names(finding, "MIRA"));
		assertEquals(List.of("Koi"), names(finding, "pond tomoko"));
		List<Row> rows = finding.find("rain", 10, Map.of()).sections().get(1).rows();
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
				false), "ben", "", List.of());
		assertEquals("by ben", finding.find("fog", 10, Map.of()).sections().get(0)
				.rows().get(0).detail());
	}

	@Test
	public void theTagsOfOtherPeopleAreFoundAsThoseOfFiles() {
		Finding finding = new Finding(words());
		finding.speak(1);
		Finding.Root explore = root(true, false);
		finding.add(explore, Others.row("mira/Tide", "Tide", "by mira",
				true, false), "mira", "Slow waves", List.of("water", "seagull"));
		finding.add(explore, Others.row("ben/Fog", "Fog", "by ben", true,
				false), "ben", "", List.of("water"));

		assertEquals(List.of("Fog", "Tide"),
				names(finding, "wasser", "Community"));
		assertEquals(List.of("Tide"), names(finding, "#seag"));
		List<Row> rows = finding.find("#water", 10, Map.of()).sections()
				.get(0).rows();
		assertEquals("#Wasser", rows.get(0).detail());
		assertEquals("#Wasser \u00b7 Slow waves", rows.get(1).detail());
		assertEquals("#Wasser \u00b7 Slow waves",
				rows.get(1).picture().under());

		finding.forgetOthers(explore);
		assertEquals(List.of(), names(finding, "wasser"));
	}

	@Test
	public void twoShadersOfOneNameKeepTheirOwnTagsAndSentences() {
		Finding finding = new Finding(words());
		Finding.Root explore = root(true, false);
		finding.add(explore, Others.row("mira/A/Tide", "Tide", "by mira",
				true, false), "mira", "Slow waves", List.of("seagull"));
		finding.add(explore, Others.row("mira/B/Tide", "Tide", "by mira",
				true, false), "mira", "", List.of());

		for (String query : List.of("seagull", "waves")) {
			List<Row> rows = finding.find(query, 10, Map.of()).sections()
					.get(0).rows();
			assertEquals(1, rows.size());
			assertEquals("mira/A/Tide", Others.id(rows.get(0).key()));
		}
	}

	@Test
	public void aWideBlankPartsWordsToo() {
		assertEquals(List.of("水", "夜"), Finding.words("\u3000水\u3000 夜\u00a0"));
		assertEquals(List.of(), Finding.words("\u3000"));
		assertEquals(List.of("Rain"), names(explore("a/Rain/main.frag"),
				"\u3000rain", "Examples"));
	}

	// A search looks through a place from its row, whose key therefore
	// begins that of every file found there. Only the row itself is drawn
	// as a place's row, which shows what no file has.
	@Test
	public void whatIsFoundInAPlaceIsNotTheRowOfThePlace() {
		Row place = Explore.heading(Explore.EXAMPLES, "Examples", "line");
		Finding finding = new Finding(words());
		finding.add(new Finding.Root("abcd1234", place.key() + "/", Set.of(),
				Set.of(), Set.of(), null, item -> null, true, null, false),
				items("Wallpapers/Rain/main.frag"), Map.of());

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
				Set.of(), Set.of(), null, item -> null, false, "", false),
				items("Touch & tilt/Back camera/main.frag"), Map.of());
		finding.add(root(true, true),
				items("Touch & tilt/Back camera/main.frag"), Map.of());

		Finding.Result result = finding.find("Back camera", 10, Map.of());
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
				Face.LARGEST + 1, 0)), Map.of());

		Row found = rows(finding, "ink").get(0);
		assertEquals(Row.Kind.OTHER, found.kind());
		assertEquals(Tap.SAY_WHY, Tap.of(found.kind(), false));
	}

	// The first copy by its rows, the others as a line that opens.
	@Test
	public void theCopiesOfALibraryAreOneLineUnderTheNearest() {
		Finding finding = mine("noise.frag", "Rain/noise.glsl");
		for (String shader : List.of("Cloth", "Fog", "Dunes")) {
			finding.add(root(false, false), copy(shader), Map.of());
		}

		assertEquals(List.of("noise.frag", "noise.glsl", "noise", "noise.glsl",
				"LICENSE", "Also in 2"), names(finding, "noise"));
		Finding.Result found = finding.find("noise", 20, Map.of());
		assertEquals(11, found.count());
		Row line = found.sections().get(0).rows().get(5);
		assertEquals(Row.Kind.MORE, line.kind());
		assertEquals("in Cloth/lib",
				found.sections().get(0).rows().get(2).detail());

		found = finding.find("noise", 20, Map.of(line.key(), 20));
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
		finding.add(root(false, false), copy("Cloth"), Map.of());

		assertEquals(5, rows(finding, "noise.glsl").size());
		// Opened as a project, its own lib/ holds copies.
		Finding.Root opened = new Finding.Root("ffff0000", "\u0000ffff0000/",
				Set.of(), Set.of(), Set.of(), null, item -> null, false, "",
				true);
		finding.add(opened, items("main.frag", "lib/Noise/noise.glsl"), Map.of());
		List<Row> rows = rows(finding, "/noise.glsl");
		assertEquals("in lib/Noise", rows.get(0).detail());
		assertEquals("Also in 1", rows.get(1).name());
		assertEquals("\u0000ffff0000/lib/Noise/noise.glsl",
				rows.get(0).key());
	}

	@Test
	public void theCopyThatStandsStaysWhileMoreAreRead() {
		Finding finding = mine();
		finding.add(root(false, false), copy("Fog"), Map.of());
		assertEquals("in Fog/lib/noise",
				rows(finding, "noise.glsl").get(0).detail());

		finding.add(root(false, false), copy("Cloth"), Map.of());
		List<Row> rows = rows(finding, "noise.glsl");
		assertEquals("in Fog/lib/noise", rows.get(0).detail());
		assertEquals("Also in 1", rows.get(1).name());
		assertEquals(2, rows.size());
	}

	// The copy of the project one is in, however deep, else the shortest
	// path, else the alphabet.
	@Test
	public void theNearestCopyIsThatOfTheProjectOneIsIn() {
		List<String> all = List.of("Fog", "Cloth", "Deep/er/Sunset");
		assertEquals("in Cloth/lib/noise", nearest(null, all));
		assertEquals("in Deep/er/Sunset/lib/noise",
				nearest("Deep/er/Sunset", all));
		assertEquals("in Fog/lib/noise", nearest("Fog/textures", all));
		// Beside it, or a name that only begins the same, is not in it.
		assertEquals("in Cloth/lib/noise", nearest("Deep/er/Sunset 2", all));
		assertEquals("in Cloth/lib/noise", nearest("", all));
		assertEquals("in A/z/lib/noise",
				nearest(null, List.of("B/b/b", "A/z", "a/z/z")));
	}

	private static String nearest(String here, List<String> shaders) {
		Finding finding = new Finding(words());
		for (String shader : shaders) {
			finding.add(at(here), copy(shader), Map.of());
		}
		return rows(finding, "noise.glsl").get(0).detail();
	}

	// It takes the place of the one that stood, and nothing else moves.
	@Test
	public void theCopyOfThisProjectReadLaterTakesThePlace() {
		Finding finding = new Finding(words());
		finding.add(at("Sunset"), copy("Cloth"), Map.of());
		finding.add(at("Sunset"), items("a/b/c/d/noise.glsl"), Map.of());
		assertEquals(List.of("noise.glsl", "noise.glsl"),
				names(finding, "noise.glsl"));

		finding.add(at("Sunset"), copy("Sunset"), Map.of());
		List<Row> rows = rows(finding, "noise.glsl");
		assertEquals(3, rows.size());
		assertEquals("in Sunset/lib/noise", rows.get(0).detail());
		assertEquals("Also in 1", rows.get(1).name());
		assertEquals("in a/b/c/d", rows.get(2).detail());
	}

	@Test
	public void theLineSaysHowManyCopiesHaveOtherFiles() {
		Finding finding = mine("Cloth/main.frag", "Dunes/main.frag",
				"Fog/main.frag", "Same/main.frag");
		for (String shader : List.of("Cloth", "Dunes", "Fog", "Same")) {
			finding.add(root(false, false), List.of(sized(shader +
					"/lib/noise/noise.glsl", shader.equals("Fog") ? 8 : 7)), Map.of());
		}
		finding.add(root(false, false), items("Dunes/lib/noise/worley.glsl"), Map.of());
		assertEquals("Also in 3", rows(finding, "noise.glsl").get(1).name());
		assertEquals("2 differ", rows(finding, "noise.glsl").get(1).detail());
		// What only the other copy has is found by its name.
		assertEquals("in Dunes/lib/noise",
				rows(finding, "worley").get(0).detail());

		// The sizes of folders say nothing.
		finding = mine("Cloth/main.frag", "Dunes/main.frag",
				"Cloth/lib/noise/noise.glsl", "Dunes/lib/noise/noise.glsl");
		finding.add(root(false, false), List.of(new OpenProject.Item(
				ProjectPath.parse("Dunes/lib/noise").value(), true, 4096, 0)), Map.of());
		assertNull(rows(finding, "noise.glsl").get(1).detail());
	}

	private static OpenProject.Item sized(String path, long size) {
		return new OpenProject.Item(ProjectPath.parse(path).value(), false,
				size, 0);
	}

	// Its copies take nothing from the page, so that what is below stays.
	@Test
	public void anOpenLineShowsItsCopiesInStepsOfItsOwn() {
		Finding finding = mine("x/my_noise.glsl");
		for (int i = 0; i < 200; ++i) {
			finding.add(root(false, false), copy("S" + i), Map.of());
		}
		finding.add(root(true, false), items("Water/noise.glsl/main.frag"), Map.of());
		String line = finding.find("noise.glsl", 4, Map.of()).sections()
				.get(0).rows().get(1).key();

		Finding.Result found = finding.find("noise.glsl", 4, Map.of(line, 20));
		List<Row> under = found.sections().get(1).rows();
		assertEquals(21, under.size());
		assertEquals("20 of 199", under.get(20).detail());
		assertEquals(line, Finding.line(under.get(20).key()));
		assertNull(Finding.line(line));
		assertEquals(List.of("my_noise.glsl"),
				names(new Finding.Result("", 0,
						List.of(found.sections().get(2)), null)));
		assertEquals("Examples", found.sections().get(3).heading());
		assertEquals(1, found.sections().get(3).rows().size());

		assertEquals(199, finding.find("noise.glsl", 4, Map.of(line, 200))
				.sections().get(1).rows().size());
	}

	@Test
	public void inPicturesTheShadersOfACopyStayUnderTheLine() {
		Finding finding = mine("glow/glow2.frag");
		for (String shader : List.of("Cloth", "Dunes")) {
			finding.add(root(false, false), items(shader + "/main.frag",
					shader + "/lib/glow/glow.glsl",
					shader + "/lib/glow/demo.frag"), Map.of());
		}
		String line = null;
		for (Row row : rows(finding, "glow")) {
			line = row.opens() ? row.key() : line;
		}

		List<String> seen = new ArrayList<>();
		for (Item item : Tiles.arrange(Item.of(new Listing("", null, false,
				false, null, finding.find("glow", 30, Map.of(line, 20))
				.sections(), null), Level.TOP, null, null, Set.of()))) {
			if (item.row() != null) {
				seen.add((item.tile() ? "tile " : "") + (item.row().opens()
						? "line" : item.row().key().substring(KEY.length())));
			}
		}
		assertEquals(List.of("tile glow/glow2.frag",
				"tile Cloth/lib/glow/demo.frag", "Cloth/lib/glow/glow.glsl",
				"line", "Dunes/lib/glow/glow.glsl",
				"Dunes/lib/glow/demo.frag"), seen);
	}

	@Test
	public void aShaderIsFoundByItsTagsAndSaysWhy() {
		Finding finding = mine("Pond/", "Pond/main.frag", "Pond/sim.frag",
				"rain.frag", "water.frag");
		finding.speak(1);
		finding.tag(root(false, false), Map.of(
				"Pond/main.frag", Set.of("water"),
				"Pond/sim.frag", Set.of("calm"),
				"rain.frag", Set.of("water", "night")));

		// By name first, then by tag; a project is one, with the tags of
		// all of its files.
		assertEquals(List.of("water.frag", "Pond", "rain.frag"),
				names(finding, "water"));
		assertEquals(List.of("Pond", "rain.frag"), names(finding, "wasser"));
		assertEquals(List.of("Pond", "rain.frag"),
				names(finding, "#wasser"));
		assertEquals(List.of("Pond"), names(finding, "#wasser ruhig"));
		assertEquals(List.of("rain.frag"), names(finding, "water night"));
		assertEquals(List.of("rain.frag"), names(finding, "rain nacht"));
		assertEquals(List.of(), names(finding, "#rain"));
		assertEquals("#Wasser", rows(finding, "wasser").get(0).detail());
		assertEquals("#Wasser #Ruhig",
				rows(finding, "wasser ruhig").get(0).detail());
		// One letter says too little, one sign of Chinese enough.
		assertEquals(List.of("water.frag"), names(finding, "w"));
		assertEquals(List.of("Pond", "rain.frag"), names(finding, "水"));
		assertEquals(List.of("Pond", "rain.frag"), names(finding, "#"));
		// Nothing of these is in a tag.
		assertEquals(List.of(), names(finding, "#!"));
		assertEquals(List.of(), names(finding, "\uD83D\uDE00"));
	}

	@Test
	public void aProjectInAnotherKeepsItsOwnTags() {
		Finding finding = mine("Box/", "Box/main.frag", "Box/Sea/",
				"Box/Sea/main.frag");
		finding.tag(root(false, false), Map.of(
				"Box/main.frag", Set.of("night"),
				"Box/Sea/main.frag", Set.of("water")));

		assertEquals(List.of("Box", "Sea"), names(finding, "#water"));
		assertEquals(List.of("Box"), names(finding, "#night"));
	}

	@Test
	public void tagsReadBeforeTheProjectIsKnownBecomeIts() {
		Finding finding = mine("Pond/", "Pond/sim.frag");
		finding.tag(root(false, false), Map.of("Pond/sim.frag",
				Set.of("water")));
		assertEquals(List.of("sim.frag"), names(finding, "#water"));
		finding.add(root(false, false), items("Pond/main.frag"), Map.of());
		assertEquals(List.of("Pond"), names(finding, "#water"));
	}

	@Test
	public void aLibraryCopyInAProjectAndAWordOfTwoAreNoNewShader() {
		Finding finding = mine("Sea/", "Sea/main.frag");
		finding.tag(root(false, false), Map.of("Sea/main.frag",
				Set.of("raymarching")));

		assertEquals(List.of("Sea"), names(finding, "ray marching"));
		assertEquals("#raymarching",
				rows(finding, "ray marching").get(0).detail());
		assertEquals(List.of("Sea"), names(finding, "#ray marching"));
	}

	@Test
	public void anExampleSaysWhyBeforeWhatItsSubjectSays() {
		Finding finding = explore("Wallpapers/Rain/main.frag",
				"Wallpapers/Rain/city.frag");
		finding.speak(1);
		finding.say(root(true, false), Map.of("Wallpapers/Rain",
				"Wisch die Scheibe frei"));
		finding.tag(root(true, false), Map.of("Wallpapers/Rain/city.frag",
				Set.of("water")));

		assertEquals(List.of("Rain"), names(finding, "wasser scheibe"));
		assertEquals("#Wasser \u00b7 Wisch die Scheibe frei",
				rows(finding, "wasser").get(0).detail());
		assertEquals("Wisch die Scheibe frei",
				rows(finding, "scheibe").get(0).detail());
	}

	@Test
	public void tagsThatComeLaterAreFound() {
		Finding finding = mine("a.frag", "b.frag");
		assertEquals(List.of(), names(finding, "water"));
		finding.tag(root(false, false), Map.of("b.frag", Set.of("water")));
		assertEquals(List.of("b.frag"), names(finding, "water"));
		finding.add(root(false, false), items("c.frag"), Map.of());
		finding.tag(root(false, false), Map.of("c.frag", Set.of("water")));
		assertEquals(List.of("b.frag", "c.frag"), names(finding, "water"));
	}

	@Test
	public void anotherListOfCommunityMovesNothingThatStands() {
		Finding finding = mine("z.frag");
		other(finding, "Tide wave", "");
		other(finding, "Moon", "Pulls the tide");
		assertEquals(List.of("Tide wave", "Moon"), names(finding, "tide"));

		finding.forgetOthers(root(true, false));
		other(finding, "Tide", "");
		other(finding, "Moon", "Pulls the tide");
		other(finding, "Tide wave", "");
		assertEquals(List.of("Tide wave", "Moon", "Tide"),
				names(finding, "tide"));

		// What its author no longer says finds it no more.
		finding.forgetOthers(root(true, false));
		other(finding, "Moon", "");
		assertEquals(List.of(), names(finding, "tide"));
		assertEquals(List.of("z.frag"), names(finding, "z"));
	}

	private static void other(Finding finding, String name, String said) {
		finding.add(root(true, false), new Row("mira/" + name,
				Row.Kind.SHADER, Row.Picture.of(Row.Picture.Icon.CLOSED),
				name, null, 0, null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class)), "mira", said, List.of());
	}

	private static Finding.Root at(String here) {
		return new Finding.Root("abcd1234", KEY, Set.of(), Set.of(),
				Set.of(), null, item -> null, false, here, false);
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
				near ? "" : null, false);
	}

	@Test
	public void whatIsFoundAfterTheLinesOfCodeStandsBelowThem() {
		Finding finding = new Finding(words());
		Finding.Root mine = root(false, false);
		finding.add(mine, items("qqq1.frag", "a.frag", "b.frag"), Map.of());
		List<CodeSearch.Hit> hits = new ArrayList<>();
		hits.add(hit(mine, "a.frag"));
		finding.code(hits);
		assertEquals("[qqq1.frag][a.frag]", runs(finding));

		finding.add(mine, items("qqq2.frag"), Map.of());
		assertEquals("[qqq1.frag][a.frag][qqq2.frag]", runs(finding));
		hits.add(hit(mine, "b.frag"));
		finding.code(hits);
		assertEquals("[qqq1.frag][a.frag][qqq2.frag][b.frag]", runs(finding));
	}

	@Test
	public void aNameFoundLateStandsBelowLinesWithNoNameAbove() {
		Finding finding = new Finding(words());
		Finding.Root mine = root(false, false);
		finding.add(mine, items("a.frag"), Map.of());
		finding.code(List.of(hit(mine, "a.frag")));
		assertEquals("[a.frag]", runs(finding));

		finding.add(mine, items("qqq.frag"), Map.of());
		assertEquals("[a.frag][qqq.frag]", runs(finding));
	}

	private static CodeSearch.Hit hit(Finding.Root root, String path) {
		return new CodeSearch.Hit(root, items(path).get(0), 1, 0, "qqq", 0,
				"qqq");
	}

	private static String runs(Finding finding) {
		StringBuilder runs = new StringBuilder();
		for (Listing.Section section : finding.find("qqq", 200, Map.of())
				.sections()) {
			List<String> names = new ArrayList<>();
			for (Row row : section.rows()) {
				names.add(row.name());
			}
			runs.append(names);
		}
		return runs.toString();
	}

	private static Finding.Words words() {
		return new Finding.Words("My shaders", "Examples", "Community", "Show more",
				"%1$d of %2$d", "in %s",
				shaders -> "Also in " + shaders, shaders -> shaders + " differ",
				"In the code");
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
		finding.add(root(false, false), items(paths), Map.of());
		return finding;
	}

	private static Finding explore(String... paths) {
		Finding finding = new Finding(words());
		finding.add(root(true, false), items(paths), Map.of());
		return finding;
	}

	private static List<Row> rows(Finding finding, String query) {
		List<Row> rows = new ArrayList<>();
		for (Listing.Section section : finding.find(query, 10, Map.of())
				.sections()) {
			rows.addAll(section.rows());
		}
		return rows;
	}

	private static List<String> names(Finding finding, String query) {
		return names(finding.find(query, 10, Map.of()));
	}

	private static List<String> names(Finding finding, String query,
			String heading) {
		for (Listing.Section section : finding.find(query, 10, Map.of())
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

	// As in the list: what the manifest names is the folder's picture,
	// also in a folder below, and where that is gone, which is not told,
	// its main.frag.
	@Test
	public void aProjectNamedByItsManifestIsOneShader() {
		Finding finding = new Finding(words());
		finding.add(root(false, false), items("Pond/", "Pool/", "Gone/",
				"Deep/"), Map.of());
		finding.add(root(false, false), items("Pond/shader-project.json",
				"Pond/wide.frag", "Pond/main.frag"),
				Map.of("Pond", ProjectPath.of("Pond/wide.frag")));
		finding.add(root(false, false), items("Pool/main.frag"), Map.of());
		finding.add(root(false, false), items("Gone/shader-project.json",
				"Gone/main.frag"), Map.of());
		finding.add(root(false, false), items("Deep/shader-project.json",
				"Deep/in/"),
				Map.of("Deep", ProjectPath.of("Deep/in/main.frag")));
		finding.add(root(false, false), items("Deep/in/main.frag"),
				Map.of());

		assertEquals(List.of("Pond", "main.frag", "shader-project.json"),
				names(finding, "pond"));
		assertEquals(KEY + "Pond/wide.frag",
				rows(finding, "pond").get(0).key());
		assertEquals(Row.Kind.SHADER, rows(finding, "pond").get(0).kind());
		assertEquals(List.of("Pool"), names(finding, "pool"));
		assertEquals(Row.Kind.SHADER, rows(finding, "gone").get(0).kind());
		assertEquals("Deep", names(finding, "deep").get(0));
		assertEquals(Row.Kind.SHADER, rows(finding, "deep").get(0).kind());
	}
}
