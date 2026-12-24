package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Kept;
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

	// Ends what may still ask for a walk and then the walks asked for.
	private static void finishWalks(NavigationDrawer drawer) {
		var main = Shadows.shadowOf(Looper.getMainLooper());
		Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
				"QUEUE"));
		main.idle();
		Screens.finish(ReflectionHelpers.getField(drawer, "listings"));
		main.idle();
		Screens.finish((ExecutorService) FolderSource.LOOKS);
		main.idle();
	}

	// Whether the last walk of the library has read path: one from before
	// the file was written may still be what is known.
	private static boolean walked(String key, String path) {
		var known = Kept.of(key).known;
		OpenedFrom.Entry entry = new OpenedFrom.Entry(key, path);
		return known != null && new OpenedFrom(OpenedFrom.Kind.RECENT, null,
				List.of(entry)).read(Collections.singletonMap(key, known))
				.get(key).contains(path);
	}

	// The folder's list is of what is in the folder.
	@Test
	public void theListOfAFolderEndsWhereItsOpenShaderIsMovedOut() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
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
		until("the walk of the files", () -> walked(key, "a/y.frag"));
		host.onOpenFile(key, ProjectPath.of("a/x.frag"), false, null,
				new OpenedFrom(OpenedFrom.Kind.FOLDER, "a", List.of(
						new OpenedFrom.Entry(key, "a/x.frag"),
						new OpenedFrom.Entry(key, "a/y.frag")))
						.at(Level.folder(key, "a")));
		until("a/x.frag", () -> "a/x.frag".equals(openPath()));
		assertNotNull(ReflectionHelpers.getField(library, "listFrom"));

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
		Screens.awaitFirstFile(screen);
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
		until("the walk of the files", () -> walked(key, "one.frag"));
		host.onOpenFile(key, ProjectPath.of("row/main.frag"), false, null,
				new OpenedFrom(OpenedFrom.Kind.RECENT, null, List.of(
						new OpenedFrom.Entry(key, "row/main.frag"),
						new OpenedFrom.Entry(key, "one.frag"))));
		until("row/main.frag", () -> "row/main.frag".equals(openPath()));
		boolean[] renamed = {false};
		((ProjectFile) ReflectionHelpers.getField(library, "open"))
				.getProject().rename(ProjectPath.of("row"),
				ProjectPath.of("lake"), done -> renamed[0] = true);
		until("the new name", () -> renamed[0] &&
				"lake/main.frag".equals(openPath()));

		OpenedFrom from = ReflectionHelpers.getField(library, "listFrom");
		assertEquals(OpenedFrom.Kind.RECENT, from.kind());
	}
}
