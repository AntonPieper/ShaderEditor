package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;

// Wallpaper after another app wrote the file that runs.
@RunWith(RobolectricTestRunner.class)
public class WallpaperOutsideTest {
	private static final String WRITTEN =
			"void main() { gl_FragColor = vec4(1.0); }\n";

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void backInFrontItTakesWhatWasWritten() throws IOException {
		world.start("Pond/main.frag");
		world.leave();
		world.write("Pond/main.frag", WRITTEN);
		world.comeBack();
		world.work();
		tap();
		assertEquals(WRITTEN, installed());
	}

	@Test
	public void aTapWhileTheFilesAreReadAgainIsNotLost() throws IOException {
		world.start("Pond/main.frag");
		world.leave();
		world.write("Pond/main.frag", WRITTEN);
		world.comeBack();
		tap();
		assertEquals(WRITTEN, installed());
	}

	@Test
	public void aTapMeanwhileTakesWhatRunsThen() throws IOException {
		world.write("main.frag", WRITTEN);
		world.start("Pond/main.frag");
		world.leave();
		assertTrue(new File(world.library, "Pond/main.frag").delete());
		world.comeBack();
		tap();
		assertEquals(WRITTEN, installed());
	}

	private void tap() {
		world.library().updateWallpaper();
		world.work();
	}

	private String installed() {
		var snapshot = new Projects(world.activity()).wallpaper().current();
		return snapshot == null ? null : new String(((ProjectFiles.Content)
				snapshot.files().read(snapshot.entry())).bytes(),
				StandardCharsets.UTF_8);
	}
}
