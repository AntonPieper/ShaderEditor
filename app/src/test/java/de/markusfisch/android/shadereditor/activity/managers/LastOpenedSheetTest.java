package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.DialogInterface;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Shot;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// The tiles of Last opened in the sheet follow what happens to their files.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h891dp-xhdpi")
public class LastOpenedSheetTest extends DrawerOnScreen {
	private static final String CODE = "void main() {}\n";

	@Test
	public void aDeletedShaderGoesAndUndoBringsItBackToItsPlace()
			throws IOException {
		threeOpened();
		delete("Box/b.frag", false, () -> {
			assertTiles("c.frag", "a.frag");
			undo();
		});
		assertTiles("c.frag", "b.frag", "a.frag");
	}

	@Test
	public void whatADeletedFolderHeldGoesUntilUndo() throws IOException {
		threeOpened();
		delete("Box", true, () -> {
			assertTiles();
			undo();
		});
		assertTiles("c.frag", "b.frag", "a.frag");
	}

	@Test
	public void aRenamedOrMovedShaderKeepsItsTile() throws IOException {
		threeOpened();
		rename("Box/b.frag", "Box/new.frag");
		assertTiles("c.frag", "new.frag", "a.frag");
		rename("Box/new.frag", "new.frag");
		assertTiles("c.frag", "new.frag", "a.frag");
		assertTrue(new File(library, "new.frag").exists());
	}

	@Test
	public void aShaderThatVanishedOutsideTheAppHasNoTile()
			throws IOException {
		threeOpened();
		assertTrue(new File(library, "Box/b.frag").delete());
		controller.pause().stop().start().resume();
		assertTiles("c.frag", "a.frag");
	}

	@Test
	public void aDeletedShaderHasNoTileAfterTheAppWasKilled()
			throws IOException {
		threeOpened();
		delete("Box/b.frag", false, () -> {
		});
		controller.pause().stop().destroy();
		on(screens.build(MainActivity.class).setup());
		openDrawer();
		assertTiles("c.frag", "a.frag");
	}

	// A picture that is read while a finger is on the row changes its tile,
	// which stays: a new one would not get the tap.
	@Test
	public void aTapHoldsWhileThePictureOfATileArrives() throws IOException {
		threeOpened();
		SheetPage sheet = screen.findViewById(R.id.shader_sheet);
		ViewGroup seen = sheet.find(R.id.sheet_seen);
		View tile = seen.getChildAt(1);
		float x = tile.getLeft() + tile.getWidth() / 2f;
		float y = tile.getTop() + tile.getHeight() / 2f;
		touch(seen, MotionEvent.ACTION_DOWN, x, y);
		newPicture(1);
		touch(seen, MotionEvent.ACTION_UP, x, y);
		Screens.until("b.frag opened", () -> {
			settle();
			return opened().get(0).equals(ProjectPath.of("Box/b.frag"));
		});
	}

	// Two folders called alike in one list: each tile is told with where it
	// lies, and Delete's question begins with it under its short title.
	@Test
	public void twoCalledAlikeSayWhereTheyLie() throws IOException {
		assertAskedWhere();
	}

	@Test
	@Config(qualifiers = "zh-w411dp-h891dp-xhdpi")
	public void twoCalledAlikeSayWhereTheyLieInChinese() throws IOException {
		assertAskedWhere();
	}

	private void assertAskedWhere() throws IOException {
		start();
		file("Pond/main.frag", CODE, 1);
		file("Box/Pond/main.frag", CODE, 1);
		file("Box/Pond/other.frag", "#include \"main.frag\"\n", 1);
		file("Box/last.frag", CODE, 1);
		openDrawer();
		String key = browser.folder().key();
		for (String name : new String[]{"Pond/main.frag",
				"Box/Pond/main.frag", "Box/last.frag"}) {
			ProjectPath path = ProjectPath.of(name);
			drawer.openFile(key, path, null);
			Screens.until(name + " noted", () -> {
				settle();
				return opened().contains(path);
			});
		}
		openDrawer();
		ViewGroup seen = screen.<SheetPage>findViewById(R.id.shader_sheet)
				.find(R.id.sheet_seen);
		untilByFrames("two tiles", () -> seen.getChildCount() == 2);
		assertEquals("Pond, " + in("Box"), String.valueOf(
				seen.getChildAt(0).getContentDescription()));
		assertEquals("Pond, " + in("ShaderEditor"), String.valueOf(
				seen.getChildAt(1).getContentDescription()));
		assertAsked("Box/Pond", "Pond", true, in("Box"));
		// The sheet of the open one asks about the file it runs.
		assertAsked("Box/Pond/main.frag", "main.frag", false,
				in("Box/Pond"));
	}

