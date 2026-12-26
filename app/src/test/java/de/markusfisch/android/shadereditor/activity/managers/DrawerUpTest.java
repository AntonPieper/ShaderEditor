package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// Up by the path: the list stands on the folder that was left.
@RunWith(RobolectricTestRunner.class)
public class DrawerUpTest {

	@Rule
	public final Screens screens = new Screens();

	// The part of the path before the last.
	private static View above(ViewGroup path) {
		return above(path, path.getContext()
				.getString(R.string.nav_path_part, "%", 1, 2)
				.substring(1));
	}

	private static View above(ViewGroup in, String ending) {
		for (int i = 0; i < in.getChildCount(); ++i) {
			View child = in.getChildAt(i);
			CharSequence said = child.getContentDescription();
			if (said != null && said.toString().endsWith(ending)) {
				return child;
			}
			View found = child instanceof ViewGroup group
					? above(group, ending)
					: null;
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static View part(ViewGroup in, String text) {
		for (int i = 0; i < in.getChildCount(); ++i) {
			View child = in.getChildAt(i);
			if (child instanceof TextView label &&
					label.getText().toString().startsWith(text)) {
				return label;
			}
			View found = child instanceof ViewGroup group
					? part(group, text)
					: null;
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static boolean lists(FolderBrowser browser, String name) {
		return browser.listing() != null && browser.rows().stream()
				.anyMatch(row -> row.name().equals(name));
	}

	private static View row(RecyclerView list, String name) {
		for (int i = 0; i < list.getChildCount(); ++i) {
			View row = list.getChildAt(i);
			if (row instanceof ViewGroup group && part(group, name) != null &&
					row.getBottom() > 0 && row.getTop() < list.getHeight()) {
				return row;
			}
		}
		return null;
	}

	@Test
	public void theFolderLeftIsInSightAndHasTheFocusOfKeys() {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		int[] written = {0};
		for (int i = 0; i < 40; ++i) {
			String name = "f" + (10 + i);
			projects.change(projects.libraryKey(), store -> {
				store.write(ProjectPath.of(name + "/notes.txt"),
						"x".getBytes(StandardCharsets.UTF_8), null);
				return new ProjectStore.Done(null);
			}, done -> ++written[0]);
		}
		until("the folders", () -> written[0] == 40);
		Object library = ReflectionHelpers.getField(activity, "screen");
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer, "browser");
		ReflectionHelpers.<BarFrame>getField(activity, "frame").shaders()
				.open();
		drawer.reread(projects.libraryKey());
		until("the list of the top", () -> lists(browser, "f49"));
		browser.go(Level.folder(projects.libraryKey(), "f40"));
		until("the folder's list", () -> lists(browser, "notes.txt"));
		assertTrue(browser.list().requestFocus());

		above(activity.findViewById(R.id.navigation_path)).performClick();
		until("the list of the top again", () -> lists(browser, "f40"));

		assertNotNull("f40 is out of sight", row(browser.list(), "f40"));
		assertEquals(row(browser.list(), "f40"),
				browser.list().getFocusedChild());
	}

	// A folder that was not listed on the way up is not looked for later.
	@Test
	public void aFolderThatWasNotThereDoesNotMoveTheListLater() {
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		int[] written = {0};
		for (int i = 0; i < 40; ++i) {
			write(projects, "f" + (10 + i) + "/notes.txt", written);
		}
		until("the folders", () -> written[0] == 40);
		Object library = ReflectionHelpers.getField(activity, "screen");
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer, "browser");
		ReflectionHelpers.<BarFrame>getField(activity, "frame").shaders()
				.open();
		drawer.reread(projects.libraryKey());
		until("the list of the top", () -> lists(browser, "f49"));
		browser.go(Level.folder(projects.libraryKey(), "zz"));
		until("the folder's list", () -> !lists(browser, "f49"));
		above(activity.findViewById(R.id.navigation_path)).performClick();
		until("the list of the top again", () -> lists(browser, "f49"));

		write(projects, "zz/notes.txt", written);
		until("the folder", () -> written[0] == 41);
		drawer.reread(projects.libraryKey());
		until("its row", () -> lists(browser, "zz"));

		assertNull("the list jumped", row(browser.list(), "zz"));
	}

	// Its list is not made again for a file nobody sees it come for.
	@Test
	public void theClosedDrawerKeepsItsListForAFileInIt() {
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		int[] written = {0};
		for (int i = 0; i < 40; ++i) {
			write(projects, "f" + (10 + i) + ".glsl", written);
		}
		until("the files", () -> written[0] == 40);
		Object library = ReflectionHelpers.getField(activity, "screen");
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer, "browser");
		drawer.reread(key);
		until("the files in the list", () -> lists(browser, "f49.glsl"));
		openFile(library, host, key, "f10.glsl");
		// The first time after a start it stands at its beginning.
		shaders(activity).open();
		settle(activity);
		assertNull(row(browser.list(), "f49"));
		shaders(activity).close();
		settle(activity);
		// What the reading still has to tell lists anew, and a list made
		// after f49 is open asks whether that runs.
		finishWalks(drawer);
		Listing listed = browser.listing();

		openFile(library, host, key, "f49.glsl");
		assertSame(listed, browser.listing());

		shaders(activity).open();
		until("the open file in sight", () ->
				row(browser.list(), "f49") != null);
		NavigationAdapter adapter = FolderBrowser.adapter(browser.list());
		assertEquals(SheetPage.HEADS + adapter.getSelectedPosition(),
				browser.list()
						.getChildAdapterPosition(row(browser.list(), "f49")));
	}

	@Test
	public void theListKeepsItsPlaceAfterTheOpenFileWent() {
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		int[] written = {0};
		for (int i = 0; i < 60; ++i) {
			write(projects, "f" + (10 + i) + ".frag", written);
		}
		until("the files", () -> written[0] == 60);
		Object library = ReflectionHelpers.getField(activity, "screen");
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer, "browser");
		drawer.reread(key);
		until("the files in the list", () -> lists(browser, "f69.frag"));
		openFile(library, host, key, "f40.frag");
		shaders(activity).open();
		settle(activity);
		browser.list().scrollToPosition(browser.list().getAdapter()
				.getItemCount() - 1);
		settle(activity);
		// As Delete of the open file's row does first.
		host.onCloseOpen();
		settle(activity);
		int before = first(browser);
		shaders(activity).close();
		settle(activity);
		shaders(activity).open();
		settle(activity);
		assertEquals(before, first(browser));
	}

