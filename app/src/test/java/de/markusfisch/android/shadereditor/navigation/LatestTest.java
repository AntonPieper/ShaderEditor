package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** My shaders by when they were changed, wherever they lie. */
public class LatestTest {
	private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
	private static final Level ROOT = Level.root("abcd1234");

	// Sunday, the 20th of December 2026, at noon.
	private static final long SUNDAY = at(UTC, 2026, Calendar.DECEMBER, 20,
			12);

	private static long at(TimeZone zone, int year, int month, int day,
			int hour) {
		Calendar calendar = Calendar.getInstance(zone, Locale.US);
		calendar.clear();
		calendar.set(year, month, day, hour, 0, 0);
		return calendar.getTimeInMillis();
	}

	private static Contents.Entry entry(String path, long changed) {
		return new Contents.Entry(path, false, changed);
	}

	private static List<String> lines(Latest latest, long now, TimeZone zone,
			int firstDay) {
		List<String> lines = new ArrayList<>();
		for (Listing.Section section : latest.sections(100, firstDay,
				Map.of(), new Wording(now, zone), "", "")) {
			lines.add(section.heading());
			for (Row row : section.rows()) {
				lines.add(row.name() + " | " + row.detail());
			}
		}
		return lines;
	}

	private static Latest latest(Contents.Entry... entries) {
		List<Contents.Entry> all = new ArrayList<>(List.of(entries));
		all.sort((a, b) -> Long.compare(b.changed(), a.changed()));
		return new Latest(all);
	}

	private static final long HOUR = 3_600_000L;
	private static final long DAY = 24 * HOUR;

	@Test
	public void theWeekBeginsAsTheRegionSaysIt() {
		Latest latest = latest(entry("Water/a.frag", SUNDAY - DAY),
				entry("b.frag", SUNDAY - 6 * DAY),
				entry("c.frag", SUNDAY - 7 * DAY));
		// Where the week begins on Sunday, today is its first day.
		assertEquals(List.of("Last week", "a.frag | Sat, in Water",
						"b.frag | Mon", "c.frag | Sun"),
				lines(latest, SUNDAY, UTC, Calendar.SUNDAY));
		// And this week where it begins on Monday; Sunday the 13th not.
		assertEquals(List.of("This week", "a.frag | Sat, in Water",
						"b.frag | Mon", "Last week", "c.frag | Sun"),
				lines(latest, SUNDAY, UTC, Calendar.MONDAY));
	}

	@Test
	public void aWeekEndsAtMidnightAndTheNextOneBegins() {
		Latest latest = latest(entry("a.frag", SUNDAY - 11 * HOUR));
		// Sunday 01:00, seen before the week turns and after.
		long before = at(UTC, 2026, Calendar.DECEMBER, 20, 23);
		assertEquals(List.of("This week", "a.frag | Today"),
				lines(latest, before, UTC, Calendar.MONDAY));
		assertEquals(List.of("Last week", "a.frag | Sun"),
				lines(latest, before + 2 * HOUR, UTC, Calendar.MONDAY));
	}

	@Test
	public void monthsComeAfterTheWeeksAndSayTheirYearWhenItIsAnotherOne() {
		Latest latest = latest(
				entry("now.frag", SUNDAY),
				entry("Old/march.frag", at(UTC, 2026, Calendar.MARCH, 5, 9)),
				entry("Old/dec.frag", at(UTC, 2026, Calendar.DECEMBER, 1, 9)),
				entry("two.frag", at(UTC, 2025, Calendar.NOVEMBER, 2, 9)));
		assertEquals(List.of("This week", "now.frag | Today", "December",
						"dec.frag | Dec 1, in Old", "March",
						"march.frag | Mar 5, in Old", "November 2025",
						"two.frag | Nov 2"),
				lines(latest, SUNDAY, UTC, Calendar.SUNDAY));
	}

	@Test
	public void theTurnOfAYearIsTheTurnOfAMonth() {
		long january = at(UTC, 2027, Calendar.JANUARY, 2, 12);
		Latest latest = latest(
				entry("a.frag", at(UTC, 2026, Calendar.DECEMBER, 23, 9)),
				entry("b.frag", at(UTC, 2026, Calendar.DECEMBER, 5, 9)),
				entry("c.frag", at(UTC, 2027, Calendar.JANUARY, 1, 9)));
		assertEquals(List.of("This week", "c.frag | Fri", "Last week",
						"a.frag | Wed", "December 2026", "b.frag | Dec 5"),
				lines(latest, january, UTC, Calendar.MONDAY));
	}

