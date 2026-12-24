package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.View;

import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// The one order of a folder, on the real screen with real files.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h640dp")
public class DrawerOrderTest extends DrawerOnScreen {
	private void water() throws IOException {
		file("Water/Drizzle.frag", "", 1);
		file("Water/Pond/main.frag", "", 30);
		file("Water/Pond/ripple.glsl", "", 9);
		file("Water/Studies/a.frag", "", 12);
		file("Water/Studies/b.frag", "", 40);
		file("Water/Foam.frag", "", 15);
		file("Water/notes.md", "", 0);
		file("Water/textures/noise.png", "", 20);
	}

	@Test
	public void everythingInOneOrderWithCountAndOrderOnTop()
			throws IOException {
		start();
		water();
		enter("Water");
		assertEquals(List.of("Drizzle.frag", "Pond", "Studies", "Foam.frag",
				"textures", "notes.md"), names());
		assertEquals("5 shaders", line());
		assertEquals(View.VISIBLE, order().getVisibility());
		assertEquals("Last changed", order().getText().toString());
		for (Listing.Section section : browser.listing().sections()) {
			assertEquals(null, section.heading());
		}

		ShaderEditorApp.preferences.setSortByLastModification(false);
		browser.refresh();
		assertEquals(List.of("Drizzle.frag", "Foam.frag", "Pond", "Studies",
				"textures", "notes.md"), names());
		assertEquals("By name", order().getText().toString());
		assertEquals("2 files", rows().get(2).picture().under());
		assertEquals("2 shaders", rows().get(3).picture().under());
	}

	// Under Explore and Recent, which stay as they were.
	@Test
	public void theFirstLevelBelowTheAppsSections() throws IOException {
		start();
		water();
		file("New.frag", "", 0);
		enter("Water");
		browser.go(Level.TOP);
		work();
		List<Listing.Section> sections = browser.listing().sections();
		assertEquals("Explore", sections.get(0).heading());
		assertEquals("Recent", sections.get(1).heading());
		assertEquals(3, sections.size());
		assertEquals(Listing.Section.LINE, sections.get(2).heading());
		List<String> names = names();
		assertTrue(names.toString(), names.lastIndexOf("New.frag") <
				names.lastIndexOf("Water"));
	}

	// A folder that changed later than it stands waits for the next look.
	@Test
	public void aDateThatComesLateMovesNothing() throws IOException {
		start();
		water();
		enter("Water");
		List<String> stood = names();
		file("Water/textures/new.png", "", 0);
		browser.folder().reread(browser.level());
		work();
		assertEquals(stood, names());
		// Gone into again, it stands where it belongs.
		browser.go(browser.level().up());
		browser.go(Level.folder(new Projects(screen).libraryKey(), "Water"));
		work();
		assertEquals("textures", names().get(0));
	}

	@Test
	public void aFolderThatEmptiesWhileItIsShown() throws IOException {
		start();
		file("Two/a.frag", "", 1);
		file("Two/b.frag", "", 2);
		enter("Two");
		assertEquals(List.of("a.frag", "b.frag"), names());
		assertTrue(new File(library, "Two/a.frag").delete());
		browser.folder().reread(browser.level());
		work();
		assertEquals(List.of("b.frag"), names());
		assertEquals("1 shader", line());
		assertEquals(View.GONE, order().getVisibility());
		assertTrue(new File(library, "Two/b.frag").delete());
		browser.folder().reread(browser.level());
		work();
		assertEquals(List.of(), names());
		assertEquals("", line());
		assertEquals(View.GONE, order().getVisibility());
	}

	// A shader is saved while the end of the list is in view.
	@Test
	public void theListStaysWhereItIsScrolled() throws IOException {
		start();
		for (int i = 0; i < 90; ++i) {
			file("Long/s" + (100 + i) + ".frag", "", i + 1);
		}
		enter("Long");
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		list.scrollToPosition(80);
		work();
		LinearLayoutManager lines =
				(LinearLayoutManager) list.getLayoutManager();
		int first = lines.findFirstVisibleItemPosition();
		assertTrue("at " + first, first > 0);
		file("Long/s189.frag", "changed", 90);
		browser.folder().reread(browser.level());
		work();
		assertEquals(first, lines.findFirstVisibleItemPosition());
	}

