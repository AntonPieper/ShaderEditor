package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.WordDefinition.Step;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.tree.OneText.Why;
import de.markusfisch.android.shadereditor.project.BuiltTrees.Definition;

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

	// A shader of the database is its own program: its lines as written,
	// with what the app would change to run it unchanged.
	@Test
	public void aTextWithoutAFolderIsAskedInItsOwnLines() {
		String text = "precision mediump float;\n" +
				"#pragma se clear\n" +
				"uniform sampler2D noise;\n" +
				"float shade(vec2 p) { return texture2D(noise, p).r; }\n" +
				"/* \u00e4 */ float h = 1.0;\n" +
				"#ifdef GL_ES\n\tuniform sampler2D grain;\n#endif\n" +
				"void main() { gl_FragColor = vec4(shade(gl_FragCoord.xy)) *\n" +
				"\t\ttexture2D(grain, vec2(h)); }\n";
		assertEquals("3:6-11", place(one(text, 8, 34)));
		assertEquals("2:18-23", place(one(text, 3, 39)));
		assertEquals("4:14-15", place(one(text, 9, 24)));
		assertEquals("6:19-24", place(one(text, 9, 13)));
		// On its own declaration: its uses, in a text without a folder too.
		assertEquals(Step.USES, WordDefinition.step(one(text, 4, 14),
				WordUses.ONE, 4, 14, false));
		assertEquals(Step.JUMP, WordDefinition.step(one(text, 9, 24),
				WordUses.ONE, 9, 24, false));
		assertEquals(Step.TELL, WordDefinition.step(one(text, 1, 11),
				WordUses.ONE, 1, 11, false));
	}

	@Test
	public void inOneTextAMacroABuiltInAnOffArmAndAGuessAreTold() {
		String text = WordUsesTest.ONE;
		Definition scale = one(text, 15, 28);
		assertEquals("3:8-13", place(scale));
		Definition length = one(text, 15, 16);
		assertEquals(Why.LANGUAGE, length.why());
		assertEquals(Step.LOOK_UP, WordDefinition.step(length, WordUses.ONE,
				15, 16, false));
		Definition glow = one(text, 7, 6);
		assertEquals(Why.NOT_COMPILED, glow.why());
		assertEquals(Step.TELL, WordDefinition.step(glow, WordUses.ONE, 7, 6,
				false));
		Definition edge = one(text, 20, 40);
		assertEquals("12:6-10", place(edge));
		assertTrue(edge.guess());
		// No tree, as for a line too long to read: nothing is told.
		assertEquals(Step.TELL, WordDefinition.step(WordDefinition.one(
				Analysis.NONE, Text.of(text), 0), WordUses.ONE, 0, 0, false));
	}

	private static Definition one(String code, int line, int column) {
		Text text = Text.of(code);
		return WordDefinition.one(Analysis.of(GlslSyntax.INSTANCE, text, 0,
				null), text, text.lineStart(line) + column);
	}

	private static String place(Definition definition) {
		assertEquals(1, definition.places().size());
		BuiltTrees.Place place = definition.places().get(0);
		assertEquals(null, place.file());
		return place.line() + ":" + place.start() + "-" + place.end();
	}

	private static Step step(List<BuiltTrees.Place> places, Why why,
			String file, int line, int column) {
		return WordDefinition.step(new BuiltTrees.Definition(places, why,
				false, false), file, line, column, false);
	}
}
