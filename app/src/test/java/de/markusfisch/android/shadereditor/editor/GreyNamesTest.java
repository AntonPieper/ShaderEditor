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
	public void itFollowsEditsAndLeavesAtTheFirstUse() {
		set();
		document.replace(0, 0, Text.of("// x\n"));
		assertEquals(A - 1, names.at(A + 5).from());
		assertArrayEquals(new int[]{6, 7}, names.columns(2));
		int main = document.text().toString().indexOf("}");
		document.replace(main, main, Text.of("\tab = 1.;\n"));
		assertEquals("a", names.at(A + 5).word());
		document.replace(main, main, Text.of("\ta = 1.;\n"));
		assertNull(names.at(A + 5));
	}

	@Test
	public void itCannotGoOnceItsDeclarationOrAnotherFileChanged() {
		set();
		document.replace(A - 1, A - 1, Text.of(" "));
		assertEquals(-1, names.at(A + 1).from());
		set();
		names.unsure();
		assertEquals(-1, names.at(A + 1).from());
		// "if (x)" at the end of the line above takes it for its body.
		set();
		document.replace(8, 8, Text.of(" if (x)"));
		assertEquals(-1, names.at(A + 8).from());
		// Itself changed, it is another name.
		document.replace(A + 9, A + 9, Text.of("b"));
		assertNull(names.at(A + 8));
	}

	@Test
	public void itCannotGoOnceTheCodeAboveItChanged() {
		// Below white space, comments and directives it is still the body.
		for (String gap : new String[]{"\n", "\n  \n\n", "\n// x\n",
				" // x\n\n/* x\n\ny */\n", "\n#if 1\n"}) {
			String text = "float c;\nfloat b;" + gap + "float a;\nfloat d;\n";
			int b = text.indexOf("float b;") + 8;
			for (int at : new int[]{b, b + 1, text.indexOf("float a;") - 1}) {
				Document edited = new Document(Text.of(text));
				GreyNames all = new GreyNames(edited);
				int a = text.indexOf("a;");
				all.set(edited.text(), List.of(new GreyNames.Name("a", a, a - 6,
						a + 3, false)));
				edited.replace(at, at, Text.of(" if (x)"));
				assertEquals(gap + at, -1, all.at(a + 7).from());
				// Further up it is another statement's.
				edited = new Document(Text.of(text));
				all = new GreyNames(edited);
				all.set(edited.text(), List.of(new GreyNames.Name("a", a, a - 6,
						a + 3, false)));
				edited.replace(0, 0, Text.of("if (x) "));
				assertEquals(a + 1, all.at(a + 7).from());
			}
		}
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
