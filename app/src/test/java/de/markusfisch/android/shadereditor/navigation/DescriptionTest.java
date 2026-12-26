package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;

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
	public void commentsBeyondWhatAPageShowsAreCut() {
		String long_ = "/// " + "word ".repeat(30_000);
		Description cut = of(long_, "/// after");
		assertTrue(cut.cut());
		assertEquals(1, cut.comments().size());
		assertEquals(MarkdownRender.HEAD, cut.comments().get(0).length());
		assertTrue(cut.more());
		assertFalse(of("/// short").cut());
	}

	// Each once took the square of its length to read.
	@Test(timeout = 60_000)
	public void marksThatCloseNothingAreReadInLine() {
		for (String unit : new String[]{"[", "![", "*a ", "_a ", "**a ",
				"[a](", "[a](<", "*a _b ", "`a "}) {
			String text = unit.repeat(400_000 / unit.length());
			MarkdownRender.blocks(text, null);
			assertTrue(of("/** " + text + " */").more());
		}
		MarkdownRender.blocks("*a ".repeat(50_000) + " b*".repeat(50_000),
				null);
		MarkdownRender.blocks("[a](" + " ".repeat(200_000) + "x y", null);
	}

	@Test
	public void whatIntroPassesOverIsNotMore() {
		assertFalse(beside("\uFEFF# Rain\n\nDrops.\n").more());
		assertFalse(beside("Rain\n====\n\nDrops.\n").more());
		assertFalse(beside("![badge](a.png)\n\nDrops.\n").more());
		assertFalse(beside("# Rain\n[![badge](a.png)](b)\n\nDrops.\n").more());
		assertTrue(beside("![badge](a.png)\n\nDrops.\n![shot](b.png)\n").more());
	}

	@Test
	public void aCutIntroSaysSo() {
		Description cut = beside("word ".repeat(140));
		assertTrue(cut.more());
		assertTrue(cut.line().endsWith("word\u2026"));
	}

	@Test
	public void aVeryLongParagraphIsCutBetweenCharacters() {
		String long_ = "a".repeat(499) + "\ud83c\udf0a".repeat(400);
		Description cut = of("/// " + long_);
		assertEquals(500, cut.line().length());
		assertTrue(cut.line().endsWith("a\u2026"));
		assertTrue(cut.more());
	}

	@Test
	public void aLineOfTagsIsNotTheShortLine() {
		assertEquals("A pond.", of("/// #water\n///\n/// A pond.").line());
		assertEquals("A pond.", of("/// #water", "/// A pond.").line());
		assertEquals("A list's line", Description.of(List.of("/// #water"),
				null, null, null, "A list's line").line());
		assertEquals("Intro.", Description.of(List.of("/// #water"),
				"README.md", "# T\n\nIntro.\n", null, null).line());
		// The sheet still has the comment.
		assertEquals(1, Description.of(List.of("/// #water"), null, null,
				null, "A list's line").comments().size());
	}
}
