package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

public class BundledVersionsTest {
	// Or a change to a library would reach nobody who has a copy of it,
	// and the copies would read as changed by their users.
	@Test
	public void everyFileOfALibraryIsOfItsVersion() throws IOException {
		File[] libraries = new File(ExamplesTest.folder().getParentFile(),
				"libraries").listFiles(File::isDirectory);
		assertNotNull(libraries);
		for (File library : libraries) {
			File[] files = library.listFiles((dir, name) ->
					!name.equals(ProjectManifest.FILE.toString()) &&
							// Its demo and what that includes stay in the app.
							!name.equals("main.frag") && !name.equals("lib"));
			assertNotNull(files);
			for (File file : files) {
				byte[] bytes = Files.readAllBytes(file.toPath());
				assertTrue("add " + BundledVersions.hash(bytes) + " of " +
						library.getName() + "/" + file.getName() +
						" to BundledVersions, in a new version where the " +
						"code changed", BundledVersions.current(
						library.getName(), bytes));
			}
		}
	}
}