	// 512 shaders in 37 folders and one file of 16 MiB. The list is whole
	// though 38 of the files cannot be opened, so it needs no opening; and
	// the main thread goes on while the folder waits to be read.
	@Test
	public void aLargeLibraryIsListedByItsNamesOffTheMainThread()
			throws IOException {
		start();
		for (int i = 0; i < 512; ++i) {
			file("Big/f" + i % 37 + "/s" + i + ".frag", "x", i % 100);
		}
		File large = new File(library, "Big/large.glsl");
		try (RandomAccessFile file = new RandomAccessFile(large, "rw")) {
			file.setLength(16 << 20);
		}
		List<File> closed = new ArrayList<>(List.of(large));
		for (int i = 0; i < 37; ++i) {
			closed.add(new File(library, "Big/f" + i + "/s" + i + ".frag"));
		}
		for (File file : closed) {
			assertTrue(file.setReadable(false));
			assertFalse(file.canRead());
		}
		CountDownLatch read = new CountDownLatch(1);
		ReflectionHelpers.<ExecutorService>getField(drawer, "listings")
				.execute(() -> {
					try {
						read.await();
					} catch (InterruptedException e) {
						throw new AssertionError(e);
					}
				});
		try {
			browser.go(Level.folder(new Projects(screen).libraryKey(),
					"Big"));
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			assertEquals(List.of(), names());
		} finally {
			read.countDown();
		}
		enter("Big");
		assertEquals("512 shaders", line());
		assertEquals(38, names().size());
		assertEquals("large.glsl", names().get(37));
		assertEquals("f0", names().get(0));
	}

	private int listTop() {
		return screen.findViewById(R.id.navigation_drawer)
				.findViewById(R.id.navigation_refresh).getTop();
	}

	// The line under the path is as high with the order as without.
	@Test
	public void theListStaysWhenTheOrderComesAndGoes() throws Exception {
		start();
		file("Two/a.frag", "", 1);
		file("Two/b.frag", "", 2);
		browser.folder().forget();
		work();
		CountDownLatch read = new CountDownLatch(1);
		ReflectionHelpers.<ExecutorService>getField(drawer, "listings")
				.execute(() -> {
					try {
						read.await();
					} catch (InterruptedException e) {
						throw new AssertionError(e);
					}
				});
		int before;
		try {
			browser.go(Level.folder(new Projects(screen).libraryKey(),
					"Two"));
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			assertEquals(View.GONE, order().getVisibility());
			before = listTop();
		} finally {
			read.countDown();
		}
		work();
		assertEquals(View.VISIBLE, order().getVisibility());
		assertEquals(before, listTop());
		assertTrue(new File(library, "Two/b.frag").delete());
		browser.folder().reread(browser.level());
		work();
		assertEquals(View.GONE, order().getVisibility());
		assertEquals(before, listTop());
	}

	// The text saves itself while the drawer is in view.
	@Test
	public void aSaveMovesNothingUntilTheFolderIsSeenAnew()
			throws IOException {
		start();
		water();
		enter("Water");
		DrawerLayout layout = ReflectionHelpers.getField(drawer,
				"drawerLayout");
		layout.openDrawer(screen.findViewById(R.id.navigation_drawer),
				false);
		work();
		List<String> stood = names();
		file("Water/Foam.frag", "changed", 0);
		String key = new Projects(screen).libraryKey();
		drawer.saved(key, ProjectPath.of("Water/Foam.frag"));
		work();
		assertEquals(stood, names());
		browser.go(browser.level().up());
		browser.go(Level.folder(key, "Water"));
		work();
		assertEquals("Foam.frag", names().get(0));
	}

	// The chooser lists by its own order, whichever the drawer has.
	@Test
	public void whereAFolderIsChosenFoldersAreFirst() throws IOException {
		start();
		water();
		enter("Water");
		FolderBrowser chooser = FolderChooserTest.open(screen).browser();
		chooser.go(browser.level());
		work();
		List<String> listed = new ArrayList<>();
		for (Row row : chooser.rows()) {
			listed.add(row.name());
		}
		assertEquals(List.of("Pond", "Studies", "textures", "Drizzle.frag",
				"Foam.frag", "notes.md"), listed);
	}
}
