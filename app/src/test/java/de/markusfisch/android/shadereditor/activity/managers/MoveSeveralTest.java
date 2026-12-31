package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.view.View;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// Several files move as one: what is told of it, and that its Undo brings
// back all or nothing, whatever happened to the files since.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h891dp-xhdpi")
public class MoveSeveralTest extends DrawerOnScreen {
	private OpenProject project;
	private String key;

	private void files(String... files) throws IOException {
		start();
		for (String file : files) {
			file(file, "void main() {}\n", 1);
		}
		openDrawer();
		enter("Box");
		key = new Projects(screen).libraryKey();
		ProjectHolds holds = ReflectionHelpers.getField(drawer, "holds");
		holds.look(key, opened -> project = opened.project());
		Screens.until("the project", () -> project != null);
		work();
	}

	private FolderChooser choose(String... names) {
		List<ProjectPath> paths = new ArrayList<>();
		for (String name : names) {
			paths.add(ProjectPath.of(name));
		}
		ReflectionHelpers.<FolderActions>getField(drawer, "folderActions")
				.move(key, project, paths, Level.folder(key, "Box"));
		work();
		FolderChooser chooser = ReflectionHelpers.getField(drawer, "chooser");
		chooser.browser().go(Level.folder(key, "Target"));
		work();
		return chooser;
	}

	private static View use(FolderChooser chooser) {
		return ReflectionHelpers.getField(chooser, "use");
	}

	private void press(FolderChooser chooser) {
		Screens.until("Move here", use(chooser)::isEnabled);
		use(chooser).performClick();
		told();
	}

	// Looked for after each thing the main thread does: while something on
	// the screen moves, the clock goes on with each frame, and a message
	// comes and goes before there is nothing left to do.
	private void told() {
		Screens.untilJust("it is told", () -> said() != null);
	}

	private View bar(int id) {
		return screen.getWindow().getDecorView().findViewById(id);
	}

	private String said() {
		TextView text = (TextView) bar(
				com.google.android.material.R.id.snackbar_text);
		return text != null ? text.getText().toString() : null;
	}

	// What it says, looked at while it stands there.
	private String undo() {
		String before = said();
		bar(com.google.android.material.R.id.snackbar_action).performClick();
		Screens.untilJust("something else than " + before, () -> {
			String now = said();
			return now != null && !now.equals(before);
		});
		return said();
	}

	private Set<String> on(String folder) {
		return new TreeSet<>(List.of(new File(library, folder).list()));
	}

	@Test
	public void undoWhereOneWentSinceDoesNothing() throws IOException {
		files("Box/a.frag", "Box/b.frag", "Box/c.frag", "Target/t.frag");
		press(choose("Box/a.frag", "Box/b.frag", "Box/c.frag"));
		assertTrue(new File(library, "Target/b.frag").delete());
		assertEquals(screen.getString(R.string.nav_moves_gone,
				"Target/b.frag"), undo());
		assertEquals(Set.of("a.frag", "c.frag", "t.frag"), on("Target"));
		assertEquals(Set.of(), on("Box"));
	}

	@Test
	public void undoWhereANameIsTakenDoesNothing() throws IOException {
		files("Box/a.frag", "Box/b.frag", "Target/t.frag");
		press(choose("Box/a.frag", "Box/b.frag"));
		file("Box/a.frag", "// new\n", 1);
		assertEquals(screen.getString(R.string.nav_moves_taken,
				"Box/a.frag"), undo());
		assertEquals(Set.of("a.frag", "b.frag", "t.frag"), on("Target"));
		assertEquals(Set.of("a.frag"), on("Box"));
	}

	// The vertex shader came along with its pass, unasked.
	@Test
	public void undoWhereThePartnersNameIsTakenDoesNothing()
			throws IOException {
		files("Box/x.frag", "Box/x.vert", "Box/z.frag", "Target/t.frag");
		press(choose("Box/x.frag", "Box/z.frag"));
		file("Box/x.vert", "// new\n", 1);
		assertEquals(screen.getString(R.string.nav_moves_taken,
				"Box/x.vert"), undo());
		assertEquals(Set.of("t.frag", "x.frag", "x.vert", "z.frag"),
				on("Target"));
		assertEquals(Set.of("x.vert"), on("Box"));
	}

	@Test
	public void undoWhereThePartnerWentDoesNothing() throws IOException {
		files("Box/x.frag", "Box/x.vert", "Box/z.frag", "Target/t.frag");
		press(choose("Box/x.frag", "Box/z.frag"));
		assertTrue(new File(library, "Target/x.vert").delete());
		assertEquals(screen.getString(R.string.nav_moves_gone,
				"Target/x.vert"), undo());
		assertEquals(Set.of("t.frag", "x.frag", "z.frag"), on("Target"));
		assertEquals(Set.of(), on("Box"));
	}

