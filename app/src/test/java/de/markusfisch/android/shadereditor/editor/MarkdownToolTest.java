package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// A "|" in a text is the caret; two are what is selected.
public class MarkdownToolTest {
	@Test
	public void headingGoesOnAndOff() {
		assertApply(MarkdownTool.HEADING, "Use |it", "## Use |it");
		assertApply(MarkdownTool.HEADING, "- a\n- o|ne", "- a\n## o|ne");
		assertApply(MarkdownTool.HEADING, "  1. |", "## |");
		assertApply(MarkdownTool.HEADING, "## Use |it", "Use |it");
		assertApply(MarkdownTool.HEADING, "# Us|e", "Us|e");
		assertApply(MarkdownTool.HEADING, "a\n\n|", "a\n\n## |");
		assertOn(MarkdownTool.HEADING, "## Us|e");
		assertOff(MarkdownTool.HEADING, "#no|t one");
	}

	@Test
	public void boldWrapsTheWordOrTheSelection() {
		assertApply(MarkdownTool.BOLD, "the la|mp on", "the **la|mp** on");
		assertApply(MarkdownTool.BOLD, "the **la|mp** on", "the la|mp on");
		assertApply(MarkdownTool.BOLD, "|the lamp| on", "**|the lamp|** on");
		assertApply(MarkdownTool.BOLD, "**|the lamp|** on", "|the lamp| on");
		assertApply(MarkdownTool.BOLD, "|**the lamp**| on", "|the lamp| on");
		assertApply(MarkdownTool.BOLD, "a |", "a **|**");
		assertApply(MarkdownTool.BOLD, "a **|**", "a |");
		assertOn(MarkdownTool.BOLD, "**a|b**");
		assertOff(MarkdownTool.BOLD, "**ab**| c");
		assertOff(MarkdownTool.BOLD, "**a** b|c **d**");
	}

	@Test
	public void boldOverSeveralLinesWrapsEach() {
		assertApply(MarkdownTool.BOLD, "|one\n\ntwo|", "**|one**\n\n**two|**");
	}

	@Test
	public void boldOverSeveralLinesComesOffAgain() {
		Document document = at("|one\n\ntwo|");
		MarkdownTool.BOLD.apply(document);
		assertTrue(MarkdownTool.BOLD.isOn(document));
		MarkdownTool.BOLD.apply(document);
		assertEquals("|one\n\ntwo|", shown(document));
		assertApply(MarkdownTool.BOLD, "|**one**\ntwo|",
				"|**one**\n**two|**");
	}

	@Test
	public void marksGoBehindThoseOfAListAndALinkStaysInItsLine() {
		assertApply(MarkdownTool.BOLD, "|- a\n- b|", "|- **a**\n- **b|**");
		assertApply(MarkdownTool.CODE, "|## a|", "|## `a|`");
		assertApply(MarkdownTool.LINK, "|one\n\ntwo|", "[one](|)\n\ntwo");
	}

	@Test
	public void onePairGoesAroundWhatPartlyHasIt() {
		assertApply(MarkdownTool.BOLD, "|a **b** c|", "**|a b c|**");
		assertApply(MarkdownTool.BOLD, "|**a** b|", "**|a b|**");
		assertApply(MarkdownTool.CODE, "|a `b` c|", "`|a b c|`");
		assertApply(MarkdownTool.BOLD, "a **b|b** c|", "a **b|b c|**");
	}

	@Test
	public void codeRulesAndBlankLinesTakeNoMarks() {
		assertApply(MarkdownTool.BOLD,
				"|a\n  \n```\nx;\n```\n---\nb|",
				"**|a**\n  \n```\nx;\n```\n---\n**b|**");
		assertApply(MarkdownTool.BOLD, "|> - one|", "|> - **one|**");
	}

	@Test
	public void listGoesOnAndOffForAllLinesSelected() {
		assertApply(MarkdownTool.LIST, "Us|e", "- Us|e");
		assertApply(MarkdownTool.LIST, "- Us|e", "Us|e");
		assertApply(MarkdownTool.LIST, "|a\nb\n\nc|", "- |a\n- b\n\n- c|");
		assertApply(MarkdownTool.LIST, "- |a\n- b|", "|a\nb|");
		assertApply(MarkdownTool.LIST, "- |a\nb|", "- |a\n- b|");
		assertApply(MarkdownTool.LIST, "3. thr|ee", "thr|ee");
		assertApply(MarkdownTool.LIST, "|", "- |");
	}

