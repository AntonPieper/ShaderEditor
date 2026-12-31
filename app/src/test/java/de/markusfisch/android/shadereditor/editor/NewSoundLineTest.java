package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class NewSoundLineTest {
	private static final ProjectPath MAIN = ProjectPath.of("Sun/main.frag");

	@Test
	public void theLineOfASoundIsFoundOnlyWhereItHolds() {
		assertEquals(ProjectPath.of("Sun/a b.frag"), NewSound.in(
				"  #  pragma se sound \"a b.frag\" // mine\n", MAIN).paths().get(0));
		assertNull(NewSound.in("// #pragma se sound \"a.frag\"\n" +
				"/*\n#pragma se sound \"b.frag\"\n*/\n" +
				"#pragma se input \"c.frag\"\n", MAIN));
	}

	@Test
	public void aBrokenPathIsALineAndASampleCountMakesASound() {
		assertTrue(NewSound.in("#pragma se sound a.frag\n", MAIN)
				.paths().isEmpty());
		assertTrue(NewSound.isSound("uniform highp int soundSample;\n"));
		assertFalse(NewSound.isSound("// uniform int soundSample;\n" +
				"uniform int soundRate;\n"));
	}

	@Test
	public void theNameIsTheShadersAndFree() {
		var folder = new Naming(List.of("Meins sound.frag"));
		assertEquals("Meins sound 2.frag", NewSound.name(folder,
				"Meins.frag"));
		assertEquals("a_b sound.frag", NewSound.name(folder, "a\"b.glsl"));
		assertEquals("Ünicode 🌊 sound.frag", NewSound.name(folder,
				"Ünicode 🌊"));
	}
}
