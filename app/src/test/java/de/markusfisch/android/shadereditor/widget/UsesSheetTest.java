package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.WordPlaces.Group;
import de.markusfisch.android.shadereditor.editor.WordPlaces.Place;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.tree.OneText;

public class UsesSheetTest {
	@Test
	public void aShortLineIsShownWholeWithoutItsIndent() {
		UsesSheet.Cut cut = UsesSheet.cut("\t\tfloat r = radius;", 12, 6, 40);
		assertEquals("float r = radius;", cut.text());
		assertEquals(10, cut.at());
	}

	@Test
	public void aLongLineIsCutAroundTheName() {
		String line = "vec3 colour = mix(background, foreground * radius, " +
				"smoothstep(0.0, 1.0, d)) + glow;";
		int at = line.indexOf("radius");
		UsesSheet.Cut cut = UsesSheet.cut(line, at, 6, 24);
		assertEquals(24, cut.text().length());
		assertEquals("…round * radius, smooth…", cut.text());
		assertEquals("radius", cut.text().substring(cut.at(), cut.at() + 6));
	}

	@Test
	public void aNameNearTheStartKeepsTheStart() {
		UsesSheet.Cut cut = UsesSheet.cut(
				"\treturn smoothstep(radius, 0.0, length(p));", 19, 6, 30);
		assertEquals("return smoothstep(radius, 0.0…", cut.text());
		assertEquals(18, cut.at());
	}

	@Test
	public void theNameNearAnEndKeepsThatEnd() {
		String line = "radius = a + b + c + d + e + f + g + h;";
		UsesSheet.Cut start = UsesSheet.cut(line, 0, 6, 12);
		assertEquals("radius = a …", start.text());
		assertEquals(0, start.at());
		UsesSheet.Cut end = UsesSheet.cut("a + b + c + d + e + radius", 20,
				6, 12);
		assertEquals("… e + radius", end.text());
		assertEquals(6, end.at());
	}

	@Test
	public void aNameLongerThanTheRoomIsShownFromItsStart() {
		String name = "aVeryLongFunctionNameIndeed";
		UsesSheet.Cut cut = UsesSheet.cut("float x = " + name + "(p);", 10,
				name.length(), 12);
		assertEquals("…" + name + "…", cut.text());
		assertEquals(1, cut.at());
	}

	@Test
	public void aLongNameThatStartsTheLinesCodeIsShownFromItsStart() {
		String name = "accumulatedAmbientOcclusionSample";
		UsesSheet.Cut cut = UsesSheet.cut("\t" + name + " = 0.5;", 1,
				name.length(), 32);
		assertEquals(name + "…", cut.text());
		assertEquals(0, cut.at());
	}

	@Test
	public void aRenameThatLeftPlacesStartsAtThem() {
		UsesSheet.Content radius = content("radius", null);
		UsesSheet.Content size = content("size", "radius");
		assertTrue(UsesSheet.leftBy(radius, size));
	}

	@Test
	public void otherListingsKeepWhereTheyWere() {
		UsesSheet.Content radius = content("radius", null);
		UsesSheet.Content size = content("size", "radius");
		// Opened, as after a rotation.
		assertFalse(UsesSheet.leftBy(null, size));
		// A rename that left nothing.
		assertFalse(UsesSheet.leftBy(radius, content("size", null)));
		// The left place renamed, or the same word found again.
		assertFalse(UsesSheet.leftBy(size, size));
		// Undone.
		assertFalse(UsesSheet.leftBy(size, radius));
		// Undone, a second rename: the left group is the first one's.
		assertFalse(UsesSheet.leftBy(content("big", "size"), size));
	}

	// The sheet shows at once, while its places are searched for: what
	// was found opens it, found, nothing found or after a rotation alike.
	// A sheet closed meanwhile stays closed.
	@Test
	public void placesFoundOpenTheSheetShownForThemUnlessItClosed() {
		for (boolean renaming : new boolean[]{false, true}) {
			assertEquals(UsesSheet.Landing.OPEN,
					UsesSheet.landing(true, true, renaming, false));
			assertEquals(UsesSheet.Landing.DROP,
					UsesSheet.landing(false, true, renaming, false));
		}
		// Shown again after a jump, with what it listed: opened again.
		assertEquals(UsesSheet.Landing.OPEN,
				UsesSheet.landing(true, true, false, true));
	}

	// Definition lists its places in a sheet it shows only with them.
	@Test
	public void placesOpenASheetNotShownYet() {
		assertEquals(UsesSheet.Landing.OPEN,
				UsesSheet.landing(false, false, false, false));
		assertEquals(UsesSheet.Landing.OPEN,
				UsesSheet.landing(false, false, false, true));
	}

	// Once open: the same word found again keeps renaming with the name
	// typed; another, as after a rename, is listed anew.
	@Test
	public void placesFoundInAnOpenSheetKeepRenamingTheSameWord() {
		assertEquals(UsesSheet.Landing.RECHECK,
				UsesSheet.landing(true, false, true, true));
		assertEquals(UsesSheet.Landing.RELIST,
				UsesSheet.landing(true, false, true, false));
		assertEquals(UsesSheet.Landing.RELIST,
				UsesSheet.landing(true, false, false, true));
	}

