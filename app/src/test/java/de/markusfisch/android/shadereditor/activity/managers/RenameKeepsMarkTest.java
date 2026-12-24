package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.os.Looper;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;

// The wallpaper's mark in the drawer, over a rename and a move.
@RunWith(RobolectricTestRunner.class)
public class RenameKeepsMarkTest {
	private static final int STEPS = 3000;

	@Rule
	public final Screens screens = new Screens();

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

	private static boolean marked(FolderBrowser browser, String name) {
		return browser.listing() != null && browser.rows().stream()
				.anyMatch(row -> row.name().equals(name) &&
						row.marks().contains(Row.Mark.WALLPAPER));
	}

	private FolderBrowser browser;
	private NavigationDrawer drawer;
	private OpenProject project;
	private String key;

	// The library with one.frag open, the drawer in fx, where the file of
	// the wallpaper is.
	private void showTheWallpapersFolder() throws IOException {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Object library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			for (String path : new String[]{"fx/Glow.frag", "one.frag",
					"to/two.frag"}) {
				store.write(ProjectPath.parse(path).value(),
						"void main() {}\n".getBytes(StandardCharsets.UTF_8),
						null);
			}
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);
		File snapshots = new File(activity.getFilesDir(), "wallpaper");
		assertTrue(new File(snapshots, "1").mkdirs());
		Files.write(new File(snapshots, "current").toPath(),
				"1\n1\nmain.frag\nfx/Glow.frag\n\n0\n1\n"
						.getBytes(StandardCharsets.UTF_8));
		Shadows.shadowOf((Application) activity.getApplicationContext())
				.grantPermissions(
						"android.permission.SET_WALLPAPER_COMPONENT");
		ReflectionHelpers.callInstanceMethod(
				WallpaperManager.getInstance(activity),
				"setWallpaperComponent", ReflectionHelpers.ClassParameter.from(
						ComponentName.class, new ComponentName(activity,
								ShaderWallpaperService.class)));
		drawer = ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		host.onOpenFile(key, ProjectPath.of("one.frag"), false, null, null);
		until("one.frag", () -> ReflectionHelpers.getField(library, "open")
				instanceof ProjectFile);
		browser = ReflectionHelpers.getField(drawer, "browser");
		drawer.reread(key);
		browser.go(Level.folder(key, "fx"));
		until("the mark", () -> marked(browser, "Glow.frag"));
		ProjectFile open = ReflectionHelpers.getField(library, "open");
		project = open.getProject();
	}

	private void rename(String from, String to) {
		project.rename(ProjectPath.of(from), ProjectPath.of(to), moved -> {
		});
	}

	@Test
	public void theMarkStaysOnRenameAndMove() throws IOException {
		showTheWallpapersFolder();
		rename("fx/Glow.frag", "fx/Dawn.frag");
		until("the mark after the rename", () -> marked(browser, "Dawn.frag"));

		rename("fx/Dawn.frag", "to/Dawn.frag");
		browser.go(Level.folder(key, "to"));
		until("the mark after the move", () -> marked(browser, "Dawn.frag"));
	}

	// The wallpaper's record follows a rename on the storage thread, after
	// the file has its new name: here it is held back until the drawer has
	// read what it reads at once.
	@Test
	public void theMarkComesAlsoWhereTheRecordFollowsLate()
			throws Exception {
		showTheWallpapersFolder();
		ExecutorService storage = ReflectionHelpers.getStaticField(
				Projects.class, "QUEUE");
		rename("fx/Glow.frag", "fx/Dawn.frag");
		// Renamed, and main not told yet.
		Screens.finish(storage);
		CountDownLatch follow = new CountDownLatch(1);
		storage.execute(() -> {
			try {
				follow.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		try {
			var main = Shadows.shadowOf(Looper.getMainLooper());
			main.idle();
			Screens.finish(ReflectionHelpers.getField(drawer, "listings"));
			main.idle();
		} finally {
			follow.countDown();
		}
		until("the mark", () -> marked(browser, "Dawn.frag"));
	}
}
