package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.WordPlaces.Group;
import de.markusfisch.android.shadereditor.editor.WordPlaces.Place;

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

	private static UsesSheet.Content content(String word, String left) {
		List<Group> groups = new ArrayList<>();
		if (left != null) {
			groups.add(new Group(Group.Kind.LEFT, left, List.of(
					new Place("a.frag", 40, 11, 6, "float " + left, false))));
		}
		groups.add(new Group(Group.Kind.FUNCTION, word, List.of(
				new Place("a.frag", 20, 7, 6, "float " + word, false))));
		return new UsesSheet.Content(word, "a.frag", groups, 0, false, true,
				null, Set.of(), null);
	}
}