	@Test
	public void theZoneTellsWhatDayItWas() {
		// Sunday 20:00 UTC; it is 01:00 on Monday in UTC when asked.
		Latest latest = latest(entry("a.frag", at(UTC, 2026,
				Calendar.DECEMBER, 20, 20)));
		long asked = at(UTC, 2026, Calendar.DECEMBER, 21, 1);
		assertEquals(List.of("This week", "a.frag | Sun"),
				lines(latest, asked, UTC, Calendar.SUNDAY));
		// Where it is still Sunday, it was today.
		assertEquals(List.of("This week", "a.frag | Today"), lines(latest,
				asked, TimeZone.getTimeZone("America/Los_Angeles"),
				Calendar.SUNDAY));
	}

	@Test
	public void aTimeInTheFutureIsNowAndNoTimeComesLast() {
		Latest latest = latest(entry("far.frag", SUNDAY + 400 * DAY),
				entry("Lib/none.frag", 0), entry("a.frag", SUNDAY - DAY));
		assertEquals(List.of("This week", "far.frag | Today", "Last week",
						"a.frag | Sat", "No date", "none.frag | in Lib"),
				lines(latest, SUNDAY, UTC, Calendar.SUNDAY));
	}

	@Test
	public void aShaderWithPartsIsOneCalledAsItsFolderIs() {
		Contents contents = read("P/", "P/main.frag 5", "P/a.frag 9",
				"P/b.frag 2", "Water/", "Water/L/", "Water/L/main.frag 3",
				"Water/w.frag 4");
		Latest latest = Latest.of(contents);
		assertEquals(3, latest.all().size());
		List<Row> rows = latest.firstRows(Map.of(), new Wording(SUNDAY, UTC));
		assertEquals(List.of("P", "w.frag", "L"), names(rows));
		// A folder that is one shader says what its row in a folder says,
		// loose or not.
		assertEquals("3 files", rows.get(0).detail());
		assertEquals("in Water", rows.get(1).detail());
		assertEquals("1 files", rows.get(2).detail());
		assertEquals("P/main.frag", rows.get(0).key());
		assertEquals(Row.Kind.SHADER, rows.get(0).kind());
		assertTrue(Tiles.is(rows.get(0)));
	}

	// The first level lists both: the folder and its shader say one thing,
	// what lies deeper, in lib/ or with a hidden name counted in or not.
	@Test
	public void aShaderWithPartsSaysWhatItsFoldersRowSays() {
		Wording words = new Wording(SUNDAY, UTC);
		Contents contents = read("P/", "P/main.frag 5", "P/.hidden 1",
				"P/lib/", "P/lib/n/", "P/lib/n/n.glsl 1", "glow/",
				"glow/main.frag 4", "glow/glow.glsl 3", "one/",
				"one/main.frag 2");
		List<String> said = new ArrayList<>();
		for (Row row : Latest.of(contents).firstRows(Map.of(), words)) {
			Holdings holdings = new Holdings();
			holdings.put(Map.of(row.name(), Holdings.hold(
					contents.of(row.name()), path -> null)));
			assertEquals(row.name(), holdings.row(new Row(row.name(),
							Row.Kind.FOLDER, row.picture(), row.name(), null, 0,
							null, row.marks(), row.actions()), null, words)
							.picture().under(), row.detail());
			said.add(row.name() + ": " + row.detail());
		}
		assertEquals(List.of("P: 3 files", "glow: Library", "one: 1 files"),
				said);
	}

	// Its folder's name ends as no shader's does: the sign is its main
	// shader's, the empty frame of one that never ran, not that of a file.
	@Test
	public void aShaderWithPartsThatNeverRanStandsAsAShader() {
		Latest latest = Latest.of(read("ctl/", "ctl/main.frag 5",
				"ctl/a.glsl 2", "a.frag 1"));
		Wording words = new Wording(SUNDAY, UTC);
		List<Row> rows = new ArrayList<>(latest.firstRows(Map.of(), words));
		rows.addAll(latest.sections(100, 0, Map.of(), words, "", "")
				.get(0).rows());
		for (Row row : rows) {
			assertTrue(row.name(), row.picture().frame());
			assertEquals(row.name(), Row.Picture.Spoken.SHADER_NOT_RUN,
					row.picture().spoken());
		}
	}

