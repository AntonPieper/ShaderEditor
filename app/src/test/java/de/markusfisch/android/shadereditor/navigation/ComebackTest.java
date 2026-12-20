package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ComebackTest {
	private static final Level ROOT = Level.root("lib");
	private static final Item.Place FILE = Item.Place.file("lib",
			"Water/a.frag");

	@Test
	public void theLevelTappedOnIsComeBackToWhileItsFileIsOpen() {
		// A tap in Recent on the first level, the file lies two deep.
		Comeback tapped = new Comeback(FILE, ROOT);
		assertEquals(ROOT, tapped.level(FILE, FILE.level()));
	}

	@Test
	public void anotherFileOpensInItsOwnFolder() {
		Comeback tapped = new Comeback(FILE, ROOT);
		Item.Place other = Item.Place.file("lib", "b.frag");
		assertEquals(other.level(), tapped.level(other, other.level()));
		assertEquals(ROOT, Comeback.NONE.level(null, ROOT));
	}
}
