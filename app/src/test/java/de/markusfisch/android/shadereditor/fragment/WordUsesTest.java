package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;

public class WordUsesTest {
	private static final String LIB = "float sdCircle(vec2 p, float r) {\n" +
			"\treturn length(p) - r; // sdCircle\n}\n";
	private static final String MAIN = "#include \"lib.glsl\"\n" +
			"void main() {\n\tfloat d = sdCircle(p, 1.0) + sdCircle(q, .5);\n}\n";

	@Test
	public void renamesEveryFileAndOneUndoTakesAllBack() {
		Document lib = new Document(Text.of(LIB));
		Document main = new Document(Text.of(MAIN));
		Document.Link rename = new Document.Link() {
		};
		main.addListener(new Document.Listener() {
			@Override
			public void onUndoLinked(Document.Link link) {
				assertNull(WordUses.takeBack(List.of(lib, main), link));
			}
		});
		WordUses.write(lib, code("lib.glsl", lib), "sdCircle", "circle",
				rename);
		WordUses.write(main, code("main.frag", main), "sdCircle", "circle",
				rename);
		assertEquals(LIB.replaceFirst("sdCircle", "circle"),
				lib.text().toString());
		assertEquals(MAIN.replace("sdCircle", "circle"),
				main.text().toString());

		main.undo();

		assertEquals(LIB, lib.text().toString());
		assertEquals(MAIN, main.text().toString());
		assertFalse(lib.canRedo());
	}

	@Test
	public void undoTakesNothingBackWhenAFileChangedSince() {
		Document lib = new Document(Text.of(LIB));
		Document main = new Document(Text.of(MAIN));
		Document[] stuck = {null};
		Document.Link rename = new Document.Link() {
		};
		main.addListener(new Document.Listener() {
			@Override
			public void onUndoLinked(Document.Link link) {
				stuck[0] = WordUses.takeBack(List.of(lib, main), link);
			}
		});
		WordUses.write(lib, code("lib.glsl", lib), "sdCircle", "circle",
				rename);
		WordUses.write(main, code("main.frag", main), "sdCircle", "circle",
				rename);
		lib.replace(0, 0, Text.of("// mine\n"));

		main.undo();

		assertSame(lib, stuck[0]);
		assertTrue(main.text().toString().contains("circle(p"));
		assertTrue(lib.text().toString().contains("float circle"));
	}

	@Test
	public void aTextChangedSinceThePlacesWereFoundIsNoticed() {
		Map<String, Text> found = Map.of("main.frag", Text.of(MAIN),
				"lib.glsl", Text.of(LIB));
		assertTrue(WordUses.unchanged(found, found));
		// The same text again is no change.
		assertTrue(WordUses.unchanged(found, Map.of("main.frag",
				Text.of(MAIN), "lib.glsl", Text.of(LIB))));
		// Any file that changed counts, also one with no place ticked.
		assertFalse(WordUses.unchanged(found, Map.of("main.frag",
				Text.of(MAIN), "lib.glsl", Text.of(LIB + " "))));
		assertFalse(WordUses.unchanged(found, Map.of("main.frag",
				Text.of(MAIN))));
	}

	@Test
	public void saysWhatIsNoNewName() {
		assertEquals(-1, WordUses.problem("", "radius"));
		assertEquals(-1, WordUses.problem("radius", "radius"));
		assertEquals(0, WordUses.problem("size", "radius"));
		assertEquals(0, WordUses.problem("_r2", "radius"));
		assertEquals(R.string.name_not_glsl, WordUses.problem("2r", "radius"));
		assertEquals(R.string.name_not_glsl, WordUses.problem("größe", "r"));
		assertEquals(R.string.name_not_glsl, WordUses.problem("a-b", "r"));
		assertEquals(R.string.name_word_of_glsl, WordUses.problem("if", "r"));
		assertEquals(R.string.name_word_of_glsl, WordUses.problem("vec3",
				"r"));
		assertEquals(R.string.name_word_of_glsl, WordUses.problem("texture",
				"r"));
		assertEquals(R.string.name_gl, WordUses.problem("gl_Thing", "r"));
		assertEquals(R.string.name_reserved, WordUses.problem("a__b", "r"));
	}

	@Test
	public void theFunctionsHoldingPlacesOrNamedAreInOrder() {
		String code = "float a(float x) {\n\treturn x;\n}\n" +
				"float b(float x) {\n\treturn x;\n}\n" +
				"float c(float x) {\n\treturn x;\n}\n";
		Text text = Text.of(code);
		List<WordPlaces.Place> places = WordPlaces.in("m.frag", text, "x");
		// The places of c, then of a, a place of c in another file, and
		// none in b: b is held by none of them, only named.
		List<WordPlaces.Place> asked = List.of(places.get(5),
				places.get(1), places.get(0),
				new WordPlaces.Place("other.frag", places.get(2).start(), 0,
						0, "", false));
		GlslKnowledge known = GlslKnowledge.of(code);
		assertEquals(List.of("a", "c"), names(WordUses.functions(known,
				null, asked, "m.frag")));
		assertEquals(List.of("a", "b", "c"), names(WordUses.functions(
				known, Set.of("b"), asked, "m.frag")));
		assertEquals(List.of("b"), names(WordUses.functions(known,
				Set.of("b"), null, "m.frag")));
	}

	private static List<String> names(List<WordPlaces.Function> functions) {
		List<String> names = new ArrayList<>();
		for (WordPlaces.Function function : functions) {
			names.add(function.name());
		}
		return names;
	}

	private static List<WordPlaces.Place> code(String file,
			Document document) {
		return WordPlaces.inScope(WordPlaces.in(file, document.text(),
				"sdCircle"), file, null, null);
	}
}
