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
}
