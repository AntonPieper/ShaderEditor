package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

public class FileLineTest {
	@Test
	public void theFileThatRunsSaysOnlyItsFolder() {
		assertEquals("aurora", FileLine.of("aurora", "main.frag",
				"main.frag", false));
		assertEquals(PathText.join("aurora", "lib", "noise"),
				FileLine.of("aurora", "lib/noise/common.glsl", null, false));
	}

	@Test
	public void anotherFileThatRunsTakesThePlaceOfTheFolder() {
		assertEquals("▶ main.frag",
				FileLine.of("aurora", "lib/common.glsl", "main.frag", false));
	}

	@Test
	public void aFileOfTheLibraryNamesTheFolderItLiesInAlone() {
		assertEquals("My art", FileLine.of("ShaderEditor", "My art/Spiral.frag",
				null, true));
		assertEquals("Water", FileLine.of("ShaderEditor",
				"Mix/Water/Ripples.frag", null, true));
	}

	private static List<String> example(String path) {
		return FileLine.inExplore("Explore", "Examples", path, null,
				null);
	}

	@Test
	public void anExampleSaysThatItLiesInExplore() {
		List<String> sand = List.of(PathText.join("Explore", "Examples", "Sand"),
				PathText.join("Sand"));
		assertEquals(sand, example("Simulations/Sand/main.frag"));
		assertEquals(sand, example("Simulations/Sand/lib/grain.glsl"));
		// What they share lies there too, in no example.
		assertEquals(PathText.join("Explore", "Examples", "lib"),
				example("lib/noise.glsl").get(0));
		assertEquals(PathText.join("Explore", "Examples", "Patterns"),
				example("Patterns/Glow.frag").get(0));
		assertEquals(List.of(PathText.join("Explore", "Examples")), example("README.md"));
	}

	// Called as in Explore, whatever the site calls its folder, for each of
	// its files; its name is what stays.
	@Test
	public void aShaderOfSomebodyElseSaysTheSameAndWhoMadeIt() {
		for (String path : List.of("9/main.frag", "lib/noise.glsl",
				"Glow.frag")) {
			assertEquals(List.of(
					PathText.join("Explore", "Community", "Broken Maze 10") +
							" \u00b7 by anna",
					PathText.join("Explore", "Community", "Broken Maze 10"),
					PathText.join("Broken Maze 10")),
					FileLine.inExplore("Explore", "Community", path,
							"Broken Maze 10",
							"by anna"));
		}
	}

	@Test
	public void aFileLooseInTheLibraryNamesTheLibrary() {
		assertEquals("ShaderEditor", FileLine.of("ShaderEditor", "Spiral.frag",
				null, true));
	}
}
