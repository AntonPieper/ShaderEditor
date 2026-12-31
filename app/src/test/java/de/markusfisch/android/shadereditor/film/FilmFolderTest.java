package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.core.content.FileProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.BuildConfig;

// That half a film of an ended process goes: StateSharingTest.
@RunWith(RobolectricTestRunner.class)
public class FilmFolderTest {
	private final Context app = RuntimeEnvironment.getApplication();
	private final FilmFolder folder =
			FilmFolder.in(app.getFilesDir(), "Waves.mp4", 1);

	@Before
	public void make() throws IOException {
		assertTrue(folder.making().getParentFile().mkdirs());
		Files.write(folder.making().toPath(), new byte[]{1, 2, 3});
	}

	private static void empty(File folder) {
		for (File file : folder.listFiles()) {
			if (file.isDirectory()) {
				empty(file);
			}
			file.delete();
		}
	}

	// Android empties the cache when the storage is low, also under who
	// writes there (seen on Android 16, 30 Dec. 2026), and 8 s after a film
	// was handed on, with the share sheet open (31 Dec.).
	@Test
	public void theCacheMayBeEmptiedUnderWhoGotIt() throws IOException {
		empty(app.getCacheDir());
		assertTrue(folder.keep());
		assertFalse(folder.making().exists());
		var uri = FileProvider.getUriForFile(app,
				BuildConfig.APPLICATION_ID + ".share", folder.film());
		assertEquals("Waves.mp4", uri.getLastPathSegment());
		empty(app.getCacheDir());
		try (var in = app.getContentResolver().openInputStream(uri)) {
			assertArrayEquals(new byte[]{1, 2, 3}, in.readAllBytes());
		}
	}

	@Test
	public void ofOneThatIsNoneNothingStays() {
		folder.remove();
		assertFalse(folder.film().getParentFile().exists());
	}
}
