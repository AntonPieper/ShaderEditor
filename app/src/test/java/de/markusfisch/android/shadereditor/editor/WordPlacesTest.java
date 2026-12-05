package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;

public class WordPlacesTest {
	static final String MAIN = """
			#include "radius.glsl"
			uniform float radius; // the radius of the disc
			float radius2 = 1.0;
			/* radius
			   and radius_b */
			#define R radius
			float disc(vec2 p, float radius) {
				return length(p) - radius;
			}
			float ring(vec2 p) {
				float radius = 0.5;
				return abs(length(p) - radius);
			}
			void main() {
				float d = disc(vec2(0.0), radius) + R;
			}
			""";

	@Test
	public void findsTheWholeWordInCodeAndApartInComments() {
		List<WordPlaces.Place> places = WordPlaces.in("main.frag",
				Text.of(MAIN), "radius");
		assertEquals(List.of(2, 2, 4, 6, 7, 8, 11, 12, 15), lines(places));
		assertEquals(List.of(false, true, true, false, false, false, false,
				false, false), comments(places));
		WordPlaces.Place first = places.get(0);
		assertEquals(MAIN.indexOf("radius;"), first.start());
		assertEquals("uniform float radius; // the radius of the disc",
				first.code());
		assertTrue(WordPlaces.in("main.frag", Text.of(MAIN), "radiu")
				.isEmpty());
	}

	@Test
	public void countsInTheTextAsTheEditorHoldsIt() {
		// Lines end in "\r\n", and a name stands behind other alphabets.
		String crlf = "// große Ä\r\nfloat größe = r;\r\nfloat r;\r\n";
		Text text = Text.of(crlf);
		List<WordPlaces.Place> places = WordPlaces.in("a.frag", text, "r");
		assertEquals(2, places.size());
		for (WordPlaces.Place place : places) {
			assertEquals("r", text.substring(place.start(),
					place.start() + 1));
		}
		assertEquals(List.of(2, 3), lines(places));
	}

	@Test
	public void aCommentHoldsOnlyThePlacesWithinIt() {
		// Comments without the word first; the word in a comment, then
		// in code and later comments; comments ending in part of it,
		// once with the word right behind.
		String code = "// no word\n/* none */\n// radius and radius\n" +
				"float radius;\n// no\nradius = 1.0; // ends in rad\n" +
				"/* rad*/radius; // radius\n";
		List<WordPlaces.Place> places = WordPlaces.in("a.frag",
				Text.of(code), "radius");
		assertEquals(List.of(3, 3, 4, 6, 7, 7), lines(places));
		assertEquals(List.of(true, true, false, false, false, true),
				comments(places));
		List<Integer> columns = new ArrayList<>();
		for (WordPlaces.Place place : places) {
			columns.add(place.column());
		}
		assertEquals(List.of(3, 14, 6, 0, 8, 19), columns);
	}

	@Test
	public void saysWhenCodeGluesNames() {
		assertTrue(WordPlaces.glues(Text.of("#define F(n) layer##n\n")));
		assertFalse(WordPlaces.glues(Text.of("// a##b\nfloat a;\n")));
		assertFalse(WordPlaces.glues(Text.of(MAIN)));
	}

	@Test
	public void aLocalOrParameterIsInItsFunction() {
		GlslKnowledge known = GlslKnowledge.of(MAIN);
		WordPlaces.Function disc = WordPlaces.functionOf(known,
				MAIN.indexOf("- radius"), "radius");
		assertEquals("disc", disc.name());
		WordPlaces.Function ring = WordPlaces.functionOf(known,
				MAIN.indexOf("float radius = 0.5") + 6, "radius");
		assertEquals("ring", ring.name());
		// The uniform and a function are no locals.
		assertNull(WordPlaces.functionOf(known, MAIN.indexOf("radius) + R"),
				"radius"));
		assertNull(WordPlaces.functionOf(known, MAIN.indexOf("disc("),
				"disc"));
	}

	@Test
	public void aLongFileHasEveryPlace() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 5000; ++i) {
			sb.append("float v").append(i).append(" = radius * ")
					.append(i).append(".0; // radius of ring ")
					.append(i).append('\n');
		}
		List<WordPlaces.Place> places = WordPlaces.in("big.frag", Text.of(sb),
				"radius");
		assertEquals(10_000, places.size());
		assertEquals(4999, places.get(9999).line());
	}

	static List<Integer> lines(List<WordPlaces.Place> places) {
		List<Integer> lines = new ArrayList<>();
		for (WordPlaces.Place place : places) {
			lines.add(place.line() + 1);
		}
		return lines;
	}

	private static List<Boolean> comments(List<WordPlaces.Place> places) {
		List<Boolean> comments = new ArrayList<>();
		for (WordPlaces.Place place : places) {
			comments.add(place.comment());
		}
		return comments;
	}
}
