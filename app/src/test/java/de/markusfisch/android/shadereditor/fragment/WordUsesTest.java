package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.RoomKept;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.tree.OneText;

public class WordUsesTest {
	private static final String LIB = "float sdCircle(vec2 p, float r) {\n" +
			"\treturn length(p) - r; // sdCircle\n}\n";
	private static final String MAIN = "#include \"lib.glsl\"\n" +
			"void main() {\n\tfloat d = sdCircle(p, 1.0) + sdCircle(q, .5);\n}\n";
	// A shader without a folder: macros, an arm that is off, one the
	// device decides, a local that hides a global, an app's uniform.
	static final String ONE = "precision mediump float;\n" +
			"uniform float time;\n" +
			"uniform vec2 resolution;\n" +
			"#define SCALE 2.0\n" +
			"#define WAVE(x) sin(x * SCALE)\n" +
			"float radius = 0.5;\n" +
			"#ifdef NEVER\n" +
			"float glow = radius;\n" +
			"#endif\n" +
			"#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
			"float edge = 0.1;\n" +
			"#else\n" +
			"float edge = 0.2;\n" +
			"#endif\n" +
			"float disc(vec2 p) {\n" +
			"\tfloat radius = length(p) * SCALE; // radius\n" +
			"\treturn radius - WAVE(time);\n" +
			"}\n" +
			"void main() {\n" +
			"\tvec2 p = gl_FragCoord.xy / resolution;\n" +
			"\tgl_FragColor = vec4(disc(p) + radius + edge);\n" +
			"}\n";
	private static final Set<String> UNIFORMS = Set.of("time", "resolution");

	// In a file too large for a tree no name is looked up: the editor's
	// analysis says so of the file shown, and Uses names a file of the
	// folder that writes the word, before it looks for a place.
	@Test
	public void aFileTooLargeForATreeIsToldAndNotSearched() {
		String big = "float wave;\n".repeat(34_000);
		assertTrue(GlslSyntax.tree(Analysis.of(GlslSyntax.INSTANCE,
				Text.of(big), 0, null).reading()).large());
		String under = "float wave;\n".repeat(33_000);
		assertFalse(GlslSyntax.tree(Analysis.of(GlslSyntax.INSTANCE,
				Text.of(under), 0, null).reading()).large());
		Map<String, Text> texts = new LinkedHashMap<>();
		texts.put("main.frag", Text.of(MAIN));
		texts.put("lib.glsl", Text.of(LIB));
		texts.put("big.glsl", Text.of(big));
		assertEquals("big.glsl", WordUses.tooLarge(texts, "wave"));
		// The one there is no room to look through now is named as well.
		String first = texts.keySet().iterator().next();
		RoomKept.none(() -> assertEquals(first,
				WordUses.tooLarge(texts, "wave")));
		// Not where it does not write the word, nor under the count.
		assertNull(WordUses.tooLarge(texts, "sdCircle"));
		texts.put("big.glsl", Text.of(under));
		assertNull(WordUses.tooLarge(texts, "wave"));
	}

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

	@Test
	public void inOneTextALocalComesFirstAndARenameTicksOnlyItsPlaces() {
		WordUses.Found found = one("radius", "\treturn radius");
		assertEquals(List.of("FUNCTION disc 15:7 16:8",
				"ELSEWHERE null 5:6 7:13 20:31", "COMMENTS null 15:38"),
				groups(found));
		assertEquals(Set.of("15:7", "16:8"), ticked(found));
		assertNull(found.content().refused());
		assertEquals(List.of("disc"), names(found.functions()));
		// The global means its own; in the arm that is off, nothing.
		assertEquals(5, meaning(found, "20:31").places().get(0).line());
		assertEquals(OneText.Why.NOT_COMPILED, meaning(found, "7:13").why());
	}

	@Test
	public void inOneTextAGlobalIsOneGroupWithoutAHeading() {
		WordUses.Found found = one("radius", "+ radius");
		assertEquals(List.of(" 5:6 7:13 15:7 16:8 20:31",
				"COMMENTS null 15:38"), groups(found));
		assertFalse(found.content().groups().get(0).headed());
		assertEquals(Set.of("5:6", "20:31"), ticked(found));
		// Every place of a macro, in its own text too.
		assertEquals(Set.of("3:8", "4:24", "15:28"), ticked(one("SCALE",
				"* SCALE;")));
	}

	@Test
	public void inOneTextWhatCannotBeToldIsNotRenamed() {
		assertEquals("APP_UNIFORM 1", refused(one("time", "WAVE(time")));
		// The device decides which edge is compiled.
		assertEquals("UNTOLD 20", refused(one("edge", "+ edge")));
		assertEquals("NOT_COMPILED 7", refused(one("glow", "float glow")));
		assertEquals("BUILT_IN 15", refused(one("length", "length(p)")));
	}

	@Test
	public void inOneTextWithoutATreeNothingIsToldNorTicked() {
		Text text = Text.of(ONE);
		WordUses.Found found = WordUses.one(text, Analysis.NONE,
				ONE.indexOf("+ radius") + 2, "radius", null, null, UNIFORMS);
		assertEquals(Map.of(), found.content().meanings());
		assertTrue(found.content().ticked().isEmpty());
		assertEquals(List.of(" 5:6 7:13 15:7 16:8 20:31",
				"COMMENTS null 15:38"), groups(found));
	}

