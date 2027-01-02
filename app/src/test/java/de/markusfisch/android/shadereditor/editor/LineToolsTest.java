package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.editor.Document.Selection;
import de.markusfisch.android.shadereditor.editor.LineTools.Act;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;

import java.util.List;

// '^' stands for the anchor and '|' for the head, '|' alone for the caret.
public class LineToolsTest {
	private Document document;

	private LineTools tools(String state) {
		return tools(state, "//");
	}

	private LineTools tools(String state, String sign) {
		int anchor = state.indexOf('^');
		int head = state.indexOf('|');
		String text = state.replace("^", "").replace("|", "");
		if (anchor < 0) {
			anchor = head;
		} else if (anchor < head) {
			--head;
		} else {
			--anchor;
		}
		document = new Document(Text.of(text));
		document.select(anchor, head);
		return new LineTools(document, sign, 4);
	}

	private String state() {
		Selection selection = document.selection();
		StringBuilder s = new StringBuilder(document.text().toString());
		int anchor = selection.anchor(), head = selection.head();
		if (anchor == head) {
			return s.insert(head, '|').toString();
		}
		return s.insert(Math.max(anchor, head), anchor > head ? "^" : "|")
				.insert(Math.min(anchor, head), anchor > head ? "|" : "^")
				.toString();
	}

	private void check(String before, Act act, String after) {
		tools(before).run(act);
		assertEquals(after, state());
	}

	// As a last line is selected by its number, which has no end of its own.
	@Test
	public void fromTheEndOfALineToThatOfAnotherTheFirstStays() {
		check("a;^\nb;|", Act.COMMENT, "a;^\n//b;|");
		check("a;^\nb;|", Act.INDENT, "a;^\n\tb;|");
		check("a;^\nb;|", Act.UP, "^b;|\na;");
		check("a;\n^\nb;|", Act.UP, "a;\n^b;|\n");
		check("a;^\nb;\nc;|\nd;", Act.DOWN, "a;\nd;\n^b;\nc;|");
		// Of two empty lines the first is taken.
		check("^\n|\nb;", Act.DOWN, "\n^\n|b;");
		check("^\na;\n|\nb;", Act.INDENT, "^\n\ta;\n|\nb;");
	}

	// Out and in again is the text and the selection that were.
	private void toggles(String before, String out) {
		LineTools tools = tools(before);
		assertFalse(tools.commented());
		assertTrue(tools.run(Act.COMMENT));
		assertEquals(out, state());
		assertTrue(tools.commented());
		assertTrue(tools.run(Act.COMMENT));
		assertEquals(before, state());
	}

	@Test
	public void commentsAtTheLeastIndentAndBack() {
		toggles("\t^a;\n\t\tb;\n\n\tc;|\n",
				"\t//^a;\n\t//\tb;\n\n\t//c;|\n");
		toggles("^a;\n  b;|", "^//a;\n//  b;|");
	}

	@Test
	public void mixedLinesAllGoOut() {
		toggles("^//a;\nb;|", "^////a;\n//b;|");
	}

	@Test
	public void tabsAndBlanksMixedShareAColumn() {
		toggles("\t\t^a;\n    b;|", "\t//\t^a;\n    //b;|");
		// A tab that goes past the column is not split.
		toggles("  ^a;\n\tb;|", "  //^a;\n//\tb;|");
	}

	@Test
	public void aLineThatStartsWithOneSlashComesBack() {
		toggles("^/ 2.0|", "^// / 2.0|");
		toggles("^  /2.0\n\t/ 3.0|", "^  // /2.0\n// \t/ 3.0|");
	}

	@Test
	public void blankLinesStay() {
		toggles("^a\n   \n\nb|", "^//a\n   \n\n//b|");
		LineTools tools = tools("^ \n\n|x");
		assertFalse(tools.commentable());
		assertFalse(tools.run(Act.COMMENT));
	}

	@Test
	public void aSelectionThatEndsAtALineStartLeavesThatLine() {
		toggles("^a\nb\n|c", "^//a\n//b\n|c");
		toggles("|a\nb\n^c", "|//a\n//b\n^c");
		assertNull(tools("^a\n|b").state());
		check("^a\nb\n|c", Act.DOWN, "c\n^a\nb|");
	}

	@Test
	public void theCaretCommentsItsLineAndGoesAlong() {
		check("\ta|b\nc", Act.COMMENT, "\t//a|b\nc");
		check("|ab", Act.COMMENT, "|//ab");
	}

	@Test
	public void aLineContinuedTakesTheNext() {
		LineTools tools = tools("^#define A \\|\n  1 + \\\n  2\nx");
		tools.run(Act.COMMENT);
		assertEquals("//#define A \\\n//  1 + \\\n//  2\nx",
				document.text().toString());
		tools.run(Act.COMMENT);
		assertEquals("#define A \\\n  1 + \\\n  2\nx",
				document.text().toString());
		// Its last line, with nothing to take along.
		check("|a \\", Act.COMMENT, "|//a \\");
	}

	@Test
	public void aDocCommentIsNotCommentedOut() {
		toggles("^/// Glow.\n///|", "^///// Glow.\n/////|");
		check("^/// a\nfloat f;|", Act.COMMENT, "^///// a\n//float f;|");
		assertTrue(tools("^////////\n// a|").commented());
	}

