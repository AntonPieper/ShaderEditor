package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.DialogInterface;
import android.graphics.Rect;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.view.menu.MenuItemImpl;
import androidx.appcompat.widget.PopupMenu;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;

// The app with a merge open, from the sheet into the code and back.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xhdpi")
public class DecidingTest {
	private static final String SUN = "uniform float time;\nfloat a = 1.;\n" +
			"float m;\nfloat n;\nfloat o;\nfloat b = 1.;\nvoid main() {}\n";

	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private ActivityController<MainActivity> screen;
	private File here;
	private File served;
	private String merged;

	@Before
	public void merge() throws Exception {
		ChangesTest.home(temporary.newFolder("home"));
		Changes.keep(new Changes.Author("anna", "anna@example.org"));
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		served = temporary.newFolder("dusk.git");
		Git.init().setBare(true).setDirectory(served).call().close();
		File there = temporary.newFolder("there");
		here = new File(git().library, "dusk");
		Git.cloneRepository().setURI(served.toURI().toString())
				.setDirectory(there).call().close();
		write(there, "Sun.frag", SUN);
		write(there, "notes.md", "one\r\ntwo\r\nthree\r\n");
		publish(there, "First");
		Git.cloneRepository().setURI(served.toURI().toString())
				.setDirectory(here).call().close();
		write(there, "Sun.frag", SUN.replace("1.", "2."));
		write(there, "notes.md", "one\r\ntwo there\r\nthree\r\n");
		publish(there, "Pulsing sun");
		write(here, "Sun.frag", SUN.replace("1.", "3."));
		write(here, "notes.md", "one\r\ntwo here\r\nthree\r\n");
		Changes.commit(here, Changes.look(here, Set.of()).files(),
				"Warmer sky", new Changes.Author("anna", "anna@example.org"));
		git().pull.start("dusk");
		Screens.until("the merge asks", () -> git().merge.dialog != null);
		merged = read("Sun.frag");
		// Its name is what the bands and the buttons say.
		try (Git repository = Git.open(here)) {
			var config = repository.getRepository().getConfig();
			config.setString("remote", "origin", "url",
					"https://github.com/anna/dusk");
			config.save();
		}
	}

	@After
	public void close() {
		if (git() != null && git().merge.dialog != null) {
			git().merge.dialog.cancel();
			Screens.until("it is closed", () -> git().merge.dialog == null);
		}
		// They are the process's: one that never ends would stop those of
		// the next test, as others may have left them for another folder.
		Map<?, ?> counting = ReflectionHelpers.getStaticField(
				RepoLines.class, "COUNTING");
		Set<?> reading = ReflectionHelpers.getStaticField(RepoLines.class,
				"READING");
		Screens.until("the drawer has counted", () -> !counting.containsKey(
				"dusk") && !reading.contains("dusk"));
	}

