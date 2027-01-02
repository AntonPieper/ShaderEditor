package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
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

	private static WordLine taken(List<Set<String>> shaders,
			String... chosen) {
		WordLine line = new WordLine(Arrays.asList(chosen));
		for (Set<String> said : shaders) {
			line.add("", said);
		}
		return line;
	}

	private static List<String> line(List<Set<String>> shaders,
			String... chosen) {
		return taken(shaders, chosen).words();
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
		assertEquals(Collections.singletonList("raymarching"),
				line(shaders("Ray-Marching", "raymarching")));
		assertTrue(new WordLine(Collections.singletonList("raymarching"))
				.has(said("Ray-Marching")));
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
		assertEquals(WordLine.SEARCHED, taken(all).words(
				WordLine.SEARCHED, Collections.<String>emptyList()).size());
	}

	// As a list can say it, and an older place.
	@Test
	public void aWordOfTwoLanguagesIsOne() {
		assertEquals(Arrays.asList("water"), line(shaders("Wasser",
				"\u0432\u043e\u0434\u0430", "water Wasser")));
		assertTrue(new WordLine(Arrays.asList("Wasser")).has(said("water")));
	}

	@Test
	public void oneAuthorsWordsDoNotPushAwayWhatSeveralSay() {
		WordLine line = new WordLine(Collections.<String>emptyList());
		for (int i = 0; i < 2; ++i) {
			line.add("loud", said("foo bar baz qux quux water"));
		}
		line.add("mira", said("water"));
		for (int i = 0; i < 10; ++i) {
			line.add("noa", said("touch"));
		}
		List<String> words = line.words();
		assertEquals("water", words.get(0));
		assertEquals("touch", words.get(words.size() - 1));
	}

	@Test
	public void whatStoodKeepsItsPlaceWhileMoreIsRead() {
		WordLine line = taken(shaders("b", "b", "a c", "a c", "gone"));
		assertEquals(Arrays.asList("b", "a", "c"), line.words(3,
				Arrays.asList("gone", "b")));
		assertEquals(Arrays.asList("b", "a"), line.words(2,
				Arrays.asList("b")));
	}

	@Test
	public void whereToBeginComesFirstOnlyOverTheExamples() {
		WordLine line = taken(shaders("a b", "a c", "a", "b", "start",
				"Einstieg"));
		assertEquals(Arrays.asList("start", "a", "b"),
				line.wordsFromStart());
		assertEquals(Arrays.asList("a", "b", "start"), line.words());
		assertEquals(Arrays.asList("a"),
				taken(shaders("a", "a", "start")).wordsFromStart());
	}

	@Test
	public void whatCanBeAdjustedStandsSecondOverTheExamples() {
		WordLine line = taken(shaders("a b controls", "a c controls", "a",
				"b", "start", "Einstieg"));
		assertEquals(Arrays.asList("start", "controls", "a", "b"),
				line.wordsFromStart());
		assertEquals("controls", line.words().get(line.words().size() - 1));
	}

	@Test
	public void aWordThatWouldEndALevelIsNotThere() {
		assertTrue(line(shaders("a/b", "a/b")).isEmpty());
	}

	// Each of them has a word for each library it uses.
	@Test
	public void noLibraryOfTheAppIsAWord() {
		File[] libraries = new File("src/debug/assets/libraries").listFiles(
				File::isDirectory);
		assertNotNull(libraries);
		for (File library : libraries) {
			// These say what is seen, too.
			if (!library.getName().equals("buttons") &&
					!library.getName().equals("glow") &&
					!library.getName().equals("photo") &&
					!library.getName().equals("sky") &&
					!library.getName().equals("touch")) {
				assertTrue(library.getName(), WordLine.NEVER.contains(
						library.getName()));
			}
		}
	}

	@Test
	public void theLevelsOfAPath() {
		assertEquals(Arrays.asList("water", "night"),
				WordLine.chosen("#water/#night"));
		assertTrue(WordLine.chosen("").isEmpty());
		assertTrue(WordLine.chosen("Wallpapers").isEmpty());
	}
}
