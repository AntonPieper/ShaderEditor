package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Text;

public class DocTagsTest {
	private static final String DISC =
			"float disc(vec2 p, vec2 center, float radius) {}";

	private static DocTags of(String comment, String below) {
		return new DocTags(new DocEdit(comment),
				FunctionDoc.described(below));
	}

	private static List<String> wrong(String comment, String below) {
		List<String> names = new ArrayList<>();
		for (DocEdit.Param param : of(comment, below).wrong()) {
			assertEquals(param.name(), comment.substring(param.start(),
					param.end()));
			names.add(param.name());
		}
		return names;
	}

	// | is the caret, in both.
	private static void puts(String name, String before, String after) {
		int at = before.indexOf('|');
		String comment = before.replace("|", "");
		DocEdit.Edit edit = of(comment, DISC).put(name, at);
		String now = comment.substring(0, edit.from()) + edit.text() +
				comment.substring(edit.to());
		assertEquals(after, now.substring(0, edit.caret()) + "|" +
				now.substring(edit.caret()));
	}

	private static List<String> offers(String before) {
		return of(before.replace("|", ""), DISC).offers(before.indexOf('|'));
	}

	@Test
	public void aNameTheFunctionLacksIsWrong() {
		assertEquals(List.of("r"), wrong("/// Eins\n///\n/// @param p a\n" +
				"/// @param r b\n/// @return c", DISC));
		assertEquals(List.of("x"), wrong("/** @param[in] x y */", DISC));
		assertEquals(List.of("c"), wrong("/// @param c a\n/// @param b",
				"#define SQ(a, b) a * b\n"));
		assertEquals("all of a word", List.of("größe"),
				wrong("/// @param größe die Größe", DISC));
		assertEquals("a prototype need not name them", List.of(),
				wrong("/// @param q a", "float f(vec2);"));
		assertEquals("one without any has none", List.of("q"),
				wrong("/// @param q a", "float f(void);"));
		// Neither of code nor one that is still to be typed.
		assertEquals(List.of(), wrong("/// ```\n/// @param r b\n/// ```\n" +
				"/// @param\n/// Also @param x", DISC));
	}

	@Test
	public void whatIsNotDescribedIsMissing() {
		assertEquals(List.of("p", "center", "radius", "return"),
				of("/// Eins", DISC).missing());
		assertEquals(List.of("radius"), of("/// @param p a\n" +
				"/// @param center\n/// @returns b", DISC).missing());
		assertEquals(List.of(), of("/// Eins", "void main() {}").missing());
		assertEquals(List.of("a"), of("/// Eins",
				"#define SQ(a) a * a\n").missing());
	}

	@Test
	public void theOneMostAlikeIsOfferedFirstInAWrongName() {
		assertEquals(List.of("center", "p", "radius"),
				offers("/// @param cent|re a"));
		assertEquals(List.of("radius", "p", "center"),
				offers("/// @param rad| a"));
		assertEquals(List.of("p", "radius"),
				offers("/// @param center a\n/// @param |"));
		assertEquals(List.of("p", "center", "radius", "return"),
				offers("/// Eins\n///\n/// @pa|"));
		assertEquals(List.of(), offers("/// @param p| a"));
		assertEquals(List.of(), offers("/// @param rad a|"));
		assertEquals(List.of(), offers("/// @return|"));
		assertEquals(List.of(), offers("/// Eins|"));
	}

	@Test
	public void aNameGoesInPlaceOfTheWrongOne() {
		puts("p", "/**\n * Eins\n *\n *|\n */",
				"/**\n * Eins\n *\n * @param p |\n */");
		puts("center", "/// @param cent|re  a", "/// @param center  |a");
		puts("p", "/// @param x|", "/// @param p |");
		puts("p", "/// @param |", "/// @param p |");
		puts("p", "/// @param|", "/// @param p |");
		puts("p", "/** @param[in]| */", "/** @param[in] p | */");
	}

	@Test
	public void aTagGoesBelowTheOthers() {
		puts("p", "/// Ein|s", "/// Eins\n///\n/// @param p |");
		puts("p", "/// Eins\n///\n/// |", "/// Eins\n///\n/// @param p |");
		puts("p", "/// Eins\n///\n/// @p|", "/// Eins\n///\n/// @param p |");
		puts("radius", "/// Ei|ns\n///\n/// @param p a\n///   b\n" +
				"/// @return c", "/// Eins\n///\n/// @param p a\n///   b\n" +
				"/// @param radius |\n/// @return c");
		puts("p", "/// Ei|ns\n///\n/// @return c",
				"/// Eins\n///\n/// @param p |\n/// @return c");
		puts("return", "/// @param p |a", "/// @param p a\n/// @return |");
		puts("p", "/** Ei|ns */",
				"/** Eins\n *\n * @param p |\n */");
		puts("p", "/**\n * Ei|ns\n */", "/**\n * Eins\n *\n * @param p |\n */");
		puts("p", "\t/// - Ei|ns", "\t/// - Eins\n\t///\n\t/// @param p |");
	}

	@Test
	public void anyCommentKeepsItsWords() {
		String[] parts = {"@param ", "@param", "p", "x", " ", "\n", "\t",
				"@return ", "Wort", "- ", "> ", "```", "*", "@", "\\param q"};
		for (int seed = 0; seed < 4000; ++seed) {
			Random random = new Random(seed);
			boolean block = random.nextBoolean();
			boolean stars = random.nextBoolean();
			StringBuilder s = new StringBuilder();
			for (int i = random.nextInt(14); i >= 0; --i) {
				s.append(parts[random.nextInt(parts.length)]);
			}
			String comment = block
					? "/** x " + s.toString().replace("\n",
							stars ? "\n * " : "\n") + " */"
					: "/// x " + s.toString().replace("\n", "\n/// ");
			if (!DocEdit.is(comment)) {
				continue;
			}
			DocTags tags = of(comment, DISC);
			for (int at = 0; at <= comment.length(); ++at) {
				List<String> offers = tags.offers(at);
				for (String name : offers.isEmpty() ? tags.missing()
						: offers) {
					DocEdit.Edit edit = tags.put(name, at);
					String now = comment.substring(0, edit.from()) +
							edit.text() + comment.substring(edit.to());
					String did = seed + " " + at + " " + name + "\n" +
							comment + "\n->\n" + now;
					assertTrue(did, DocEdit.is(now));
					assertTrue(did, Text.of(now).lineCount() >=
							Text.of(comment).lineCount() ||
							edit.text().contains("\n"));
					if (offers.isEmpty()) {
						assertEquals(did, letters(comment).length() +
								letters(edit.text()).length(),
								letters(now).length());
					}
				}
			}
		}
	}

	private static String letters(String s) {
		return s.replaceAll("[^A-Za-z]", "");
	}
}
