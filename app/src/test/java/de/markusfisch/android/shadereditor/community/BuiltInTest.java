package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.io.File;
import java.net.URI;

import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;

public class BuiltInTest {
	private static final DirectoryProjectFiles EXAMPLES =
			new DirectoryProjectFiles(ExamplesTest.folder());

	@Test
	public void anIdOfTheAppsAuthorIsItsFileAmongTheExamples() {
		BuiltIn builtIn = BuiltIn.of(BuiltIn.HOME, EXAMPLES);
		assertEquals("Ink/main.frag", builtIn.path("shadereditor/Ink"));
		for (File file : ExamplesTest.folder().listFiles()) {
			String name = file.getName();
			if (name.endsWith(".frag")) {
				assertEquals(name, builtIn.path("shadereditor/" +
						name.substring(0, name.length() - 5)));
			}
		}
		// A folder that does not run, and somebody else's shader.
		assertNull(builtIn.path("shadereditor/lib"));
		assertNull(builtIn.path("anna/Ink"));
	}

	// Another site's author of that name is somebody else.
	@Test
	public void nothingIsBuiltInAtAnotherAddress() {
		assertNotNull(BuiltIn.of(BuiltIn.HOME, EXAMPLES)
				.path("shadereditor/Ink"));
		assertNull(BuiltIn.of(URI.create("https://other.test/"), EXAMPLES)
				.path("shadereditor/Ink"));
	}
}