	// TalkBack hears what Rename changes, not every place of the name.
	@Test
	public void renamingSaysWhatRenameChanges() {
		assertEquals("Rename 4 places", UsesSheet.landed(true,
				"Rename 4 places", "5004 places in 5004 files"));
		assertEquals("5004 places in 5004 files", UsesSheet.landed(false,
				"Rename 4 places", "5004 places in 5004 files"));
	}

	// Rows that mean one declaration say it once, above; the rest say it.
	@Test
	public void rowsOfOneDeclarationAreNamedOnceAbove() {
		BuiltTrees.Place at = declaration(1);
		Map<Place, BuiltTrees.Definition> meanings = new HashMap<>();
		List<Place> places = new ArrayList<>();
		for (int line = 1; line < 5; ++line) {
			places.add(place(line));
			meanings.put(places.get(line - 1), plain(at));
		}
		assertEquals(plain(at), UsesSheet.sameDeclaration(with(places, meanings)));
	}

	@Test
	public void aLoneRowAfterTheDeclarationSaysItself() {
		BuiltTrees.Place at = declaration(1);
		Map<Place, BuiltTrees.Definition> meanings = new HashMap<>();
		// The declaration and one use: the line would stand once anyway.
		meanings.put(place(1), plain(at));
		meanings.put(place(2), plain(at));
		assertNull(UsesSheet.sameDeclaration(with(
				List.of(place(1), place(2)), meanings)));
	}

	// The rest, here those of line 3, say their own below the note.
	@Test
	public void ofTwoDeclarationsTheOneMostRowsMeanIsNamedAbove() {
		Map<Place, BuiltTrees.Definition> meanings = new HashMap<>();
		List<Place> places = List.of(place(5), place(6), place(7), place(8));
		meanings.put(places.get(0), plain(declaration(3)));
		meanings.put(places.get(1), plain(declaration(1)));
		meanings.put(places.get(2), plain(declaration(1)));
		assertEquals(plain(declaration(1)),
				UsesSheet.sameDeclaration(with(places, meanings)));
		// Of equals the first.
		meanings.put(places.get(3), plain(declaration(3)));
		assertEquals(plain(declaration(3)),
				UsesSheet.sameDeclaration(with(places, meanings)));
	}

	// What explains a box that is not ticked stays on its row.
	@Test
	public void rowsThatAreNotCertainDoNotCount() {
		BuiltTrees.Place at = declaration(1);
		Map<Place, BuiltTrees.Definition> meanings = new HashMap<>();
		List<Place> places = List.of(place(5), place(6), place(7), place(8));
		meanings.put(places.get(0), plain(at));
		meanings.put(places.get(1), new BuiltTrees.Definition(List.of(at),
				null, true, false));
		meanings.put(places.get(2), new BuiltTrees.Definition(List.of(at),
				null, false, true));
		meanings.put(places.get(3), new BuiltTrees.Definition(List.of(),
				OneText.Why.NOT_COMPILED, false, false));
		assertNull(UsesSheet.sameDeclaration(with(places, meanings)));
	}

	// A name in files not connected to the shown one is a stranger's: its
	// rows do not vote for the note of the name asked.
	@Test
	public void rowsOfUnconnectedFilesDoNotVote() {
		Map<Place, BuiltTrees.Definition> meanings = new HashMap<>();
		List<Place> near = List.of(place(5), place(6));
		List<Place> strangers = List.of(place(7), place(8), place(9));
		meanings.put(near.get(0), plain(declaration(1)));
		meanings.put(near.get(1), plain(declaration(1)));
		for (Place p : strangers) {
			meanings.put(p, plain(declaration(3)));
		}
		UsesSheet.Content content = new UsesSheet.Content("noise", "",
				List.of(new Group(Group.Kind.FILE, "", near),
						new Group(Group.Kind.OTHER, "", strangers)),
				List.of(), false, false, meanings, Set.of(), null);
		assertEquals(plain(declaration(1)), UsesSheet.sameDeclaration(content));
		// Only strangers mean it: no note.
		assertNull(UsesSheet.sameDeclaration(new UsesSheet.Content("noise", "",
				List.of(new Group(Group.Kind.OTHER, "", strangers)),
				List.of(), false, false, meanings, Set.of(), null)));
	}

	private static BuiltTrees.Place declaration(int line) {
		return new BuiltTrees.Place(null, line, 6, 11, "float noise");
	}

	private static BuiltTrees.Definition plain(BuiltTrees.Place at) {
		return new BuiltTrees.Definition(List.of(at), null, false, false);
	}

	private static Place place(int line) {
		return new Place("", 0, line, 6, "float noise", false);
	}

	private static UsesSheet.Content with(List<Place> places,
			Map<Place, BuiltTrees.Definition> meanings) {
		return new UsesSheet.Content("noise", "", List.of(new Group(
				Group.Kind.FILE, "", places)), List.of(), false, false,
				meanings, Set.of(), null);
	}

	private static UsesSheet.Content content(String word, String left) {
		List<Group> groups = new ArrayList<>();
		if (left != null) {
			groups.add(new Group(Group.Kind.LEFT, left, List.of(
					new Place("a.frag", 40, 11, 6, "float " + left, false))));
		}
		groups.add(new Group(Group.Kind.FUNCTION, word, List.of(
				new Place("a.frag", 20, 7, 6, "float " + word, false))));
		return new UsesSheet.Content(word, "a.frag", groups, List.of(), false, true,
				null, Set.of(), null);
	}
}
