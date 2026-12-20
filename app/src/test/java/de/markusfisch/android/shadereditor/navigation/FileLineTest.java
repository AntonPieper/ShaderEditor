package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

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
	public void aShaderOfExploreThatIsAFolderIsNamed() {
		for (String file : new String[]{"main.frag", "life.frag",
				"parts/cell.glsl"}) {
			assertEquals("Game of Life", FileLine.shader(
					"Simulations/Game of Life/" + file, null));
			assertEquals("Low tide", FileLine.shader("Low tide/" + file,
					"mira/Low tide"));
		}
		assertEquals("Low tide", FileLine.shader("Sea/Low tide/main.frag",
				"mira/Sea/Low tide"));
	}

	// They say "Example" or who made it.
	@Test
	public void aShaderThatIsOneFileAndWhatIsSharedAreNot() {
		assertNull(FileLine.shader("Glow.frag", "mira/Glow"));
		assertNull(FileLine.shader("Sea/Glow.frag", "mira/Sea/Glow"));
		assertNull(FileLine.shader("lib/noise.glsl", "mira/Low tide"));
		assertNull(FileLine.shader("Patterns/Glow.frag", null));
		assertNull(FileLine.shader("lib/noise.glsl", null));
		assertNull(FileLine.shader("lib/more/noise.glsl", null));
	}

	@Test
	public void aFileLooseInTheLibraryNamesTheLibrary() {
		assertEquals("ShaderEditor", FileLine.of("ShaderEditor", "Spiral.frag",
				null, true));
	}
}
