package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.ProjectPath;

public class LibraryShareTest {
	@Test
	public void anArchiveIsNamedAfterTheShader() {
		assertEquals("Größe 1", name("Größe 1.frag", "Root"));
		assertEquals("Ink", name("Wet/Ink/main.frag", "Root"));
		assertEquals("Root", name("main.frag", "Root"));
		assertEquals("a_b", name("main.frag", "a:b"));
		assertEquals("main", name("main.frag", null));
	}

	// The longest name a phone holds has no room for another ending.
	@Test
	public void aLongNameIsCut() {
		assertEquals(100, name("a".repeat(250) + ".frag", null).length());
	}

	private static String name(String path, String root) {
		return LibraryShare.name("", ProjectPath.parse(path).value(), root);
	}
}