	@Test
	public void linkAsksForItsTargetAndComesOff() {
		assertApply(MarkdownTool.LINK, "see the so|lids now",
				"see the [solids](|) now");
		assertApply(MarkdownTool.LINK, "see |the bodies| now",
				"see [the bodies](|) now");
		assertApply(MarkdownTool.LINK, "see [the bo|dies](a.glsl)",
				"see the bo|dies");
		assertApply(MarkdownTool.LINK, "a |", "a [|]()");
		assertTrue(MarkdownTool.asksTarget(at("[a](|)")));
		assertFalse(MarkdownTool.asksTarget(at("[a](b|)")));
	}

	@Test
	public void codeWrapsAWordAndAName() {
		assertApply(MarkdownTool.CODE, "in solids.gl|sl.",
				"in `solids.gl|sl`.");
		assertApply(MarkdownTool.CODE, "in `LA|MP`", "in LA|MP");
		assertOn(MarkdownTool.CODE, "`a|`");
	}

	@Test
	public void eachUseIsOneStepOfUndo() {
		Document document = at("|a\nb|");
		MarkdownTool.LIST.apply(document);
		document.undo();
		assertEquals("a\nb", document.text().toString());
		assertFalse(document.canUndo());
	}

	@Test
	public void enterBeginsAParagraph() {
		assertEnter("ab|", "ab\n\n|");
		assertEnter("ab| cd", "ab\n\n|cd");
		assertEnter("## Use|", "## Use\n\n|");
		assertEnter("a\n\n|", "a\n\n\n|");
		assertEnter("a|bc|d", "a\n\n|d");
	}

	@Test
	public void enterGoesOnInAListAndEndsItOnAnEmptyItem() {
		assertEnter("- a|", "- a\n- |");
		assertEnter("  * a|", "  * a\n  * |");
		assertEnter("9. a|", "9. a\n10. |");
		assertEnter("- a\n- |", "- a\n\n|");
		assertEnter("- |", "|");
		assertEnter("> a|", "> a\n> |");
		assertEnter("> a\n> |", "> a\n\n|");
	}

	@Test
	public void enterInAFenceOfCodeOnlyBreaksTheLine() {
		assertEnter("```\nx;|\n```", "```\nx;\n|\n```");
		assertEnter("```|", "```\n|");
		assertEnter("```\nx;\n```|", "```\nx;\n```\n\n|");
	}

	private static void assertEnter(String before, String after) {
		Document document = at(before);
		MarkdownTool.enter(document);
		assertEquals(after, shown(document));
	}

	@Test
	public void theEmptyItemAtTheEndGoes() {
		assertDropped("- one\n- ", "", "- one");
		assertDropped("- one\n- \n", "", "- one\n");
		assertDropped("2. a\n3. ", "", "2. a");
		assertDropped("text\n\n- ", "text", "text");
		// The one filled and the new one behind it.
		assertDropped("- a\n- b\n- \n", "- a\n- \n", "- a\n- b\n");
		// Added on an empty last line, which stays.
		assertDropped("A\n\n- ", "A\n\n", "A\n\n");
	}

	@Test
	public void whatOnlyLooksLikeAnEmptyItemStays() {
		assertStays("Made in\n\n2024. ", "");
		assertStays("```\nfoo\n- ", "");
		assertStays("Title\n-", "");
		assertStays("- - - ", "");
		// The text came with it.
		assertStays("- a\n- ", "- a\n- \nTail\n");
	}

	private static void assertDropped(String typed, String before,
			String left) {
		Document document = new Document(Text.of(typed));
		MarkdownTool.dropEmptyItem(document, before);
		assertEquals(left, document.text().toString());
	}

	private static void assertStays(String typed, String before) {
		assertDropped(typed, before, typed);
	}

	private static void assertApply(MarkdownTool tool, String before,
			String after) {
		Document document = at(before);
		tool.apply(document);
		assertEquals(after, shown(document));
	}

	private static void assertOn(MarkdownTool tool, String text) {
		assertTrue(text, tool.isOn(at(text)));
	}

	private static void assertOff(MarkdownTool tool, String text) {
		assertFalse(text, tool.isOn(at(text)));
	}

	private static Document at(String marked) {
		int from = marked.indexOf('|');
		int to = marked.lastIndexOf('|') - (from == marked.lastIndexOf('|')
				? 0 : 1);
		Document document = new Document(Text.of(marked.replace("|", "")));
		document.select(from, to);
		return document;
	}

	private static String shown(Document document) {
		StringBuilder text = new StringBuilder(document.text().toString());
		Document.Selection selection = document.selection();
		if (!selection.isEmpty()) {
			text.insert(selection.end(), '|');
		}
		return text.insert(selection.start(), '|').toString();
	}
}
