package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// What each side of a conflict changed against the file both had.
public class WordsTest {
	@Test
	public void numbersChangedOnBothSidesOfOneLine() {
		Words.Reckoned both = reckon("vec3 low = vec3(0.98, 0.45, 0.35);",
				"vec3 low = vec3(1.0, 0.45, 0.35);",
				"vec3 low = vec3(0.98, 0.45, 0.55);");
		assertEquals("vec3 low = vec3(1.0, 0.45, 0.55);\n", both.combined());
		assertEquals("[1.0]", marked("vec3 low = vec3(1.0, 0.45, 0.35);",
				both.ours()[0]));
		assertEquals("[0.55]", marked("vec3 low = vec3(0.98, 0.45, 0.55);",
				both.theirs()[0]));
	}

	@Test
	public void theSameNumberTwiceIsNotCombined() {
		Words.Reckoned both = reckon("x = 1.;", "x = 2.;", "x = 3.;");
		assertNull(both.combined());
		assertEquals("[2.]", marked("x = 2.;", both.ours()[0]));
		assertEquals("[3.]", marked("x = 3.;", both.theirs()[0]));
	}

	@Test
	public void changesThatTouchAreNotCombined() {
		assertNull(reckon("f(a, b)", "f(x, b)", "f(ay b)").combined());
	}

	@Test
	public void whatOneSideAddsAndTheOtherChanges() {
		Words.Reckoned both = reckon("float g = exp(-d * 6.0) * 0.8;",
				"float g = exp(-d * 4.0) * 0.8;",
				"float g = exp(-d * 6.0) * beat();");
		assertEquals("float g = exp(-d * 4.0) * beat();\n", both.combined());
		assertEquals("[beat()]", marked("float g = exp(-d * 6.0) * beat();",
				both.theirs()[0]));
	}

	@Test
	public void oneSideDeletes() {
		Words.Reckoned both = new Words("a\nx = 1;\nb\n", "a\nb\n",
				"a\nx = 2;\nb\n").reckon(sides(List.of(), List.of("x = 2;")));
		assertNull(both.combined());
		assertEquals("[2]", marked("x = 2;", both.theirs()[0]));
	}

	// Nothing of either is underlined, as all of it is new.
	@Test
	public void aLineAddedAtTheSamePlaceByBoth() {
		Words.Reckoned both = new Words("a\nb\n", "a\nfloat x;\nb\n",
				"a\nfloat y;\nb\n").reckon(sides(List.of("float x;"),
				List.of("float y;")));
		assertNull(both.combined());
		assertEquals(0, count(both.ours()) + count(both.theirs()));
	}

	@Test
	public void bothAddedTheFile() {
		Words.Reckoned both = new Words(null, "x\n", "y\n")
				.reckon(sides(List.of("x"), List.of("y")));
		assertNull(both.combined());
		assertEquals(0, count(both.ours()) + count(both.theirs()));
	}

	@Test
	public void aVeryLongLine() {
		StringBuilder line = new StringBuilder("float t[] = float[](");
		for (int i = 0; i < 10_000; ++i) {
			line.append(i).append(".5, ");
		}
		String base = line.toString();
		String ours = base.replace(" 77.5,", " 77.25,");
		String theirs = base.replace(" 9000.5,", " 9000.75,");
		Words.Reckoned both = reckon(base, ours, theirs);
		assertEquals(base.replace(" 77.5,", " 77.25,")
				.replace(" 9000.5,", " 9000.75,") + "\n", both.combined());
		assertEquals("[77.25]", marked(ours, both.ours()[0]));
		assertEquals("[9000.75]", marked(theirs, both.theirs()[0]));
	}

	// Typed into one side before it is decided.
	@Test
	public void aSideTypedInIsStillHeldAgainstWhatWasBefore() {
		Words words = new Words("a = 1; b = 1;\n", "a = 2; b = 1;\n",
				"a = 1; b = 3;\n");
		assertEquals("a = 9; b = 3; // c\n", words.reckon(sides(
				List.of("a = 9; b = 1; // c"), List.of("a = 1; b = 3;")))
				.combined());
	}

	@Test
	public void bothSidesTypedInSayNothing() {
		Words.Reckoned both = new Words("a = 1;\n", "a = 2;\n", "a = 3;\n")
				.reckon(sides(List.of("p"), List.of("q")));
		assertNull(both.combined());
		assertEquals(0, count(both.ours()) + count(both.theirs()));
	}

	// Which of the two it is, the text does not say.
	@Test
	public void theSameBlockFromDifferentLinesSaysNothing() {
		Words words = new Words("x = 1; // a\n-\nx = 1; // b\n",
				"x = 2;\n-\nx = 2;\n", "x = 3;\n-\nx = 3;\n");
		assertNull(words.reckon(sides(List.of("x = 2;"), List.of("x = 3;")))
				.combined());
		assertEquals(0, count(words.reckon(sides(List.of("x = 2;"),
				List.of("x = 3;"))).ours()));
	}

	// The one line between two others, as each side has it.
	private static Words.Reckoned reckon(String line, String ours,
			String theirs) {
		return new Words(file(line), file(ours), file(theirs))
				.reckon(sides(List.of(ours), List.of(theirs)));
	}

	private static String file(String line) {
		return "a\n" + line + "\nb\n";
	}

	private static Words.Sides sides(List<String> ours, List<String> theirs) {
		return new Words.Sides(ours, theirs);
	}

	private static String marked(String line, int[] words) {
		List<String> marked = new ArrayList<>();
		for (int i = 0; words != null && i < words.length; i += 2) {
			marked.add(line.substring(words[i], words[i + 1]));
		}
		return marked.toString();
	}

	private static int count(int[][] lines) {
		return (int) Arrays.stream(lines).filter(l -> l != null && l.length > 0)
				.count();
	}
}
