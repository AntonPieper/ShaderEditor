package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.JsonSyntax;
import de.markusfisch.android.shadereditor.syntax.PlainSyntax;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// A closer typed first in its line takes the indent of the line its opener
// stands in. '|' marks the caret, where the character is typed.
public class ClosingIndentTest {
	@Test
	public void aBraceTakesTheIndentOfItsOpeningLine() {
		assertEquals("void f() {\n\ta;\n}|", typed("void f() {\n\ta;\n\t|", "}"));
		assertEquals("\tif (a) {\n\t\tb;\n\t}|",
				typed("\tif (a) {\n\t\tb;\n\t\t|", "}"));
	}

	@Test
	public void nestedBlocksPairInnermostFirst() {
		assertEquals("a {\n\tb {\n\t\tc;\n\t}\n\td;\n}|",
				typed("a {\n\tb {\n\t\tc;\n\t}\n\td;\n\t|", "}"));
	}

	@Test
	public void theBraceStandsAtTheLineStartAfterABlankLine() {
		assertEquals("a {\n\n}|", typed("a {\n\n\t|", "}"));
	}

	@Test
	public void aLineWhoseIndentIsRightIsNotTouched() {
		Document document = document("a {\n\tb;\n|", GlslSyntax.INSTANCE);
		int revision = document.revision();
		document.type(document.selection().head(), document.selection().head(),
				Text.of("}"));
		assertEquals(revision + 1, document.revision());
	}

	@Test
	public void nothingChangesWithoutAnOpenerOrInAComment() {
		assertEquals("\tb;\n\t}|", typed("\tb;\n\t|", "}"));
		assertEquals("/* {\n\t}|", typed("/* {\n\t|", "}"));
		assertEquals("/* a\n\t}| */", typed("/* a\n\t| */", "}"));
		assertEquals("a // {\n\t}|", typed("a // {\n\t|", "}"));
	}

	@Test
	public void aBraceInACommentDoesNotPair() {
		assertEquals("a {\n\t// }\n}|", typed("a {\n\t// }\n\t|", "}"));
		String line = "\ta /* } */ { b; /* { */ {} /* } */ // {\n";
		assertEquals(line + "\t\tc;\n\t}|", typed(line + "\t\tc;\n\t\t|", "}"));
	}

	@Test
	public void aBraceInADocCommentDoesNotPair() {
		assertEquals("a {\n/** } `}` */\n}|",
				typed("a {\n/** } `}` */\n\t|", "}"));
	}

	@Test
	public void onlyTheFirstThingInTheLineCounts() {
		assertEquals("a {\n\tb;}|", typed("a {\n\tb;|", "}"));
	}

	@Test
	public void onlyOneTypedCharacterCounts() {
		assertEquals("a {\n}}|", typed("a {\n\t|", "}}"));
		Document document = document("a {\n\t|", GlslSyntax.INSTANCE);
		document.replace(5, 5, Text.of("}"));
		assertEquals("a {\n\t}", document.text().toString());
	}

	@Test
	public void theBraceAndItsIndentAreOneStepOfUndo() {
		Document document = document("a {\n\tb;\n\t|", GlslSyntax.INSTANCE);
		type(document, "}");
		assertEquals("a {\n\tb;\n}", document.text().toString());
		assertEquals(9, document.selection().head());
		document.undo();
		assertEquals("a {\n\tb;\n\t", document.text().toString());
	}

	@Test
	public void aKeyboardTypesItWithTheCaretBehindTheBrace() {
		Document document = document("a {\n\tb;\n\t|", GlslSyntax.INSTANCE);
		TextInput input = new TextInput(document,
				(selStart, selEnd, composingStart, composingEnd) -> {
				});
		assertTrue(input.commitText("}", 1));
		assertEquals("a {\n\tb;\n}", document.text().toString());
		assertEquals(9, document.selection().head());
	}

	@Test
	public void aComposingBraceStaysTheComposingText() {
		Document document = document("a {\n\tb;\n\t|", GlslSyntax.INSTANCE);
		TextInput input = new TextInput(document,
				(selStart, selEnd, composingStart, composingEnd) -> {
				});
		assertTrue(input.setComposingText("}", 1));
		assertEquals("a {\n\tb;\n}", document.text().toString());
		assertEquals(8, input.composingStart());
		assertEquals(9, input.composingEnd());
		assertEquals(9, document.selection().head());
	}

	@Test
	public void jsonClosesItsBracketsAndPlainTextNothing() {
		assertEquals("{\n\t[\n\t\t1\n\t]|", typed("{\n\t[\n\t\t1\n\t\t|", "]",
				JsonSyntax.INSTANCE));
		assertEquals("{\n\t\"}\"\n}|", typed("{\n\t\"}\"\n\t|", "}",
				JsonSyntax.INSTANCE));
		assertEquals("{\n\t}|", typed("{\n\t|", "}", PlainSyntax.INSTANCE));
	}

	@Test
	public void theOpenerIsSearchedNoFurtherThanABlockIsLong() {
		// In lines of any length: the opener's line counts too.
		String longest = "a".repeat(AutoIndent.BLOCK - 3) + "\n";
		assertEquals("{\n" + longest + "}|", typed("{\n" + longest + "\t|", "}"));
		assertEquals("{\na" + longest + "\t}|",
				typed("{\na" + longest + "\t|", "}"));
		String block = "a;\n".repeat((AutoIndent.BLOCK - 2) / 3);
		assertEquals("{\n" + block + "}|", typed("{\n" + block + "\t|", "}"));
		assertEquals("{\n" + block + "a;\n\t}|",
				typed("{\n" + block + "a;\n\t|", "}"));
	}

	private static String typed(String state, String chars) {
		return typed(state, chars, GlslSyntax.INSTANCE);
	}

	// Returns the text, with the caret at '|', after chars were typed.
	private static String typed(String state, String chars, Syntax syntax) {
		Document document = document(state, syntax);
		for (char c : chars.toCharArray()) {
			type(document, String.valueOf(c));
		}
		String text = document.text().toString();
		int caret = document.selection().head();
		return text.substring(0, caret) + "|" + text.substring(caret);
	}

	private static void type(Document document, String s) {
		Document.Selection at = document.selection();
		document.type(at.start(), at.end(), Text.of(s));
	}

	private static Document document(String marked, Syntax syntax) {
		int caret = marked.indexOf('|');
		Document document = new Document(Text.of(marked.replace("|", "")),
				() -> 0);
		document.select(caret, caret);
		LineStyles styles = new LineStyles(document, syntax, 100);
		document.setTypedRule((text, at) ->
				AutoIndent.closingIndent(text, at, styles));
		return document;
	}
}
