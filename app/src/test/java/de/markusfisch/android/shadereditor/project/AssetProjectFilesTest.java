package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class AssetProjectFilesTest {
	// The examples as the app has them, with the list the build writes.
	private static AssetProjectFiles files() {
		return AssetProjectFiles.of(
				RuntimeEnvironment.getApplication().getAssets(), "examples");
	}

	@Test
	public void listsEveryExample() throws IOException {
		Path folder = ExamplesTest.folder().toPath();
		List<String> onDisk;
		try (Stream<Path> paths = Files.walk(folder)) {
			onDisk = paths.filter(Files::isRegularFile)
					.map(path -> folder.relativize(path).toString())
					.sorted().collect(Collectors.toList());
		}
		assertEquals(onDisk, files().files());
	}

	@Test
	public void readsAndListsWhatIsThere() throws IOException {
		ProjectPath tilt = ProjectPath.parse(
				"Touch & tilt/Tilt/main.frag").value();
		ProjectFiles.Content content = (ProjectFiles.Content) files().read(tilt);
		assertArrayEquals(Files.readAllBytes(new File(ExamplesTest.folder(),
				"Touch & tilt/Tilt/main.frag").toPath()),
				content.bytes());
		assertNull(files().read(ProjectPath.parse("Absent.frag").value()));
		assertNull(files().list(tilt));

		Map<String, Boolean> folders = new HashMap<>();
		for (ProjectStore.Entry entry :
				((ProjectStore.Entries) files().list(null)).entries()) {
			folders.put(entry.name(), entry.folder());
		}
		assertEquals(Boolean.TRUE, folders.get("3D"));
		assertEquals(Boolean.TRUE, folders.get("Touch & tilt"));
		assertEquals(Boolean.FALSE, folders.get("README.md"));
	}

	@Test
	public void changesNothing() {
		ProjectPath tilt = ProjectPath.parse(
				"Touch & tilt/Tilt/main.frag").value();
		assertEquals(ProjectStore.Offers.NONE, files().offers(tilt));
		assertTrue(files().write(tilt, new byte[]{1}, null) instanceof
				ProjectStore.Refused);
	}
}
