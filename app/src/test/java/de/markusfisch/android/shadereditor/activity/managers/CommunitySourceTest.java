package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;

public class CommunitySourceTest {
	private static final Level ROOT = Level.root("examples");

	private static Row file(String name) {
		return new Row(name, Row.Kind.SHADER, Face.of(Row.Kind.SHADER, name,
				null), name, null, 0, null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	private static Listing listing(List<Row> rows) {
		return new Listing("", null, true, false, Listing.Bar.NEW_SHADER,
				List.of(new Listing.Section(null, rows)), null);
	}

	private static Catalog.Entry entry(String id, String builtIn) {
		return new Catalog.Entry(new Index.Shader(id, "Ink", "", "anna", "",
				null, List.of(), null, null, null, 0, 0, null, ""), builtIn);
	}

	// Today's Examples, with two rows over them and nothing else changed.
	@Test
	public void theExamplesStayAsTheyAreUnderTheWayIn() {
		Listing today = new Listing("Examples", "Read-only", true, true,
				Listing.Bar.NEW_SHADER, new Listing.Intro("Hello", "README.md"),
				List.of(new Listing.Section("Start here",
						List.of(file("Hue.frag"))), new Listing.Section(null,
						List.of(file("Ink.frag")))), null);
		Row all = file("all");
		Listing with = CommunitySource.withFolders(ROOT, today, all);
		assertEquals(List.of(all), with.sections().get(0).rows());
		assertEquals(today, with.with(with.sections().subList(1,
				with.sections().size()), with.notice()));
		// A folder of them is listed as it is.
		assertSame(today, CommunitySource.withFolders(ROOT.enter("Ink"),
				today, all));
	}

	@Test
	public void aBuiltInShaderIsTheExamplesOwnRow() {
		Level level = ROOT.ofCommunity("all");
		Row own = CommunitySource.shader(
				entry("shadereditor/Ink", "Ink/main.frag"), "by shadereditor");
		// A stranger's id that looks like a path of the examples.
		Row other = CommunitySource.shader(entry("Ink/main.frag", null),
				"by anna");
		Item.Place open = Item.Place.file("examples", "Ink/main.frag");
		List<Item> items = Item.of(listing(List.of(own, other)), level,
				open, open, Set.of());
		assertTrue(items.get(0).selected());
		assertEquals(Set.of(Row.Mark.RUNNING), items.get(0).marks());
		assertFalse(items.get(1).selected());
		assertEquals(Set.of(), items.get(1).marks());
		assertEquals(Tap.OPEN_AND_RUN, items.get(1).tap());
		assertNull(other.detail());
		assertEquals("by anna", other.by());
	}
}
