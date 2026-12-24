package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** What a folder says and shows of what it holds. */
public class HoldingsTest {
	private static final Level ROOT = Level.root("abcd1234");

	private final Map<String, byte[]> pictures = new HashMap<>();
	private final Holdings holdings = new Holdings();
	private final List<String> asked = new ArrayList<>();

	// Lakes 5, Rivers 2 and 7 beside them.
	@Test
	public void aFolderCountsTheShadersOfItsFolders() {
		Contents contents = read(water());
		assertEquals(14, contents.of("Water").entries.size());
		assertEquals(5, contents.of("Water/Lakes").entries.size());
		assertEquals(2, contents.of("Water/Rivers").entries.size());
		assertEquals(14, contents.of("").entries.size());
		hold(contents, "Water");
		assertEquals("14 shaders \u00b7 w7.frag, w6.frag, w5.frag, w4.frag",
				row("Water").detail());
		assertEquals("14 shaders", row("Water").picture().under());
	}

	// With all it holds, as with a pass, an include and a folder of older
	// tries; it is called as its folder is.
	@Test
	public void aProjectInAFolderCountsOnce() {
		Contents contents = read("Night/", "Night/a.frag 5", "Night/Walk/",
				"Night/Walk/main.frag 1", "Night/Walk/glow.frag 9",
				"Night/Walk/noise.glsl 2", "Night/Walk/old/",
				"Night/Walk/old/main.frag 3", "Night/Walk/old/x.frag 3");
		hold(contents, "Night", "Night/Walk");
		// Its pass was changed last, so it was.
		assertEquals("2 shaders \u00b7 Walk, a.frag", row("Night").detail());
		assertEquals("5 files \u00b7 glow.frag, old",
				row("Night/Walk").detail());
		assertEquals(2, contents.of("Night/Walk/old").files);
	}

	// What stands under the path is what the tile says from outside.
	@Test
	public void howMuchALevelHolds() {
		Contents contents = read("in/", "in/a.frag 1", "in/B.FRAG 1",
				"in/c.glsl 1", "in/f.png 1", "lib/", "lib/a.glsl 1",
				"lib/b.glsl 1", "new/", "one/", "one/main.frag 1",
				"one/x.frag 1");
		hold(contents, "in", "lib", "one");
		for (String folder : new String[]{"in", "lib", "one"}) {
			assertEquals(row(folder).picture().under(),
					contents.count(folder, Wording.AT_ZERO));
		}
		assertEquals("3 shaders", contents.count("", Wording.AT_ZERO));
		assertNull(contents.count("new", Wording.AT_ZERO));
		assertNull(contents.count("gone", Wording.AT_ZERO));
	}

	// Of a folder below which nothing is read, only what is certain.
	@Test
	public void howMuchALevelHoldsAsItIsListed() {
		assertEquals("1 shaders", counted(new Reading.Entry("a.frag", false),
				new Reading.Entry("b.png", false),
				new Reading.Entry(".c.frag", false)));
		assertEquals("1 files", counted(new Reading.Entry("b.png", false)));
		assertNull(counted(new Reading.Entry("a.frag", false),
				new Reading.Entry("deep", true)));
		assertNull(counted());
	}

	private static String counted(Reading.Entry... entries) {
		return Contents.count(Reading.started().listed(List.of(entries)),
				Wording.AT_ZERO);
	}

	// As new as the newest file in it, however deep and whatever it is.
	@Test
	public void aFolderIsAsNewAsTheNewestInIt() {
		hold(read("A/", "A/a.frag 5", "A/in/", "A/in/notes.md 9", "new/",
				"old/", "old/none.frag 0"), "A", "new", "old");
		assertEquals(9, holdings.changed("A", 7));
		// Nothing in it has a time: its own.
		assertEquals(7, holdings.changed("new", 7));
		assertEquals(3, holdings.changed("old", 3));
	}

	// What is read late moves nothing until the level comes into view.
	@Test
	public void aTimeThatComesLateWaits() {
		assertEquals(7, holdings.changed("A", 7));
		hold(read("A/", "A/a.frag 9"), "A");
		assertEquals(7, holdings.changed("A", 8));
		holdings.settle();
		assertEquals(9, holdings.changed("A", 8));
		// But for what the user does here.
		hold(read("A/", "A/a.frag 12"), "A");
		holdings.put(null, Map.of(), false);
		assertEquals(9, holdings.changed("A", 8));
		holdings.put(null, Map.of(), true);
		assertEquals(12, holdings.changed("A", 8));
	}

