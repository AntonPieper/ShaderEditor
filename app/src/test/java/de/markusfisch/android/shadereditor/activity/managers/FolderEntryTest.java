package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Chosen;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Shot;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// A folder whose manifest names its main shader is what its twin with a
// main.frag is, on the real screen.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h640dp")
public class FolderEntryTest extends DrawerOnScreen {
	private static final String TEXT = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	private void folder(String name, String entry, String manifest)
			throws IOException {
		file("Water/" + name + "/" + entry, TEXT, 3);
		file("Water/" + name + "/other.frag", TEXT, 2);
		file("Water/" + name + "/README.md", "# It\n\nWhat it is.\n", 3);
		file("Water/" + name + "/shader-project.json", manifest, 3);
	}

	private Object library() {
		return ReflectionHelpers.getField(screen, "screen");
	}

	private String text(int id) {
		TextView view = screen.findViewById(id);
		return view != null ? view.getText().toString() : null;
	}

	// All that is said of the folder, with its own names taken out.
	private Map<String, String> said(String name, String entry)
			throws IOException {
		Map<String, String> said = new TreeMap<>();
		String path = "Water/" + name + "/" + entry;
		enter("Water");
		Row row = rows().get(names().indexOf(name));
		said.put("row", row.name() + " | " + row.main() + " | " +
				row.detail() + " | " + row.picture().under() + " | " +
				row.actions() + " | " + row.file());
		shown(name).performClick();
		work();
		ProjectFile file = ReflectionHelpers.getField(library(), "open");
		String key = file.getProject().id();
		said.put("opened", file.getPath().toString());
		said.put("called", file.called(file.getPath()));
		said.put("bar", text(R.id.bar_name));
		Describing describing = ReflectionHelpers.getField(library(),
				"describing");
		describing.read(() -> {
		});
		Screens.until("the description", () -> {
			work();
			return ReflectionHelpers.getField(describing, "read") != null;
		});
		said.put("description", String.valueOf(ReflectionHelpers
				.<Object>getField(ReflectionHelpers.getField(describing,
						"read"), "description")));
		said.put("share", LibraryShare.name(key, file.getPath(),
				null));
		said.put("states", ReflectionHelpers.callStaticMethod(
				ShaderStates.class, "stem", ClassParameter.from(
						OpenProject.class, file.getProject()),
				ClassParameter.from(ProjectPath.class, file.getPath())));
		Chosen.Entry chosen = Chosen.seen(key, path, name, null, false);
		said.put("chosen", chosen.path() + " " + chosen.folder());
		List<String> seen = new ArrayList<>();
		CountDownLatch read = new CountDownLatch(1);
		new Projects(screen).lastOpened(all -> {
			for (Projects.Seen one : all) {
				if (one.path().toString().equals(path)) {
					seen.add(SheetContent.nameOf(one));
				}
			}
			read.countDown();
		});
		Screens.until("the last opened", read);
		said.put("seen", seen.toString());
		enter("Water");
		OpenedFrom from = OpenedFrom.of(OpenedFrom.Kind.FOLDER, "Water",
				rows(), browser.level(), List.of(),
				Item.Place.file(key, path));
		said.put("list after a rename", String.valueOf(from.at(
				browser.level()).renamed(key, "Water/x.frag", "Water/y.frag")
				.entries().contains(new OpenedFrom.Entry(key, path))));
		browser.go(browser.level().enter(name));
		work();
		for (Row one : rows()) {
			if (one.key().equals(path)) {
				said.put("inside", rows().indexOf(one) + " " + one.name() +
						" " + one.detail() + " " + one.picture().under());
			}
		}
		for (Map.Entry<String, String> one : said.entrySet()) {
			one.setValue(String.valueOf(one.getValue()).replace(entry, "<entry>")
					.replace(name, "<name>").replaceAll("file\\$\\S+|@\\w+", ""));
		}
		return said;
	}

	@Test
	public void itsTwinSaysTheSame() throws IOException {
		start();
		folder("Glow", "main.frag", "{}");
		folder("Pond", "wide.frag", "{\"entry\": \"wide.frag\"}");
		Map<String, String> glow = said("Glow", "main.frag");
		Map<String, String> pond = said("Pond", "wide.frag");
		assertEquals(glow, pond);
	}