	private String in(String place) {
		return screen.getString(R.string.nav_in_folder, place);
	}

	private void assertAsked(String path, String name, boolean folder,
			String where) {
		ShadowDialog.reset();
		ReflectionHelpers.<FolderActions>getField(drawer, "folderActions")
				.delete(browser.folder().key(), browser.folder().project(),
						List.of(ProjectPath.of(path)), name, folder);
		untilByFrames("a question", () -> ShadowDialog
				.getLatestDialog() != null);
		AlertDialog asked = (AlertDialog) ShadowDialog.getLatestDialog();
		assertEquals(screen.getString(R.string.delete_shader_title, name),
				String.valueOf(((TextView) asked.findViewById(
						androidx.appcompat.R.id.alertTitle)).getText()));
		String message = String.valueOf(((TextView) asked.findViewById(
				android.R.id.message)).getText());
		assertTrue(message, message.startsWith(where + "\n\n"));
		asked.dismiss();
	}

	// A single document has no place, and a folder from elsewhere called as
	// what it holds says where it is.
	@Test
	public void whatWasOpenedFromElsewhereSaysWhatTells() throws IOException {
		start();
		openDrawer();
		String key = browser.folder().key();
		ReflectionHelpers.<StorageRoot>getField(drawer, "storageRoot")
				.setPlaces(List.of(
						place("tree", ProjectSessions.Kind.TREE, "Pond"),
						place("one", ProjectSessions.Kind.DOCUMENT,
								"Lake.frag")));
		assertTilesSay(List.of(
						seen(key, "Pond/main.frag", null, null),
						seen("tree", "main.frag", ProjectSessions.Kind.TREE,
								"Pond")),
				"Pond, in ShaderEditor", "Pond, in Downloads");
		assertTilesSay(List.of(
						seen(key, "Lake.frag", null, null),
						seen("one", "Lake.frag",
								ProjectSessions.Kind.DOCUMENT, "Lake.frag")),
				"Lake.frag, in ShaderEditor", "Lake.frag");
	}

	private static ProjectSessions.Recent place(String id,
			ProjectSessions.Kind kind, String name) {
		return new ProjectSessions.Recent(id,
				new ProjectSessions.Locator(kind, id), name, "Downloads", 1,
				false);
	}

	private static Projects.Seen seen(String id, String path,
			ProjectSessions.Kind kind, String name) {
		return new Projects.Seen(id, ProjectPath.of(path), 1, 1, kind, name,
				null, null);
	}

	private void assertTilesSay(List<Projects.Seen> read, String... said) {
		Object content = ReflectionHelpers.<ShaderSheet>getField(
				ReflectionHelpers.getField(screen, "frame"), "sheet")
				.content();
		ReflectionHelpers.callInstanceMethod(content, "setSeen",
				ReflectionHelpers.ClassParameter.from(List.class, read));
		ViewGroup seen = screen.<SheetPage>findViewById(R.id.shader_sheet)
				.find(R.id.sheet_seen);
		for (int i = 0; i < said.length; ++i) {
			assertEquals(said[i], String.valueOf(
					seen.getChildAt(i).getContentDescription()));
		}
	}

