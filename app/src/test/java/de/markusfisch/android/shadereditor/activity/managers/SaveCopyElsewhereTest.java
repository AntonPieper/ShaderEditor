package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.provider.DocumentsContract;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// Save a copy in another app's folder: the running shader goes into the
// library, and takes the edited file it reads along.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xhdpi")
public class SaveCopyElsewhereTest extends DrawerOnScreen {
	private static final String AUTHORITY = "de.markusfisch.test.documents";

	@Test
	public void aChangedIncludeGoesWithTheShaderThatRuns()
			throws IOException {
		start();
		File folder = new File(library.getParentFile(), "picked");
		assertTrue(folder.mkdirs());
		write(folder, "main.frag",
				"#include \"inc.glsl\"\nvoid main() {}\n");
		write(folder, "inc.glsl", "float a;\n");
		ProviderInfo info = new ProviderInfo();
		info.authority = AUTHORITY;
		info.exported = true;
		info.grantUriPermissions = true;
		info.readPermission = android.Manifest.permission.MANAGE_DOCUMENTS;
		info.writePermission = android.Manifest.permission.MANAGE_DOCUMENTS;
		AddTextureTest.Folder.root = folder;
		Robolectric.buildContentProvider(AddTextureTest.Folder.class)
				.create(info);
		String[] key = {null};
		new Projects(screen).openTree(DocumentsContract.buildTreeDocumentUri(
						AUTHORITY, "/"),
				Intent.FLAG_GRANT_READ_URI_PERMISSION |
						Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
				opened -> key[0] = opened.id());
		Screens.until("the folder", () -> key[0] != null);
		drawer.openFile(key[0], ProjectPath.of("main.frag"), null);
		Screens.until("the shader", () -> shows(key[0], "main.frag"));
		ProjectFile file = open();
		file.getProject().runThisFile(ProjectPath.of("main.frag"));
		work();
		drawer.openFile(key[0], ProjectPath.of("inc.glsl"), null);
		Screens.until("the include", () -> shows(key[0], "inc.glsl"));
		work();
		open().getProject().document(ProjectPath.of("inc.glsl"))
				.replace(0, 0, Text.of("// typed\n"));
		write(folder, "inc.glsl", "float outside;\n");
		controller.pause().stop();
		controller.start().resume();
		work();

		((ShaderScreen) ReflectionHelpers.getField(screen, "screen"))
				.saveCopy();

		// By frames, and the text as the wait saw it: a message's time runs
		// on the clock.
		String[] told = {null};
		untilByFrames("the copy said", () -> {
			told[0] = said();
			return told[0] != null && told[0].startsWith("Copy saved");
		});
		assertEquals("Copy saved: main.frag", told[0]);
		work();
		assertEquals("// typed\nfloat a;\n", read("inc.glsl"));
		assertEquals("#include \"inc.glsl\"\nvoid main() {}\n",
				read("main.frag"));
	}

	private String said() {
		TextView said = screen.findViewById(
				com.google.android.material.R.id.snackbar_text);
		return said != null ? String.valueOf(said.getText()) : null;
	}

	private ProjectFile open() {
		return ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "open")
				instanceof ProjectFile file ? file : null;
	}

	private boolean shows(String key, String name) {
		work();
		ProjectFile file = open();
		return file != null && file.getProject().id().equals(key) &&
				file.getPath().toString().equals(name);
	}

	private String read(String path) throws IOException {
		return new String(Files.readAllBytes(new File(library, path)
				.toPath()), StandardCharsets.UTF_8);
	}

	private static void write(File folder, String name, String text)
			throws IOException {
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}
}
