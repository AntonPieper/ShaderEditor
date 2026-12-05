package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.syntax.GlslWords;
import de.markusfisch.android.shadereditor.syntax.Style;

public class MeaningsTest {
	// The tree keeps its own list so that it needs nothing of syntax/;
	// this keeps it the same as the one the editor colours.
	@Test
	public void theFunctionsOfTheLanguageAreThoseTheEditorColours() {
		Set<String> coloured = new TreeSet<>();
		for (char c = 'A'; c <= 'z'; ++c) {
			for (String word : GlslWords.matching(String.valueOf(c))) {
				if (!word.startsWith("gl_") && GlslWords.style(word, 0,
						word.length()) == Style.BUILTIN_FUNCTION) {
					coloured.add(word);
				}
			}
		}
		assertEquals(coloured, new TreeSet<>(Meanings.FUNCTIONS));
	}
}
