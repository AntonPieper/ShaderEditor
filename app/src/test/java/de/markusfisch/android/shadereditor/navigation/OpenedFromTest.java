package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class OpenedFromTest {
	private static final Level ROOT = Level.root("lib");

	private static Row row(String key, Row.Kind kind) {
		return new Row(key, kind, Row.Picture.of(Row.Picture.Icon.FILE),
				key, null, 0, null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	private static Row project(String key) {
		Row.Picture picture = Row.Picture.of(Row.Picture.Icon.FOLDER)
				.with(null, new Row.Inside(true, true,
						key + "/main.frag", List.of()));
		return new Row(key, Row.Kind.FOLDER, picture, key, null, 0,
				ROOT.enter(key), EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	private static OpenedFrom.Entry entry(String path) {
		return new OpenedFrom.Entry("lib", path);
	}

	private static OpenedFrom folder(List<Row> rows, String open) {
		return OpenedFrom.of(OpenedFrom.Kind.FOLDER, "Water", rows, ROOT,
				List.of(), Item.Place.of(ROOT, open, List.of()));
	}

	// Only shaders stand in the list, in the order the rows had; a shader
	// of several parts is one, by its main.frag.
	@Test
	public void onlyShadersStandInTheListInTheirOrder() {
		OpenedFrom from = folder(List.of(row("a.frag", Row.Kind.SHADER),
				row("tex.png", Row.Kind.IMAGE),
				project("Ink"),
				row("More", Row.Kind.MORE),
				row("b.frag", Row.Kind.SHADER),
				new Row("sub", Row.Kind.FOLDER,
						Row.Picture.of(Row.Picture.Icon.FOLDER), "sub", null,
						0, ROOT.enter("sub"), EnumSet.noneOf(Row.Mark.class),
						EnumSet.noneOf(Row.Action.class))), "b.frag");

		assertNotNull(from);
		assertEquals(OpenedFrom.Kind.FOLDER, from.kind());
		assertEquals("Water", from.label());
		assertEquals(List.of(entry("a.frag"), entry("Ink/main.frag"),
				entry("b.frag")), from.entries());
	}

	// A shader that is not among the rows is in no list.
	@Test
	public void aShaderNotAmongTheRowsHasNoList() {
		assertNull(folder(List.of(row("a.frag", Row.Kind.SHADER)),
				"other.frag"));
	}

	// A row of a folder opened from elsewhere is its own folder's file.
	@Test
	public void aMountedRowIsAFileOfItsOwnFolder() {
		Row mount = new Row("m", Row.Kind.FOLDER,
				Row.Picture.of(Row.Picture.Icon.FOLDER), "m", null, 0,
				Level.root("other"), EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
		List<Row> mounts = List.of(mount);
		OpenedFrom from = OpenedFrom.of(OpenedFrom.Kind.SEARCH, "rain",
				List.of(row("m/x.frag", Row.Kind.SHADER),
						row("y.frag", Row.Kind.SHADER)), ROOT, mounts,
				Item.Place.of(ROOT, "m/x.frag", mounts));

		assertEquals(List.of(new OpenedFrom.Entry("other", "x.frag"),
				entry("y.frag")), from.entries());
	}

	// A list of thousands keeps a window around the shader opened, which
	// is always in it, whatever end it is near.
	@Test
	public void aLongListKeepsAWindowAroundTheShaderOpened() {
		List<OpenedFrom.Entry> all = new ArrayList<>();
		for (int i = 0; i < 3000; ++i) {
			all.add(entry("s" + i + ".frag"));
		}
		for (int at : new int[]{0, 1, 1500, 2998, 2999}) {
			OpenedFrom from = OpenedFrom.of(OpenedFrom.Kind.ALL, null, all,
					Item.Place.file("lib", "s" + at + ".frag"));

			assertEquals(OpenedFrom.MOST, from.entries().size());
			assertEquals(true, from.entries().contains(all.get(at)));
			// In their order.
			int first = all.indexOf(from.entries().get(0));
			assertEquals(all.subList(first, first + OpenedFrom.MOST),
					from.entries());
		}
	}

	// A list that fits is kept whole.
	@Test
	public void aFolderOf300IsKeptWhole() {
		List<OpenedFrom.Entry> all = new ArrayList<>();
		for (int i = 0; i < 300; ++i) {
			all.add(entry("s" + i + ".frag"));
		}

		assertEquals(all, OpenedFrom.of(OpenedFrom.Kind.RECENT, null, all,
				Item.Place.file("lib", "s299.frag")).entries());
	}

	private static Contents contents(String... files) {
		List<OpenProject.Item> items = new ArrayList<>();
		for (String file : files) {
			items.add(new OpenProject.Item(ProjectPath.parse(file).value(),
					false, 100, 5));
		}
		return new Contents("", items);
	}

	// What went since is left out where the place was read, the others
	// stay in their order, and the shader in the editor stays whatever the
	// files say. A place that was not read stands as it was.
	@Test
	public void whatWentIsLeftOutAndTheOpenOneStays() {
		OpenedFrom from = folder(List.of(row("a.frag", Row.Kind.SHADER),
				row("b.frag", Row.Kind.SHADER),
				row("c.frag", Row.Kind.SHADER),
				row("d.frag", Row.Kind.SHADER)), "c.frag");
		Map<String, Set<String>> there = from.read(
				Map.of("lib", contents("a.frag", "d.frag", "e.frag")));

		assertEquals(Set.of("a.frag", "d.frag", "e.frag"), there.get("lib"));
		assertEquals(List.of(entry("a.frag"), entry("c.frag"),
						entry("d.frag")),
				from.left(there, entry("c.frag")));
		assertEquals(from.entries(),
				from.left(from.read(Map.of()), entry("c.frag")));
		assertEquals(List.of(entry("c.frag")),
				from.left(Map.of("lib", Set.of()), entry("c.frag")));
	}

	// What is kept reads back the same, also across a line end in the
	// words of a search, and what cannot be kept is left out.
	@Test
	public void theListReadsBackAsItWasKept() {
		OpenedFrom from = OpenedFrom.of(OpenedFrom.Kind.SEARCH, "two\nwords",
				List.of(row("a b/\u00e4.frag", Row.Kind.SHADER),
						row("bad\nname.frag", Row.Kind.SHADER),
						row("c.frag", Row.Kind.SHADER)), ROOT, List.of(),
				Item.Place.of(ROOT, "c.frag", List.of()));

		assertEquals("two words", from.label());
		assertEquals(List.of(entry("a b/\u00e4.frag"), entry("c.frag")),
				from.entries());
		assertEquals(from, OpenedFrom.decode(OpenedFrom.encode(from)));
		assertNull(OpenedFrom.decode(OpenedFrom.encode(null)));
	}

	// Text that says nothing a list can come back to is no list.
	@Test
	public void whatCannotBeReadIsNoList() {
		for (String text : new String[]{null, "", "FOLDER", "NOWHERE\u001f",
				"FOLDER\u001f\u001elib\u001f", "FOLDER\u001f\u001eonly"}) {
			assertNull(String.valueOf(text), OpenedFrom.decode(text));
		}
	}

	// A tap in Recent on the first level, the file lies two deep: the
	// drawer comes back to the level tapped on, for that file only, and
	// the level is kept with the list.
	@Test
	public void theLevelTappedOnIsComeBackToForItsShaderOnly() {
		Item.Place deep = Item.Place.file("lib", "Water/a.frag");
		OpenedFrom from = OpenedFrom.of(OpenedFrom.Kind.RECENT, null,
				List.of(entry("Water/a.frag"), entry("b.frag")), deep)
				.at(ROOT);

		assertEquals(ROOT, from.comeback(deep));
		assertNull(from.comeback(Item.Place.file("lib", "c.frag")));
		assertEquals(from, OpenedFrom.decode(OpenedFrom.encode(from)));
		assertNull(OpenedFrom.of(OpenedFrom.Kind.SEARCH, "a",
				List.of(entry("Water/a.frag")), deep).comeback(deep));
	}

	// The list of a subject has the shaders of other people at their
	// places. None of them is a file there, so what was read of the
	// examples says nothing of them; and the level is come back to.
	@Test
	public void theShadersOfOtherPeopleStandInTheListOfASubject() {
		Level water = Level.root("ex").enter("Water");
		List<Row> rows = List.of(row("Water/Rain/main.frag",
						Row.Kind.SHADER),
				Others.row("mira/tide", "Low tide", "by mira", true, true),
				row("Water/Sea/main.frag", Row.Kind.SHADER));
		Item.Place open = Item.Place.of(water, rows.get(1).key(), List.of());
		OpenedFrom from = OpenedFrom.of(OpenedFrom.Kind.EXPLORE, "Water",
				rows, water, List.of(), open).at(water);
		OpenedFrom.Entry tide = new OpenedFrom.Entry(Others.PLACE,
				"mira/tide");

		assertEquals(Others.place("mira/tide"), open);
		assertEquals(tide, from.entries().get(1));
		assertEquals(water, from.comeback(open));
		assertEquals(from, OpenedFrom.decode(OpenedFrom.encode(from)));
		assertEquals(List.of(from.entries().get(0), tide), from.left(
				Map.of("ex", Set.of("Water/Rain/main.frag")),
				from.entries().get(0)));
	}

	// The first level lists the three changed last under Recent and the
	// loose shaders below its folders: Probe stands in both. A tap on the
	// one in Recent is in the list of all by last change; a tap on the
	// loose one is in the level's own, which has Probe once.
	@Test
	public void aTapInRecentOfALevelWithLooseShadersIsInRecent() {
		List<OpenProject.Item> files = new ArrayList<>();
		files.add(new OpenProject.Item(ProjectPath.parse("Walk").value(),
				true, 0, 0));
		for (String file : new String[]{"Probe.frag 10", "Walk/b.frag 9",
				"Walk/a.frag 8", "loose.frag 1"}) {
			String[] parts = file.split(" ");
			files.add(new OpenProject.Item(
					ProjectPath.parse(parts[0]).value(), false, 100,
					Long.parseLong(parts[1])));
		}
		Latest latest = Latest.of(new Contents("", files));
		Listing listing = new Listing(null, null, false, false, null,
				List.of(new Listing.Section("Recent", -1, false, false,
								List.of(row("Probe.frag", Row.Kind.SHADER),
										row("Walk/b.frag", Row.Kind.SHADER)),
								"All 4"),
						new Listing.Section("Files",
								List.of(row("Probe.frag", Row.Kind.SHADER),
										row("loose.frag", Row.Kind.SHADER)))),
				null);
		List<Item> items = new ArrayList<>(Item.of(listing, ROOT, null, null,
				new HashSet<>()));
		Item inRecent = null;
		Item loose = null;
		for (Item item : items) {
			if (item.row() != null && item.row().key().equals("Probe.frag")) {
				if (inRecent == null) {
					inRecent = item;
				} else {
					loose = item;
				}
			}
		}
		assertNotNull(loose);

		OpenedFrom recent = OpenedFrom.tapped(inRecent, ROOT,
				listing.rows(false), List.of(), latest, false, "Lib", null);
		OpenedFrom own = OpenedFrom.tapped(loose, ROOT, listing.rows(false),
				List.of(), latest, false, "Lib", null);

		assertEquals(OpenedFrom.Kind.RECENT, recent.kind());
		assertEquals(List.of(entry("Probe.frag"), entry("Walk/b.frag"),
				entry("Walk/a.frag"), entry("loose.frag")), recent.entries());
		assertEquals(OpenedFrom.Kind.FOLDER, own.kind());
		assertEquals("Lib", own.label());
		assertEquals(List.of(entry("Probe.frag"), entry("loose.frag")),
				own.entries());
	}
}
