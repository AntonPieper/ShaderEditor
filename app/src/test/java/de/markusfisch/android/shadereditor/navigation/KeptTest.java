package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** What was read belongs to the place, not to the screen. */
public class KeptTest {
	private static final Level ROOT = Level.root("turn1234");

	private static Contents read() {
		return new Contents("", List.of(
				new OpenProject.Item(ProjectPath.parse("F").value(), true,
						-1, -1),
				new OpenProject.Item(ProjectPath.parse("F/a.frag").value(),
						false, 10, 5)));
	}

	@Test
	public void aScreenMadeAgainFindsWhatWasRead() {
		Kept before = Kept.of("place-a");
		before.known = read();
		before.holdings.put(Latest.of(before.known), Map.of(), false);
		assertNull(Kept.of("place-b").known);
		assertNotSame(before, Kept.of("place-b"));
		// The same place, from the screen made after the turn.
		Kept after = Kept.of("place-a");
		assertSame(before, after);
		assertSame(before.known, after.known);
		// So Recent does not stand as three empty places.
		assertEquals(1, after.holdings.latest().all().size());
	}

	// A folder read is a tile or a row as it first was, also after a turn.
	@Test
	public void aFolderKeepsItsKindAcrossATurn() {
		Kept kept = Kept.of("place-c");
		Row folder = Reading.row(ROOT, new Reading.Entry("F", true, 1));
		// Listed before it was read: an empty frame, a tile.
		assertEquals(true, Tiles.is(kept.holdings.row(folder, null,
				Wording.AT_ZERO)));
		kept.holdings.put(Map.of("F", Holdings.hold(read().of("F"),
				path -> null)));
		// The screen made again asks the same holdings: still a tile, and
		// what it holds is said at once.
		Row again = Kept.of("place-c").holdings.row(folder, null,
				Wording.AT_ZERO);
		assertEquals(true, Tiles.is(again));
		assertEquals("1 shaders", again.picture().under());
	}

	@Test
	public void aMainFileIsCalledAsWhatItIsTheMainFileOf() {
		Kept kept = Kept.of("place-d");
		assertEquals("Sand", kept.called("Toys/Sand/main.frag", "Mine"));
		assertEquals("grain.frag",
				kept.called("Toys/Sand/grain.frag", "Mine"));
		assertEquals("Mine", kept.called("main.frag", "Mine"));
		assertEquals("main.frag", kept.called("main.frag", null));
		assertEquals("plain.frag", kept.called("plain.frag", "Mine"));
	}
}
