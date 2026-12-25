package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PathNameTest {
	// For a main.frag the folder tells, for any other file its own name.
	@Test
	public void theTellingPartIsTheFolderOfAMainAndTheNameOfAnyOther() {
		assertEquals("Ink", telling("Ink/main.frag"));
		assertEquals("Ink", telling("a/Ink/main.frag"));
		assertEquals("noise.glsl", telling("lib/noise.glsl"));
		assertEquals("main.frag.bak", telling("Ink/main.frag.bak"));
		assertEquals("Main.frag", telling("Ink/Main.frag"));
		assertEquals("\u0422\u0435\u0441\u0442",
				telling("\u0422\u0435\u0441\u0442/main.frag"));
	}

	@Test
	public void aNameWithNoFolderIsTellingAsAWhole() {
		assertEquals("main.frag", telling("main.frag"));
		assertEquals("Ink", telling("Ink"));
		assertFalse(PathName.is("main.frag"));
		assertFalse(PathName.is(null));
		assertTrue(PathName.is("Ink/main.frag"));
	}

	private static String telling(String path) {
		return path.substring(PathName.start(path), PathName.end(path));
	}

	@Test
	public void aMainFileIsCalledAsWhatItIsTheMainFileOf() {
		assertEquals("Sand", PathName.called("Toys/Sand/main.frag", "Mine"));
		assertEquals("grain.frag",
				PathName.called("Toys/Sand/grain.frag", "Mine"));
		assertEquals("Mine", PathName.called("main.frag", "Mine"));
		assertEquals("main.frag", PathName.called("main.frag", null));
		assertEquals("plain.frag", PathName.called("plain.frag", "Mine"));
	}
}
