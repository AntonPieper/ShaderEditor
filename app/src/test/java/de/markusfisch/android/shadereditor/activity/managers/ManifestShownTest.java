package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.IOException;

import de.markusfisch.android.shadereditor.project.ProjectPath;

@RunWith(RobolectricTestRunner.class)
public class ManifestShownTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void aBrokenManifestSaysSoWhileNothingRuns() throws IOException {
		ProjectPath manifest = ProjectPath.of("Notes/shader-project.json");
		world.write(manifest.toString(), "{\n\"entri\": 1}");
		world.start("Pond/main.frag");
		ProjectFileManager files = StateWorld.field(world.library(), "files");
		files.open(world.file().getProject().id(), manifest, false);
		world.until(() -> manifest.toString().equals(world.shown()));
		world.work();
		assertTrue(new File(world.library, "Pond/main.frag").delete());
		world.leave();
		world.comeBack();
		world.until(() -> world.file().getProject().running() == null);
		world.work();
		assertEquals(1, world.file().getProject().diagnostics(manifest)
				.size());
	}
}