	// Refused for its size, an act changes nothing and leaves no batch open.
	@Test
	public void aTextAtTheLimitStaysAsItIs() {
		String text = "a\n".repeat((int) (Document.MAX_BYTES / 2) - 1) + "aa";
		for (Act act : new Act[]{Act.COMMENT, Act.INDENT}) {
			Document full = new Document(Text.of(text));
			full.select(text.length() - 4, text.length());
			assertFalse(new LineTools(full, "//", 4).run(act));
			assertFalse(full.isInBatch());
			assertEquals(text.length(), full.text().length());
		}
	}

	@Test
	public void movingPastAnEqualLineCounts() {
		LineTools tools = tools("a\n|a");
		assertTrue(tools.run(Act.UP));
		assertEquals("|a\na", state());
	}

	@Test
	public void outdentTakesOneStepAndNeverText() {
		check("\t\t^a\n      b\nc|", Act.OUTDENT, "\t^a\n  b\nc|");
		LineTools tools = tools("^a\nb|");
		assertFalse(tools.run(Act.OUTDENT));
	}

	@Test
	public void outdentKeepsTheLastLineSelected() {
		check("^a\n\tb|", Act.OUTDENT, "^a\nb|");
		check("^x\n\ta|b", Act.OUTDENT, "^x\na|b");
		check("^x\n\t|b", Act.OUTDENT, "^x\nb|");
		check("x\n^y\n \t|z", Act.OUTDENT, "x\n^y\nz|");
	}

	@Test
	public void indentAndOutdentOneLine() {
		check("|a", Act.INDENT, "|\ta");
		check("\t|a", Act.OUTDENT, "|a");
	}

	@Test
	public void movesAgainAndAgainToTheEnds() {
		LineTools tools = tools("a\nb\n^c\nd|");
		assertTrue(tools.run(Act.UP));
		assertEquals("a\n^c\nd|\nb", state());
		assertTrue(tools.run(Act.UP));
		assertEquals("^c\nd|\na\nb", state());
		assertFalse(tools.state().up());
		assertFalse(tools.run(Act.UP));
		tools.run(Act.DOWN);
		tools.run(Act.DOWN);
		assertEquals("a\nb\n^c\nd|", state());
		assertFalse(tools.state().down());
		assertFalse(tools.run(Act.DOWN));
	}

	@Test
	public void movesPastALineWithoutABreakAndEmptyOnes() {
		check("^a\nb|\nlonger", Act.DOWN, "longer\n^a\nb|");
		check("a\n\n^b\nc|", Act.UP, "a\n^b\nc|\n");
		check("^a\nb\n|", Act.DOWN, "\n^a\nb|");
		check("|a", Act.UP, "|a");
		check("c\n|b^\n", Act.UP, "|b^\nc\n");
	}

	@Test
	public void oneStepOfUndoWithTheSelection() {
		for (Act act : Act.values()) {
			String before = "x\n\t^a\n\tb|\ny";
			LineTools tools = tools(before);
			assertTrue(act.name(), tools.run(act));
			document.undo();
			assertEquals(act.name(), before, state());
			assertFalse(act.name(), document.canUndo());
		}
	}

	@Test
	public void windowsLineEndsAreLines() {
		LineTools tools = tools("|");
		document.replace(0, 0, Text.of("a\r\nb"));
		document.select(0, 3);
		tools.run(Act.COMMENT);
		assertEquals("^//a\n//b|", state());
	}

	@Test
	public void noCommentWithoutASign() {
		LineTools tools = tools("^a\nb|", null);
		assertFalse(tools.state().commentable());
		assertFalse(tools.run(Act.COMMENT));
		assertTrue(tools.run(Act.INDENT));
	}

	@Test
	public void nothingInATextThatIsOnlyRead() {
		Document read = Document.readOnly(Text.of("a\nb"));
		read.select(0, 3);
		LineTools tools = new LineTools(read, "//", 4);
		assertNull(tools.state());
		for (Act act : Act.values()) {
			assertFalse(tools.run(act));
		}
	}

	@Test
	public void indentingKeepsTheMarks() {
		for (Act act : new Act[]{Act.INDENT, Act.OUTDENT}) {
			LineTools tools = tools("x\n\t^a\n\tb|\ny");
			LineMarks marks = new LineMarks(document);
			marks.set(document.revision(), List.of(new ProjectDiagnostic(
					Severity.ERROR, "bad", null, 3, "bad")));
			tools.run(act);
			assertEquals(act.name(), Severity.ERROR, marks.severity(2));
		}
	}

	// Commented out all of 20,000 lines in under 100 ms, the best of a few
	// for a busy machine; the text is the one it was afterwards.
	@Test
	public void manyLinesAtOnce() {
		String text = "\tfloat v = sin(time);\n".repeat(20_000);
		LineTools tools = tools("^" + text + "|");
		long best = Long.MAX_VALUE;
		for (int i = 0; i < 10; ++i) {
			long start = System.nanoTime();
			tools.run(Act.COMMENT);
			best = Math.min(best, System.nanoTime() - start);
		}
		System.out.println("comment 20000 lines ms " + best / 1e6);
		assertEquals(text, document.text().toString());
		assertTrue(best < 100_000_000);
	}
}
