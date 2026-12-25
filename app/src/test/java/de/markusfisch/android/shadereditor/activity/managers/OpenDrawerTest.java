package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.net.Uri;

import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.fragment.LibraryBackup;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.Projects;

// What comes into the library while the drawer is shown stands in it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w640dp-h360dp-land")
public class OpenDrawerTest extends DrawerOnScreen {
	private static final String TEXT = "void main() {}\n";

	private int before;

	// Those of the test before, whose library is gone.
	@Before
	public void forget() {
		ReflectionHelpers.setStaticField(LibraryBackup.class, "projects",
				null);
	}

	// An import's result not answered is the process's: the next screen
	// would be told it.
	@After
	public void answered() {
		ReflectionHelpers.setStaticField(LibraryBackup.class, "untold", null);
	}

	// The drawer open at the first level, with a shader in a folder.
	private void opened() throws IOException {
		start();
		file("Water/Pond.frag", TEXT, 3);
		browser.go(Level.root(new Projects(screen).libraryKey()));
		reopen();
		// What stood there before the file came is seen once more.
		reopen();
		before = said();
		assertEquals("All " + before, all());
	}

	private void reopen() {
		DrawerLayout layout = screen.findViewById(R.id.drawer_layout);
		layout.closeDrawer(GravityCompat.START, false);
		work();
		// Opened without its way, it does not say that it begins to.
		ReflectionHelpers.<List<DrawerLayout.DrawerListener>>getField(layout,
				"mListeners").forEach(told -> told.onDrawerStateChanged(
				DrawerLayout.STATE_SETTLING));
		layout.openDrawer(GravityCompat.START, false);
		work();
	}

	private Listing.Section section(String heading) {
		for (Listing.Section one : browser.listing().sections()) {
			if (heading.equals(one.heading())) {
				return one;
			}
		}
		throw new AssertionError(heading + " is not there");
	}

	private int said() {
		return section("My shaders").count();
	}

	private String all() {
		return section("Last opened").link();
	}

	private void importZip() throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (String name : List.of("Reef.frag", "Tide.frag")) {
				zip.putNextEntry(new ZipEntry(name));
				zip.write(TEXT.getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
			}
		}
		Uri uri = Uri.parse("content://elsewhere/library.zip");
		Shadows.shadowOf(screen.getContentResolver())
				.registerInputStreamSupplier(uri, () ->
						new ByteArrayInputStream(bytes.toByteArray()));
		LibraryBackup.importFile(screen, uri);
		Screens.until("the import ended", () -> new File(library,
				"Tide.frag").exists() && !ReflectionHelpers
				.<Boolean>getStaticField(LibraryBackup.class, "running"));
		work();
	}

	private void assertThere(String... names) {
		List<String> there = names();
		assertTrue(there.toString(), there.containsAll(List.of(names)));
	}

	@Test
	public void anImportIsListedAtOnce() throws IOException {
		opened();
		importZip();
		assertThere("Reef.frag", "Tide.frag");
		assertEquals(before + 2, said());
		assertEquals("All " + (before + 2), all());
	}

	@Test
	public void anImportIsThereAfterExamplesWereShown() throws IOException {
		opened();
		Level mine = browser.level();
		browser.go(Level.root(ReflectionHelpers.getField(drawer,
				"examplesKey")));
		work();
		importZip();
		browser.go(mine);
		work();
		assertThere("Reef.frag", "Tide.frag");
		assertEquals(before + 2, said());
	}

	// The screen turned while it ran.
	@Test
	public void anImportIsListedOnTheScreenThereIs() throws IOException {
		opened();
		NavigationDrawer gone = drawer;
		start();
		reopen();
		gone.destroy();
		importZip();
		assertThere("Reef.frag", "Tide.frag");
	}

	// Another app put them there: the list has them when the drawer opens
	// again, and its number is the list's.
	@Test
	public void theNumberIsThatOfTheList() throws IOException {
		opened();
		file("Reef.frag", TEXT, 1);
		file("Tide.frag", TEXT, 1);
		reopen();
		assertThere("Reef.frag", "Tide.frag");
		assertEquals(before + 2, said());
		assertEquals("All " + (before + 2), all());
	}

	// A text another app shares, or a copy of somebody else's shader.
	@Test
	public void aSharedShaderIsCounted() throws IOException {
		opened();
		LibraryAdd add = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "libraryAdd");
		add.addShared("Reef", "#pragma se fps 30\n" + TEXT);
		work();
		assertThere("Reef.frag");
		assertEquals(before + 1, said());
		assertEquals("All " + (before + 1), all());
	}
}
