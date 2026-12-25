package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// Where Save a copy puts each bundled example, by both of its ways: the
// open one's, and the list's of one that is not open.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xhdpi")
public class ExampleCopyPlaceTest extends DrawerOnScreen {
	@Test
	public void theOpenExampleIsCopiedToAFolderOfItsName() {
		copiesEach((key, path, name, made) -> {
			drawer.openFile(key, path, null);
			awaitOpen(key, path);
			ShaderScreen world = ReflectionHelpers.getField(screen, "screen");
			world.saveCopy();
			// The copy is shown a while after its files are there.
			awaitOpen(null, made);
		});
	}

	@Test
	public void anExampleOfTheListIsCopiedToAFolderOfItsName() {
		copiesEach((key, path, name, made) -> {
			LibraryAdd add = ReflectionHelpers.getField(ReflectionHelpers
					.<Object>getField(screen, "screen"), "libraryAdd");
			add.saveWhole(new Projects.Whole(key, null, path, name, null));
		});
	}

	// Until the file at path of the project key, null for any, is the one
	// open and can be copied.
	private void awaitOpen(String key, ProjectPath path) {
		Object world = ReflectionHelpers.getField(screen, "screen");
		Screens.until(path + " open", () -> ReflectionHelpers
				.<Object>getField(world, "open") instanceof ProjectFile file &&
				(key == null || file.getProject().id().equals(key)) &&
				file.getPath().equals(path) &&
				(key == null || file.can(OpenItem.Action.SAVE_COPY) &&
						// What a copy takes is what runs.
						path.equals(file.getProject().running())));
	}

	private interface Way {
		void copy(String key, ProjectPath path, String name, ProjectPath made);
	}

	// One file alone becomes "Name.frag", a folder "Name/"; a second copy
	// takes "Name 2".
	private void copiesEach(Way way) {
		start();
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		List<ProjectPath> shaders = ExamplesTest.shaders();
		for (ProjectPath path : shaders) {
			if (!path.getFileName().equals("main.frag")) {
				continue;
			}
			File folder = new File(ExamplesTest.folder(), path.getFolder());
			String name = folder.getName();
			Set<String> example = files(folder);
			for (String copy : List.of(name, name + " 2")) {
				Set<String> expected = new HashSet<>();
				if (example.size() == 1) {
					expected.add(copy + ".frag");
				} else {
					for (String file : example) {
						expected.add(copy + "/" + file);
					}
				}
				Set<String> before = files(library);
				way.copy(key, path, name, ProjectPath.of(example.size() == 1
						? copy + ".frag" : copy + "/main.frag"));
				Screens.until("the copy of " + path, () -> !ReflectionHelpers
						.<Boolean>getStaticField(LibraryAdd.class, "copying") &&
						!files(library).equals(before));
				Set<String> made = files(library);
				made.removeAll(before);
				assertEquals(path.toString(), expected, made);
			}
		}
	}

	private static Set<String> files(File folder) {
		Set<String> names = new HashSet<>();
		collect(folder, "", names);
		return names;
	}

	private static void collect(File dir, String prefix, Set<String> into) {
		File[] files = dir.listFiles();
		if (files == null) {
			return;
		}
		for (File file : files) {
			if (file.isDirectory()) {
				collect(file, prefix + file.getName() + "/", into);
			} else {
				into.add(prefix + file.getName());
			}
		}
	}
}
