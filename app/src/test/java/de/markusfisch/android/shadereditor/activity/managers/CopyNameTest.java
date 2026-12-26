package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Save a copy names the copy in the language of the app.
@RunWith(RobolectricTestRunner.class)
public class CopyNameTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	@Config(qualifiers = "de")
	public void theCopyIsNamedInGerman() throws IOException {
		world.write("Grey/main.frag", "void main() {}\n");
		world.start("Grey/main.frag");
		Object folders = StateWorld.field(StateWorld.field(world.library(),
				"drawer"), "folderActions");
		((FolderActions) folders).saveCopyOf(world.file().getProject().id(),
				world.file().getProject(),
				ProjectPath.of("Grey/main.frag"), false);
		world.work();
		File copy = new File(world.library, "Grey/main Kopie.frag");
		Screens.until("the copy", copy::exists);
		assertTrue(copy.exists());
	}
}
