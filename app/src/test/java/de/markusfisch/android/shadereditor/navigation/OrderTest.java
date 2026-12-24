package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ExamplesTest;

public class OrderTest {
	private static final Level ROOT = Level.root("library");

	private static List<Listing.Section> list(Level level, Order order,
			List<Reading.Entry> entries, Readme.Links readme,
			List<Row> mounts, List<Row> places) {
		return FolderListing.sections(new FolderListing.Facts(level, order,
				Reading.started().listed(entries), Map.of(), null, null,
				null, readme, List.of(), null, (key, name) -> null, true,
				Set.of(""), Set.of(), Set.of(), Set.of(), Set.of(),
				Set.of(), mounts, places, null), Wording.AT_ZERO);
	}

	private static Row place(String name, long time) {
		return new Row(name, Row.Kind.FOLDER, Face.of(Row.Kind.FOLDER, name,
				null), name, "Downloads", time, Level.root(name),
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	// Newer than the folder.
	private static List<Reading.Entry> shadersAnd(int count, String folder) {
		List<Reading.Entry> entries = new ArrayList<>();
		entries.add(new Reading.Entry(folder, true, 5));
		for (int i = 0; i < count; ++i) {
			entries.add(new Reading.Entry("s" + i + ".frag", false, 100 + i));
		}
		return entries;
	}

	private static List<String> names(List<Row> rows) {
		return rows.stream().map(Row::name).toList();
	}

	// However many newer shaders lie beside them.
	@Test
	public void whereAFolderIsChosenTheFoldersAreFirst() {
		Row mount = Explore.block(Explore.EXAMPLES, "Examples", "Official",
				null, Level.root("examples"), List.of());
		List<Reading.Entry> entries = shadersAnd(250, "textures");
		entries.add(new Reading.Entry("main.frag", false, 500));
		entries.add(new Reading.Entry("Clouds", true, 1));
		List<Row> places = List.of(place("Sky", 6));
		for (List<Row> mounts : List.of(List.<Row>of(), List.of(mount))) {
			Listing listing = new Listing("ShaderEditor", null, false, true,
					Listing.Bar.NEW, list(ROOT, Order.FOLDERS, entries,
					Readme.Links.NONE, mounts, places), null);
			List<Item> items = FolderChoice.items(listing, ROOT,
					key -> null, null, null, null);
			items.removeIf(item -> item.row() == null);
			assertEquals(List.of("Clouds", "Sky", "textures", "main.frag"),
					items.subList(0, 4).stream()
							.map(item -> item.row().name()).toList());
			assertEquals(Tap.ENTER, items.get(2).tap());
			assertEquals(Tap.NOTHING, items.get(3).tap());
		}
	}

	// The oldest of all stands at the end of the page, and is counted.
	@Test
	public void whatWasOpenedElsewhereIsNeverBehindShowMore() {
		List<Row> rows = list(ROOT, Order.CHANGED, shadersAnd(250, "old"),
				Readme.Links.NONE, List.of(), List.of(place("Sky", 1),
						place("New", 999))).get(0).rows();
		assertEquals("New", rows.get(0).name());
		assertEquals("Sky", rows.get(Reading.PAGE + 1).name());
		Row more = rows.get(Reading.PAGE + 2);
		assertEquals(Row.Kind.MORE, more.kind());
		assertEquals(String.format(Wording.AT_ZERO.shownOf(),
				Reading.PAGE + 2, 253), more.detail());
	}

	// As if it were an entry: names and times that are equal, missing or
	// differ in case, in every order.
	@Test
	public void aPlaceStandsWhereAFolderWould() {
		String[] names = {"a.frag", "A.frag", "b", "B", "main.frag", "x.md",
				"z.png", "\u00e4.frag", "Main.frag", "c.frag"};
		long[] times = {-1, 0, 1, 1, 2, Long.MAX_VALUE};
		Random random = new Random(1);
		for (int run = 0; run < 3_000; ++run) {
			List<String> free = new ArrayList<>(List.of(names));
			Collections.shuffle(free, random);
			List<Reading.Entry> all = new ArrayList<>();
			for (String name : free.subList(0, random.nextInt(10))) {
				all.add(new Reading.Entry(name, !name.equals("main.frag") &&
						random.nextInt(3) == 0,
						times[random.nextInt(times.length)]));
			}
			Order order = Order.values()[run % Order.values().length];
			Reading.Entry place = new Reading.Entry("place", true,
					times[random.nextInt(times.length)]);
			List<Row> rows = new ArrayList<>();
			for (Reading.Entry entry : order.sort(all, "main.frag")) {
				rows.add(Reading.row(ROOT, entry));
			}
			order.insert(rows, Reading.row(ROOT, place), "main.frag");
			all.add(place);
			assertEquals(order.sort(all, "main.frag").stream()
					.map(Reading.Entry::name).toList(), names(rows));
		}
	}

	// Without a heading of its own; what it does not link follows.
	@Test
	public void theExamplesOfASubjectKeepTheOrderOfItsReadme()
			throws IOException {
		File subject = new File(ExamplesTest.folder(), "First steps");
		List<Reading.Entry> entries = new ArrayList<>();
		Set<String> names = new HashSet<>();
		for (String name : new String[]{"Another", "GLES 3", "Loop", "Plot",
				"Shapes", "Texture", "Touch"}) {
			entries.add(new Reading.Entry(name, true));
			names.add(name);
		}
		Readme.Links links = Readme.links(new String(Files.readAllBytes(
				new File(subject, "README.md").toPath()),
				StandardCharsets.UTF_8), names);
		for (Order order : Order.values()) {
			List<Listing.Section> sections = Explore.level(list(ROOT.enter(
					"First steps"), order, entries, links, List.of(),
					List.of()), links.lines().keySet(), false, null,
					Map.of(), "Folders", "All");
			assertEquals(1, sections.size());
			assertEquals(List.of("Shapes", "Loop", "Touch", "Texture",
					"Plot", "GLES 3", "Another"),
					names(sections.get(0).rows()));
		}
	}
}
