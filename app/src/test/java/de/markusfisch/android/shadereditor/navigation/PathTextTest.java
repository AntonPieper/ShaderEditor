package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PathTextTest {
	private static final String ARABIC = "\u0645\u062c\u0644\u062f";

	@Test
	public void aNameIsEmbeddedLeftToRightWithItsSlashInside() {
		// The embedding holds the name and the slash: the slash is behind
		// the name, whatever the text before it or the name itself is.
		assertEquals("\u202a" + ARABIC + "\u00a0/\u202c",
				PathText.part(ARABIC, true));
	}

	@Test
	public void theLastPartHasNoSlash() {
		assertEquals("\u202aWide\u202c", PathText.part("Wide", false));
	}

	@Test
	public void theSlashStartsBehindTheName() {
		String part = PathText.part(ARABIC, true);
		assertEquals('/', part.charAt(PathText.separatorAt(ARABIC.length()) + 1));
		assertEquals(ARABIC, part.substring(1, PathText.separatorAt(ARABIC.length())));
		assertTrue(part.endsWith("\u202c"));
	}

	@Test
	public void joinedNamesEachStandOnTheirOwn() {
		assertEquals("\u202aShaderEditor\u202c / \u202a" + ARABIC + "\u202c",
				PathText.join("ShaderEditor", ARABIC));
	}

	@Test
	public void eachNameOfAFoundPathStandsOnItsOwn() {
		String path = "\u05e6\u05d9\u05d5\u05e8\u05d9\u05dd/" + ARABIC + "/heb1.frag";
		assertEquals("\u202a\u05e6\u05d9\u05d5\u05e8\u05d9\u05dd\u202c/\u202a" + ARABIC +
				"\u202c/\u202aheb1.frag\u202c", PathText.embed(path));
	}

	@Test
	public void aSpanOfThePathLiesOnTheSameLettersEmbedded() {
		String path = "ab/cd/ef.frag";
		String embedded = PathText.embed(path);
		for (int at = 0; at < path.length(); ++at) {
			if (path.charAt(at) != '/') {
				assertEquals(path.charAt(at),
						embedded.charAt(PathText.shift(path, at)));
			}
		}
		// The end of the last name is before its closing mark.
		assertEquals(embedded.length() - 1,
				PathText.shift(path, path.length()));
	}
}
