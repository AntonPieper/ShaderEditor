package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// The list of all shaders on the real screen over real files, with all the app's
// threads had to do done.
abstract class DrawerOnScreen {
	// More than any chain of the app's work is long.
	private static final int ROUNDS = 20;
	// No chain of the app's work is as long; then it is never there.
	private static final int FRAMES = 200;
	private static final long DAY = 86_400_000L;

	@Rule
	public final Screens screens = new Screens();

	ActivityController<MainActivity> controller;
	MainActivity screen;
	NavigationDrawer drawer;
	FolderBrowser browser;
	File library;
	private long now;

	void start() {
		on(screens.build(MainActivity.class).setup());
		library = UserFilesProvider.getUserFilesDir(screen);
		now = System.currentTimeMillis();
		work();
	}

	void on(ActivityController<MainActivity> shown) {
		Screens.awaitFirstFile(shown);
		controller = shown;
		screen = shown.get();
		drawer = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen, "screen"),
				"drawer");
		browser = ReflectionHelpers.getField(drawer, "browser");
	}

	void openDrawer() {
		ReflectionHelpers.<BarFrame>getField(screen, "frame").shaders()
				.open();
		work();
	}

	// What the app's threads have to do is done, and on screen; only the
	// first looks stay back where a test holds them.
	void work() {
		for (int round = 0; round < ROUNDS; ++round) {
			run();
			finishThreads();
		}
		run();
	}

	// What is posted to the main thread. While the clock is held, one
	// frame with it: a layout asked for stops all else until it is drawn.
	private static void run() {
		ShadowLooper main = Shadows.shadowOf(Looper.getMainLooper());
		if (ShadowChoreographer.isPaused()) {
			main.idleFor(ShadowChoreographer.getFrameDelay());
		} else {
			main.idle();
		}
	}

	// See Screens.byFrames. Delete's half second is 31 frames of the clock,
	// a message's time several hundred.
	void untilByFrames(String what, BooleanSupplier done) {
		untilByFrames(what, done, () -> {
		});
	}

	void untilByFrames(String what, BooleanSupplier done, Runnable then) {
		// What is awaited may run on any of the app's threads, as hiding
		// does on the community's.
		Screens.byFrames(what, FRAMES, () -> Screens.finishThreads(List.of(
				screen, screen.getWindow().getDecorView())), done, then);
	}

	private void finishThreads() {
		for (Executor thread : List.of(
				ReflectionHelpers.<Executor>getStaticField(Projects.class,
						"QUEUE"),
				ReflectionHelpers.<Executor>getStaticField(FolderSource.class,
						"LOOKS"),
				ReflectionHelpers.<Executor>getField(drawer, "listings"),
				ReflectionHelpers.<Executor>getField(drawer, "executor"))) {
			if (thread instanceof ExecutorService pool) {
				Screens.finish(pool);
			}
		}
	}

	void file(String path, String text, int daysAgo)
			throws IOException {
		File file = new File(library, path);
		assertTrue(file.getParentFile().isDirectory() ||
				file.getParentFile().mkdirs());
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
		assertTrue(file.setLastModified(now - daysAgo * DAY));
	}

	void enter(String folder) {
		// A tap on a shader closed it: one goes into folders where it is
		// open.
		if (!ReflectionHelpers.<BarFrame>getField(screen, "frame").shaders()
				.isShown()) {
			openDrawer();
		}
		Level level = Level.root(new Projects(screen).libraryKey());
		browser.go(level);
		browser.folder().forget();
		work();
		browser.go(level.enter(folder));
		work();
	}

	List<Row> rows() {
		return browser.rows();
	}

	List<String> names() {
		List<String> names = new ArrayList<>();
		for (Row row : rows()) {
			names.add(row.name());
		}
		return names;
	}

	String line() {
		TextView line = screen.findViewById(R.id.navigation_subtitle);
		return line.getText().toString();
	}

	// The list in view shows the row named name.
	View shown(String name) {
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		NavigationAdapter adapter = FolderBrowser.adapter(list);
		for (int i = 0; i < adapter.getItemCount(); ++i) {
			// In the page the open shader stands before them.
			int at = i + (list.getAdapter() == adapter
					? 0 : SheetPage.HEADS);
			list.scrollToPosition(at);
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			RecyclerView.ViewHolder holder =
					list.findViewHolderForAdapterPosition(at);
			TextView said = holder != null
					? holder.itemView.findViewById(R.id.navigation_name)
					: null;
			if (said != null && String.valueOf(said.getText())
					.replace("\n", "").equals(Naming.shown(name))) {
				return holder.itemView;
			}
		}
		throw new AssertionError(name + " is not among " + names());
	}
}
