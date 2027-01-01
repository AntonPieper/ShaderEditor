package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.app.Application;
import android.net.Uri;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ZipStagingTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	// Android empties the cache of an app when storage runs short, also
	// while the app works.
	@Test
	public void unpackingDoesNotNeedWhatIsInTheCache() throws IOException {
		Application app = RuntimeEnvironment.getApplication();
		Projects projects = new Projects(app);
		File file = temp.newFile("tide.zip");
		Files.write(file.toPath(), new Zips()
				.add("Low tide/main.frag", "main").end());
		String[] library = {null};
		projects.openLibrary(opened -> library[0] = opened.id());
		until("the library opened", () -> library[0] != null);
		boolean[] read = {false};
		Said[] why = {null};
		Unzip zip = projects.unzip(Uri.fromFile(file), "tide.zip", "Untitled",
				name -> {
				}, state -> {
				}, problem -> {
					why[0] = problem;
					read[0] = true;
				});
		until("the ZIP was read", () -> read[0]);
		assertNull(why[0]);

		for (File each : app.getCacheDir().listFiles()) {
			Library.remove(each);
		}
		Unzip.Result[] result = {null};
		projects.unpack(zip, library[0], null, List.of(), files -> {
		}, done -> result[0] = done);
		until("it was unpacked", () -> result[0] != null);

		assertNull(result[0].problem());
		// What it held is kept beside the library's other facts.
		assertEquals(1, new File(app.getFilesDir(), "library/unzipped")
				.list().length);
	}
}