	// However much else it holds; its files are not read for it.
	@Test
	public void aFolderWithAFileOfItsNameIsALibrary() {
		Contents contents = read("lib/", "lib/noise/", "lib/noise/noise.glsl 1",
				"glow/", "glow/glow.glsl 1", "glow/main.frag 2",
				"many/", "many/many.glsl 1", "many/a.frag 2",
				"many/b.frag 3");
		pictures.put("glow/main.frag", new byte[]{1});
		hold(contents, "lib", "lib/noise", "glow", "many");
		for (String folder : new String[]{"lib/noise", "glow", "many"}) {
			assertEquals(folder, "Library", row(folder).picture().under());
			assertEquals(folder, Row.Picture.Icon.LIBRARY,
					row(folder).picture().icon());
		}
		assertEquals("Library", row("lib/noise").detail());
		assertEquals("Library \u00b7 b.frag, a.frag", row("many").detail());
		// Its picture stays; the icon is then its mark only.
		assertSame(pictures.get("glow/main.frag"),
				row("glow").picture().png());
		// What only holds libraries is none.
		assertEquals("1 files", row("lib").picture().under());
	}

	// The name exactly, as <glow/glow.glsl> asks for it, and directly.
	@Test
	public void aFileOfAnotherNameMakesNoLibrary() {
		Contents contents = read("glow/", "glow/Glow.glsl 1",
				"glow/glow.frag 1", "glow/sub/", "glow/sub/glow.glsl 1",
				"clouds-2/", "clouds-2/clouds.glsl 1", "x/", "x/x.glsl/",
				"glow.glsl 1");
		hold(contents, "glow", "glow/sub", "clouds-2", "x");
		for (String folder : new String[]{"glow", "glow/sub", "clouds-2",
				"x"}) {
			assertEquals(folder, Row.Picture.Icon.FOLDER,
					row(folder).picture().icon());
		}
	}

	@Test
	public void itShowsThePicturesOfTheFourChangedLast() {
		for (int i = 1; i <= 7; ++i) {
			if (i != 6) {
				pictures.put("Water/w" + i + ".frag", new byte[]{1});
			}
		}
		hold(read(water()), "Water");
		// One that never ran has none, and is not said either.
		assertEquals(List.of("Water/w7.frag", "Water/w5.frag",
				"Water/w4.frag", "Water/w3.frag"), shown("Water"));
		assertEquals("14 shaders \u00b7 w7.frag, w5.frag, w4.frag, w3.frag",
				row("Water").detail());
		// No more are read than it shows.
		assertEquals(5, asked.size());
	}

	// A folder with a main shader is drawn as that: its picture alone, or
	// the empty frame of one that never ran.
	@Test
	public void aProjectHasTheFaceOfItsMainShader() {
		String[] files = {"Walk/", "Walk/a.png 9", "Walk/b.frag 1",
				"Walk/main.frag 1"};
		hold(read(files), "Walk");
		Row row = row("Walk");
		assertEquals("Walk/main.frag", row.main());
		assertEquals("Walk/main.frag", row.file());
		assertEquals("Walk", row.key());
		assertTrue(row.picture().frame());
		assertEquals(Row.Picture.Spoken.SHADER_NOT_RUN,
				row.picture().spoken());
		assertEquals(List.of(), row.picture().inside().shown());
		pictures.put("Walk/main.frag", new byte[]{1});
		pictures.put("Walk/b.frag", new byte[]{2});
		hold(read(files), "Walk");
		assertSame(pictures.get("Walk/main.frag"), row("Walk").picture().png());
		assertEquals(List.of(), row("Walk").picture().inside().shown());
		assertEquals("3 files \u00b7 b.frag, a.png", row("Walk").detail());
	}

	// What a valid manifest names goes before main.frag; where that is not
	// there, nothing does.
	@Test
	public void theManifestSaysWhichIsTheMainShader() {
		Contents contents = new Contents("", items("P/",
				"P/shader-project.json 1", "P/wide.frag 2", "P/main.frag 3",
				"D/", "D/shader-project.json 1", "D/in/",
				"D/in/blur.frag 7", "D/in/main.frag 2", "D/x.frag 9",
				"Gone/", "Gone/shader-project.json 1", "Gone/main.frag 5",
				"Gone/a.frag 4", "Bad/", "Bad/shader-project.json 1",
				"Bad/a.frag 6", "glow/", "glow/glow.glsl 1",
				"glow/shader-project.json 1"),
				Map.of("P", path("P/wide.frag"), "D", path("D/in/blur.frag"),
						"Gone", path("Gone/wide.frag")));
		hold(contents, "P", "D", "Gone", "Bad", "glow");
		assertEquals("P/wide.frag", row("P").main());
		assertEquals("D/in/blur.frag", row("D").main());
		for (String folder : new String[]{"Gone", "Bad"}) {
			assertNull(row(folder).main());
			assertEquals("No main shader", row(folder).detail().split(
					" \u00b7 ")[0]);
			assertEquals(Set.of(Row.Mark.NO_MAIN), row(folder).marks());
		}
		// A library needs none.
		assertEquals("Library", row("glow").detail());
		assertEquals(Set.of(), row("glow").marks());
		// One each, by its folder's name and newest part; the others are
		// loose shaders.
		assertEquals(List.of("D 9", "Bad/a.frag 6", "Gone/main.frag 5",
				"Gone/a.frag 4", "P 3"), contents.of("").entries.stream()
				.map(entry -> (entry.hasParts() ? entry.name()
						: entry.path()) + " " + entry.changed()).toList());
		assertEquals("in/blur.frag", contents.of("D").main.part());
	}