	@Test
	public void itShowsTheThreeChangedLastOfNoneToFour() {
		for (int count = 0; count <= 4; ++count) {
			List<String> items = new ArrayList<>(List.of("F/"));
			for (int i = 0; i < count; ++i) {
				items.add("F/s" + i + ".frag " + (i + 1));
			}
			Latest latest = Latest.of(read(items.toArray(new String[0])));
			assertEquals(Math.min(count, 3), latest.first().size());
			assertEquals(count > 0, latest.inFolder());
			if (count == 4) {
				assertEquals("F/s3.frag", latest.first().get(0).path());
			}
		}
	}

	@Test
	public void itStandsOnlyWhereAFolderHoldsAShader() {
		assertFalse(Latest.of(read("a.frag 1", "b.frag 2")).inFolder());
		assertFalse(Latest.of(read("a.frag 1", "empty/", "lib/",
				"lib/x.png 3")).inFolder());
		assertTrue(Latest.of(read("a.frag 1", "P/", "P/main.frag 2"))
				.inFolder());
	}

	// What the folders say and what the level says add up.
	@Test
	public void allShadersIsWhatTheFoldersAndWhatIsLooseAdd() {
		Contents contents = read("a.frag 1", "b.frag 2", "W/", "W/L/",
				"W/w.frag 3", "W/L/l.frag 4", "W/L/m.frag 5", "P/",
				"P/main.frag 6", "P/p.frag 7", "E/", "lib/", "lib/g.glsl 8");
		// Two loose, three in W and its folder, a project is one.
		assertEquals(3, contents.of("W").entries.size());
		assertEquals(0, contents.of("E").entries.size());
		assertEquals(2 + 3 + 1 + 0 + contents.of("lib").entries.size(),
				Latest.of(contents).all().size());
	}

	// The place itself is no shader, whatever lies loose in it: all are in
	// it by time, and its main.frag is a file like the others, no image is.
	@Test
	public void aLooseMainIsOneShaderOfMany() {
		Latest latest = Latest.of(read("A.frag 1", "main.frag 3",
				"tex.png 8", "T/", "T/z.frag 9", "P/", "P/main.frag 2",
				"P/p.frag 4"));
		List<String> rows = new ArrayList<>();
		for (Contents.Entry entry : latest.all()) {
			Row row = Latest.row(entry, null, latest.line(entry, null,
					new Wording(SUNDAY, UTC)));
			rows.add(row.name() + " | " + row.detail() + " | " + row.kind());
		}
		assertEquals(List.of("z.frag | in T | TEXT",
				"P | 2 files | SHADER", "main.frag | null | TEXT",
				"A.frag | null | TEXT"), rows);
	}

	@Test
	public void aLaterReadingStandsOnlyWhenNobodySeesTheRest() {
		Holdings holdings = new Holdings();
		assertNull(holdings.latest());
		Latest first = Latest.of(read("F/", "F/a.frag 1"));
		Latest second = Latest.of(read("F/", "F/a.frag 1", "F/b.frag 2"));
		holdings.put(first, Map.of(), false);
		assertSame(first, holdings.latest());
		// A save while it is in view.
		holdings.put(second, Map.of(), false);
		assertSame(first, holdings.latest());
		assertSame(first, holdings.wanted(second));
		holdings.settle();
		assertSame(second, holdings.latest());
	}

	@Test
	public void theFirstLevelKeepsItsPlaceUntilItIsRead() {
		Holdings holdings = new Holdings();
		List<Reading.Entry> folder = List.of(
				new Reading.Entry("F", true, 1),
				new Reading.Entry("a.frag", false, 1));
		Listing.Section waiting = recent(holdings, folder, true);
		assertEquals("Recent", waiting.heading());
		assertEquals(3, waiting.rows().size());
		assertNull(waiting.link());
		assertEquals(Tap.NOTHING, Item.of(new Listing(null, null, false,
						false, Listing.Bar.NEW, List.of(waiting), null), ROOT,
				null, null, Set.of()).get(1).tap());
		// No folder, no place.
		assertNull(recent(holdings, List.of(folder.get(1)), true));
		// Read: the same three places, now what they are, and the way on.
		holdings.put(Latest.of(read("F/", "F/a.frag 1", "b.frag 2")),
				Map.of(), false);
		Listing.Section read = recent(holdings, folder, true);
		assertEquals(2, read.rows().size());
		assertEquals("All 2", read.link());
		// Not where no folder holds a shader, nor beside other levels.
		holdings.settle();
		holdings.put(Latest.of(read("F/", "b.frag 2")), Map.of(), false);
		assertNull(recent(holdings, folder, true));
		holdings.settle();
		assertNull(recent(holdings, folder, false));
	}

