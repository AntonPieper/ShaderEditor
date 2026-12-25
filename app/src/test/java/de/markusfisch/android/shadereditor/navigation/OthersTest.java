package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Shot;

public class OthersTest {
	private static final Set<String> APP = Set.of("Aurora", "Rain",
			"Horizon", "Julia");

	// The keys of the site's FORMAT.md: one more subject is one more here.
	@Test
	public void theSiteKnowsEachSubjectByAName() {
		List<String> names = new ArrayList<>();
		for (String subject : Explore.SUBJECTS) {
			names.add(Others.subject(subject));
		}
		assertEquals(List.of("wallpapers", "touch-and-tilt", "first-steps",
				"patterns", "3d", "simulations"), names);
		assertNull(Others.subject(null));
		assertNull(Others.subject("Wallpapers/Aurora"));
		assertNull(Others.subject("lib"));
	}

	// About knows a shader by author and path: an id without both has none.
	@Test
	public void onlyAnIdOfAuthorAndPathHasAbout() {
		assertTrue(Others.row("mira/Tide", "Tide", "mira", false, false)
				.actions().contains(Row.Action.ABOUT));
		for (String id : List.of("mira", "/Tide", "")) {
			assertFalse(id, Others.row(id, "Tide", "mira", false, false)
					.actions().contains(Row.Action.ABOUT));
		}
	}

	@Test
	public void everyExampleHasANameOfItsOwn() {
		List<String> names = new ArrayList<>();
		for (ProjectPath path : ExamplesTest.shaders()) {
			String name = Others.example(path.toString());
			if (name != null) {
				names.add(name);
			}
		}
		assertEquals(35, names.size());
		assertEquals(35, new HashSet<>(names).size());
	}

	// What stood when one came: likes decide, whoever made it.
	@Test
	public void aStandingListIsInTheOrderOfTheSite() {
		assertEquals(List.of("Aurora", "Low tide", "Rain", "Horizon"),
				names(among(List.of("Horizon", "Rain", "Aurora"), 3,
						"shadereditor/Aurora", "mira/Low tide",
						"shadereditor/Rain")));
	}

	// What comes in while somebody looks: the examples stay as they are.
	@Test
	public void whatComesInGoesBelowTheExamples() {
		assertEquals(List.of("Horizon", "Rain", "Aurora", "Low tide", "Koi"),
				names(among(List.of("Horizon", "Rain", "Aurora"), 0,
						"shadereditor/Aurora", "mira/Low tide",
						"shadereditor/Rain", "elif/Koi")));
	}

	// Nothing known, or some of it, when the rest comes in.
	@Test
	public void nothingThatStandsMovesAtAnySize() {
		for (int size : new int[]{5, 60, 3000}) {
			String[] site = new String[size];
			for (int i = 0; i < size; ++i) {
				site[i] = i % 7 == 3 && i / 7 < 3
						? "shadereditor/" + List.of("Rain", "Aurora",
								"Horizon").get(i / 7)
						: "p" + i % 5 + "/" + i;
			}
			List<String> examples = List.of("Horizon", "Rain", "Aurora");
			for (int standing : new int[]{0, size / 2}) {
				List<String> before = names(among(examples, standing,
						Arrays.copyOf(site, standing)));
				List<String> now = names(among(examples, standing, site));
				assertEquals(before, now.subList(0, before.size()));
				assertEquals(now.size(), new HashSet<>(now).size());
				assertTrue(now.containsAll(examples));
				assertTrue(now.size() >= size);
			}
		}
	}