	// Whatever is in it, known or not.
	@Test
	public void everyFolderIsATile() {
		assertTrue(Tiles.is(row("New")));
		assertEquals("", row("New").picture().under());
		hold(read("New/", "Never/", "Never/a.frag 1", "One/",
				"One/main.frag 1", "One/a.png 1", "lib/", "lib/a.glsl 1"),
				"New", "Never", "One", "lib");
		for (String folder : new String[]{"New", "Never", "One", "lib"}) {
			assertTrue(folder, Tiles.is(row(folder)));
		}
		assertEquals(List.of(), row("Never").picture().inside().shown());
		assertEquals("Empty", row("New").detail());
		assertEquals("1 shaders \u00b7 a.frag", row("Never").detail());
		assertEquals("2 files \u00b7 a.png", row("One").detail());
		assertEquals("1 files", row("lib").detail());
	}

	// Its main.frag's picture is known with the level that lists it, not
	// yet what is its main shader: until then it is a folder.
	@Test
	public void aFolderNotReadIsNoProject() {
		byte[] png = {1};
		Row row = holdings.row(folder("Walk"), png,
				Wording.AT_ZERO);
		assertSame(png, row.picture().png());
		assertNull(row.main());
		assertFalse(row.picture().inside().known());
		assertEquals("", row.detail());
	}

	// A change while the drawer is open: a file made, saved, moved, gone.
	@Test
	public void aChangeIsSaidOnceItIsRead() {
		hold(read("W/", "W/a.frag 1", "W/b.frag 2"), "W");
		assertEquals("2 shaders \u00b7 b.frag, a.frag", row("W").detail());
		hold(read("W/", "W/a.frag 3", "W/b.frag 2", "W/c.frag 1"), "W");
		assertEquals("3 shaders \u00b7 a.frag, b.frag, c.frag",
				row("W").detail());
		hold(read("W/"), "W");
		assertEquals("Empty", row("W").detail());
	}

	// A folder made after the last reading is read alone.
	@Test
	public void aFolderReadAloneCountsWhatIsBelowIt() {
		Contents contents = new Contents("W/new", items("W/new/a.frag 1",
				"W/new/in/", "W/new/in/b.frag 1"));
		assertEquals(2, contents.of("W/new").entries.size());
		assertNull(contents.of("W"));
	}

	@Test
	public void fiveThousandFilesInTwoHundredFoldersAreAllCounted() {
		List<String> all = new ArrayList<>();
		for (int f = 0; f < 200; ++f) {
			// Every tenth in the one before it.
			String folder = f % 10 == 9 ? "f" + (f - 1) + "/in" : "f" + f;
			all.add(folder + "/");
			for (int i = 0; i < 25; ++i) {
				all.add(folder + "/s" + i + ".frag " + (f * 25 + i));
			}
		}
		Contents contents = read(all.toArray(new String[0]));
		assertEquals(5000, contents.of("").entries.size());
		assertEquals("f198/in/s24.frag",
				contents.of("").entries.get(0).path());
		assertEquals(25, contents.of("f0").files);
		assertEquals(50, contents.of("f8").files);
	}

	private static String[] water() {
		List<String> items = new ArrayList<>(List.of("Water/",
				"Water/Lakes/", "Water/Rivers/"));
		for (int i = 1; i <= 7; ++i) {
			items.add("Water/w" + i + ".frag " + (100 + i));
		}
		for (int i = 1; i <= 5; ++i) {
			items.add("Water/Lakes/l" + i + ".frag " + i);
		}
		items.add("Water/Rivers/a.frag 1");
		items.add("Water/Rivers/b.frag 2");
		return items.toArray(new String[0]);
	}

	// A folder ends with a slash; a file has its time behind it.
	private static List<OpenProject.Item> items(String... items) {
		List<OpenProject.Item> read = new ArrayList<>();
		for (String item : items) {
			String[] file = item.split(" ");
			boolean folder = item.endsWith("/");
			read.add(new OpenProject.Item(ProjectPath.parse(folder
					? item.substring(0, item.length() - 1)
					: file[0]).value(), folder, folder ? -1 : 10,
					folder ? -1 : Long.parseLong(file[1])));
		}
		return read;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static Contents read(String... items) {
		return new Contents("", items(items));
	}

	private void hold(Contents contents, String... folders) {
		Map<String, Holdings.Held> held = new HashMap<>();
		for (String folder : folders) {
			held.put(folder, Holdings.hold(contents.of(folder), path -> {
				asked.add(path);
				return pictures.get(path);
			}));
		}
		holdings.put(held);
	}

	private Row row(String folder) {
		return holdings.row(folder(folder), null,
				Wording.AT_ZERO);
	}

	private List<String> shown(String folder) {
		List<String> shown = new ArrayList<>();
		for (Row row : row(folder).picture().inside().shown()) {
			shown.add(row.key());
		}
		return shown;
	}

	private static Row folder(String path) {
		return Reading.row(ROOT, new Reading.Entry(path, true, 1));
	}
}