	// What was saved here is known before it is read again, and stands
	// first the next time the drawer is seen, in its folder's tile too.
	@Test
	public void aSaveIsKnownBeforeTheNextReading() {
		List<OpenProject.Item> items = items("A/", "A/b/", "A/b/x.frag 1",
				"A/y.frag 5", "z.frag 3");
		assertEquals("A/y.frag", Latest.of(new Contents("", items))
				.first().get(0).path());
		Contents told = Contents.told("", items, Map.of(), Map.of("A/b/x.frag", 9L));
		assertEquals("A/b/x.frag", Latest.of(told).first().get(0).path());
		assertEquals("A/b/x.frag", told.of("A").entries.get(0).path());
		// An older time is the reading's own.
		assertEquals("A/y.frag", Latest.of(Contents.told("", items, Map.of(),
				Map.of("A/b/x.frag", 2L))).first().get(0).path());
		// A part of a project is the project's change.
		Contents project = Contents.told("", items("P/", "P/main.frag 1",
				"P/glow.frag 1", "q.frag 4"), Map.of(), Map.of("P/glow.frag", 8L));
		assertEquals("P/main.frag",
				Latest.of(project).first().get(0).path());
	}

	// A save is told only until a walk that began after it has seen it.
	@Test
	public void aWalkForgetsTheSavesBeforeItBegan() {
		Map<String, Long> touched = new HashMap<>();
		touched.put("old.frag", 100L);
		touched.put("since.frag", 200L);
		Contents.forgetSaves(touched, 200L);
		assertEquals(Map.of("since.frag", 200L), touched);
		// X saved, deleted, and an older Y renamed to X: X has its own time.
		List<OpenProject.Item> items = items("x.frag 1");
		assertEquals(1L, Contents.told("", items, Map.of(), touched).of("")
				.entries.get(0).changed());
	}

	@Test
	public void whatTheUserDidStandsAtOnce() {
		Holdings holdings = new Holdings();
		Latest first = Latest.of(read("F/", "F/a.frag 1"));
		Latest second = Latest.of(read("F/", "F/a.frag 1", "F/b.frag 2"));
		holdings.put(first, Map.of(), false);
		assertSame(first, holdings.latest());
		holdings.put(second, Map.of(), true);
		assertSame(second, holdings.latest());
	}

	@Test
	public void aShaderComingNewAmongTheFirstHasItsPictureRead() {
		Latest standing = Latest.of(read("F/", "F/a.frag 1", "F/b.frag 2",
				"F/c.frag 3", "F/d.frag 4"));
		Latest read = Latest.of(read("F/", "F/a.frag 1", "F/b.frag 2",
				"F/c.frag 3", "F/d.frag 4", "F/x.frag 9"));
		List<String> paths = new ArrayList<>();
		for (Contents.Entry entry : Latest.wanted(standing, read,
				Latest.FIRST)) {
			paths.add(entry.path());
		}
		assertTrue(paths.contains("F/x.frag"));
		assertTrue(paths.contains("F/d.frag"));
		assertTrue(paths.contains("F/c.frag"));
	}

	@Test
	public void showMoreIsKeptUntilTheLevelIsLeft() {
		Holdings holdings = new Holdings();
		holdings.more();
		holdings.settle();
		assertEquals(2 * Latest.PAGE, holdings.shown());
		holdings.collapse();
		assertEquals(Latest.PAGE, holdings.shown());
	}

