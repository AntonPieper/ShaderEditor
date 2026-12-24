package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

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

	// Only a name tells a shader, as the heading of its level does.
	@Test
	public void theNumberIsTheOneOfTheHeading() {
		String[] names = {"a.frag", "B.FRAG", "c.glsl", "d.fs", "e.wgsl",
				"f.png", "README.md"};
		List<String> items = new ArrayList<>(List.of("in/"));
		List<Reading.Entry> entries = new ArrayList<>();
		for (String name : names) {
			items.add("in/" + name + " 1");
			entries.add(new Reading.Entry(name, false, 1));
		}
		assertEquals((int) Reading.started().listed(entries).counts(Set.of())
						.get(Row.Group.SHADER),
				read(items.toArray(new String[0])).of("in").entries.size());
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
		assertEquals(List.of("glow/main.frag"), shown("glow"));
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

	@Test
	public void oneShaderShowsItselfThenPassesThenImages() {
		pictures.put("Walk/main.frag", new byte[]{1});
		pictures.put("Walk/b.frag", new byte[]{1});
		hold(read("Walk/", "Walk/a.png 9", "Walk/b.frag 1", "Walk/c.frag 1",
				"Walk/main.frag 1", "Walk/z.jpg 1", "Walk/zz.png 1",
				"Walk/common.glsl 1"), "Walk");
		assertEquals(List.of("Walk/main.frag", "Walk/b.frag", "Walk/a.png",
				"Walk/z.jpg"), shown("Walk"));
		assertEquals("7 files \u00b7 b.frag, a.png, z.jpg",
				row("Walk").detail());
		assertEquals(Row.Kind.IMAGE,
				row("Walk").picture().inside().shown().get(2).kind());
	}

	@Test
	public void aFolderOfShadersIsATileWhetherOneRanOrNot() {
		hold(read("New/", "Never/", "Never/a.frag 1", "One/",
				"One/main.frag 1", "One/a.png 1", "lib/", "lib/a.glsl 1"),
				"New", "Never", "One", "lib");
		// What holds a shader, one that never ran too, is a tile with an
		// empty frame; what holds none is a row.
		assertEquals(true, Tiles.is(row("Never")));
		assertEquals(true, Tiles.is(row("One")));
		assertEquals(List.of(), row("Never").picture().inside().shown());
		holdings.settle();
		assertEquals(true, Tiles.is(row("Never")));
		assertEquals(true, Tiles.is(row("One")));
		assertEquals(false, Tiles.is(row("New")));
		assertEquals(false, Tiles.is(row("lib")));
		// Once one ran, it keeps its place.
		pictures.put("Never/a.frag", new byte[]{1});
		hold(read("Never/", "Never/a.frag 1"), "Never");
		holdings.settle();
		assertEquals(true, Tiles.is(row("Never")));
		assertEquals("Empty", row("New").detail());
		assertEquals("1 shaders \u00b7 a.frag", row("Never").detail());
		assertEquals("2 files \u00b7 a.png", row("One").detail());
		assertEquals("1 files", row("lib").detail());
	}

	// What is read later changes no place and no height.
	@Test
	public void aFolderStaysWhereItStood() {
		pictures.put("Water/w7.frag", new byte[]{1});
		assertEquals(true, Tiles.is(row("Water")));
		assertEquals(true, Tiles.is(row("lib")));
		assertEquals("", row("lib").detail());
		assertEquals("", row("lib").picture().under());
		hold(read("lib/", "lib/a.glsl 1"), "lib");
		assertEquals(true, Tiles.is(row("lib")));
		assertEquals("1 files", row("lib").detail());
		holdings.settle();
		assertEquals(false, Tiles.is(row("lib")));
		// And a row one whose shader ran meanwhile.
		pictures.put("lib/b.frag", new byte[]{1});
		hold(read("lib/", "lib/b.frag 1"), "lib");
		assertEquals(false, Tiles.is(row("lib")));
		assertEquals(List.of("lib/b.frag"), shown("lib"));
		// A folder of a shader is a tile from the next settle.
		holdings.settle();
		assertEquals(true, Tiles.is(row("lib")));
	}

	// Its main.frag's picture is known with the level that lists it.
	@Test
	public void aProjectShowsItsPictureBeforeItIsRead() {
		byte[] png = {1};
		Row row = holdings.row(folder("Walk"), png, false,
				Wording.AT_ZERO);
		assertSame(png, row.picture().inside().shown().get(0).picture().png());
		assertEquals("Walk/main.frag",
				row.picture().inside().shown().get(0).key());
		assertEquals(true, row.picture().inside().one());
		assertEquals("", row.detail());
	}

	// A folder of parts stands under the shaders from the start.
	@Test
	public void inOneShaderAFolderNotReadIsARow() {
		Row row = holdings.row(folder("lib"), null, true,
				Wording.AT_ZERO);
		assertEquals(false, Tiles.is(row));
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
		return holdings.row(folder(folder), null, false,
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
