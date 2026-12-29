package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// What each side of a conflict changed against the file both had.
public class ConflictWordsTest {
	@Test
	public void numbersChangedOnBothSidesOfOneLine() {
		ConflictWords.Reckoned both = reckon("vec3 low = vec3(0.98, 0.45, 0.35);",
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
		ConflictWords.Reckoned both = reckon("x = 1.;", "x = 2.;", "x = 3.;");
		assertNull(both.combined());
		assertEquals("[2.]", marked("x = 2.;", both.ours()[0]));
		assertEquals("[3.]", marked("x = 3.;", both.theirs()[0]));
	}

	// The mark says it, so a side typed anew needs no guess.
	@Test
	public void theMarkSaysWhichLinesOfTheBaseTheyWere() {
		ConflictWords words = new ConflictWords("f(a, b);\nf(a, b);\n",
				"f(a, b);\nf(x, b);\n", "f(a, b);\nf(a, y);\n", true);
		assertEquals("f(x, y);\n", words.reckon(new ConflictWords.Sides(
				List.of("f(x, b);"), List.of("f(a, y);"), "1,1")).combined());
		for (String mark : List.of("", "0,1", "2,1", "-", "-1,1", "HEAD", "99999999999,1")) {
			assertNull(words.reckon(new ConflictWords.Sides(
					List.of("f(x, b);"), List.of("f(a, y);"), mark))
					.combined());
		}
	}

	@Test
	public void changesThatTouchAreNotCombined() {
		assertNull(reckon("f(a, b)", "f(x, b)", "f(ay b)").combined());
	}

	@Test
	public void whatOneSideAddsAndTheOtherChanges() {
		ConflictWords.Reckoned both = reckon("float g = exp(-d * 6.0) * 0.8;",
				"float g = exp(-d * 4.0) * 0.8;",
				"float g = exp(-d * 6.0) * beat();");
		assertEquals("float g = exp(-d * 4.0) * beat();\n", both.combined());
		assertEquals("[beat()]", marked("float g = exp(-d * 6.0) * beat();",
				both.theirs()[0]));
	}

	@Test
	public void oneSideDeletes() {
		ConflictWords.Reckoned both = new ConflictWords("a\nx = 1;\nb\n", "a\nb\n",
				"a\nx = 2;\nb\n").reckon(sides(List.of(), List.of("x = 2;")));
		assertNull(both.combined());
		assertEquals("[2]", marked("x = 2;", both.theirs()[0]));
	}

	// Nothing of either is underlined, as all of it is new.
	@Test
	public void aLineAddedAtTheSamePlaceByBoth() {
		ConflictWords.Reckoned both = new ConflictWords("a\nb\n", "a\nfloat x;\nb\n",
				"a\nfloat y;\nb\n").reckon(sides(List.of("float x;"),
				List.of("float y;")));
		assertNull(both.combined());
		assertEquals(0, count(both.ours()) + count(both.theirs()));
	}

	@Test
	public void bothAddedTheFile() {
		ConflictWords.Reckoned both = new ConflictWords(null, "x\n", "y\n")
				.reckon(sides(List.of("x"), List.of("y")));
		assertNull(both.combined());
		assertEquals(0, count(both.ours()) + count(both.theirs()));
	}

	@Test
	public void aVeryLongLine() {
		StringBuilder line = new StringBuilder("float t[] = float[](");
		for (int i = 0; i < 800; ++i) {
			line.append(i).append(".5, ");
		}
		String base = line.toString();
		String ours = base.replace(" 77.5,", " 77.25,");
		String theirs = base.replace(" 700.5,", " 700.75,");
		ConflictWords.Reckoned both = reckon(base, ours, theirs);
		assertEquals(base.replace(" 77.5,", " 77.25,")
				.replace(" 700.5,", " 700.75,") + "\n", both.combined());
		assertEquals("[77.25]", marked(ours, both.ours()[0]));
		assertEquals("[700.75]", marked(theirs, both.theirs()[0]));
	}

	// Typed into one side before it is decided.
	@Test
	public void aSideTypedInIsStillHeldAgainstWhatWasBefore() {
		ConflictWords words = new ConflictWords("a = 1; b = 1;\n", "a = 2; b = 1;\n",
				"a = 1; b = 3;\n");
		assertEquals("a = 9; b = 3; // c\n", words.reckon(sides(
				List.of("a = 9; b = 1; // c"), List.of("a = 1; b = 3;")))
				.combined());
	}

	@Test
	public void bothSidesTypedInSayNothing() {
		ConflictWords.Reckoned both = new ConflictWords("a = 1;\n", "a = 2;\n", "a = 3;\n")
				.reckon(sides(List.of("p"), List.of("q")));
		assertNull(both.combined());
		assertEquals(0, count(both.ours()) + count(both.theirs()));
	}

	// Which of the two it is, the text does not say.
	@Test
	public void theSameBlockFromDifferentLinesSaysNothing() {
		ConflictWords words = new ConflictWords("x = 1; // a\n-\nx = 1; // b\n",
				"x = 2;\n-\nx = 2;\n", "x = 3;\n-\nx = 3;\n");
		assertNull(words.reckon(sides(List.of("x = 2;"), List.of("x = 3;")))
				.combined());
		assertEquals(0, count(words.reckon(sides(List.of("x = 2;"),
				List.of("x = 3;"))).ours()));
	}

	// A side typed over to what stands elsewhere would be held against that
	// line, and what was typed deleted.
	@Test
	public void aPlaceBothDidNotChangeIsNoPlace() {
		String base = "x += 0.1;\nm;\nn;\nx += 0.2;\nb;\n";
		ConflictWords words = new ConflictWords(base, base.replace("x += 0.2;\n", ""),
				base.replace("0.2", "0.3"));
		assertNull(words.reckon(sides(List.of(), List.of("x += 0.1;")))
				.combined());
		// Nor with lines on both sides.
		words = new ConflictWords(base, base.replace("0.2", "0.4"),
				base.replace("0.2", "0.3"));
		assertNull(words.reckon(sides(List.of("x += 0.4;"),
				List.of("m;"))).combined());
	}

	// Typed to the line above the conflict: both files did change the two,
	// and the lines would go as deleted by either.
	@Test
	public void aSideTypedToTheLineBesideTheConflictSaysNothing() {
		String base = "a;\nc = 2.0;\nb = b * 0.5;\n}\n";
		ConflictWords words = new ConflictWords(base,
				base.replace("b = b * 0.5;", "b b b * 0.5;"),
				base.replace("b = b * 0.5;", "\nb = b * 0.5;"));
		assertNull(words.reckon(sides(List.of("c = 2.0;"),
				List.of("", "b = b * 0.5;"))).combined());
	}

	@Test
	public void aNumberWithItsExponentAndSuffixIsOneWord() {
		assertNull(reckon("e = 1.5e-3;", "e = 2.5e-3;", "e = 1.5e-4;")
				.combined());
		assertNull(reckon("e = 1e-3;", "e = 2e-3;", "e = 1e-6;").combined());
		assertNull(reckon("e = 1.5e-3;", "e = 2.5e-3;", "e = 1.5e+3;")
				.combined());
		for (String number : new String[]{"1.5e-3", "2e+4", "1u", "0x1F",
				"1.0f", ".5lf", "7E5"}) {
			String theirs = "a = b + " + number + ";";
			assertEquals("[" + number + "]", marked(theirs,
					reckon("a = b + 9;", "c = b + 9;", theirs).theirs()[0]));
		}
		// The sign behind a hexadecimal one is not its own.
		assertEquals("[4]", marked("a = 0x1E+4;",
				reckon("a = 0x1E+2;", "c = 0x1E+2;", "a = 0x1E+4;")
						.theirs()[0]));
	}

	// Blanks, = and ; are no reason to give one the other's operator.
	@Test
	public void aLineOneSideReplacedTakesNothingOfTheOthers() {
		assertNull(reckon("a = 1.0;", "color = tint;", "a += 1.0;")
				.combined());
		assertNull(reckon("x = p * 2.0;", "y = q * 3.0;", "x = p / 2.0;")
				.combined());
		String base = "a = 1.0;\nb = 2.0;\n";
		assertNull(new ConflictWords(base, "color = tint;\nb = 2.0;\n",
				"a += 1.0;\nb = 3.0;\n").reckon(sides(
						List.of("color = tint;", "b = 2.0;"),
						List.of("a += 1.0;", "b = 3.0;"))).combined());
		// A line the other left alone may go or be written anew.
		assertEquals("color = tint;\nb = 3.0;\n",
				new ConflictWords(base, "color = tint;\nb = 2.0;\n",
						"a = 1.0;\nb = 3.0;\n").reckon(sides(
								List.of("color = tint;", "b = 2.0;"),
								List.of("a = 1.0;", "b = 3.0;"))).combined());
	}

	@Test
	public void aboveTheLimitNothingIsSaid() {
		String line = "x, ".repeat(ConflictWords.LIMIT / 6);
		ConflictWords.Reckoned both = reckon(line, "y, " + line, line + "z");
		assertNull(both.combined());
		assertEquals(0, count(both.ours()) + count(both.theirs()));
	}

	// Within the limit of words, but too many of them changed to compare.
	@Test
	public void nothingIsSaidWhereTooMuchChanged() {
		StringBuilder base = new StringBuilder();
		StringBuilder ours = new StringBuilder();
		for (int i = 0; i < 2_100; ++i) {
			base.append('a').append(i).append(' ');
			ours.append('b').append(i).append(' ');
		}
		ConflictWords.Reckoned both = reckon(base.toString(), ours.toString(),
				base + "z");
		assertNull(both.combined());
		assertEquals(0, both.ours().length);
	}

	@Test
	public void anOperatorIsOneWord() {
		assertNull(reckon("a = b;", "a == b;", "a += b;").combined());
		assertNull(reckon("a < b;", "a << b;", "a <= b;").combined());
		assertNull(reckon("a >> b;", "a > b;", "a >>= b;").combined());
		assertEquals("[+=]", marked("a += b;",
				reckon("a = b;", "a = c;", "a += b;").theirs()[0]));
		// What only stands side by side is not one.
		assertEquals("a<=-c;\n",
				reckon("a<-b;", "a<=-b;", "a<-c;").combined());
	}

	// It is two chars long.
	@Test
	public void aDigitBeyondTheFirstPlaneIsNotCutInTwo() {
		String two = "// \uD835\uDFD0";
		assertEquals("[\uD835\uDFD0]", marked(two,
				reckon("// \uD835\uDFCF", two, "/ \uD835\uDFCF").ours()[0]));
	}

	// The one line between two others, as each side has it.
	private static ConflictWords.Reckoned reckon(String line, String ours,
			String theirs) {
		return new ConflictWords(file(line), file(ours), file(theirs))
				.reckon(sides(List.of(ours), List.of(theirs)));
	}

	private static String file(String line) {
		return "a\n" + line + "\nb\n";
	}

	private static ConflictWords.Sides sides(List<String> ours, List<String> theirs) {
		return new ConflictWords.Sides(ours, theirs);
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
