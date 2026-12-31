package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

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

	// A folder is a library by the file named like it.
	@Test
	public void theCopyOfALibraryIsALibrary() throws IOException {
		world.write("Grey/main.frag", "void main() {}\n");
		world.write("glow/glow.glsl", "float glow;\n");
		world.write("glow/main.frag",
				"#include \"glow.glsl\"\nvoid main() {}\n");
		world.start("Grey/main.frag");
		FolderActions folders = (FolderActions) StateWorld.field(
				StateWorld.field(world.library(), "drawer"), "folderActions");
		folders.saveCopyOf(world.file().getProject().id(),
				world.file().getProject(), ProjectPath.of("glow"), false);
		File copy = new File(world.library, "glow copy");
		File main = new File(copy, "main.frag");
		// The changed line is saved after a pause.
		Screens.untilOnClock("the copy is a library", () -> {
			world.work();
			return new File(copy, "glow copy.glsl").exists() &&
					read(main).contains("\"glow copy.glsl\"");
		});
		assertFalse(new File(copy, "glow.glsl").exists());
		assertEquals("#include \"glow.glsl\"\nvoid main() {}\n",
				read(new File(world.library, "glow/main.frag")));
	}

	// One Undo in the fresh copy took the name of its include back.
	@Test
	public void theFreshCopyHasNothingToUndo() throws IOException {
		writeGlow();
		world.start("Grey/main.frag");
		save("glow");
		File main = new File(world.library, "glow copy/main.frag");
		Screens.untilOnClock("the copy", () -> {
			world.work();
			return read(main).contains("\"glow copy.glsl\"");
		});
		world.open("glow copy/main.frag");
		assertFalse(world.file().getProject().document(
				ProjectPath.of("glow copy/main.frag")).canUndo());
	}

	// The screen goes while the copy's readers are asked for.
	@Test
	public void theCopyIsALibraryAfterATurn() throws Exception {
		writeGlow();
		world.start("Grey/main.frag");
		save("glow");
		Screens.until("copied",
				new File(world.library, "glow copy/glow.glsl")::exists);
		world.turn();
		File main = new File(world.library, "glow copy/main.frag");
		Screens.untilOnClock("the copy is a library", () -> {
			world.work();
			return new File(world.library, "glow copy/glow copy.glsl")
					.exists() && read(main).contains("\"glow copy.glsl\"");
		});
	}

	// A file whose lines are not known may name the library's: renaming
	// that would leave its include behind.
	@Test
	public void withAFileNotUnderstoodTheCopyKeepsItsNames()
			throws IOException {
		writeGlow();
		world.write("glow/new.glsl", "#pragma se later \"glow.glsl\"\n");
		world.start("Grey/main.frag");
		save("glow");
		File copy = new File(world.library, "glow copy");
		Screens.until("the copy", new File(copy, "glow.glsl")::exists);
		for (int i = 0; i < 40; ++i) {
			world.work();
		}
		assertTrue(new File(copy, "glow.glsl").exists());
		assertFalse(new File(copy, "glow copy.glsl").exists());
	}

	private void writeGlow() throws IOException {
		world.write("Grey/main.frag", "void main() {}\n");
		world.write("glow/glow.glsl", "float glow;\n");
		world.write("glow/main.frag",
				"#include \"glow.glsl\"\nvoid main() {}\n");
	}

	private void save(String folder) {
		FolderActions folders = (FolderActions) StateWorld.field(
				StateWorld.field(world.library(), "drawer"), "folderActions");
		folders.saveCopyOf(world.file().getProject().id(),
				world.file().getProject(), ProjectPath.of(folder), false);
	}

	private static String read(File file) {
		try {
			return new String(Files.readAllBytes(file.toPath()),
					StandardCharsets.UTF_8);
		} catch (IOException e) {
			return "";
		}
	}
}
