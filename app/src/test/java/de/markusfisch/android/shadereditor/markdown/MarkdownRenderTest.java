package de.markusfisch.android.shadereditor.markdown;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Block;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Kind;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Mark;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Style;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Target;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class MarkdownRenderTest {
	// The Markdown file, in a folder of its root.
	private static final ProjectPath FILE = ProjectPath.parse(
			"Examples/README.md").value();
	private static final Target SHAPES = new Target("Examples/Shapes.frag",
			false);

	@Test
	public void headingsDeeperThanThreeAreThree() {
		List<Block> blocks = blocks("""
				# Examples
				## Start here ##
				### Three
				#### Four
				#NoSpace
				""");
		assertEquals(List.of("HEADING 1 Examples", "HEADING 2 Start here",
				"HEADING 3 Three", "HEADING 3 Four",
				"PARAGRAPH 0 #NoSpace"), shapes(blocks));
	}

	@Test
	public void paragraphLinesJoinButTableLinesKeepTheirBreaks() {
		List<Block> blocks = blocks("""
				Each example maps
				one group of inputs.

				| Input | Example |
				| --- | --- |
				<p align="center">
				""");
		assertEquals(List.of("PARAGRAPH 0 Each example maps one group of " +
						"inputs.",
				"PARAGRAPH 0 | Input | Example |\n| --- | --- |\n" +
						"<p align=\"center\">"), shapes(blocks));
	}

	@Test
	public void listsNestOnceAndNumbersCountOnFromTheFirst() {
		List<Block> blocks = blocks("""
				- one
				* two
				  - nested
				      - deeper
				    goes on
				3. three
				1. four

				1) five
				goes on

				text
				1. again
				""");
		assertEquals(List.of("ITEM 0 one", "ITEM 0 two", "ITEM 1 nested",
				"ITEM 1 deeper goes on", "ITEM 0 3. three",
				"ITEM 0 4. four", "ITEM 0 5. five goes on", "PARAGRAPH 0 text",
				"ITEM 0 1. again"), shapes(blocks));
	}

	@Test
	public void emphasisStrongAndCodeSpans() {
		Text text = inline(
				"*a* **b** ***c*** _d_ snake_case `x * y` 2 * 3 *open");
		assertEquals("a b c d snake_case x * y 2 * 3 *open", text.text());
		assertEquals(List.of(
				new Mark(0, 1, Style.EMPHASIS, null),
				new Mark(2, 3, Style.STRONG, null),
				new Mark(4, 5, Style.STRONG, null),
				new Mark(4, 5, Style.EMPHASIS, null),
				new Mark(6, 7, Style.EMPHASIS, null),
				new Mark(19, 24, Style.CODE, null)), text.marks());
	}

	@Test
	public void emphasisNestsAndCodeSpansKeepTheirStars() {
		Text text = inline("**bold *both* bold** `a*b`*c*");
		assertEquals("bold both bold a*bc", text.text());
		assertEquals(List.of(
				new Mark(5, 9, Style.EMPHASIS, null),
				new Mark(0, 14, Style.STRONG, null),
				new Mark(15, 18, Style.CODE, null),
				new Mark(18, 19, Style.EMPHASIS, null)), text.marks());
	}

	@Test
	public void backslashEscapesAndUnclosedMarksStayText() {
		Text text = inline("\\*not\\* `open [x] [y](");
		assertEquals("*not* `open [x] [y](", text.text());
		assertTrue(text.marks().isEmpty());
	}

	@Test
	public void fencedCodeKeepsItsTextAndIndent() {
		List<Block> blocks = blocks("""
				  ```glsl
				  void main() {
				  	# not a heading
				  }
				  ````
				after
				~~~
				unclosed **text**
				""");
		assertEquals(List.of("CODE 0 void main() {\n\t# not a heading\n}",
				"PARAGRAPH 0 after", "CODE 0 unclosed **text**\n"),
				shapes(blocks));
	}

	@Test
	public void quotesAndRules() {
		List<Block> blocks = blocks("""
				> Each file is
				> *plain* text.
				>
				> Second.
				***
				- - -
				""");
		assertEquals(List.of("QUOTE 0 Each file is plain text.\nSecond.",
				"RULE 0 ", "RULE 0 "), shapes(blocks));
		assertEquals(List.of(new Mark(13, 18, Style.EMPHASIS, null)),
				blocks.get(0).text().marks());
	}

	@Test
	public void fileLinksAreResolvedAgainstTheFolder() {
		Text text = inline("[Shapes](Shapes.frag) " +
				"[cam](./lib/../Back%20camera.frag) [Ink](Ink/) " +
				"[up](../Other/a.frag#top) [anchor](#usage) " +
				"[js](javascript:alert) [*em*](<a b.frag>)");
		assertEquals("Shapes cam Ink up anchor js em", text.text());
		assertEquals(List.of(
				new Mark(0, 6, Style.LINK, SHAPES),
				new Mark(7, 10, Style.LINK,
						new Target("Examples/Back camera.frag", false)),
				new Mark(11, 14, Style.LINK, new Target("Examples/Ink", false)),
				new Mark(15, 17, Style.LINK,
						new Target("Other/a.frag", false)),
				new Mark(28, 30, Style.EMPHASIS, null),
				new Mark(28, 30, Style.LINK,
						new Target("Examples/a b.frag", false))),
				text.marks());
	}

	@Test
	public void webLinksNameTheirSite() {
		Text text = inline("Read [the reference]" +
				"(https://registry.khronos.org/OpenGL/) or " +
				"[www.example.org](http://www.example.org).");
		assertEquals("Read the reference (registry.khronos.org) or " +
				"www.example.org.", text.text());
		assertEquals(List.of(
				new Mark(5, 18, Style.LINK, new Target(
						"https://registry.khronos.org/OpenGL/", true)),
				new Mark(20, 40, Style.SITE, null),
				new Mark(45, 60, Style.LINK,
						new Target("http://www.example.org", true))),
				text.marks());
	}

	@Test
	public void aPictureAloneIsAPictureBlock() {
		List<Block> blocks = blocks("""
				![Harbour](textures/harbour.jpg)

				![Diagram](https://example.org/flow.png "Flow")

				[![Build](https://img.example/b.svg)](Shapes.frag)

				See ![icon](icon.png) here.
				""");
		assertEquals(Kind.PICTURE, blocks.get(0).kind());
		assertEquals("Harbour", blocks.get(0).text().text());
		assertEquals(new Target("Examples/textures/harbour.jpg", false),
				blocks.get(0).source());
		assertNull(blocks.get(0).link());
		assertEquals(new Target("https://example.org/flow.png", true),
				blocks.get(1).source());
		assertEquals(new Target("https://img.example/b.svg", true),
				blocks.get(2).source());
		assertEquals(SHAPES, blocks.get(2).link());
		// In a line of text, a picture is its alt text linked to it.
		assertEquals("PARAGRAPH 0 See icon here.", shape(blocks.get(3)));
		assertEquals(List.of(new Mark(4, 8, Style.LINK,
				new Target("Examples/icon.png", false))),
				blocks.get(3).text().marks());
	}

	@Test
	public void unknownSyntaxIsKeptAsText() {
		List<Block> blocks = blocks("""
				Title
				=====
				    indented code
				~~struck~~ <b>bold</b> [^1]
				""");
		assertEquals(List.of("PARAGRAPH 0 Title ===== indented code " +
				"~~struck~~ <b>bold</b> [^1]"), shapes(blocks));
	}

	@Test
	public void aFileOver64KbIsCutAfterItsLastWholeLine() {
		String line = "Grüße, a line of text.\n";
		StringBuilder sb = new StringBuilder();
		while (sb.toString().getBytes(StandardCharsets.UTF_8).length <=
				MarkdownRender.HEAD) {
			sb.append(line);
		}
		byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
		MarkdownRender.Page page = read(bytes);
		assertTrue(page.cut());
		String shown = page.blocks().get(0).text().text();
		assertTrue(shown.endsWith("Grüße, a line of text."));
		assertTrue(shown.length() < sb.length());
		// Exactly 64 KB is not cut.
		assertFalse(read(new byte[MarkdownRender.HEAD]).cut());
	}

	@Test
	public void aFirstLineOver64KbIsCutBetweenCharacters() {
		// One byte first, so that 64 KB end inside a "ü".
		byte[] bytes = ("a" + "ü".repeat(MarkdownRender.HEAD)).getBytes(
				StandardCharsets.UTF_8);
		MarkdownRender.Page page = read(bytes);
		assertTrue(page.cut());
		assertEquals("a" + "ü".repeat(MarkdownRender.HEAD / 2 - 1),
				page.blocks().get(0).text().text());
	}

	@Test
	public void aPathOutsideTheRootIsText() {
		Text text = inline("[up](../../x.frag) [abs](/etc/passwd) " +
				"[dots](a/%2e%2e/%2E%2E/../x) [js](javascript%3Aalert(1)) " +
				"[git](../.git/config)");
		assertEquals("up abs dots js git", text.text());
		assertTrue(text.marks().isEmpty());
		assertNull(MarkdownRender.target("../../x.png", FILE));
		assertNull(MarkdownRender.target("x.png", null));
	}

	@Test
	public void codeSpansCloseOnlyOnARunOfTheirLength() {
		assertEquals("[a``b]", code(inline("`a``b`")));
		assertEquals("[a```b]", code(inline("``a```b``")));
		Text text = inline("```` a ``` b ````");
		assertEquals("a ``` b", text.text());
		assertEquals("[a ``` b]", code(text));
		// Emphasis does not close inside such a span.
		Text emphasis = inline("*a ``x* y`` c*");
		assertEquals("a x* y c", emphasis.text());
		assertEquals(List.of(new Mark(2, 6, Style.CODE, null),
				new Mark(0, 8, Style.EMPHASIS, null)), emphasis.marks());
	}

	@Test
	public void linkAddressesKeepBalancedParentheses() {
		Text text = inline("[Foo](https://en.wikipedia.org/wiki/Foo_(bar))");
		assertEquals("Foo (en.wikipedia.org)", text.text());
		assertEquals("https://en.wikipedia.org/wiki/Foo_(bar)",
				text.marks().get(0).target().path());
	}

	@Test
	public void aByteOrderMarkDoesNotHideTheFirstHeading() {
		byte[] rest = "# Title\n".getBytes(StandardCharsets.UTF_8);
		byte[] all = new byte[3 + rest.length];
		all[0] = (byte) 0xef;
		all[1] = (byte) 0xbb;
		all[2] = (byte) 0xbf;
		System.arraycopy(rest, 0, all, 3, rest.length);
		assertEquals("HEADING 1 Title", shape(read(all).blocks().get(0)));
	}

	@Test
	public void aPictureWithoutAltInTextShowsItsFileName() {
		Text text = inline("see ![](textures/a.png) here");
		assertEquals("see a.png here", text.text());
		assertEquals(List.of(new Mark(4, 9, Style.LINK,
				new Target("Examples/textures/a.png", false))), text.marks());
	}

	@Test
	public void aLongFenceComesInPiecesAtLineEnds() {
		StringBuilder sb = new StringBuilder("```\n");
		for (int i = 0; i < 2 * MarkdownRender.CODE_ROWS + 1; ++i) {
			sb.append("line ").append(i).append('\n');
		}
		List<Block> blocks = blocks(sb.append("```\n").toString());
		assertEquals(3, blocks.size());
		assertEquals(List.of(2, 3, 1), List.of(blocks.get(0).level(),
				blocks.get(1).level(), blocks.get(2).level()));
		assertTrue(blocks.get(0).text().text().startsWith("line 0\n"));
		assertTrue(blocks.get(1).text().text().startsWith("line 40\n"));
		assertEquals("line 80", blocks.get(2).text().text());
		assertEquals(0, blocks("```\nshort\n```").get(0).level());
	}

	@Test
	public void closingHashesOfAHeadingAreNotItsName() {
		assertEquals(List.of("HEADING 2 Start here", "HEADING 1 C#",
				"HEADING 1 ", "HEADING 3 a  b"),
				shapes(blocks("## Start here ##   \n# C#\n# ###\n### a  b ")));
	}

	private static Text inline(String s) {
		return MarkdownRender.inline(s, FILE);
	}

	private static List<Block> blocks(String s) {
		return MarkdownRender.blocks(s, FILE);
	}

	private static MarkdownRender.Page read(byte[] bytes) {
		return MarkdownRender.read(bytes, FILE);
	}

	private static String code(Text text) {
		StringBuilder sb = new StringBuilder();
		for (Mark mark : text.marks()) {
			if (mark.style() == Style.CODE) {
				sb.append('[').append(text.text(), mark.start(), mark.end())
						.append(']');
			}
		}
		return sb.toString();
	}

	private static List<String> shapes(List<Block> blocks) {
		return blocks.stream().map(MarkdownRenderTest::shape).toList();
	}

	private static String shape(Block block) {
		return block.kind() + " " + block.level() + " " +
				(block.marker().isEmpty() ? "" : block.marker() + " ") +
				block.text().text();
	}
}