	private void counts(int count, String said) {
		assertEquals(screen.getString(R.string.nav_moved,
				screen.getResources().getQuantityString(R.plurals.nav_items,
						count, count), "Target"), said);
	}

	@Test
	public void whatWentBeforeIsNotCounted() throws IOException {
		files("Box/a.frag", "Box/b.frag", "Box/c.frag", "Target/t.frag");
		FolderChooser chooser = choose("Box/a.frag", "Box/b.frag",
				"Box/c.frag");
		assertTrue(new File(library, "Box/b.frag").delete());
		press(chooser);
		counts(2, said());
	}

	@Test
	public void theOnlyOneThatMovesIsNamed() throws IOException {
		files("Box/a.frag", "Target/t.frag");
		press(choose("Box/a.frag", "Target/t.frag"));
		assertEquals(screen.getString(R.string.nav_moved, "a.frag",
				"Target"), said());
	}

	// As Rename says it of the same: the pass there is made an error by it.
	@Test
	public void aVertexShaderMovedBesideAnOlderPassSaysWhatThatNeeds()
			throws IOException {
		files("Box/x.vert", "Target/x.frag");
		press(choose("Box/x.vert"));
		assertEquals(screen.getString(R.string.nav_moved, "x.vert", "Target") +
				". " + screen.getString(R.string.nav_new_vertex_needs,
				"x.frag"), said());
		assertEquals(Set.of("x.frag", "x.vert"), on("Target"));
	}

	// One rename moves both.
	@Test
	public void aPairChosenIsTwoThereAndBack() throws IOException {
		files("Box/x.frag", "Box/x.vert", "Target/t.frag");
		press(choose("Box/x.frag", "Box/x.vert"));
		counts(2, said());
		assertEquals(screen.getString(R.string.nav_moved_back,
				screen.getResources().getQuantityString(R.plurals.nav_items,
						2, 2)), undo());
		assertEquals(Set.of("x.frag", "x.vert"), on("Box"));
	}

	@Test
	public void noOtherFolderIsTakenWhileTheyMove() throws IOException {
		String[] names = new String[13];
		for (int i = 0; i < 12; ++i) {
			names[i] = "Box/s" + i + ".frag";
		}
		names[12] = "Target/t.frag";
		files(names);
		file("Other/o.frag", "void main() {}\n", 1);
		FolderChooser chooser = choose(names);
		Screens.until("Move here", use(chooser)::isEnabled);
		use(chooser).performClick();
		Screens.untilJust("the first moved", () -> on("Target").size() > 2);
		chooser.browser().go(Level.folder(key, "Other"));
		TextView says = ReflectionHelpers.getField(chooser, "refused");
		boolean[] second = {false};
		Screens.untilJust("all moved", () -> {
			second[0] |= use(chooser).isEnabled();
			if (on("Target").size() < 13) {
				assertEquals(View.VISIBLE, says.getVisibility());
				assertEquals(screen.getString(R.string.nav_moving),
						says.getText().toString());
			}
			return said() != null;
		});
		assertFalse(second[0]);
		assertEquals(Set.of("o.frag"), on("Other"));
	}

	// As another app or a card may make it. The one that went back is not
	// asked for again.
	@Test
	public void aSecondUndoTakesWhatStorageRefused() throws IOException {
		files("Box/a.frag", "Side/z.frag", "Target/t.frag");
		press(choose("Box/a.frag", "Side/z.frag"));
		File box = new File(library, "Box");
		assertTrue(box.setWritable(false));
		try {
			assumeTrue(!box.canWrite());
			String said = undo();
			assertTrue(said, said.contains("a.frag"));
			assertEquals(Set.of("a.frag", "t.frag"), on("Target"));
			assertEquals(Set.of("z.frag"), on("Side"));
		} finally {
			assertTrue(box.setWritable(true));
		}
		assertEquals(screen.getString(R.string.nav_moved_back,
				screen.getResources().getQuantityString(R.plurals.nav_items,
						2, 2)), undo());
		assertEquals(Set.of("a.frag"), on("Box"));
		assertEquals(Set.of("t.frag"), on("Target"));
	}

	@Test
	public void theScreenMadeAgainOffersUndoOfWhatStillMoved()
			throws IOException {
		String[] names = new String[13];
		for (int i = 0; i < 12; ++i) {
			names[i] = "Box/s" + i + ".frag";
		}
		names[12] = "Target/t.frag";
		files(names);
		FolderChooser chooser = choose(names);
		Screens.until("Move here", use(chooser)::isEnabled);
		use(chooser).performClick();
		Screens.untilJust("the first moved", () -> on("Target").size() > 2);
		assertTrue(on("Target").size() < 13);
		controller.recreate();
		screen = controller.get();
		told();
		counts(12, said());
		undo();
		assertEquals(12, on("Box").size());
	}
}
