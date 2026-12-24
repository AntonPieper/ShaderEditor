package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Looper;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// The list a shader was opened from, as the title's row, over a rename.
@RunWith(RobolectricTestRunner.class)
public class RenameKeepsListTest {
	private static final int STEPS = 3000;

	@Rule
	public final Screens screens = new Screens();

	private Object library;

	// Ends by steps of the looper, naming what never came.
	private static void until(String what, BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		main.idle();
		for (int step = 0; !done.getAsBoolean(); ++step) {
			assertTrue("never came: " + what, step < STEPS);
			main.poll(10);
			main.idle();
		}
	}

	private String openPath() {
		return ReflectionHelpers.getField(library, "open")
				instanceof ProjectFile file
				? file.getPath().toString()
				: null;
	}

	// The folder's list is of what is in the folder.
	@Test
	public void theListOfAFolderEndsWhereItsOpenShaderIsMovedOut() {
		var screen = screens.build(MainActivity.class).setup();
		library = ReflectionHelpers.getField(screen.get(), "screen");
		Projects projects = new Projects(screen.get());
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			for (String path : new String[]{"a/x.frag", "a/y.frag",
					"b/z.frag"}) {
				store.write(ProjectPath.parse(path).value(),
						"void main() {}\n".getBytes(StandardCharsets.UTF_8),
						null);
			}
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		drawer.reread(key);
		until("the walk of the library",
				() -> de.markusfisch.android.shadereditor.navigation.Kept
						.of(key).known != null);
		host.onOpenFile(key, ProjectPath.of("a/x.frag"), false, null,
				new OpenedFrom(OpenedFrom.Kind.FOLDER, "a", List.of(
						new OpenedFrom.Entry(key, "a/x.frag"),
						new OpenedFrom.Entry(key, "a/y.frag")))
						.at(Level.folder(key, "a")));
		until("a/x.frag", () -> "a/x.frag".equals(openPath()));
		StepRow steps = ReflectionHelpers.getField(library, "steps");
		assertEquals("a", steps.heading());

		boolean[] renamed = {false};
		((ProjectFile) ReflectionHelpers.getField(library, "open"))
				.getProject().rename(ProjectPath.of("a/x.frag"),
				ProjectPath.of("b/x.frag"), done -> renamed[0] = true);
		until("the new place", () -> renamed[0] &&
				"b/x.frag".equals(openPath()));

		assertNull(ReflectionHelpers.getField(library, "listFrom"));
	}

	@Test
	public void recentStaysWhenTheFolderOfTheOpenShaderIsRenamed() {
		var screen = screens.build(MainActivity.class).setup();
		library = ReflectionHelpers.getField(screen.get(), "screen");
		Projects projects = new Projects(screen.get());
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			for (String path : new String[]{"row/main.frag", "one.frag"}) {
				store.write(ProjectPath.parse(path).value(),
						"void main() {}\n".getBytes(StandardCharsets.UTF_8),
						null);
			}
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		drawer.reread(key);
		until("the walk of the library",
				() -> de.markusfisch.android.shadereditor.navigation.Kept
						.of(key).known != null);
		host.onOpenFile(key, ProjectPath.of("row/main.frag"), false, null,
				new OpenedFrom(OpenedFrom.Kind.RECENT, null, List.of(
						new OpenedFrom.Entry(key, "row/main.frag"),
						new OpenedFrom.Entry(key, "one.frag"))));
		until("row/main.frag", () -> "row/main.frag".equals(openPath()));
		StepRow steps = ReflectionHelpers.getField(library, "steps");
		assertEquals(screen.get().getString(R.string.nav_recent),
				steps.heading());

		boolean[] renamed = {false};
		((ProjectFile) ReflectionHelpers.getField(library, "open"))
				.getProject().rename(ProjectPath.of("row"),
				ProjectPath.of("lake"), done -> renamed[0] = true);
		until("the new name", () -> renamed[0] &&
				"lake/main.frag".equals(openPath()));

		assertEquals(screen.get().getString(R.string.nav_recent),
				steps.heading());
	}
}
