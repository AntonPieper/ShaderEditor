package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

// The libraries the app brings, as the build has put them into it.
@RunWith(RobolectricTestRunner.class)
public class BundledLibrariesTest {
	@Rule
	public final Screens screens = new Screens();

	private static AssetProjectFiles files() {
		return AssetProjectFiles.of(
				RuntimeEnvironment.getApplication().getAssets(),
				LibraryAdding.BUNDLED);
	}

	@Test
	public void everyOneIsListedAndRead() throws IOException {
		Path folder = new File("src/debug/assets/" + LibraryAdding.BUNDLED)
				.toPath();
		// Those of the sources: Robolectric lists assets unlike a device.
		String[] names = folder.toFile()
				.list((in, name) -> new File(in, name).isDirectory());
		assertTrue(names.length > 0);
		for (String name : names) {
			assertTrue(name, files().list(ProjectPath.of(name))
					instanceof ProjectStore.Entries);
		}
		List<String> onDisk;
		try (Stream<Path> paths = Files.walk(folder)) {
			onDisk = paths.filter(Files::isRegularFile)
					.map(path -> folder.relativize(path).toString())
					.sorted().collect(Collectors.toList());
		}
		assertEquals(onDisk, files().files());
		for (String file : onDisk) {
			assertTrue(file, files().read(ProjectPath.parse(file).value())
					instanceof ProjectFiles.Content);
		}
	}

	// Not an empty folder: that silence hid libraries without their list.
	@Test
	public void aFolderTheBuildListedNotIsAnError() {
		assertThrows(IOException.class, () -> AssetProjectFiles.of(
				RuntimeEnvironment.getApplication().getAssets(), "absent")
				.files());
	}

	@Test
	public void oneIsAddedToAShaderFromItsSheet() throws IOException {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		Object library = ReflectionHelpers.getField(screen.get(), "screen");
		Projects projects = new Projects(screen.get());
		until("the library", () -> projects.libraryKey() != null);
		boolean[] written = {false};
		projects.change(projects.libraryKey(), store -> {
			store.write(ProjectPath.of("Sun/main.frag"), "void main() {}\n"
					.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		host.onOpenFile(projects.libraryKey(),
				ProjectPath.of("Sun/main.frag"), false, null, null);
		until("Sun/main.frag open", () -> ReflectionHelpers.getField(library, "open")
				instanceof ProjectFile file &&
				file.getPath().toString().equals("Sun/main.frag"));

		LibraryPicking picking =
				ReflectionHelpers.getField(library, "libraryPicking");
		picking.pick(projects.libraryKey(), "noise");
		// The sheet, or the message saying why there is none.
		String refused = screen.get().getString(R.string.library_cannot_add,
				"noise", "");
		String[] said = {null};
		until("the message", () -> {
			TextView message = screen.get().getWindow().getDecorView()
					.findViewById(
							com.google.android.material.R.id.snackbar_text);
			said[0] = message != null &&
					message.getText().toString().startsWith(refused)
					? message.getText().toString()
					: null;
			return ShadowDialog.getLatestDialog() != null || said[0] != null;
		});
		assertNull(said[0]);
		View add = ShadowDialog.getLatestDialog()
				.findViewById(R.id.library_add);
		assertNotNull(add);
		add.performClick();
		File shader = new File(UserFilesProvider.getUserFilesDir(
				screen.get()), "Sun");
		// The copy is made before its line is written into the text.
		until("noise.glsl copied and open", () -> {
			Object open = ReflectionHelpers.getField(library, "open");
			return new File(shader, "lib/noise/noise.glsl").isFile() &&
					((ProjectFile) open).getProject()
							.document(ProjectPath.of("Sun/main.frag"))
							.text().toString()
							.startsWith("#include <noise/noise.glsl>");
		});

		// Chosen again, the sheet says that the shader reads it.
		ShadowDialog.reset();
		picking.pick(projects.libraryKey(), "noise");
		until("the sheet", () -> ShadowDialog.getLatestDialog() != null);
		assertEquals(View.GONE, ShadowDialog.getLatestDialog()
				.findViewById(R.id.library_add).getVisibility());
	}
}
