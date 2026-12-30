package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class CodeSearchTest {
	private static CodeSearch.Hit read(CodeSearch search, String path,
			String text) {
		return search.read(null, new OpenProject.Item(
				ProjectPath.parse(path).value(), false, 0, 0),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private static CodeSearch.Hit read(String query, String text) {
		return read(new CodeSearch(query), "a.frag", text);
	}

	@Test
	public void theFirstLineThatHoldsItAndHowManyMore() {
		CodeSearch.Hit hit = read("noise", "a\n\tfloat Noise(vec2 p) {\n" +
				"b\nnoise(p) + noise(p);\n\nNOISE\n");
		assertEquals(2, hit.line());
		assertEquals(7, hit.column());
		assertEquals("float Noise(vec2 p) {", hit.text());
		// Lines, not matches.
		assertEquals(2, hit.more());
		assertNull(read("noise", "float nois;\n"));
	}

	@Test
	public void threeLettersAreNeeded() {
		assertTrue(CodeSearch.searches("abc"));
		assertTrue(!CodeSearch.searches("ab"));
		// Two signs that each take two chars are two letters.
		assertTrue(!CodeSearch.searches("\uD83D\uDE00\uD83D\uDE00"));
		assertTrue(!CodeSearch.searches(""));
	}

	@Test
	public void oneChineseSignIsAWord() {
		assertTrue(CodeSearch.searches("\u6c34"));
		assertTrue(CodeSearch.searches("\u566a\u58f0"));
		assertEquals(3, read("\u6c34", "// \u6c34").column());
	}

	@Test
	public void theWordIsNoExpression() {
		assertEquals(1, read("a.*(", "x = a.*(b);").line());
		assertNull(read("a.c", "abc"));
		assertEquals(4, read("[i]", "v = a[i];").column() - 1);
	}

	@Test
	public void cyrillicAndAccentsInEitherCaseAndForm() {
		assertEquals(3, read("ВОДА", "// вода").column());
		// The file has the accent apart, the query as one sign.
		assertEquals("Cafe\u0301",
				read("caf\u00e9", "// Cafe\u0301 noir").word());
	}

	@Test
	public void aLongLineIsCutSoThatTheMatchIsSeen() {
		String line = "x".repeat(100_000) + "needle" + "y".repeat(100_000);
		CodeSearch.Hit hit = read("needle", line);
		assertEquals(100_000, hit.column());
		assertTrue(hit.text().length() < 120);
		assertTrue(hit.text().startsWith("\u2026"));
		assertTrue(hit.text().endsWith("\u2026"));
		assertTrue(hit.text().indexOf("needle") < 30);
		// Never half of a sign of two chars.
		hit = read("needle", "\uD83D\uDE00".repeat(50) + "needle");
		assertTrue(Character.isHighSurrogate(hit.text().charAt(1)));
	}

	@Test
	public void crLfAndBinaryFiles() {
		CodeSearch.Hit hit = read("sin", "a\r\n  sin(t);\r\nsin\r\n");
		assertEquals(2, hit.line());
		assertEquals("sin(t);", hit.text());
		assertEquals(1, hit.more());
		assertNull(read("sin", "\0\1sin\0"));
		// A lone CR ends a line, as in the editor.
		assertEquals(3, read("sin", "a\rb\rsin").line());
	}

	@Test
	public void aCopyOfALibraryIsLeftOutWhereItsTextIsFoundAlready() {
		CodeSearch search = new CodeSearch("noise");
		String text = "float noise;";
		assertNotNull(read(search, "licht/licht.glsl", text));
		assertNull(read(search, "a/lib/licht/licht.glsl", text));
		assertNull(read(search, "b/lib/Licht/licht.glsl", text));
		assertNull(read(search, "lib/licht/licht.glsl", text));
		// Changed, it is another text; and one's own files stay.
		assertNotNull(read(search, "c/lib/licht/licht.glsl",
				text + " // mine"));
		assertNull(read(search, "d/lib/licht/licht.glsl",
				text + " // mine"));
		assertNotNull(read(search, "e/licht.glsl", text));
		assertNotNull(read(search, "f/licht.glsl", text));
	}

	@Test
	public void theKeyOfARowTellsWhereItLeads() {
		CodeSearch.Hit hit = read("noise", "\nnoise");
		CodeSearch.Place place = CodeSearch.place(
				CodeSearch.key("p/a.frag", hit));
		assertEquals("p/a.frag", place.key());
		assertEquals(2, place.line());
		assertEquals(0, place.column());
		assertEquals("noise", place.word());
		assertNull(CodeSearch.place("p/a.frag"));
		assertNull(CodeSearch.place("\0lib/licht"));
		assertEquals("\0explore/a", CodeSearch.place(
				CodeSearch.key("\0explore/a", hit)).key());
		assertNull(CodeSearch.place("\0other/x/y"));
	}

	@Test
	public void threeHundredShadersAreReadInMoments() {
		String text = ("void main() { float x = 1.0; }\n").repeat(200);
		CodeSearch search = new CodeSearch("noise");
		long begun = System.nanoTime();
		for (int i = 0; i < 300; ++i) {
			assertNull(read(search, "s" + i + "/main.frag", text));
		}
		System.out.println("300 files of " + text.length() + ": " +
				(System.nanoTime() - begun) / 1_000_000 + " ms");
	}

	@Test
	public void wholeMarks() {
		List<int[]> marks = Finding.whole("a b A B", "a b");
		assertEquals(2, marks.size());
		assertEquals(4, marks.get(1)[0]);
	}
}
