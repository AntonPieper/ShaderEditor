package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class WordLineTest {
	private static Set<String> said(String words) {
		return words.isEmpty()
				? Collections.emptySet()
				: new LinkedHashSet<>(Arrays.asList(words.split(" ")));
	}

	// The shaders, and as many without a word as make ten of them.
	private static List<Set<String>> shaders(String... each) {
		List<Set<String>> shaders = new ArrayList<>();
		for (String words : each) {
			shaders.add(said(words));
		}
		while (shaders.size() < 10) {
			shaders.add(said(""));
		}
		return shaders;
	}

	private static List<String> line(List<Set<String>> shaders,
			String... chosen) {
		return WordLine.line(shaders, Arrays.asList(chosen));
	}

	@Test
	public void theWordsBesideTheMostOthersComeFirst() {
		// "often" stands on more shaders, "beside" next to more words.
		assertEquals(Arrays.asList("beside", "a", "b", "often"),
				line(shaders("often", "often", "often", "beside a",
						"beside b", "a", "b")));
	}

	@Test
	public void whatTheCodeSaysComesAfterTheAuthors() {
		assertEquals(Arrays.asList("night", "touch"), line(shaders(
				"touch night", "touch water night", "touch glow",
				"touch night")));
	}

	@Test
	public void aWordOfOneShaderOrOfEveryOneIsNotThere() {
		List<Set<String>> all = new ArrayList<>();
		for (int i = 0; i < 12; ++i) {
			all.add(said(i < 2 ? "every two" : i == 2 ? "every one" : "every"));
		}
		assertEquals(Collections.singletonList("two"), line(all));
	}

	@Test
	public void nineShadersOrFewerHaveNoLine() {
		List<Set<String>> nine = new ArrayList<>(shaders("a", "a")
				.subList(0, 9));
		assertTrue(line(nine).isEmpty());
		nine.add(said(""));
		assertEquals(Collections.singletonList("a"), line(nine));
	}

	@Test
	public void libraryNamesAndChosenWordsAreNotThere() {
		assertEquals(Collections.singletonList("b"), line(shaders(
				"noise sdf a b", "noise sdf a b"), "a"));
	}

	@Test
	public void twoSpellingsAreOneWordAsItIsWrittenFirst() {
		assertEquals(Collections.singletonList("Ray-Marching"),
				line(shaders("Ray-Marching", "raymarching")));
		assertTrue(WordLine.has(said("Ray-Marching"),
				Collections.singletonList("raymarching")));
	}

	@Test
	public void manyShadersAndWordsMakeAShortLine() {
		List<Set<String>> all = new ArrayList<>();
		for (int i = 0; i < 500; ++i) {
			Set<String> words = new LinkedHashSet<>();
			for (int w = 0; w < 100; ++w) {
				words.add("w" + (i + w) % 700);
			}
			all.add(words);
		}
		assertEquals(WordLine.MOST, line(all).size());
		assertEquals(WordLine.SEARCHED, WordLine.line(all,
				Collections.<String>emptyList(), WordLine.SEARCHED).size());
	}

	@Test
	public void theLevelsOfAPath() {
		assertEquals(Arrays.asList("water", "night"),
				WordLine.chosen("#water/#night"));
		assertTrue(WordLine.chosen("").isEmpty());
		assertTrue(WordLine.chosen("Wallpapers").isEmpty());
	}
}
