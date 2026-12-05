package de.markusfisch.android.shadereditor.editor;

import static de.markusfisch.android.shadereditor.editor.WordPlacesTest.MAIN;
import static de.markusfisch.android.shadereditor.editor.WordPlacesTest.lines;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;

// Places in the files of a folder: their groups and a rename's scope.
public class FolderWordPlacesTest {
	@Test
	public void groupsALocalShadowingAGlobalByItsFunction() {
		List<WordPlaces.Place> places = new ArrayList<>(WordPlaces.in(
				"main.frag", Text.of(MAIN), "radius"));
		places.addAll(WordPlaces.in("lib/radius.glsl",
				Text.of("float radius;\n"), "radius"));
		WordPlaces.Function ring = WordPlaces.functionOf(
				GlslKnowledge.of(MAIN), MAIN.indexOf("radius = 0.5"),
				"radius");
		List<WordPlaces.Group> groups = WordPlaces.group(places, "main.frag",
				null, ring, null);
		assertEquals(3, groups.size());
		assertEquals(WordPlaces.Group.Kind.FUNCTION, groups.get(0).kind());
		assertEquals("ring", groups.get(0).name());
		assertEquals(List.of(11, 12), lines(groups.get(0).places()));
		// The uniform, the other function's parameter, the macro, main's
		// use of the uniform, and the other file's own.
		WordPlaces.Group elsewhere = groups.get(1);
		assertEquals(WordPlaces.Group.Kind.ELSEWHERE, elsewhere.kind());
		assertEquals(List.of(2, 6, 7, 8, 15, 1), lines(elsewhere.places()));
		assertEquals("lib/radius.glsl", elsewhere.places().get(5).file());
		assertEquals(WordPlaces.Group.Kind.COMMENTS, groups.get(2).kind());
		assertEquals(List.of(2, 4), lines(groups.get(2).places()));
		// Elsewhere has no name but a heading of its own.
		assertNull(elsewhere.name());
		assertTrue(elsewhere.headed());
		// A file not connected to the shown one cannot reach the local.
		groups = WordPlaces.group(places, "main.frag", null, ring,
				Set.of("main.frag"));
		assertEquals(List.of(2, 6, 7, 8, 15), lines(groups.get(1).places()));
		assertEquals(WordPlaces.Group.Kind.OTHER, groups.get(2).kind());
		assertEquals("lib/radius.glsl", groups.get(2).places().get(0).file());
	}

	@Test
	public void theFileOfADatabaseShaderHasNoHeading() {
		List<WordPlaces.Group> groups = WordPlaces.group(WordPlaces.in("",
				Text.of(MAIN), "radius2"), "", null, null, null);
		assertEquals(1, groups.size());
		assertFalse(groups.get(0).headed());
		assertTrue(WordPlaces.group(WordPlaces.in("main.frag", Text.of(MAIN),
				"radius2"), "main.frag", null, null, null).get(0).headed());
	}

	@Test
	public void groupsAnyOtherNameByFileTheDeclarationFirst() {
		List<WordPlaces.Place> places = new ArrayList<>();
		places.addAll(WordPlaces.in("b.frag", Text.of("x = sdf(p);\n"),
				"sdf"));
		places.addAll(WordPlaces.in("main.frag",
				Text.of("y = sdf(q);\nz = sdf(r);\n"), "sdf"));
		places.addAll(WordPlaces.in("a.frag", Text.of("w = sdf(p);\n"),
				"sdf"));
		places.addAll(WordPlaces.in("lib/sdf.glsl",
				Text.of("// sdf\nfloat sdf(vec2 p) {}\n"), "sdf"));
		List<WordPlaces.Group> groups = WordPlaces.group(places, "main.frag",
				"lib/sdf.glsl", null, null);
		List<String> names = new ArrayList<>();
		for (WordPlaces.Group group : groups) {
			names.add(group.kind() + " " + group.name());
		}
		assertEquals(List.of("FILE lib/sdf.glsl", "FILE main.frag",
				"FILE a.frag", "FILE b.frag", "COMMENTS null"), names);
		assertEquals(List.of(1, 2), lines(groups.get(1).places()));
	}

	@Test
	public void filesConnectedThroughIncludesAreTheirOwnGroupsTheRestOther() {
		// Rings and Blobs share lib; Blobs has a helper; Lone shares
		// nothing, but writes the same word.
		Map<String, List<String>> names = Map.of(
				"Rings.frag", List.of("lib/sdf.glsl"),
				"Blobs.frag", List.of("lib/sdf.glsl", "blobs.glsl"),
				"Lone.frag", List.of(),
				"lib/sdf.glsl", List.of());
		Set<String> connected = WordPlaces.connected(names, "Rings.frag");
		assertEquals(Set.of("Rings.frag", "lib/sdf.glsl", "Blobs.frag",
				"blobs.glsl"), connected);
		List<WordPlaces.Place> places = new ArrayList<>();
		for (String file : List.of("Rings.frag", "lib/sdf.glsl", "blobs.glsl",
				"Lone.frag")) {
			places.addAll(WordPlaces.in(file, Text.of("float sdf;\n"), "sdf"));
		}
		List<WordPlaces.Group> groups = WordPlaces.group(places, "Rings.frag",
				"lib/sdf.glsl", null, connected);
		List<String> names2 = new ArrayList<>();
		for (WordPlaces.Group group : groups) {
			names2.add(group.kind() + " " + group.name());
		}
		assertEquals(List.of("FILE lib/sdf.glsl", "FILE Rings.frag",
				"FILE blobs.glsl", "OTHER null"), names2);
		assertEquals("Lone.frag", groups.get(3).places().get(0).file());
		// Lone's own sdf is no name a rename there would clash with.
		assertNull(WordPlaces.firstInScope(groups.get(3).places(),
				"Rings.frag", null, connected));
	}

	@Test
	public void theFirstPlaceInScopeIsInTheFunctionOrTheShownFileFirst() {
		List<WordPlaces.Place> places = new ArrayList<>(WordPlaces.in(
				"lib.glsl", Text.of("float d;\n"), "d"));
		places.addAll(WordPlaces.in("main.frag", Text.of(MAIN), "d"));
		assertEquals("main.frag", WordPlaces.firstInScope(places,
				"main.frag", null, null).file());
		WordPlaces.Function ring = WordPlaces.functionOf(
				GlslKnowledge.of(MAIN), MAIN.indexOf("radius = 0.5"),
				"radius");
		assertNull(WordPlaces.firstInScope(places, "main.frag", ring,
				null));
		WordPlaces.Function main = new WordPlaces.Function("main",
				MAIN.indexOf("void main"), MAIN.length());
		assertEquals(14, WordPlaces.firstInScope(places, "main.frag", main, null)
				.line());
	}
}
