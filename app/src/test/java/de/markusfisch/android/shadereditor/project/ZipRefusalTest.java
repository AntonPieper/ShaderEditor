package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

// A ZIP without a shader is refused by its list of entries, which is at
// its end, before any of them is read.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ZipRefusalTest {
	private static final String NO_SHADER = "there is no shader in it";

	private final Projects projects =
			new Projects(RuntimeEnvironment.getApplication());

	@Test
	public void whatListsNoShaderIsRefusedBeforeItIsRead() throws IOException {
		byte[] photos = new Zips().add("a.jpg", "sea").add("b/c.jpg", "sky")
				.end();
		// Not even its first entry can be read.
		photos[0] = 0;

		assertEquals(NO_SHADER, refusal(photos));
	}

	// What a list does not settle is left to the reading.
	@Test
	public void theReadingTellsTheRest() throws IOException {
		assertEquals("", refusal(new Zips().add("a.jpg", "sea")
				.add("b/a.frag", "a").end()));
		assertEquals("", refusal(new Zips()
				.add("a/shader-project.json", "{}").end()));
		for (byte[] zip : new byte[][]{
				new Zips().end(),
				new Zips().add("a.jpg", "sea").cut(),
				new byte[0],
				"no zip at all".getBytes(StandardCharsets.UTF_8)}) {
			String told = refusal(zip);
			assertEquals(told, false, told.isEmpty() ||
					told.equals(NO_SHADER));
		}
	}

	// Why it is not unpacked, "" when it can be.
	private String refusal(byte[] zip) throws IOException {
		File file = File.createTempFile("zip", ".zip");
		Files.write(file.toPath(), zip);
		String[] told = {null};
		Unzip unzip = projects.unzip(Uri.fromFile(file), "a.zip", "Untitled",
				name -> {
				}, state -> {
				}, problem -> told[0] = problem != null
						? problem.english() : "");
		until("what is told", () -> told[0] != null);
		projects.discard(unzip);
		return told[0];
	}
}