	@Test
	public void inOneTextARenameIsOneStepOfUndo() {
		Document document = new Document(Text.of(ONE));
		WordUses.Found found = one("radius", "\treturn radius");
		WordUses.write(document, new ArrayList<>(found.content().ticked()),
				"radius", "r", null);
		assertTrue(document.text().toString().contains(
				"\tfloat r = length(p) * SCALE; // radius\n\treturn r -"));
		assertTrue(document.text().toString().contains("+ radius +"));

		document.undo();

		assertEquals(ONE, document.text().toString());
		assertFalse(document.canUndo());
	}

	@Test
	public void aPlaceOfOneTextIsInNoFileAndEndsWithItsLine() {
		Text text = Text.of("float ab\\\ncd = 1.0;\n");
		BuiltTrees.Definition d = WordUses.told(text, new OneText.Definition<>(
				List.of(new OneText.Place(6, 12)), null, false, false, null));
		assertEquals(List.of(new BuiltTrees.Place(null, 0, 6, 9,
				"float ab\\")), d.places());
	}

	@Test
	public void theDescriptionOfAParameterIsRenamedWithIt() {
		String text = "/// @param r of r\nfloat g(float r) { return r; }\n" +
				"/// Two\n///\n/// @param r the r\n/// @param s no r\n" +
				"float f(float r, float s) { float t = r; return t; }\n";
		Document document = new Document(Text.of(text));
		int at = text.indexOf("t = r") + 4;
		WordUses.Found found = WordUses.one(document.text(), Analysis.of(
				GlslSyntax.INSTANCE, document.text(), 0, null), at, "r",
				null, null, UNIFORMS);
		WordUses.write(document, new ArrayList<>(found.content().ticked()),
				"r", "radius", null);
		assertEquals("/// @param r of r\nfloat g(float r) { return r; }\n" +
				"/// Two\n///\n/// @param radius the r\n/// @param s no r\n" +
				"float f(float radius, float s) { float t = radius; " +
				"return t; }\n", document.text().toString());
	}

	// What the description says after r at behind of text is q.
	private static String renamed(String text, String behind) {
		Document document = new Document(Text.of(text));
		int at = text.indexOf(behind) + behind.length();
		WordUses.Found found = WordUses.one(document.text(), Analysis.of(
				GlslSyntax.INSTANCE, document.text(), 0, null), at, "r",
				null, null, UNIFORMS);
		WordUses.write(document, new ArrayList<>(found.content().ticked()),
				"r", "q", null);
		return document.text().toString();
	}

	@Test
	public void theDescriptionIsOfTheParameterAlone() {
		String local = "/// @param r the r\nfloat f(float r) {\n" +
				"\t{ float r = 1.; r += 2.; }\n\treturn r;\n}\n";
		assertEquals(local.replace("float r = 1.; r +", "float q = 1.; q +"),
				renamed(local, "{ float "));
		String f = "float f(float r) { return r; }\n";
		for (String above : new String[]{"/// @param r a\n///\n",
				"/** @param r a */ ",
				"/// @param r a\n// Plain\n", "/**\n * @param r a\n */ "}) {
			assertEquals(above.replace("r a", "q a") +
							"float f(float q) { return q; }\n",
					renamed(above + f, "f(float "));
		}
	}

	static WordUses.Found one(String word, String before) {
		Text text = Text.of(ONE);
		return WordUses.one(text, Analysis.of(GlslSyntax.INSTANCE, text, 0,
						null), ONE.indexOf(before) + before.indexOf(word), word,
				null, null, UNIFORMS);
	}

	private static List<String> groups(WordUses.Found found) {
		List<String> groups = new ArrayList<>();
		for (WordPlaces.Group group : found.content().groups()) {
			StringBuilder sb = new StringBuilder(group.kind() ==
					WordPlaces.Group.Kind.FILE ? "" : group.kind() + " ")
					.append(group.name());
			for (WordPlaces.Place place : group.places()) {
				sb.append(' ').append(at(place));
			}
			groups.add(sb.toString());
		}
		return groups;
	}

	private static Set<String> ticked(WordUses.Found found) {
		Set<String> ticked = new HashSet<>();
		for (WordPlaces.Place place : found.content().ticked()) {
			ticked.add(at(place));
		}
		return ticked;
	}

	private static BuiltTrees.Definition meaning(WordUses.Found found,
			String at) {
		for (Map.Entry<WordPlaces.Place, BuiltTrees.Definition> entry :
				found.content().meanings().entrySet()) {
			if (at(entry.getKey()).equals(at)) {
				return entry.getValue();
			}
		}
		return null;
	}

	private static String refused(WordUses.Found found) {
		BuiltTrees.Refusal refused = found.content().refused();
		assertTrue(found.content().ticked().isEmpty());
		assertNull(refused.file());
		return refused.why() + " " + refused.line();
	}

	private static String at(WordPlaces.Place place) {
		return place.line() + ":" + place.column();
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