	private String called(String path) {
		return Kept.of(browser.folder().key()).called(path, null);
	}

	// A missing entry and a manifest that is not valid leave main.frag, and
	// the manifest's row says why.
	@Test
	public void whatNamesNoFileLeavesMainFrag() throws IOException {
		start();
		folder("Gone", "main.frag", "{\"entry\": \"gone.frag\"}");
		folder("Torn", "main.frag", "{\"entry\": ");
		folder("Both", "main.frag", "{\"entry\": \"other.frag\"}");
		enter("Water");
		assertEquals("Water/Gone/main.frag", main("Gone"));
		assertEquals("Water/Torn/main.frag", main("Torn"));
		assertEquals("Water/Both/other.frag", main("Both"));
		assertEquals("main.frag", called("Water/Both/main.frag"));
		assertEquals("Both", called("Water/Both/other.frag"));
		assertEquals("Not valid: Entry gone.frag in shader-project.json " +
				"does not exist", manifest("Gone"));
		assertTrue(manifest("Torn").startsWith("Not valid: "));
		assertEquals("Runs other.frag", manifest("Both"));
	}

	private String main(String name) {
		return rows().get(names().indexOf(name)).main();
	}

	private String manifest(String name) {
		enter("Water");
		browser.go(browser.level().enter(name));
		work();
		return rows().get(names().indexOf("shader-project.json")).detail();
	}

	// A library's manifest names no entry; one may lie deeper, never above.
	@Test
	public void whichFoldersAreShaders() throws IOException {
		start();
		file("Water/glow/glow.glsl", "", 1);
		file("Water/glow/shader-project.json",
				"{\"libraries\": {}}", 1);
		file("Water/Deep/src/wide.frag", TEXT, 1);
		file("Water/Deep/shader-project.json",
				"{\"entry\": \"src/wide.frag\"}", 1);
		file("Water/Up/shader-project.json",
				"{\"entry\": \"../Deep/src/wide.frag\"}", 1);
		enter("Water");
		assertNull(main("glow"));
		assertEquals("Water/Deep/src/wide.frag", main("Deep"));
		assertEquals("Deep", called("Water/Deep/src/wide.frag"));
		assertNull(main("Up"));
		assertFalse(manifest("glow").contains("main.frag"));
		assertTrue(manifest("Up").startsWith("Not valid: "));
	}