	@Test
	public void fromTheSheetThroughEachFileToTheCommit() throws Exception {
		assertEquals("2 conflicts", row(0, R.id.git_state));
		assertEquals("1 conflict", row(1, R.id.git_state));
		View dialog = git().merge.dialog.findViewById(R.id.git_commit);
		assertEquals("nothing is committed with marks left", View.GONE,
				dialog.getVisibility());
		start();
		assertEquals("Conflict 1 of 2", state());
		// The picture runs with what this phone has, and says so.
		assertEquals("Conflict 1 of 2, This phone · in the picture",
				describe(1));
		assertEquals("Conflict 1 of 2, GitHub", describe(3));
		press(R.id.git_bar_there);
		assertEquals("1 more conflict", state());
		press(R.id.git_bar_next);
		assertEquals("Conflict 1 of 1", state());
		press(R.id.git_bar_phone);
		assertEquals("No conflicts left", state());
		assertEquals("Save, next file", text(R.id.git_bar_next));
		layout();
		assertEquals("not beside the button, where it is cut", 1,
				this.<TextView>view(R.id.git_bar_state).getLineCount());
		assertEquals(SUN.replace("a = 1.", "a = 2.").replace("b = 1.",
				"b = 3."), document().text().toString());
		press(R.id.git_bar_next);
		Screens.until("the next file", () ->
				"Conflict 1 of 1".equals(state()));
		assertNull(git().merge.dialog);
		press(R.id.git_bar_both);
		assertEquals("Save, commit…", text(R.id.git_bar_next));
		press(R.id.git_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("one\r\ntwo here\r\ntwo there\r\nthree\r\n",
				read("notes.md"));
		assertEquals("merged", row(0, R.id.git_state));
		git().merge.dialog.findViewById(R.id.git_commit).performClick();
		Screens.until("it is committed", () -> git().merge.dialog == null);
		Screens.until("the bar goes", () -> !shown(R.id.git_bar));
		try (Git repository = Git.open(here)) {
			RevCommit commit = repository.log().call().iterator().next();
			assertEquals(2, commit.getParentCount());
			assertTrue(repository.status().call().isClean());
		}
	}

	@Test
	public void undoBringsMarksAndBandsBack() {
		start();
		press(R.id.git_bar_there);
		press(R.id.git_bar_undo);
		assertEquals(merged, document().text().toString());
		assertNotNull(describe(1));
		assertEquals("Conflict 1 of 2", state());
		press(R.id.git_bar_up);
		assertEquals("Conflict 2 of 2", state());
		press(R.id.git_bar_down);
		assertEquals("Conflict 1 of 2", state());
		// Right under the code, its buttons side by side.
		int[] code = new int[2];
		int[] bar = new int[2];
		code().getLocationInWindow(code);
		view(R.id.git_bar).getLocationInWindow(bar);
		assertEquals(code[1] + code().getHeight(), bar[1]);
		assertEquals(view(R.id.git_bar_phone).getTop(),
				view(R.id.git_bar_both).getTop());
	}

	@Test
	public void fromTheSheetToTheFileThatIsOpen() {
		start();
		press(R.id.git_bar_down);
		menu("All files…");
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("Conflict 2 of 2", state());
		((ViewGroup) git().merge.dialog.findViewById(R.id.git_conflicts))
				.getChildAt(0).findViewById(R.id.git_file_row).performClick();
		Screens.until("the first conflict", () ->
				git().merge.dialog == null &&
						"Conflict 1 of 2".equals(state()));
	}

	@Test
	public void theRestAtOnceAndTheConflictsBack() {
		start();
		press(R.id.git_bar_phone);
		menu("Rest of the file: This phone");
		assertEquals(SUN.replace("1.", "3."), document().text().toString());
		document().replace(0, 0, Text.of("// typed\n"));
		menu("Bring back the file’s conflicts");
		Screens.until("they are back", () ->
				"Conflict 1 of 2".equals(state()));
		assertEquals(merged, document().text().toString());
		document().undo();
		assertTrue(document().text().toString().startsWith("// typed\n"));
		assertEquals("No conflicts left", state());
	}

	@Test
	public void aHalfDeletedMarkIsSaidAndHoldsTheCommit() throws Exception {
		start();
		press(R.id.git_bar_phone);
		String text = document().text().toString();
		int from = text.indexOf("=======\n");
		document().replace(from, from + 8, Text.of(""));
		int line = document().text().lineOf(text.indexOf("<<<<<<<")) + 1;
		assertEquals("A mark of Git is left in line " + line, state());
		press(R.id.git_bar_next);
		assertEquals(line - 1, document().text().lineOf(
				document().selection().head()));
		menu("All files…");
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("Sun.frag", row(0, R.id.git_file));
		assertEquals("1 conflict", row(0, R.id.git_state));
		assertEquals(View.VISIBLE, git().merge.dialog.findViewById(
				R.id.git_next).getVisibility());
	}

	// Turned, and opened again by hand: all is in the file.
	@Test
	public void aNewScreenGoesOnWhereTheTextIs() {
		start();
		press(R.id.git_bar_there);
		screen.recreate();
		Screens.until("the bar is back", () -> shown(R.id.git_bar) &&
				"1 more conflict".equals(state()));
		press(R.id.git_bar_undo);
		assertEquals("Conflict 1 of 2", state());
	}

	@Test
	public void abortedTheBarGoes() {
		start();
		git().merge.start("dusk");
		Screens.until("the sheet", () -> git().merge.dialog != null);
		git().merge.dialog.findViewById(R.id.git_abort).performClick();
		git().merge.asks.getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		Screens.until("the bar goes", () -> !shown(R.id.git_bar));
		assertFalse(document().text().toString().contains("<<<<<<<"));
		assertNull(describe(1));
	}

	@Test
	public void eachDecisionIsSpoken() {
		start();
		assertEquals("Keep: This phone", said(R.id.git_bar_phone));
		assertEquals("Keep: GitHub", said(R.id.git_bar_there));
		assertEquals("Keep: Both", said(R.id.git_bar_both));
		view(R.id.git_bar_next).setFocusableInTouchMode(true);
		view(R.id.git_bar_phone).setFocusableInTouchMode(true);
		view(R.id.git_bar_phone).requestFocus();
		press(R.id.git_bar_phone);
		assertTrue(view(R.id.git_bar_next).isFocused());
	}

	@Test
	public void atLargeTextEveryButtonIsWholeAndInReach() {
		RuntimeEnvironment.setFontScale(2);
		screen.recreate();
		Screens.until("the sheet is back", () -> git() != null &&
				git().merge.dialog != null);
		start();
		for (int id : new int[]{R.id.git_bar_phone, R.id.git_bar_there,
				R.id.git_bar_both, R.id.git_bar_up, R.id.git_bar_more}) {
			assertWhole(id);
		}
		assertTrue("code is left", code().getHeight() > 200);
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xhdpi")
	public void sidewaysOneRowAndNothingOverAKeyboard() {
		start();
		assertEquals(view(R.id.git_bar_line).getTop() +
						view(R.id.git_bar_line).getHeight() / 2f,
				view(R.id.git_bar_buttons).getTop() +
						view(R.id.git_bar_buttons).getHeight() / 2f, 6);
		assertWhole(R.id.git_bar_both);
		keyboard(true);
		assertEquals(0, view(R.id.git_bar).getHeight());
		keyboard(false);
		assertWhole(R.id.git_bar_both);
	}

	@Test
	public void overAKeyboardOneLineIsLeft() {
		start();
		int whole = view(R.id.git_bar).getHeight();
		keyboard(true);
		assertEquals(view(R.id.git_bar_line).getHeight(),
				view(R.id.git_bar).getHeight());
		assertTrue(view(R.id.git_bar).getHeight() < whole);
		keyboard(false);
	}

	private void layout() {
		view(R.id.git_bar).requestLayout();
		Screens.until("it is laid out", () ->
				!view(R.id.git_bar).isLayoutRequested());
	}

	// As SoftKeyboard keeps the room of one.
	private void keyboard(boolean open) {
		view(R.id.git_bar).getRootView().setTag(R.id.keyboard_room,
				open ? "open" : null);
		layout();
	}

	private void assertWhole(int id) {
		View view = view(id);
		String name = view.getResources().getResourceEntryName(id);
		assertTrue(name, view.isShown());
		assertTrue(name, view.getHeight() >= 80 && view.getWidth() >= 80);
		Rect seen = new Rect();
		assertTrue(name, view.getGlobalVisibleRect(seen));
		assertEquals(name, view.getHeight(), seen.height());
		assertEquals(name, view.getWidth(), seen.width());
		if (view instanceof TextView words) {
			for (int i = 0; i < words.getLineCount(); ++i) {
				assertEquals(name, 0, words.getLayout().getEllipsisCount(i));
			}
		}
	}

	// From the sheet to the first conflict of the first file.
	private void start() {
		RepoLines.put("dusk", "https://github.com/anna/dusk");
		git().merge.dialog.findViewById(R.id.git_next).performClick();
		Screens.until("the first conflict", () -> shown(R.id.git_bar) &&
				state().startsWith("Conflict 1"));
		// Without a GPU nothing says that it is drawn.
		git().deciding.setShown(ProjectPath.of("dusk/Sun.frag"), true);
		layout();
	}

	private static DrawerGit git() {
		return DrawerGit.screen;
	}

	private void menu(String title) {
		Menu menu = new PopupMenu(screen.get(), code()).getMenu();
		git().deciding.fill(menu);
		for (int i = 0; i < menu.size(); ++i) {
			if (title.contentEquals(menu.getItem(i).getTitle())) {
				((MenuItemImpl) menu.getItem(i)).invoke();
				return;
			}
		}
		throw new AssertionError(title);
	}

	private <T extends View> T view(int id) {
		return screen.get().findViewById(id);
	}

	private boolean shown(int id) {
		return view(id) != null && view(id).isShown();
	}

	private void press(int id) {
		assertTrue(shown(id));
		assertTrue(view(id).performClick());
	}

	private String text(int id) {
		return this.<TextView>view(id).getText().toString();
	}

	private String said(int id) {
		return view(id).getContentDescription().toString();
	}

	private String describe(int line) {
		return git().deciding.bands.describe(line);
	}

	private String state() {
		return text(R.id.git_bar_state);
	}

	private CodeView code() {
		return view(R.id.code_view);
	}

	private Document document() {
		return code().getDocument();
	}

	private String row(int row, int id) {
		return ((TextView) ((ViewGroup) git().merge.dialog.findViewById(
				R.id.git_conflicts)).getChildAt(row).findViewById(id))
				.getText().toString();
	}

	private String read(String path) throws Exception {
		return Files.readString(new File(here, path).toPath());
	}

	private static void write(File folder, String path, String text)
			throws Exception {
		Files.writeString(new File(folder, path).toPath(), text);
	}

	private static void publish(File there, String message)
			throws Exception {
		try (Git author = Git.open(there)) {
			author.add().addFilepattern(".").call();
			author.commit().setMessage(message).setSign(false)
					.setAuthor("a", "a@example.org")
					.setCommitter("a", "a@example.org").call();
			author.push().call();
		}
	}
}
