package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CrashRecoveryTest {
	private static final String SOURCE = "void main() {}\n";

	@Test
	public void wrapsTheSource() {
		String disabled = MainActivity.buildCrashRecoverySource(SOURCE);
		assertTrue(disabled, disabled.endsWith(
				"\n#if 0\n" + SOURCE + "#endif\n"));
	}

	// The user removed the wrapper but kept the comment, and the shader
	// ended the app again.
	@Test
	public void wrapsAgainWhenOnlyTheCommentWasKept() {
		String disabled = MainActivity.buildCrashRecoverySource(SOURCE);
		String comment = comment(disabled);
		assertEquals(disabled,
				MainActivity.buildCrashRecoverySource(comment + SOURCE));
	}

	// A marked shader did run, as by code after its #endif.
	@Test
	public void wrapsAgainWhatWasWrapped() {
		String disabled = MainActivity.buildCrashRecoverySource(SOURCE);
		String comment = comment(disabled);
		String ran = disabled + SOURCE;
		assertEquals(comment + "#if 0\n" + ran.substring(comment.length()) +
						"#endif\n",
				MainActivity.buildCrashRecoverySource(ran));
	}

	// The comment names the wrapper too.
	private static String comment(String disabled) {
		return disabled.substring(0, disabled.indexOf("\n#if 0\n") + 1);
	}
}