	private static void touch(View view, int action, float x, float y) {
		MotionEvent event = MotionEvent.obtain(0, 0, action, x, y, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	// As a read of the row that found another picture for one tile.
	private void newPicture(int index) {
		Object content = ReflectionHelpers.<ShaderSheet>getField(
				ReflectionHelpers.getField(screen, "frame"), "sheet")
				.content();
		List<Projects.Seen> read = new ArrayList<>(
				ReflectionHelpers.<List<Projects.Seen>>getField(content,
						"shown"));
		Projects.Seen one = read.get(index);
		read.set(index, new Projects.Seen(one.id(), one.path(), one.opened(),
				one.order(), one.kind(), one.name(), one.site(),
				Shot.of(new byte[]{1})));
		ReflectionHelpers.callInstanceMethod(content, "setSeen",
				ReflectionHelpers.ClassParameter.from(List.class, read));
	}

	// d.frag is open, so c, b and a are the tiles, and the list is shown.
	private void threeOpened() throws IOException {
		start();
		for (String name : new String[]{"a", "b", "c", "d"}) {
			file("Box/" + name + ".frag", CODE, 1);
		}
		enter("Box");
		String key = browser.folder().key();
		for (String name : new String[]{"a", "b", "c", "d"}) {
			ProjectPath path = ProjectPath.of("Box/" + name + ".frag");
			drawer.openFile(key, path, null);
			Screens.until(name + " noted", () -> {
				settle();
				return opened().contains(path);
			});
		}
		openDrawer();
		enter("Box");
		assertTiles("c.frag", "b.frag", "a.frag");
	}

	private List<ProjectPath> opened() {
		List<Projects.Seen> got = new ArrayList<>();
		boolean[] done = {false};
		new Projects(screen).lastOpened(read -> {
			got.addAll(read);
			done[0] = true;
		});
		Screens.until("last opened read", () -> done[0]);
		List<ProjectPath> paths = new ArrayList<>();
		for (Projects.Seen one : got) {
			paths.add(one.path());
		}
		return paths;
	}

	// then runs with the clock held, so that the message with Undo still
	// stands where then taps it.
	private void delete(String path, boolean folder, Runnable then) {
		ReflectionHelpers.<FolderActions>getField(drawer, "folderActions")
				.delete(browser.folder().key(), browser.folder().project(),
						List.of(ProjectPath.of(path)), path, folder);
		// A folder is asked about; a file that nothing reads just goes.
		if (folder) {
			untilByFrames("a question", () -> ShadowDialog
					.getLatestDialog() != null);
			android.widget.Button ok = ((AlertDialog) ShadowDialog
					.getLatestDialog()).getButton(
							DialogInterface.BUTTON_POSITIVE);
			untilByFrames("the question", ok::isEnabled);
			ok.performClick();
		}
		untilByFrames(path + " gone", () -> !new File(library, path).exists()
				&& undoButton() != null, () -> {
			settle();
			then.run();
		});
	}

	private void undo() {
		undoButton().performClick();
		untilByFrames("all back", () -> new File(library, "Box/b.frag")
				.exists());
		settle();
	}

	private View undoButton() {
		View action = screen.getWindow().getDecorView().findViewById(
				com.google.android.material.R.id.snackbar_action);
		return action != null && action.getVisibility() == View.VISIBLE
				? action : null;
	}

	private void rename(String from, String to) {
		boolean[] done = {false};
		browser.folder().project().rename(ProjectPath.of(from),
				ProjectPath.of(to), moved -> done[0] = true);
		Screens.until("the rename", () -> done[0]);
		drawer.reread(browser.folder().key());
		settle();
	}

	// Last opened is read behind the storage thread.
	private void settle() {
		for (int i = 0; i < 3; ++i) {
			work();
			Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
					Projects.class, "READER"));
		}
		work();
	}

	private void assertTiles(String... names) {
		settle();
		// The page may have scrolled it away.
		SheetPage sheet = screen.findViewById(R.id.shader_sheet);
		ViewGroup seen = sheet.find(R.id.sheet_seen);
		List<String> tiles = new ArrayList<>();
		for (int i = 0; i < seen.getChildCount(); ++i) {
			tiles.add(String.valueOf(seen.getChildAt(i)
					.getContentDescription()));
		}
		// Nothing opened: the block is not shown.
		assertEquals(names.length > 0, sheet.<View>find(
				R.id.sheet_seen_scroll).getVisibility() == View.VISIBLE);
		assertEquals(List.of(names), tiles);
	}
}
