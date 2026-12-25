package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;

public class LineMarksTest {
	private static final String TEXT = "a0\nb1\nc2\nd3\ne4";

	@Test
	public void marksTheLinesOfDiagnostics() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = new LineMarks(document);
		marks.set(document.revision(), List.of(
				warning(2), error(2), warning(4), error(0), error(6)));
		assertEquals("_ E _ W _", marked(marks, document));
		marks.set(document.revision(), List.of());
		assertEquals("_ _ _ _ _", marked(marks, document));
	}

	@Test
	public void diagnosticsOfAnOlderTextAreLeftOut() {
		Document document = new Document(Text.of("a\nb"));
		LineMarks marks = new LineMarks(document);
		int revision = document.revision();
		document.replace(0, 0, Text.of("z\n"));
		assertFalse(marks.set(revision, List.of(error(2))));
		assertEquals("_ _ _", marked(marks, document));
		assertTrue(marks.set(document.revision(), List.of(error(3))));
		assertEquals("_ _ E", marked(marks, document));
	}

	// The list of errors finds the row of an error where its mark is
	// now, also after lines were put in above it.
	@Test
	public void findsTheLineAnErrorIsMarkedOnNow() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = new LineMarks(document);
		marks.set(document.revision(), List.of(error(2, "x"),
				error(4, "y"), error(5, "x"), warning(1)));
		document.replace(0, 0, Text.of("\n"));

		assertEquals(2, marks.lineOf(1, "x"));
		assertEquals(5, marks.lineOf(4, "x"));
		assertEquals(4, marks.lineOf(3, "y"));
		assertEquals(-1, marks.lineOf(0, "v"));
		assertEquals(-1, marks.lineOf(1, "z"));
	}

	// The token the trees place an error at moves with edits of other
	// lines, goes once its line or the error's is edited, and goes with
	// the next result.
	@Test
	public void theLocatedTokenMovesUntilItsLineIsEdited() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = new LineMarks(document);
		marks.set(document.revision(), List.of(error(3)));
		marks.locate(2, 1, 1, 2);
		document.replace(0, 0, Text.of("\n"));
		assertArrayEquals(new int[]{3, 2, 1, 2}, marks.located());
		int d3 = document.text().lineStart(4);
		document.replace(d3, d3 + 1, Text.of("x"));
		assertArrayEquals(new int[]{3, 2, 1, 2}, marks.located());
		int b1 = document.text().lineStart(2);
		document.replace(b1 + 1, b1 + 2, Text.of("x"));
		assertEquals(null, marks.located());
		marks.locate(3, 3, 0, 0);
		document.replace(b1, b1, Text.of("x"));
		assertArrayEquals(new int[]{3, 3, 0, 0}, marks.located());
		// A whole line taken out or put in right in front of its line
		// moves it; joined to the line before, it goes.
		document.replace(b1, document.text().lineStart(3), Text.of(""));
		assertArrayEquals(new int[]{2, 2, 0, 0}, marks.located());
		document.replace(b1, b1, Text.of("y\n"));
		assertArrayEquals(new int[]{3, 3, 0, 0}, marks.located());
		document.replace(b1 + 1, b1 + 2, Text.of(""));
		assertEquals(null, marks.located());
		marks.locate(3, 3, 0, 0);
		marks.set(document.revision(), List.of(error(4)));
		assertEquals(null, marks.located());
	}

	// Going to an error goes to its wave: its line and column, which may
	// be on the line before; an error without one has none.
	@Test
	public void waveOfAnErrorIsWhereItsTokenIs() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = new LineMarks(document);
		marks.set(document.revision(), List.of(error(3), error(4)));
		assertEquals(null, marks.waveOf(2));
		marks.locate(2, 1, 1, 2);
		assertArrayEquals(new int[]{1, 1}, marks.waveOf(2));
		assertEquals(null, marks.waveOf(3));
		document.replace(0, 0, Text.of("\n"));
		assertArrayEquals(new int[]{2, 1}, marks.waveOf(3));
	}

	// The missing ';' lives as long as the first error's marks: it moves
	// with edits elsewhere, is changed by an edit on its line, and goes
	// with the next build's result, as does the column its trees gave.
	@Test
	public void missingSemicolonLivesUntilTheNextResult() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = new LineMarks(document);
		marks.set(document.revision(), List.of(error(3, "'x' : syntax error"),
				ProjectDiagnostic.missingSemicolon(null, 2, "a")));
		assertEquals(1, marks.hintFor(2));
		assertEquals(-1, marks.hintFor(1));
		assertEquals(-1, marks.semicolonColumn());
		marks.placeSemicolon(1);
		document.replace(0, 0, Text.of("\n"));
		assertEquals(2, marks.hintFor(3));
		assertFalse(marks.hintChanged());
		int b1 = document.text().lineStart(2);
		document.replace(b1 + 1, b1 + 2, Text.of("x"));
		assertEquals(2, marks.hintFor(3));
		assertTrue(marks.hintChanged());
		assertEquals(1, marks.semicolonColumn());
		marks.set(document.revision(), List.of(error(4), warning(3)));
		assertEquals(-1, marks.hintFor(3));
		assertFalse(marks.hintChanged());
		assertEquals(-1, marks.semicolonColumn());
	}

	@Test
	public void movesWithLinesInsertedOrRemovedAbove() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, error(3));
		document.replace(1, 1, Text.of("\nx\n"));
		assertEquals("_ _ _ _ E _ _", marked(marks, document));
		document.replace(2, 6, Text.EMPTY);
		assertEquals("_ _ E _ _", marked(marks, document));
	}

	@Test
	public void staysWhenItsLineIsEditedOrSplit() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, error(2));
		document.replace(4, 4, Text.of("xy"));
		document.replace(4, 5, Text.of("\n"));
		document.replace(document.text().lineStart(2) - 1,
				document.text().lineStart(2) - 1, Text.of("\n"));
		assertEquals("_ E _ _ _ _ _", marked(marks, document));
	}

	@Test
	public void followsItsTextWhenALineBreakIsTypedAtItsStart() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, error(2));
		document.replace(3, 3, Text.of("\n\n"));
		assertEquals("_ _ _ E _ _ _", marked(marks, document));
	}

	@Test
	public void isDroppedWhenItsLineIsJoinedToTheOneBefore() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, error(3));
		document.replace(5, 6, Text.EMPTY);
		assertEquals("_ _ _ _", marked(marks, document));
		assertEquals("a0\nb1c2\nd3\ne4", document.text().toString());
	}

	@Test
	public void isDroppedByAJoinAndNotBroughtBackByItsUndo() {
		Document document = new Document(Text.of("a\nb"));
		LineMarks marks = marked(document, warning(1), error(2));
		document.replace(1, 2, Text.EMPTY);
		document.undo();
		assertEquals("W _", marked(marks, document));
	}

	@Test
	public void movesWhenAllInFrontOfItsLineIsRemoved() {
		Document document = new Document(Text.of("a\nb"));
		LineMarks marks = marked(document, error(2));
		document.replace(0, 2, Text.EMPTY);
		assertEquals("E", marked(marks, document));
		document.undo();
		assertEquals("_ E", marked(marks, document));
	}

	@Test
	public void staysOnItsLineWhenLinesAreIndented() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, warning(2), error(3));
		document.select(0, document.text().length());
		new EditCommands(document).indent();
		assertEquals("_ W E _ _", marked(marks, document));
		document.undo();
		assertEquals("_ W E _ _", marked(marks, document));
	}

	@Test
	public void isDroppedWhenAllTextOfItsLineIsRemoved() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, error(2), error(3), error(5));
		// The whole second line with its line break.
		document.replace(3, 6, Text.EMPTY);
		// The text of the new second line, typed over.
		document.replace(3, 5, Text.of("x"));
		assertEquals("_ _ _ E", marked(marks, document));
	}

	@Test
	public void onAnEmptyLineIsDroppedWhenTextNextToItsStartIsRemoved() {
		Document document = new Document(Text.of("a\n\n\nb"));
		LineMarks marks = marked(document, error(2), error(3));
		document.replace(2, 2, Text.of("x"));
		assertEquals("_ E E _", marked(marks, document));
		// Backspace at the start of the empty line.
		document.replace(3, 4, Text.EMPTY);
		assertEquals("_ E _", marked(marks, document));
	}

	@Test
	public void countsChangesOfTheMarksOnly() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, error(3));
		int changes = marks.changes();
		document.replace(7, 7, Text.of("xy"));
		assertEquals(changes, marks.changes());
		document.replace(0, 0, Text.of("\n"));
		assertEquals(changes + 1, marks.changes());
		marks.set(document.revision(), List.of(error(4)));
		assertEquals(changes + 2, marks.changes());
	}

	@Test
	public void keepsTheMessagesOfALinesErrorsInOrder() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = new LineMarks(document);
		marks.set(document.revision(), List.of(error(4, "b"), warning(2),
				error(2, "first"), error(4, "a"), error(2, "second")));
		assertEquals(List.of("first", "second"), marks.messages(1));
		assertEquals(List.of("b", "a"), marks.messages(3));
		assertEquals(List.of(), marks.messages(0));
		assertArrayEquals(new int[]{1, 3}, marks.errorLines());
	}

	@Test
	public void theOpenLineFollowsItsMark() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, error(3), warning(5));
		assertFalse(marks.open(3));
		assertEquals(-1, marks.open());
		assertTrue(marks.open(2));
		document.replace(0, 0, Text.of("\n"));
		assertEquals(3, marks.open());
		marks.set(document.revision(), List.of(error(4), error(5)));
		assertEquals(3, marks.open());
		marks.set(document.revision(), List.of(error(5)));
		assertEquals(-1, marks.open());
		marks.open(4);
		document.replace(document.text().lineStart(4),
				document.text().lineStart(5), Text.EMPTY);
		assertEquals(-1, marks.open());
	}

	// A warning's row opens only when asked for. What is read after the
	// picture is missing in the report before it: the row stays.
	@Test
	public void aWarningsRowStaysWhileWarningsAreAwaited() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, warning(2));
		assertEquals(List.of("w"), marks.messages(1));
		assertEquals(-1, marks.open());
		assertTrue(marks.open(1));
		marks.awaits(true);
		marks.set(document.revision(), List.of());
		assertEquals(1, marks.open());
		assertEquals(List.of("w"), marks.messages(1));
		marks.set(document.revision(), List.of(warning(2)));
		assertEquals(List.of("w"), marks.messages(1));
		marks.awaits(false);
		marks.set(document.revision(), List.of());
		assertEquals(-1, marks.open());
		assertEquals(null, marks.severity(1));
	}

	@Test
	public void aCuredWarningDoesNotOpenWhenItComesBack() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, warning(2), warning(5));
		marks.open(1);
		marks.set(document.revision(), List.of(warning(5)));
		assertEquals(-1, marks.open());
		marks.set(document.revision(), List.of(warning(2), warning(5)));
		assertEquals(-1, marks.open());
	}

	@Test
	public void noWarningTakesTheOpenRowOfAnErrorThatIsGone() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, warning(2), error(2, "x"));
		assertEquals(List.of("x"), marks.messages(1));
		marks.open(1);
		marks.set(document.revision(), List.of(warning(2)));
		assertEquals(-1, marks.open());
	}

	@Test
	public void staysWhereItIsOnceClosed() {
		Document document = new Document(Text.of(TEXT));
		LineMarks marks = marked(document, error(3));
		marks.close();
		document.replace(0, 0, Text.of("x\n"));
		assertEquals("_ _ E _ _ _", marked(marks, document));
	}

	@Test
	public void isDroppedWhenItsLinesAreReplacedByAsManyOthers() {
		Document document = new Document(Text.of("ok;\nbad bad;\nok2;\nend"));
		LineMarks marks = marked(document, error(2));
		document.replace(4, 17, Text.of("x\ny"));
		assertEquals("ok;\nx\ny\nend", document.text().toString());
		assertEquals("_ _ _ _", marked(marks, document));
		// A blank line too, and a line that only ends as the old one.
		document = new Document(Text.of("\t\nx"));
		marks = marked(document, error(1));
		document.replace(0, 2, Text.of("p\nq"));
		assertEquals("_ _", marked(marks, document));
		document = new Document(Text.of("a\nfoo;\nb"));
		marks = marked(document, error(2));
		document.replace(2, 8, Text.of("barfoo;\nc"));
		assertEquals("_ _ _", marked(marks, document));
	}

	private static LineMarks marked(Document document,
			ProjectDiagnostic... diagnostics) {
		LineMarks marks = new LineMarks(document);
		marks.set(document.revision(), List.of(diagnostics));
		return marks;
	}

	private static String marked(LineMarks marks, Document document) {
		List<String> lines = new ArrayList<>();
		for (int i = 0, n = document.text().lineCount(); i < n; ++i) {
			Severity severity = marks.severity(i);
			lines.add(severity == null ? "_" : severity.name().substring(0, 1));
		}
		return String.join(" ", lines);
	}

	private static ProjectDiagnostic error(int line) {
		return error(line, "e");
	}

	private static ProjectDiagnostic error(int line, String message) {
		return new ProjectDiagnostic(Severity.ERROR, message, null, line);
	}

	private static ProjectDiagnostic warning(int line) {
		return new ProjectDiagnostic(Severity.WARNING, "w", null, line);
	}
}
