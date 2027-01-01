package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Style;

public class GreyNamesTest {
	private static final String TEXT = "float b;\nfloat a;\n\nvoid main() {\n}\n";
	private static final int A = TEXT.indexOf("a;");

	private final Document document = new Document(Text.of(TEXT));
	private final GreyNames names = new GreyNames(document);

	private void set() {
		int a = document.text().toString().indexOf("a;");
		int line = document.text().lineStart(document.text().lineOf(a));
		names.set(document.text(), List.of(new GreyNames.Name("a", a, line,
				a + 3, false)));
	}

	@Test
	public void aNameIsNotGreyFirstWhileTheCaretIsInItsLine() {
		document.select(A, A);
		set();
		assertNull(names.at(A));
		document.select(0, 0);
		assertTrue(names.reveal());
		// It stays so when the caret comes, and over the next build.
		document.select(A, A);
		names.reveal();
		set();
		assertEquals("a", names.at(A).word());
	}

	@Test
	public void aTextThatWasRunIsDoneUntilTheNextEdit() {
		document.select(A, A);
		// Also where the names were told before.
		set();
		assertTrue(names.done());
		assertEquals("a", names.at(A).word());
		document.replace(A, A + 1, Text.of("c"));
		document.replace(A, A + 1, Text.of("a"));
		document.select(A, A);
		set();
		assertNull(names.at(A));
		// And where they are told after.
		document.replace(0, 0, Text.EMPTY);
		names.done();
		set();
		assertEquals("a", names.at(A).word());
	}

	@Test
	public void itFollowsEditsAndLeavesAtTheFirstUse() {
		set();
		document.replace(0, 0, Text.of("// x\n"));
		assertEquals("a", names.at(A + 5).word());
		assertArrayEquals(new int[]{6, 7}, names.columns(2));
		int main = document.text().toString().indexOf("}");
		document.replace(main, main, Text.of("\tab = 1.;\n"));
		assertEquals("a", names.at(A + 5).word());
		document.replace(main, main, Text.of("\ta = 1.;\n"));
		assertNull(names.at(A + 5));
	}

	@Test
	public void itCanGoOnlyFromTheTextThatWasBuilt() {
		set();
		assertEquals(A - 6, names.removable(A).from());
		names.unsure();
		assertNull(names.removable(A));
		set();
		// Any edit, be it far behind it.
		int end = document.text().length();
		document.replace(end, end, Text.of("\n"));
		assertEquals("a", names.at(A).word());
		assertNull(names.removable(A));
		set();
		assertEquals(A - 6, names.removable(A).from());
		// Itself changed, it is another name.
		document.replace(A + 1, A + 1, Text.of("b"));
		assertNull(names.at(A));
	}

	@Test
	public void noneStaysOnceOtherLinesMayBecomeCode() {
		String[][] edits = {
				// What is in the line, what is replaced in it, and by what.
				{"/*", "/*", ""}, {"", "", "/*"}, {"*/", "*/", ""},
				{"/", "/", "/*"}, {"/* x */", "x", "y"}, {"x */", "x", "y"},
				{"#if 0", "0", "1"}, {" \t# endif", "endif", ""},
				{"", "", "#else"}, {"x\n#if 0\ny", "x\n#if 0\ny", ""}};
		for (String[] edit : edits) {
			String text = TEXT + edit[0] + "\nfloat z;\n";
			Document edited = new Document(Text.of(text));
			GreyNames all = new GreyNames(edited);
			all.set(edited.text(), List.of(new GreyNames.Name("a", A, A - 6,
					A + 3, false)));
			int at = text.indexOf(edit[1], TEXT.length());
			edited.replace(at, at + edit[1].length(), Text.of(edit[2]));
			assertNull(String.join(" ", edit), all.at(A));
		}
		// A '#' or a '/' within a line is none of them.
		set();
		int end = document.text().length();
		document.replace(end, end, Text.of("b / 2 # * 2 // x"));
		assertEquals("a", names.at(A).word());
	}

	@Test
	public void onlyTheNameHasTheColourOfComments() {
		LineStyles styles = new LineStyles(document, GlslSyntax.INSTANCE,
				LineStyles.BUDGET);
		styles.setGrey(names);
		LineStyles.Runs before = styles.runs(1);
		set();
		LineStyles.Runs runs = styles.runs(1);
		int greys = 0;
		for (int i = 0; i < runs.size(); ++i) {
			if (runs.style(i) == Style.COMMENT) {
				++greys;
				assertEquals(6, runs.start(i));
				assertEquals(7, runs.end(i));
			}
		}
		assertEquals(1, greys);
		assertEquals(before.size(), runs.size());
	}
}