	// The first of the subject, and the example's picture until the one
	// of somebody else is there.
	@Test
	public void aFolderShowsTheFirstThatAreInIt() {
		Shot[] png = {Shot.of(new byte[]{1}), Shot.of(new byte[]{2})};
		String says = "To leave on the home screen";
		Row folder = new Row("Wallpapers", Row.Kind.FOLDER, Face.of(
				Row.Kind.FOLDER, "Wallpapers", null).with(says, new Row.Inside(
				true, true, null, List.of(example("Rain", png[0]),
				example("Aurora", png[1])))), "Wallpapers", says, 0, null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
		Row now = Others.folder(folder, List.of(
				Others.row("a/None", "None", "by a", false, false),
				Others.row("a/One", "One", "by a", true, true),
				example("Rain", png[0]), example("Unseen", null),
				Others.row("a/Two", "Two", "by a", true, false),
				example("Aurora", png[1]),
				Others.row("a/Five", "Five", "by a", true, false)));
		List<Row> shown = now.picture().inside().shown();
		assertEquals(List.of("One", "Rain", "Two", "Aurora"), names(shown));
		assertEquals(png[0], shown.get(0).picture().shot());
		assertTrue(shown.get(0).picture().own());
		assertNull(shown.get(2).picture().shot());
		// What the subject says of itself stays.
		assertEquals(says, now.picture().under());
		assertEquals(says, now.detail());
		assertEquals("Wallpapers", now.key());
	}

	@Test
	public void theFolderOfASubjectOfCommunityLeadsIntoIt() {
		Level place = Level.root("examples").enter(Explore.COMMUNITY);
		Row folder = Others.folder(Others.subjectFolder(place, "3D",
				"2 shaders"), List.of(
				Others.row("a/One", "One", "by a", true, false),
				Others.row("a/Two", "Two", "by a", true, false)));
		assertEquals(place.enter("3D"), folder.enters());
		assertEquals("2 shaders", folder.detail());
		assertEquals("3d", Others.subject(Explore.below(
				folder.enters().path())));
		assertEquals(2, folder.picture().inside().shown().size());
		assertTrue(folder.picture().inside().tile());
	}

	// One of another version of the app: the one here runs from here, one
	// the app has in another folder is not listed twice, one it has not
	// is a shader like any other.
	@Test
	public void anExampleStandsOnceHoweverTheSiteKnowsIt() {
		List<Row> rows = among(List.of("Rain"), 3, "shadereditor/Julia",
				"shadereditor/Rain", "shadereditor/Newer");
		assertEquals(List.of("Rain", "Newer"), names(rows));
		assertEquals("Wallpapers/Rain/main.frag", rows.get(0).key());
		assertEquals("shadereditor/Newer", Others.id(rows.get(1).key()));
		// A name alone makes nobody's shader an example.
		assertEquals(2, among(List.of("Rain"), 1, "mallory/Rain").size());
	}

	@Test
	public void aShaderOfSomebodyIsATileThatRuns() {
		Row row = Others.row("mira/Low tide", "Low tide", "by mira", true,
				false);
		Level level = Level.root("examples").enter("Wallpapers");
		Item item = item(row, level, null);
		assertTrue(item.tile());
		assertFalse(item.selected());
		assertEquals(Tap.OPEN_AND_RUN, item.tap());
		assertEquals("by mira", row.picture().under());
		// The one in the editor is marked in every list it is in.
		assertTrue(item(row, level,
				Others.place("mira/Low tide")).selected());
		assertNull(Others.id("Wallpapers/Rain/main.frag"));
		assertNull(Others.id(null));
	}

	@Test
	public void aNewOneIsInTheListItWasTappedIn() {
		List<Row> news = List.of(by("mira/a"), by("mira/b"), by("ben/c"));
		Row again = by("mira/a");
		Row example = example("Rain", null);
		Listing listing = new Listing("", null, true, true,
				Listing.Bar.SEARCH, List.of(
				new Listing.Section("New", 3, false, false,
						news.subList(0, 2)),
				new Listing.Section("All", -1, true, false,
						List.of(example, again))), null);
		assertEquals(news, Others.listOf(news.get(0), listing, "New", news));
		assertEquals(List.of(example, again), Others.listOf(again, listing,
				"New", news));
	}

	@Test
	public void oneOnThePhoneSaysSo() {
		Row row = Others.row("a/One", "One", "by a", true, false);
		assertFalse(row.marks().contains(Row.Mark.KEPT));
		assertTrue(Others.kept(row, false).marks().contains(Row.Mark.KEPT));
	}

	private static Row by(String id) {
		return Others.row(id, id, "by", false, false);
	}

	private static Item item(Row row, Level level, Item.Place open) {
		return Item.of(new Listing("", null, true, true, Listing.Bar.SEARCH,
				List.of(new Listing.Section("All", -1, true, false,
						List.of(row))), null), level, open, null, Set.of())
				.get(1);
	}

	private static List<Row> among(List<String> examples, int standing,
			String... ids) {
		List<Row> own = new ArrayList<>();
		for (String name : examples) {
			own.add(example(name, null));
		}
		List<Row> site = new ArrayList<>();
		for (String id : ids) {
			site.add(Others.row(id, id.substring(id.indexOf('/') + 1),
					"by", false, false));
		}
		int stand = Math.min(standing, site.size());
		return Others.among(own, site.subList(0, stand),
				site.subList(stand, site.size()), APP);
	}

	private static Row example(String name, Shot png) {
		return Latest.row(new Contents.Entry("Wallpapers/" + name +
				"/main.frag", false, 0), png, "Example");
	}

	private static List<String> names(List<Row> rows) {
		return rows.stream().map(Row::name).toList();
	}

	// The row whose copy is of what the editor shows is the shader open,
	// whichever of its files is: a newer version on the site is another.
	@Test
	public void theRowOfTheShaderOpenIsTheOneOpenOnly() {
		Item.Place blobs = Item.Place.file("ex", "Patterns/Blobs/main.frag");
		Others.Shown example = new Others.Shown(blobs, null, null);
		assertTrue(example.is(Item.Place.file("ex",
				"Patterns/Blobs/main.frag"), List.of(), null));
		assertTrue(new Others.Shown(Item.Place.file("ex",
				"Patterns/Blobs/blob.glsl"), null, null).is(blobs, List.of(),
				null));
		assertFalse(example.is(Item.Place.file("ex",
				"Patterns/Rings/main.frag"), List.of(), null));
		// What it reads from outside its folder is no file of it.
		assertFalse(new Others.Shown(Item.Place.file("ex", "lib/noise.glsl"),
				null, null).is(blobs, List.of(), null));
		// The same path of another folder is another file.
		assertFalse(example.is(Item.Place.file("lib",
				"Patterns/Blobs/main.frag"), List.of(), null));

		Others.Shown ink = new Others.Shown(Item.Place.file("s1",
				"Ink/main.frag"), "mira/Ink", "aa");
		assertTrue(ink.is(null, List.of("mira/Ink"), "aa"));
		// Any file of it open is the shader open.
		assertTrue(new Others.Shown(Item.Place.file("s1", "lib/noise.glsl"),
				"mira/Ink", "aa").is(null, List.of("mira/Ink"), "aa"));
		// Its author renamed: the list's entry names the id it had.
		assertTrue(ink.is(null, List.of("anna/Ink", "mira/Ink"), "aa"));
		assertFalse(ink.is(null, List.of("mira/Ink"), "bb"));
		assertFalse(ink.is(null, List.of("ben/Ink"), "aa"));
		assertFalse(ink.is(blobs, List.of("mira/Ink"), "aa"));
		// A file of nobody else is no shader of the site.
		assertFalse(new Others.Shown(Item.Place.file("lib", "Ink/main.frag"),
				null, null).is(null, List.of("mira/Ink"), "aa"));
		// An older session that does not know its ZIP guesses nothing.
		assertFalse(new Others.Shown(Item.Place.file("s1", "Ink/main.frag"),
				"mira/Ink", null).is(null, List.of("mira/Ink"), "aa"));
	}
}
