package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class BackTest {
	private final Back<String> back = new Back<>();

	private void link(String page) {
		back.cancel();
		back.follow(page);
		back.opened();
	}

	@Test
	public void linksGoBackPageByPageThenNowhere() {
		link("readme");
		link("notes");
		assertEquals("notes", back.pop());
		back.opened();
		assertEquals("readme", back.pop());
		back.opened();
		assertTrue(back.isEmpty());
		assertNull(back.pop());
	}

	@Test
	public void anotherOpenerBetweenForgets() {
		link("readme");
		back.cancel();
		back.opened();
		assertTrue(back.isEmpty());
	}

	// A file opened with nothing said about it, as an error does.
	@Test
	public void aFileOpenedWithoutAskingForgets() {
		link("readme");
		back.opened();
		assertTrue(back.isEmpty());
	}

	@Test
	public void aLinkThatFailsLeavesNoFlagForTheNextFile() {
		link("readme");
		back.cancel();
		back.follow("notes");
		// The file could not be opened.
		back.cancel();
		back.opened();
		assertTrue(back.isEmpty());
	}

	@Test
	public void aLinkThatFailsAddsNoPage() {
		back.cancel();
		back.follow("readme");
		back.cancel();
		assertTrue(back.isEmpty());
	}

	@Test
	public void restoredPagesSurviveTheFileOpenedAgain() {
		back.restore(List.of("readme", "notes"));
		back.opened();
		assertEquals(List.of("readme", "notes"), back.pages());
		// Then it is a flag no more.
		back.opened();
		assertTrue(back.isEmpty());
	}

	@Test
	public void nothingRestoredKeepsNothing() {
		link("readme");
		back.restore(null);
		back.opened();
		assertTrue(back.isEmpty());
	}
}
