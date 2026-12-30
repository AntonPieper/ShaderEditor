package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

// That half a film of an ended process goes: StateSharingTest.
@RunWith(RobolectricTestRunner.class)
public class FilmFolderTest {
	@Rule
	public final TemporaryFolder kept = new TemporaryFolder();
	@Rule
	public final TemporaryFolder cache = new TemporaryFolder();

	private FilmFolder folder;

	@Before
	public void make() throws IOException {
		folder = FilmFolder.in(kept.getRoot(), cache.getRoot(), "Waves", 1);
		assertTrue(folder.making().getParentFile().mkdirs());
		Files.write(folder.making().toPath(), new byte[]{1, 2, 3});
	}

	// Android empties the cache when the storage is low, also under who
	// writes there (seen on Android 16, 30 Dec. 2026).
	@Test
	public void theCacheMayBeEmptiedWhileItIsMade() throws IOException {
		assertEquals(0, cache.getRoot().list().length);
		assertTrue(folder.keep());
		assertArrayEquals(new byte[]{1, 2, 3},
				Files.readAllBytes(folder.film().toPath()));
		assertEquals(new File(cache.getRoot(), "share/1/Waves.mp4"),
				folder.film());
		assertNothingHalf();
	}

	@Test
	public void ofOneThatIsNoneNothingStays() {
		folder.remove();
		assertNothingHalf();
		assertFalse(folder.film().getParentFile().exists());
	}

	private void assertNothingHalf() {
		assertEquals(0, FilmFolder.halves(kept.getRoot()).list().length);
	}
}
