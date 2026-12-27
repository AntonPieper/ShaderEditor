package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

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
				assertTrue("add " + BundledVersions.hash(file.getName(),
								bytes) + " of " +
						library.getName() + "/" + file.getName() +
						" to BundledVersions, in a new version where the " +
						"code changed", BundledVersions.shipped(
						library.getName(), BundledVersions.version(
								library.getName()), file.getName(), bytes));
			}
		}
	}

	// Texts that were replaced within a version, by others in their
	// comments, before every new text became a new version. No more of them:
	// an update could not merge from the version.
	private static final Set<String> GONE = new HashSet<>(Arrays.asList(
			"d72a2bfe02ddb63e", "cc9661b1d3a52b0e", "47a448895f67a0bc",
			"6b8bbc395053bfa5", "8397e395fcfbd983", "9d9a522c76fe7ce4",
			"5d1741fc853f06d7"));

	// An update merges from the version a copy is of, so the app has every
	// text of every version.
	@Test
	public void theAppHasTheTextsOfEveryVersion() throws IOException {
		File assets = ExamplesTest.folder().getParentFile();
		ProjectStore earlier = new DirectoryProjectFiles(
				new File(assets, "library-old"));
		for (File library : new File(assets, "libraries")
				.listFiles(File::isDirectory)) {
			String name = library.getName();
			Map<String, byte[]> current = new LinkedHashMap<>();
			for (File file : library.listFiles(File::isFile)) {
				if (!file.getName().equals(ProjectManifest.FILE.toString()) &&
						!file.getName().equals("main.frag")) {
					current.put(file.getName(),
							Files.readAllBytes(file.toPath()));
				}
			}
			for (int v = 1; v <= BundledVersions.version(name); ++v) {
				Set<String> had = new HashSet<>();
				for (Map.Entry<String, byte[]> file : BundledVersions.base(name,
						v, current, earlier).entrySet()) {
					had.add(BundledVersions.hash(file.getKey(),
							file.getValue()));
				}
				for (String hash : BundledVersions.hashes(name, v)) {
					assertTrue("assets/library-old/" + name + "/" + v +
							" lacks the text " + hash + ": a changed text " +
							"is a new version, and the old one is kept",
							had.contains(hash) || GONE.contains(hash));
				}
			}
		}
	}
}