	private static PagePanel shaders(MainActivity activity) {
		return ReflectionHelpers.<BarFrame>getField(activity, "frame")
				.shaders();
	}

	// What is read for the list is there too: under load it came later, and
	// the list was made again in the middle of the test.
	private static void settle(MainActivity activity) {
		Object drawer = ReflectionHelpers.getField(ReflectionHelpers.getField(
				activity, "screen"), "drawer");
		for (int i = 0; i < 20; ++i) {
			// Once it has the examples' pictures, what was opened is read
			// and the list made again.
			Screens.finish(ReflectionHelpers.getStaticField(
					ExamplePictures.class, "READING"));
			for (String reader : new String[]{"QUEUE", "READER"}) {
				Screens.finish(ReflectionHelpers.getStaticField(
						Projects.class, reader));
			}
			for (String reader : new String[]{"listings", "executor"}) {
				Screens.finish(ReflectionHelpers.getField(drawer, reader));
			}
			// Also what the folders hold, after which the list is made anew.
			Screens.finish((ExecutorService) FolderSource.LOOKS);
			InstrumentationRegistry.getInstrumentation().waitForIdleSync();
			ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
		}
	}

	private static int first(FolderBrowser browser) {
		return ((LinearLayoutManager) browser.list().getLayoutManager())
				.findFirstVisibleItemPosition();
	}

	private static void openFile(Object library, NavigationDrawer.Host host,
			String key, String name) {
		host.onOpenFile(key, ProjectPath.of(name), false, null, null);
		until(name, () -> ReflectionHelpers.getField(library, "open")
				instanceof ProjectFile file &&
				file.getPath().toString().equals(name));
	}

	// Ends what may still ask for a walk and then the walks asked for.
	private static void finishWalks(NavigationDrawer drawer) {
		for (ExecutorService threads : new ExecutorService[]{
				ReflectionHelpers.getStaticField(Projects.class, "QUEUE"),
				ReflectionHelpers.getField(drawer, "listings"),
				(ExecutorService) FolderSource.LOOKS}) {
			Screens.finish(threads);
			ShadowLooper.idleMainLooper();
		}
	}

	private static void write(Projects projects, String path, int[] written) {
		projects.change(projects.libraryKey(), store -> {
			store.write(ProjectPath.of(path),
					"x".getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> ++written[0]);
	}
}
