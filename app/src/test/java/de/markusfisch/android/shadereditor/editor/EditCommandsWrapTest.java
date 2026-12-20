package de.markusfisch.android.shadereditor.editor;

import static de.markusfisch.android.shadereditor.editor.EditCommandsTest.documentOf;
import static de.markusfisch.android.shadereditor.editor.EditCommandsTest.stateOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EditCommandsWrapTest {
	@Test
	public void insideALineTheSelectionStaysSelected() {
		Document document = documentOf("x = ^a + b|;");
		assertTrue(new EditCommands(document).wrap("("));
		assertEquals("x = (^a + b|);", stateOf(document));
		assertTrue(new EditCommands(document).wrap("["));
		assertEquals("x = ([^a + b|]);", stateOf(document));
	}

	@Test
	public void aBackwardsSelectionStaysBackwards() {
		Document document = documentOf("x = |a + b^;");
		new EditCommands(document).wrap("{");
		assertEquals("x = {|a + b^};", stateOf(document));
	}

	@Test
	public void parenthesesGoAroundWholeLinesInline() {
		Document document = documentOf("^a\nb|");
		new EditCommands(document).wrap("(");
		assertEquals("(^a\nb|)", stateOf(document));
	}

	@Test
	public void noSelectionOrAnotherKeyDoesNothing() {
		Document document = documentOf("a|b");
		assertFalse(new EditCommands(document).wrap("{"));
		document = documentOf("^a|b");
		assertFalse(new EditCommands(document).wrap("}"));
		assertFalse(new EditCommands(document).wrap("a"));
		assertEquals("^a|b", stateOf(document));
	}

	@Test
	public void wholeLinesGetABlock() {
		Document document = documentOf("\t^a;\n\tb;|\nc;");
		new EditCommands(document).wrap("{");
		assertEquals("\t|{\n\t\ta;\n\t\tb;\n\t}\nc;", stateOf(document));
	}

	@Test
	public void theBreakAfterTheLastLineMayBeSelected() {
		Document document = documentOf("\t^a;\n\tb;\n|c;");
		new EditCommands(document).wrap("{");
		assertEquals("\t|{\n\t\ta;\n\t\tb;\n\t}\nc;", stateOf(document));
	}

	@Test
	public void startAtTheLineStartCounts() {
		Document document = documentOf("^  a;\n  b;|");
		new EditCommands(document).wrap("{");
		assertEquals("  |{\n\t  a;\n\t  b;\n  }", stateOf(document));
	}

	@Test
	public void theLastLineOfTheFileWithoutABreak() {
		Document document = documentOf("a;\n^b;|");
		new EditCommands(document).wrap("{");
		assertEquals("a;\n|{\n\tb;\n}", stateOf(document));
	}

	@Test
	public void mixedIndentsKeepTheirLinesAndTheFirstOneSetsTheBraces() {
		Document document = documentOf("  \t^a;\n\t  b;|");
		new EditCommands(document).wrap("{");
		assertEquals("  \t|{\n\t  \ta;\n\t\t  b;\n  \t}", stateOf(document));
	}

	@Test
	public void windowsLineEndsAreLinesToo() {
		Document document = documentOf("^a;\r\nb;|\r\nc;");
		new EditCommands(document).wrap("{");
		assertEquals("|{\n\ta;\n\tb;\n}\nc;", stateOf(document));
	}

	@Test
	public void anEmptyLineStaysEmpty() {
		Document document = documentOf("^a;\n\nb;|");
		new EditCommands(document).wrap("{");
		assertEquals("|{\n\ta;\n\n\tb;\n}", stateOf(document));
	}

	@Test
	public void aSelectionBackwardsOverLinesIsTheSame() {
		Document document = documentOf("|a;\nb;^");
		new EditCommands(document).wrap("{");
		assertEquals("|{\n\ta;\n\tb;\n}", stateOf(document));
	}

	@Test
	public void aSelectionFromTheMiddleOfALineIsInline() {
		Document document = documentOf("x ^a;\nb;|");
		new EditCommands(document).wrap("{");
		assertEquals("x {^a;\nb;|}", stateOf(document));
	}

	@Test
	public void aBlankSelectionIsInline() {
		Document document = documentOf("^  |\na");
		new EditCommands(document).wrap("{");
		assertEquals("{^  |}\na", stateOf(document));
	}

	@Test
	public void undoBringsBackTheSelection() {
		Document document = documentOf("\t^a;\n\tb;|");
		new EditCommands(document).wrap("{");
		document.undo();
		assertEquals("\t^a;\n\tb;|", stateOf(document));
		document = documentOf("x ^a|;");
		new EditCommands(document).wrap("(");
		document.undo();
		assertEquals("x ^a|;", stateOf(document));
	}

	@Test
	public void manyLinesAreFast() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 5000; ++i) {
			sb.append("\tfloat v").append(i).append(" = 1.0;\n");
		}
		Document document = new Document(Text.of(sb));
		Text text = document.text();
		document.select(text.lineStart(1000), text.lineStart(3000));
		long t = System.nanoTime();
		new EditCommands(document).wrap("{");
		assertTrue(System.nanoTime() - t < 50_000_000L);
		assertEquals(5003, document.text().lineCount());
	}
}
