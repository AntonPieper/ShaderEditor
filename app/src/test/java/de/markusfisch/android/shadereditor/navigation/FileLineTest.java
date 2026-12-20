package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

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

	@Test
	public void aFileLooseInTheLibraryNamesTheLibrary() {
		assertEquals("ShaderEditor", FileLine.of("ShaderEditor", "Spiral.frag",
				null, true));
	}
}
