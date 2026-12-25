package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

// Which text is the short line of a file, and whether there is more.
public class DescriptionTest {
	private static Description of(String... comments) {
		return Description.of(List.of(comments), null, null, null, null);
	}

	private static Description beside(String readme) {
		return Description.of(List.of(), "README.md", readme, null, null);
	}

	@Test
	public void nothingSaysNothing() {
		assertNull(Description.of(List.of(), null, null, null, null));
		assertNull(beside("# Title alone\n"));
		assertNull(Description.of(List.of(), null, null, " ", ""));
	}

	@Test
	public void oneWordIsAllThereIs() {
		Description one = of("/// Waves");
		assertEquals("Waves", one.line());
		assertFalse(one.more());
	}

	@Test
	public void theTitleIsNeitherTheLineNorMore() {
		Description titled = of("/// # Still life\n///\n/// Three bodies.");
		assertEquals("Three bodies.", titled.line());
		assertFalse(titled.more());
	}

	@Test
	public void whatFollowsTheFirstParagraphIsMore() {
		assertTrue(of("/// One.\n///\n/// Two.").more());
		assertTrue(of("/// One.", "/// Two.").more());
		assertTrue(of("/// One.\n///\n/// - a list").more());
		assertTrue(Description.of(List.of("/// One."), "README.md", "# T\n",
				null, null).more());
	}

	@Test
	public void aCommentOfAListOrATitleStillHasALine() {
		assertEquals("first", of("/// - first\n/// - second").line());
		assertEquals("Title", of("/// # Title").line());
		Description code = of("/// ```\n/// x = 1;\n/// ```");
		assertEquals("", code.line());
		assertTrue(code.more());
	}

	@Test
	public void starsBetweenNumbersMultiply() {
		assertEquals("2*3*4 cells", of("/** 2*3*4 cells */").line());
	}

	@Test
	public void theSiteOfAWebLinkIsNotInTheLine() {
		assertEquals("See this.",
				of("/// See [this](https://example.org/a).").line());
	}

	@Test
	public void aFileWithoutACommentTakesTheReadmeBeside() {
		Description alone = beside("# Rain\n\nDrops on a window.\n");
		assertEquals("Drops on a window.", alone.line());
		assertFalse(alone.more());
		assertTrue(beside("# Rain\n\nDrops.\n\nBy somebody.\n").more());
		assertTrue(beside("Drops.\n\n## Licence\n").more());
		assertTrue(beside("Drops.\n\n![shot](a.png)\n").more());
	}

	@Test
	public void theCommentWinsOverTheReadme() {
		Description both = Description.of(List.of("/// Mine."), "README.md",
				"Theirs.", null, "Listed.");
		assertEquals("Mine.", both.line());
		assertEquals("README.md", both.readme());
	}

	@Test
	public void anExamplesOwnLineWinsAndLeadsToTheComments() {
		Description own = Description.of(List.of("/// In English."), null,
				null, "Auf Deutsch.", null);
		assertEquals("Auf Deutsch.", own.line());
		assertTrue(own.more());
		assertFalse(Description.of(List.of(), null, null, "Auf Deutsch.",
				null).more());
	}

	@Test
	public void theSentenceOfCommunityComesLast() {
		assertEquals("Listed.", Description.of(List.of(), null, null, null,
				"Listed.").line());
		assertEquals("Mine.", Description.of(List.of("/// Mine."), null,
				null, null, "Listed.").line());
	}

	@Test
	public void aVeryLongParagraphIsCutBetweenCharacters() {
		String long_ = "a".repeat(499) + "\ud83c\udf0a".repeat(400);
		Description cut = of("/// " + long_);
		assertEquals(500, cut.line().length());
		assertTrue(cut.line().endsWith("a\u2026"));
		assertTrue(cut.more());
	}
}
