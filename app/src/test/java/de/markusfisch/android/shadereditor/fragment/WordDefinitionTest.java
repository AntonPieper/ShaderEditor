package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.fragment.WordDefinition.Step;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.BuiltTrees.Why;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class WordDefinitionTest {
	private static final BuiltTrees.Place DISC = new BuiltTrees.Place(
			ProjectPath.parse("lib.glsl").value(), 4, 6, 10,
			"float disc(vec2 p) {");

	@Test
	public void onePlaceIsGoneToAndSeveralAreListed() {
		assertEquals(Step.JUMP, step(List.of(DISC), null, "main.frag", 9, 12));
		// In another line of the file that declares it, too.
		assertEquals(Step.JUMP, step(List.of(DISC), null, "lib.glsl", 9, 8));
		assertEquals(Step.LIST, step(List.of(DISC, DISC), null, "main.frag",
				9, 12));
	}

	@Test
	public void onItsOwnDeclarationANamesUsesAreListed() {
		assertEquals(Step.USES, step(List.of(DISC), null, "lib.glsl", 4, 6));
		// The caret behind the name rests in it.
		assertEquals(Step.USES, step(List.of(DISC), null, "lib.glsl", 4, 10));
		assertEquals(Step.JUMP, step(List.of(DISC), null, "lib.glsl", 4, 11));
	}

	@Test
	public void withoutAPlaceItIsLookedUpOrSaidWhy() {
		assertEquals(Step.LOOK_UP, step(List.of(), Why.LANGUAGE, "main.frag",
				0, 0));
		for (Why why : new Why[]{Why.NOT_COMPILED, Why.BROKEN,
				Why.UNKNOWN_TYPE, Why.NOT_DECLARED, Why.NO_NAME}) {
			assertEquals(Step.TELL, step(List.of(), why, "main.frag", 0, 0));
		}
		// An app's uniform the file lacks: its sheet adds it.
		assertEquals(Step.LOOK_UP, WordDefinition.step(new BuiltTrees.Definition(
				List.of(), Why.NOT_DECLARED, false, false), "main.frag", 0, 0,
				true));
		// What runs cannot be put together.
		assertEquals(Step.TELL, WordDefinition.step(null, "main.frag", 0, 0,
				false));
	}

	private static Step step(List<BuiltTrees.Place> places, Why why,
			String file, int line, int column) {
		return WordDefinition.step(new BuiltTrees.Definition(places, why,
				false, false), file, line, column, false);
	}
}
