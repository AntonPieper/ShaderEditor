package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Looper;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.Projects;

// The pictures of the examples are put into their folder on a thread of
// their own, while the drawer reads that folder on others: whichever is
// first, every card has its pictures in the end.
@RunWith(RobolectricTestRunner.class)
public class ExamplePicturesTest {
	// More than any chain of the app's work is long.
	private static final int ROUNDS = 20;

	@Rule
	public final Screens screens = new Screens();

	private NavigationDrawer drawer;

	// As in a process of its own: nothing is filled yet.
	@Before
	public void forget() {
		ReflectionHelpers.setStaticField(ExamplePictures.class, "filled",
				null);
	}

	private void start() {
		var screen = screens.build(MainActivity.class).setup();
		drawer = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen.get(), "screen"),
				"drawer");
	}

	private static ExecutorService pictures() {
		return ReflectionHelpers.getStaticField(ExamplePictures.class,
				"READING");
	}

	// What the app's threads have to do, but for skip, done and on screen.
	private void work(ExecutorService skip) {
		List<Executor> threads = new ArrayList<>(List.of(
				ReflectionHelpers.getStaticField(Projects.class, "QUEUE"),
				ReflectionHelpers.getStaticField(FolderSource.class, "LOOKS"),
				ReflectionHelpers.getField(drawer, "listings"), pictures()));
		threads.remove(skip);
		for (int round = 0; round < ROUNDS; ++round) {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			for (Executor thread : threads) {
				try {
					((ExecutorService) thread).submit(() -> {
					}).get();
				} catch (InterruptedException | ExecutionException e) {
					throw new AssertionError(e);
				}
			}
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// The names of the examples that stand without their picture.
	private static void without(List<Row> rows, List<String> found) {
		for (Row row : rows) {
			Row.Inside inside = row.picture().inside();
			if (inside != null) {
				without(inside.shown(), found);
			} else if (row.picture().png() == null &&
					row.picture().resource() == 0) {
				found.add(row.kind() + " " + row.name());
			}
		}
	}

	private List<String> without() {
		Object browser = ReflectionHelpers.getField(drawer, "browser");
		Listing listing = ReflectionHelpers.callInstanceMethod(browser,
				"listing");
		List<Row> rows = new ArrayList<>();
		for (Listing.Section section : listing.sections()) {
			rows.addAll(section.rows());
		}
		// The folders and every example below them, not the file that
		// says what they are.
		assertTrue(rows.size() + " rows", rows.size() > 10);
		rows.removeIf(row -> row.name().endsWith(".md"));
		List<String> found = new ArrayList<>();
		without(rows, found);
		return found;
	}

	@Test
	public void picturesKeptBeforeTheExamplesAreReadShow() {
		start();
		work(null);
		drawer.showExamples();
		work(null);
		assertEquals(List.of(), without());
	}

	@Test
	public void picturesKeptAfterTheExamplesAreReadShow() throws Exception {
		CountDownLatch read = new CountDownLatch(1);
		pictures().execute(() -> {
			try {
				read.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		try {
			start();
			work(pictures());
			drawer.showExamples();
			work(pictures());
			// Read, and none of the pictures is there yet.
			assertTrue(!without().isEmpty());
		} finally {
			read.countDown();
		}
		work(null);
		assertEquals(List.of(), without());
	}
}