	// Another app edits, renames and deletes the manifest under the list.
	@Test
	public void theNameFollowsTheManifest() throws IOException {
		start();
		folder("Pond", "wide.frag", "{\"entry\": \"wide.frag\"}");
		enter("Water");
		shown("Pond").performClick();
		work();
		assertEquals("Pond", text(R.id.bar_name));
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"other.frag\"}", 1);
		enter("Water");
		assertEquals("Water/Pond/other.frag", main("Pond"));
		assertEquals("wide.frag", text(R.id.bar_name));
		File manifest = new File(library, "Water/Pond/shader-project.json");
		assertTrue(manifest.renameTo(new File(library, "Water/Pond/old.json")));
		enter("Water");
		assertNull(main("Pond"));
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"wide.frag\"}", 0);
		enter("Water");
		assertEquals("Pond", text(R.id.bar_name));
		assertTrue(manifest.delete());
		enter("Water");
		assertEquals("wide.frag", text(R.id.bar_name));
	}

	private OpenProject project() {
		return browser.folder().project();
	}

	// The search knows what the list does.
	@Test
	public void theSearchFindsWhatTheListShows() throws IOException {
		start();
		folder("Gone", "main.frag", "{\"entry\": \"gone.frag\"}");
		folder("Dir", "main.frag", "{\"entry\": \"src\"}");
		file("Water/Dir/src/a.frag", TEXT, 1);
		folder("Pond", "wide.frag", "{\"entry\": \"wide.frag\"}");
		file("Water/Deep/src/wide.frag", TEXT, 1);
		file("Water/Deep/shader-project.json",
				"{\"entry\": \"src/wide.frag\"}", 1);
		enter("Water");
		List<OpenProject.Item> items = new ArrayList<>();
		project().walk(null, folder -> {
			items.addAll(folder.items());
			return true;
		});
		assertEquals(Map.of("Water/Pond", ProjectPath.of(
				"Water/Pond/wide.frag"), "Water/Deep", ProjectPath.of(
				"Water/Deep/src/wide.frag")), new TreeMap<>(
				ContentsReader.named(project(), items, new TreeMap<>())));
		assertEquals("Water/Dir/main.frag", main("Dir"));
		assertEquals("Water/Dir/main.frag",
				project().mainShader("Water/Dir").toString());
	}

	// Where only the folder was entered, as in one Android gave access to:
	// what is marked is the folder, and its picture is its entry's.
	@Test
	public void aFolderThatWasEnteredIsKnown() {
		String key = "a place not walked";
		Kept.of(key).holdings.putMain("Pond", "Pond/wide.frag");
		Chosen.Entry chosen = Chosen.seen(key, "Pond/wide.frag", "Pond",
				null, false);
		assertEquals("Pond", chosen.path());
		assertTrue(chosen.folder());
		Shot wide = Shot.of(new byte[]{1});
		Shot main = Shot.of(new byte[]{2});
		FolderSource.Looks looks = new FolderSource.Looks() {
			@Override
			public Shot picture(ProjectPath path) {
				return path.getFileName().equals("wide.frag") ? wide : main;
			}

			@Override
			public de.markusfisch.android.shadereditor.navigation.Shown wallpaper() {
				return null;
			}
		};
		assertEquals(wide, FolderSource.pictures(looks, List.of(
				new OpenProject.Item(ProjectPath.of("Pond"), true, 0, 0)),
				null, Map.of("Pond", "Pond/wide.frag")).get("Pond"));
	}

	// The folder, entered, has its entry's picture from then on.
	@Test
	public void aFolderEnteredTakesThePictureOfItsEntry() throws IOException {
		start();
		folder("Both", "main.frag", "{\"entry\": \"other.frag\"}");
		enter("Water");
		Shot other = Shot.of(new byte[]{1});
		Shot main = Shot.of(new byte[]{2});
		browser.folder().setLooks(new FolderSource.Looks() {
			@Override
			public Shot picture(ProjectPath path) {
				return path.getFileName().equals("other.frag") ? other : main;
			}

			@Override
			public de.markusfisch.android.shadereditor.navigation.Shown wallpaper() {
				return null;
			}
		}, browser.level());
		work();
		Map<String, Shot> pictures = ReflectionHelpers.getField(
				browser.folder(), "pictures");
		assertEquals(main, pictures.get("Water/Both"));
		browser.go(browser.level().enter("Both"));
		work();
		assertEquals(other, pictures.get("Water/Both"));
	}

	// The tiles of Last opened are there before the folders are read, and
	// their names follow.
	@Test
	public void theTilesAreCalledAnewOnceTheFoldersAreRead()
			throws IOException {
		start();
		folder("Pond", "wide.frag", "{\"entry\": \"wide.frag\"}");
		enter("Water");
		shown("Pond").performClick();
		work();
		enter("Water");
		shown("Pond").performClick();
		work();
		file("Water/z.frag", TEXT, 1);
		enter("Water");
		shown("z.frag").performClick();
		work();
		openDrawer();
		assertTrue(tiles().toString(), tiles().contains("Pond"));
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"other.frag\"}", 1);
		enter("Water");
		assertTrue(tiles().toString(), tiles().contains("wide.frag"));
	}

	private List<String> tiles() {
		// The page may have scrolled it away.
		SheetPage sheet = screen.findViewById(R.id.shader_sheet);
		ViewGroup row = sheet.find(R.id.sheet_seen);
		List<String> tiles = new ArrayList<>();
		for (int i = 0; i < row.getChildCount(); ++i) {
			tiles.add(String.valueOf(row.getChildAt(i)
					.getContentDescription()));
		}
		return tiles;
	}
}
