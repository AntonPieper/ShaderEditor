package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.DialogInterface;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import org.junit.Before;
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
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// An action on several files reads the library again once it has ended,
// not after each file: in a large library those reads are slower than the
// files change, and piled up until the app ran out of memory.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h891dp-xhdpi")
public class SeveralFilesReadOnceTest extends DrawerOnScreen {
	private static final int FILES = 12;
	// The folders an action changed are read as it ends, at most two, and
	// what the last file told may arrive after that.
	private static final int MOST_WALKS = 4;

	private final List<ProjectPath> paths = new ArrayList<>();
	private OpenProject project;
	private String key;
	private int walked;

	@Before
	public void files() throws IOException {
		start();
		for (int i = 0; i < FILES; ++i) {
			file("Box/s" + i + ".frag", "void main() {}\n", 1);
			paths.add(ProjectPath.of("Box/s" + i + ".frag"));
		}
		file("Target/t.frag", "void main() {}\n", 1);
		openDrawer();
		enter("Box");
		key = new Projects(screen).libraryKey();
		ProjectHolds holds = ReflectionHelpers.getField(drawer, "holds");
		holds.look(key, opened -> project = opened.project());
		Screens.until("the project", () -> project != null);
		work();
		walked = walks();
	}

	// How many walks of the whole library were asked for.
	private int walks() {
		return ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(browser.folder(), "contents"), "asked");
	}

	private void readFewTimes() {
		work();
		int more = walks() - walked;
		assertTrue(more + " walks", more <= MOST_WALKS);
		walked += more;
	}

	private FolderActions actions() {
		return ReflectionHelpers.getField(drawer, "folderActions");
	}

	private void until(String what, BooleanSupplier done) {
		Screens.until(what, done);
		work();
	}

	// What was deleted is set aside under another ending until Undo is gone.
	private int in(String folder) {
		return new File(library, folder)
				.list((dir, name) -> name.endsWith(".frag")).length;
	}

	private View bar(int id) {
		return screen.getWindow().getDecorView().findViewById(id);
	}

	private void undo(String what, BooleanSupplier done) {
		until("Undo is offered", () -> bar(
				com.google.android.material.R.id.snackbar_action) != null);
		bar(com.google.android.material.R.id.snackbar_action).performClick();
		until(what, done);
	}

	@Test
	public void moveAndItsUndo() {
		actions().move(key, project, paths, Level.folder(key, "Box"));
		work();
		FolderChooser chooser = ReflectionHelpers.getField(drawer, "chooser");
		chooser.browser().go(Level.folder(key, "Target"));
		work();
		walked = walks();
		View use = ReflectionHelpers.getField(chooser, "use");
		Screens.until("Move here", use::isEnabled);
		use.performClick();
		until("all moved", () -> in("Target") == FILES + 1 && said() != null);
		readFewTimes();
		assertEquals(List.of(), names());
		undo("all back", () -> in("Box") == FILES && in("Target") == 1);
		readFewTimes();
		assertEquals(FILES, names().size());
	}

	@Test
	public void deleteAndItsUndo() {
		actions().delete(key, project, paths, "them", false);
		until("all deleted", () -> {
			if (ShadowDialog.getLatestDialog() instanceof AlertDialog asks &&
					asks.isShowing()) {
				View yes = asks.getButton(DialogInterface.BUTTON_POSITIVE);
				if (yes.isEnabled()) {
					yes.performClick();
				}
			}
			return in("Box") == 0 && said() != null;
		});
		readFewTimes();
		assertEquals(List.of(), names());
		undo("all back", () -> in("Box") == FILES);
		readFewTimes();
		assertEquals(FILES, names().size());
	}

	@Test
	public void duplicate() {
		actions().saveCopies(key, project, paths);
		until("all copied", () -> in("Box") == 2 * FILES && said() != null);
		readFewTimes();
		assertEquals(2 * FILES, names().size());
	}

	private String said() {
		TextView text = (TextView) bar(
				com.google.android.material.R.id.snackbar_text);
		return text != null ? text.getText().toString() : null;
	}
}