	// The shader of Recent is the one of its folder: its menu, marks and
	// warning; two folders deep, where that folder can be changed.
	@Test
	public void aShaderOfRecentIsDressedAsItsFolderDressesIt() {
		Holdings holdings = new Holdings();
		holdings.putChanges(Set.of("A/b"), Set.of("A/b"));
		Row deep = Latest.row(new Contents.Entry("A/b/x.frag", false, 5),
				null, "in A/b");
		Row project = Latest.row(new Contents.Entry("A/P/main.frag", false,
				5), null, "main.frag");
		Row loose = Latest.row(new Contents.Entry("z.frag", false, 5), null,
				null);
		List<Row> dressed = FolderListing.dress(facts(holdings,
				"A/b/x.frag", Set.of("A/b/x.frag")), List.of(deep, project,
				loose));
		assertEquals(Set.of(Row.Action.RUN, Row.Action.RENAME,
				Row.Action.MOVE, Row.Action.SAVE_COPY, Row.Action.DELETE),
				dressed.get(0).actions());
		assertEquals(Set.of(Row.Mark.WALLPAPER, Row.Mark.UNSAVED),
				dressed.get(0).marks());
		assertEquals(Row.Picture.Icon.WARNING,
				dressed.get(0).picture().icon());
		assertEquals(Row.Kind.TEXT, dressed.get(0).kind());
		assertEquals(Set.of(Row.Action.RUN), dressed.get(1).actions());
		// The root was read and can be changed, its files not moved.
		assertEquals(Set.of(Row.Action.RUN, Row.Action.RENAME,
				Row.Action.SAVE_COPY, Row.Action.DELETE),
				dressed.get(2).actions());
		assertEquals(ROOT.enter("A").enter("b"),
				Item.Place.file("abcd1234", "A/b/x.frag").level());
	}

	private static FolderListing.Facts facts(Holdings holdings,
			String special, Set<String> unsaved) {
		return new FolderListing.Facts(ROOT,
				Reading.started(), Map.of(), special == null ? null
						: new Shown(ProjectPath.of(special), null, false),
				null, null,
				List.of(), List.of(), null, (key, name) -> true, true,
				Set.of(""), Set.of(), unsaved, Set.of(), Set.of(),
				unsaved, List.of(), List.of(), holdings);
	}

	private static Listing.Section recent(Holdings holdings,
			List<Reading.Entry> entries, boolean first) {
		List<Row> mounts = first
				? List.of(Reading.row(ROOT, new Reading.Entry("Examples",
				true, 1)))
				: List.of();
		for (Listing.Section section : FolderListing.sections(
				new FolderListing.Facts(ROOT,
						Reading.started().listed(entries), Map.of(), null,
						null, null, List.of(), List.of(), null,
						(key, name) -> true, true, Set.of(""), Set.of(),
						Set.of(), Set.of(), Set.of(), Set.of(), mounts,
						List.of(), holdings),
				Wording.AT_ZERO)) {
			if ("Recent".equals(section.heading())) {
				return section;
			}
		}
		return null;
	}

	@Test
	public void thePathAndTheLevelNameTheAllLevel() {
		Level all = ROOT.enter(Level.ALL);
		assertTrue(all.isAll());
		assertFalse(ROOT.isAll());
		assertEquals(all, Level.of(all.name()));
		assertEquals(List.of("ShaderEditor", "All shaders"),
				Crumb.names(Crumb.path(all, "ShaderEditor", null,
						"All shaders")));
	}

	@Test
	public void fiveThousandAreGroupedAndOnlyAPageIsRead() {
		List<Contents.Entry> all = new ArrayList<>();
		for (int i = 0; i < 5000; ++i) {
			all.add(entry("F" + i % 20 + "/s" + i + ".frag",
					SUNDAY - i * 3 * HOUR));
		}
		Latest latest = new Latest(all);
		List<Listing.Section> sections = latest.sections(Latest.PAGE, 0,
				new HashMap<>(), new Wording(SUNDAY, UTC), "More", "%d/%d");
		int rows = 0;
		for (Listing.Section section : sections) {
			rows += section.rows().size();
		}
		assertEquals(Latest.PAGE + 1, rows);
		List<Row> last = sections.get(sections.size() - 1).rows();
		assertEquals(Row.Kind.MORE, last.get(last.size() - 1).kind());
	}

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

	private static List<String> names(List<Row> rows) {
		List<String> names = new ArrayList<>();
		for (Row row : rows) {
			names.add(row.name());
		}
		return names;
	}

	private static Contents read(String... items) {
		List<OpenProject.Item> read = new ArrayList<>();
		for (String item : items) {
			String[] file = item.split(" ");
			boolean folder = item.endsWith("/");
			read.add(new OpenProject.Item(ProjectPath.parse(folder
					? item.substring(0, item.length() - 1)
					: file[0]).value(), folder, folder ? -1 : 10,
					folder ? -1 : Long.parseLong(file[1])));
		}
		return new Contents("", read);
	}

	@Test
	public void allShadersHasTheMenuOfPicturesAndList() {
		Listing listing = Latest.listing("All shaders", List.of(), null);
		assertTrue(listing.sortable());
		assertEquals(Listing.Bar.NEW, listing.bar());
	}
}
