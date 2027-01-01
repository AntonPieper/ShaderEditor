package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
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
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.FileMerge;
import de.markusfisch.android.shadereditor.activity.managers.Deciding;
import de.markusfisch.android.shadereditor.activity.managers.Frame;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.PassesSheet;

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
	private String merged;

	@Before
	public void open() throws Exception {
		ChangesTest.home(temporary.newFolder("home"));
		Changes.keep(new Changes.Author("anna", "anna@example.org"));
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
	}

	// Two files, one of them of Windows.
	private void merge() throws Exception {
		merge(new String[]{"Sun.frag", SUN, SUN.replace("1.", "2."),
				SUN.replace("1.", "3.")}, new String[]{"notes.md",
				"one\r\ntwo\r\nthree\r\n", "one\r\ntwo there\r\nthree\r\n",
				"one\r\ntwo here\r\nthree\r\n"});
		merged = read("Sun.frag");
	}

	// Each a name, and the text before, there and here.
	private void merge(String[]... files) throws Exception {
		merge(() -> {
		}, files);
	}

	private interface Work {
		void run() throws Exception;
	}

	// With what is done here before the commit.
	private void merge(Work work, String[]... files) throws Exception {
		File served = temporary.newFolder("dusk.git");
		Git.init().setBare(true).setDirectory(served).call().close();
		File there = temporary.newFolder("there");
		here = new File(git().library, "dusk");
		Git.cloneRepository().setURI(served.toURI().toString())
				.setDirectory(there).call().close();
		for (String[] file : files) {
			write(there, file[0], file[1]);
		}
		publish(there, "First");
		Git.cloneRepository().setURI(served.toURI().toString())
				.setDirectory(here).call().close();
		for (String[] file : files) {
			write(there, file[0], file[2]);
			write(here, file[0], file[3]);
		}
		publish(there, "Pulsing sun");
		work.run();
		Changes.commit(here, Changes.look(here, Set.of()).files(),
				"Warmer sky", new Changes.Author("anna", "anna@example.org"));
		git().pull.start("dusk");
		Screens.until("the merge asks", () -> git().merge.dialog != null);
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
		setReckoner(reckoner);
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
		merge();
		assertEquals("2 conflicts", row(0, R.id.conflict_state));
		assertEquals("1 conflict", row(1, R.id.conflict_state));
		View dialog = git().merge.dialog.findViewById(R.id.git_commit);
		assertEquals("nothing is committed with marks left", View.GONE,
				dialog.getVisibility());
		start();
		assertEquals("Conflict 1 of 2", state());
		// The picture runs with what this phone has, and says so.
		assertEquals("Conflict 1 of 2, Yours · in the picture",
				describe(1));
		assertEquals("Conflict 1 of 2, GitHub", describe(3));
		press(R.id.merge_bar_theirs);
		assertEquals("1 more conflict", state());
		press(R.id.merge_bar_next);
		assertEquals("Conflict 1 of 1", state());
		press(R.id.merge_bar_yours);
		assertEquals("No conflicts left", state());
		assertEquals("Next file", text(R.id.merge_bar_next));
		layout();
		assertEquals("not beside the button, where it is cut", 1,
				this.<TextView>view(R.id.merge_bar_state).getLineCount());
		assertEquals(SUN.replace("a = 1.", "a = 2.").replace("b = 1.",
				"b = 3."), document().text().toString());
		press(R.id.merge_bar_next);
		Screens.until("the next file", () ->
				"Conflict 1 of 1".equals(state()));
		assertNull(git().merge.dialog);
		press(R.id.merge_bar_both);
		assertEquals("On to the commit", text(R.id.merge_bar_next));
		press(R.id.merge_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("one\r\ntwo here\r\ntwo there\r\nthree\r\n",
				read("notes.md"));
		assertEquals("merged", row(0, R.id.conflict_state));
		git().merge.dialog.findViewById(R.id.git_commit).performClick();
		Screens.until("it is committed", () -> git().merge.dialog == null);
		Screens.until("the bar goes", () -> !shown(R.id.merge_bar));
		try (Git repository = Git.open(here)) {
			RevCommit commit = repository.log().call().iterator().next();
			assertEquals(2, commit.getParentCount());
			assertTrue(repository.status().call().isClean());
		}
	}

	// The pull ended while the shader's page of the sheet was open.
	@Test
	public void theConflictIsNotUnderTheShadersSheet() throws Exception {
		merge();
		Object sheet = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "frame"), "sheet");
		ReflectionHelpers.callInstanceMethod(sheet, "open");
		Screens.until("the sheet opens", () -> is(sheet, "open") &&
				!is(sheet, "moving"));
		assertFalse(ReflectionHelpers.<Boolean>callInstanceMethod(sheet,
				"isAtList"));
		start();
		Screens.until("the sheet closes", () -> !is(sheet, "open"));
	}

	@Test
	public void theConflictIsNotUnderThePassesSheet() throws Exception {
		merge();
		PassesSheet passes = ReflectionHelpers.getField(library(), "passes");
		passes.toggle();
		assertTrue(passes.isOpen());
		start();
		assertFalse(passes.isOpen());
		assertTrue(code().isShown());
	}

	@Test
	public void theConflictIsNotUnderAdjust() throws Exception {
		Screens.until("Adjust is offered", () -> screen.get().findViewById(
				R.id.bar_adjust).getVisibility() == View.VISIBLE);
		merge();
		ReflectionHelpers.callInstanceMethod(library(), "openAdjust");
		assertTrue(shown(R.id.control_panel));
		start();
		assertFalse(shown(R.id.control_panel));
		assertTrue(code().isShown());
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private static boolean is(Object sheet, String what) {
		return ReflectionHelpers.getField(sheet, what);
	}

	@Test
	public void undoBringsMarksAndBandsBack() throws Exception {
		merge();
		start();
		press(R.id.merge_bar_theirs);
		press(R.id.merge_bar_undo);
		assertEquals(merged, document().text().toString());
		assertNotNull(describe(1));
		assertEquals("Conflict 1 of 2", state());
		press(R.id.merge_bar_up);
		assertEquals("Conflict 2 of 2", state());
		press(R.id.merge_bar_down);
		assertEquals("Conflict 1 of 2", state());
		// Right under the code, its buttons side by side.
		int[] code = new int[2];
		int[] bar = new int[2];
		code().getLocationInWindow(code);
		view(R.id.merge_bar).getLocationInWindow(bar);
		assertEquals(code[1] + code().getHeight(), bar[1]);
		assertEquals(view(R.id.merge_bar_yours).getTop(),
				view(R.id.merge_bar_both).getTop());
	}

	// Until it is decided, and again once Undo brings it back.
	@Test
	public void aCommentInAConflictShowsItsSource() throws Exception {
		String text = "/// Sun\n" + SUN + "/// Below\nfloat z;\n";
		merge(new String[]{"Sun.frag", text, text.replace("Sun", "Cold sun"),
				text.replace("Sun", "Warm sun")});
		start();
		int below = document().text().lineCount() - 3;
		Screens.until("the one below is a page", () -> isPage(below));
		assertFalse(isPage(1) || isPage(3));
		press(R.id.merge_bar_theirs);
		// The caret is at it, and leaves it.
		document().select(document().text().lineStart(3),
				document().text().lineStart(3));
		// The edit rests, is read, and the comment left closes.
		for (int i = 0; i < 3; ++i) {
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofMillis(700));
			CountDownLatch read = new CountDownLatch(1);
			code().onAnalysisThread(read::countDown);
			read.await();
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertTrue(isPage(0));
		press(R.id.merge_bar_undo);
		assertFalse(isPage(1) || isPage(3));
		assertTrue(isPage(below));
	}

	private boolean isPage(int line) {
		return ReflectionHelpers.callInstanceMethod(code(), "hides",
				ReflectionHelpers.ClassParameter.from(int.class, line));
	}

	@Test
	public void fromTheSheetToTheFileThatIsOpen() throws Exception {
		merge();
		start();
		press(R.id.merge_bar_down);
		menu("All files…");
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("Conflict 2 of 2", state());
		((ViewGroup) git().merge.dialog.findViewById(R.id.git_conflicts))
				.getChildAt(0).findViewById(R.id.conflict_file_row).performClick();
		Screens.until("the first conflict", () ->
				git().merge.dialog == null &&
						"Conflict 1 of 2".equals(state()));
	}

	@Test
	public void theRestAtOnceAndTheConflictsBack() throws Exception {
		merge();
		start();
		press(R.id.merge_bar_yours);
		menu("Rest of the file: Yours");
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

	// Typed in and saved before the pull, the file has a history.
	private void mergeWhatWasTyped() throws Exception {
		merge(() -> {
			git().lookAgain(null);
			ProjectPath sun = ProjectPath.of("dusk/Sun.frag");
			git().host.edit(sun);
			Screens.until("the file", () -> code() != null &&
					document().text().toString().equals(
							SUN.replace("1.", "3.")));
			document().replace(document().text().length(),
					document().text().length(), Text.of("// typed\n"));
			boolean[] saved = {false};
			git().withLibrary(project -> project.save(sun,
					outcome -> saved[0] = true));
			Screens.until("it is saved", () -> saved[0]);
			assertTrue(document().canUndo());
		}, new String[]{"Sun.frag", SUN, SUN.replace("1.", "2."),
				SUN.replace("1.", "3.")});
		merged = read("Sun.frag");
		assertTrue(merged.endsWith("// typed\n"));
	}

	@Test
	public void undoEndsAtWhatThePullWrote() throws Exception {
		mergeWhatWasTyped();
		start();
		Screens.until("nothing to undo", () -> !document().canUndo());
		document().replace(0, 0, Text.of("// more\n"));
		press(R.id.merge_bar_theirs);
		while (document().canUndo()) {
			document().undo();
		}
		assertEquals(merged, document().text().toString());
		assertEquals("Conflict 1 of 2", state());
		assertFalse(shown(R.id.merge_bar_next));

		// Nor from the commit back into the merge.
		menu("Rest of the file: Yours");
		press(R.id.merge_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		git().merge.dialog.findViewById(R.id.git_commit).performClick();
		Screens.until("it is committed", () -> !shown(R.id.merge_bar));
		Screens.until("nothing to undo", () -> !document().canUndo());
		assertFalse(document().text().toString().contains("<<<"));
	}

	@Test
	public void undoDoesNotLeadBackIntoAMergeAborted() throws Exception {
		mergeWhatWasTyped();
		start();
		press(R.id.merge_bar_theirs);
		menu("All files…");
		Screens.until("the sheet", () -> git().merge.dialog != null);
		git().merge.dialog.findViewById(R.id.git_abort).performClick();
		git().merge.asks.getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		String mine = SUN.replace("1.", "3.") + "// typed\n";
		Screens.until("the text is back", () ->
				document().text().toString().equals(mine));
		Screens.until("nothing to undo", () -> !document().canUndo());
	}

	private static final String SHOWN = "a\nb\nc\n<<<<<<< yours\nx\n" +
			"=======\ny\n>>>>>>> theirs\nvoid main() {}\n";

	// A text about Git beside a real conflict: its marks are no mistake.
	@Test
	public void marksThatBelongToTheTextAreSettled() throws Exception {
		merge(new String[]{"Sun.frag", "first\n" + SHOWN, "there\n" + SHOWN,
				"here\n" + SHOWN});
		start();
		assertEquals("\nhere\n\n\n\na\nb\nc\n\nx\n\n\n\n" +
				"void main() {}\n", built());
		press(R.id.merge_bar_yours);
		menu("These marks belong to the text");
		Screens.until("it is settled", () ->
				"No conflicts left".equals(state()));
		assertEquals("here\n" + SHOWN, document().text().toString());
		assertNull(describe(4));
		assertEquals("here\n" + SHOWN, built());
		assertEquals("here\n" + SHOWN, savedBuild());

		// Git alone keeps it: another screen, and one more edit.
		screen.recreate();
		Screens.until("the bar is back", () -> shown(R.id.merge_bar));
		assertEquals("No conflicts left", state());
		document().replace(0, 0, Text.of("// "));
		press(R.id.merge_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		git().merge.dialog.findViewById(R.id.git_commit).performClick();
		Screens.until("it is committed", () -> git().merge.dialog == null);
		assertEquals("// here\n" + SHOWN, read("Sun.frag"));
		try (Git repository = Git.open(here)) {
			assertTrue(repository.status().call().isClean());
			assertEquals(2, repository.log().call().iterator().next()
					.getParentCount());
		}
	}

	private void example() throws Exception {
		merge(new String[]{"Sun.frag", "first\n" + SHOWN, "there\n" + SHOWN,
				"here\n" + SHOWN});
		merged = read("Sun.frag");
		start();
	}

	private void settle() {
		menu("These marks belong to the text");
		Screens.until("it is settled", () ->
				"No conflicts left".equals(state()));
	}

	@Test
	public void whatIsSettledCanBeBroughtBack() throws Exception {
		example();
		press(R.id.merge_bar_yours);
		settle();
		try (Git repository = Git.open(here)) {
			assertEquals(Set.of(),
					repository.status().call().getConflicting());
		}
		menu("Bring back the file’s conflicts");
		Screens.until("they are back", () ->
				"Conflict 1 of 2".equals(state()));
		assertEquals(merged, document().text().toString());
		assertNotNull(describe(1));
		assertFalse(built().contains("<<<<<<<"));
		assertFalse(savedBuild().contains("<<<<<<<"));
		try (Git repository = Git.open(here)) {
			assertEquals(Set.of("Sun.frag"),
					repository.status().call().getConflicting());
		}
	}

	// Undo takes back the decision, not the settling.
	@Test
	public void aRealConflictThatComesBackIsOpen() throws Exception {
		example();
		press(R.id.merge_bar_yours);
		settle();
		press(R.id.merge_bar_undo);
		assertEquals(merged, document().text().toString());
		assertEquals("Conflict 1 of 1", state());
		assertNotNull(describe(1));
		assertNull("the example stays text", describe(9));
		assertEquals("\nhere\n\n\n\n" + SHOWN, built());
		menu("All files…");
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("1 conflict", row(0, R.id.conflict_state));
		assertEquals(View.GONE, git().merge.dialog.findViewById(
				R.id.git_commit).getVisibility());
		assertEquals("\nhere\n\n\n\n" + SHOWN, savedBuild());
		git().merge.dialog.cancel();
		Screens.until("it is closed", () -> git().merge.dialog == null);
		press(R.id.merge_bar_theirs);
		press(R.id.merge_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		git().merge.dialog.findViewById(R.id.git_commit).performClick();
		Screens.until("it is committed", () -> git().merge.dialog == null);
		assertEquals("there\n" + SHOWN, read("Sun.frag"));
	}

	@Test
	public void realConflictsCannotBeSettled() throws Exception {
		example();
		assertFalse(offers("These marks belong to the text"));
		// Nor the end of one alone.
		document().replace(0, "<<<<<<< HEAD\n".length(), Text.of(""));
		assertFalse(offers("These marks belong to the text"));
		document().undo();
		press(R.id.merge_bar_yours);
		assertTrue(offers("These marks belong to the text"));
	}

	@Test
	public void theRestLeavesTheMarksOfTheText() throws Exception {
		example();
		menu("Rest of the file: Yours");
		assertEquals("here\n" + SHOWN, document().text().toString());
	}

	@Test
	public void aSmallFileOfWindowsKeepsItsEnds() throws Exception {
		assertSaved("one\r\ntwo\r\n", "one\r\ntwo there\r\n",
				"one\r\ntwo here\r\n");
	}

	@Test
	public void thisSideKeepsItsLineFeeds() throws Exception {
		assertSaved("a\r\nb\r\nc\r\n", "a\r\nb\r\nc\r\nd\r\ne\r\n" +
				"f\r\ng\r\nh\r\n", "a\nb\nc2\n");
	}

	@Test
	public void theOtherSideHasLineFeeds() throws Exception {
		assertSaved("a\r\nb\r\nc\r\n", "a\nb\nc\nd\ne\nf\n",
				"a\r\nb\r\nc2\r\n");
	}

	@Test
	public void noLineBreakIsAddedAtTheEnd() throws Exception {
		assertSaved("one\ntwo", "one\ntwo there", "one\ntwo here");
	}

	// As a save of the file drops the mark today, conflict or not.
	@Test
	public void aByteOrderMarkInConflictIsSaved() throws Exception {
		merge(new String[]{"Sun.frag", "\uFEFFone\ntwo\n",
				"\uFEFFthere\ntwo\n", "\uFEFFhere\ntwo\n"});
		start();
		press(R.id.merge_bar_yours);
		press(R.id.merge_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("here\ntwo\n", read("Sun.frag"));
	}

	@Test
	public void marksDeletedByHandLeaveNoByteOrderMark() throws Exception {
		merge(new String[]{"Sun.frag", "\uFEFFone\ntwo\n",
				"\uFEFFthere\ntwo\n", "\uFEFFhere\ntwo\n"});
		start();
		assertFalse(document().text().toString().contains("\uFEFF"));
		document().replace(0, document().text().lineStart(1), Text.of(""));
		menu("All files…");
		Screens.until("it is saved", () -> git().merge.dialog != null);
		assertTrue(read("Sun.frag").startsWith("here\n=======\nthere\n"));
	}

	private void assertSaved(String base, String there, String mine)
			throws Exception {
		merge(new String[]{"Sun.frag", base, there, mine});
		start();
		press(R.id.merge_bar_yours);
		press(R.id.merge_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals(mine, read("Sun.frag"));
	}

	// What the picture is made of, from the text and as it is saved.
	private String built() {
		String[] built = {null};
		ProjectPath[] runs = {null};
		Screens.until("it is what runs", () -> {
			git().withLibrary(project -> runs[0] = project.running());
			return ProjectPath.of("dusk/Sun.frag").equals(runs[0]);
		});
		git().withLibrary(project -> project.prepare(UniformTable.builtins(),
				build -> built[0] = text(build.preparation())));
		Screens.until("it is built", () -> built[0] != null);
		return built[0];
	}

	private String savedBuild() {
		return text(git().projects.library().prepareSaved(
				ProjectPath.of("dusk/Sun.frag"), UniformTable.builtins()));
	}

	private static String text(Preparation preparation) {
		return new String(preparation.files().get(ProjectPath.of(
				"dusk/Sun.frag")).bytes(), StandardCharsets.UTF_8);
	}

	@Test
	public void aHalfDeletedMarkIsSaidAndHoldsTheCommit() throws Exception {
		merge();
		start();
		press(R.id.merge_bar_yours);
		String text = document().text().toString();
		int from = text.indexOf("=======\n");
		document().replace(from, from + 8, Text.of(""));
		int line = document().text().lineOf(text.indexOf("<<<<<<<")) + 1;
		assertEquals("A conflict mark is left in line " + line, state());
		press(R.id.merge_bar_next);
		assertEquals(line - 1, document().text().lineOf(
				document().selection().head()));
		menu("All files…");
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("Sun.frag", row(0, R.id.conflict_file));
		assertEquals("1 conflict", row(0, R.id.conflict_state));
		assertEquals(View.VISIBLE, git().merge.dialog.findViewById(
				R.id.git_next).getVisibility());
	}

	// Turned, and opened again by hand: all is in the file.
	@Test
	public void aNewScreenGoesOnWhereTheTextIs() throws Exception {
		merge();
		start();
		press(R.id.merge_bar_theirs);
		screen.recreate();
		Screens.until("the bar is back", () -> shown(R.id.merge_bar) &&
				"1 more conflict".equals(state()));
		press(R.id.merge_bar_undo);
		assertEquals("Conflict 1 of 2", state());
	}

	@Test
	public void abortedTheBarGoes() throws Exception {
		merge();
		start();
		git().merge.start("dusk");
		Screens.until("the sheet", () -> git().merge.dialog != null);
		git().merge.dialog.findViewById(R.id.git_abort).performClick();
		git().merge.asks.getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		Screens.until("the bar goes", () -> !shown(R.id.merge_bar));
		// The file is read again in its own time.
		Screens.until("the text is back", () ->
				!document().text().toString().contains("<<<<<<<"));
		assertNull(describe(1));
	}

	@Test
	public void eachDecisionIsSpoken() throws Exception {
		explore();
		merge();
		start();
		assertEquals("Keep: Yours", said(R.id.merge_bar_yours));
		assertEquals("Keep: GitHub", said(R.id.merge_bar_theirs));
		assertEquals("Keep: Both", said(R.id.merge_bar_both));
		view(R.id.merge_bar_next).setFocusableInTouchMode(true);
		view(R.id.merge_bar_yours).setFocusableInTouchMode(true);
		view(R.id.merge_bar_yours).requestFocus();
		press(R.id.merge_bar_yours);
		assertTrue(view(R.id.merge_bar_next).isFocused());
		// What the focus says next: an announcement would be dropped for it.
		assertEquals("Kept: Yours. 1 more conflict. Next conflict",
				said(R.id.merge_bar_next));
		press(R.id.merge_bar_next);
		assertNull(view(R.id.merge_bar_next).getContentDescription());
		press(R.id.merge_bar_both);
		assertEquals("Kept: Both. No conflicts left. Next file",
				said(R.id.merge_bar_next));
		press(R.id.merge_bar_next);
		Screens.until("the next file", () ->
				"Conflict 1 of 1".equals(state()));
		assertNull(view(R.id.merge_bar_next).getContentDescription());
	}

	// From the menu the focus comes back to its button, which says it.
	@Test
	public void theRestIsSpokenByTheMenusButton() throws Exception {
		explore();
		merge();
		start();
		menu("Rest of the file: Yours");
		assertEquals("Kept: Yours. No conflicts left. More options",
				said(R.id.merge_bar_more));
		press(R.id.merge_bar_next);
		Screens.until("the next file", () ->
				"Conflict 1 of 1".equals(state()));
		assertEquals("More options", said(R.id.merge_bar_more));
	}

	// Voice Access knows a button by its name, and no focus takes back what
	// it was made to say.
	@Test
	public void withoutTouchExplorationTheButtonsKeepTheirNames()
			throws Exception {
		merge();
		start();
		press(R.id.merge_bar_yours);
		assertNull(view(R.id.merge_bar_next).getContentDescription());
		menu("Rest of the file: Yours");
		assertEquals("More options", said(R.id.merge_bar_more));
	}

	// Nothing is left of the first, and the second begins in its place: the
	// focus stays on the button pressed, whose name is its own.
	@Test
	public void aConflictRightBehindLeavesTheButtonsTheirNames()
			throws Exception {
		explore();
		merge();
		start();
		String second = "<<<<<<< HEAD\nx\n=======\ny\n>>>>>>> " +
				merged.split(">>>>>>> ")[1].split("\n")[0] + "\n";
		git().deciding.put(second.replace("x\n", "") + second + SUN);
		press(R.id.merge_bar_down);
		assertEquals("Conflict 1 of 2", state());
		press(R.id.merge_bar_yours);
		assertEquals("Conflict 1 of 1", state());
		assertEquals("Keep: Yours", said(R.id.merge_bar_yours));
	}

	// The last other file is decided elsewhere before the focus came.
	@Test
	public void aButtonThatLeadsElsewhereNowSaysSo() throws Exception {
		explore();
		merge();
		start();
		menu("Rest of the file: Yours");
		press(R.id.merge_bar_undo);
		press(R.id.merge_bar_yours);
		press(R.id.merge_bar_next);
		press(R.id.merge_bar_yours);
		assertEquals("Kept: Yours. No conflicts left. Next file",
				said(R.id.merge_bar_next));
		FileMerge merge = ReflectionHelpers.getField(git().deciding, "merge");
		git().deciding.show((FileMerge) Proxy.newProxyInstance(
				FileMerge.class.getClassLoader(),
				new Class<?>[]{FileMerge.class}, (proxy, method, with) ->
						method.getName().equals("onwards")
								? "On to the commit"
								: method.invoke(merge, with)));
		assertEquals("On to the commit", text(R.id.merge_bar_next));
		assertNull(view(R.id.merge_bar_next).getContentDescription());
	}

	@Test
	public void atLargeTextEveryButtonIsWholeAndInReach() throws Exception {
		merge();
		RuntimeEnvironment.setFontScale(2);
		screen.recreate();
		Screens.until("the sheet is back", () -> git() != null &&
				git().merge.dialog != null);
		start();
		for (int id : new int[]{R.id.merge_bar_yours, R.id.merge_bar_theirs,
				R.id.merge_bar_both, R.id.merge_bar_up, R.id.merge_bar_more}) {
			assertWhole(id);
		}
		assertTrue("code is left", code().getHeight() > 200);
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xhdpi")
	public void sidewaysOneRowAlsoOverAKeyboard() throws Exception {
		merge();
		start();
		assertEquals(view(R.id.merge_bar_line).getTop() +
						view(R.id.merge_bar_line).getHeight() / 2f,
				view(R.id.merge_bar_buttons).getTop() +
						view(R.id.merge_bar_buttons).getHeight() / 2f, 6);
		assertWhole(R.id.merge_bar_both);
		int whole = view(R.id.merge_bar).getHeight();
		keyboard(true);
		assertEquals(whole, view(R.id.merge_bar).getHeight());
		assertWhole(R.id.merge_bar_yours);
		assertWhole(R.id.merge_bar_theirs);
		assertWhole(R.id.merge_bar_both);
		keyboard(false);
	}

	@Test
	public void overAKeyboardTheChoicesStay() throws Exception {
		merge();
		start();
		int whole = view(R.id.merge_bar).getHeight();
		keyboard(true);
		assertEquals(whole, view(R.id.merge_bar).getHeight());
		assertWhole(R.id.merge_bar_yours);
		assertWhole(R.id.merge_bar_theirs);
		assertWhole(R.id.merge_bar_both);
		keyboard(false);
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xhdpi")
	public void whereNoLineIsLeftTheKeysGiveWayNotTheChoices()
			throws Exception {
		merge();
		start();
		keyboard(true);
		Screens.until("the keys", () -> view(R.id.extra_keys).getHeight() > 0);
		// As a keyboard that leaves the bar and the keys and no more.
		View main = view(R.id.main_layout);
		main.setPadding(0, main.getPaddingTop(), 0, main.getHeight() -
				main.getPaddingTop() - view(R.id.merge_bar).getHeight() -
				view(R.id.extra_keys).getHeight());
		layout();
		Screens.until("the keys give way",
				() -> view(R.id.extra_keys).getHeight() == 0);
		assertWhole(R.id.merge_bar_yours);
		assertWhole(R.id.merge_bar_theirs);
		assertWhole(R.id.merge_bar_both);
		keyboard(false);
	}

	// The tools' Undo is in the row that gave way.
	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xhdpi")
	public void whereTheKeysGaveWayTheBarHasTheUndo() throws Exception {
		merge();
		start();
		press(R.id.merge_bar_theirs);
		keyboard(true);
		View main = view(R.id.main_layout);
		main.setPadding(0, main.getPaddingTop(), 0, 250 * 2);
		layout();
		Screens.until("the keys give way",
				() -> view(R.id.extra_keys).getHeight() == 0);
		Screens.until("the bar's Undo", () -> shown(R.id.merge_bar_undo));
		keyboard(false);
	}

	@Test
	public void whileTypingTheToolsHaveTheOneUndo() throws Exception {
		merge();
		start();
		press(R.id.merge_bar_theirs);
		assertTrue(shown(R.id.merge_bar_undo));
		keyboard(true);
		Screens.until("the tools", () -> shown(R.id.tool_undo));
		Screens.until("one is left", () -> !shown(R.id.merge_bar_undo));
		keyboard(false);
		Screens.until("it is back", () -> shown(R.id.merge_bar_undo));
		keyboard(true);
		Screens.until("the tools", () -> shown(R.id.tool_undo));
		press(R.id.tool_undo);
		assertEquals(merged, document().text().toString());
	}

	@Test
	public void theBarGoesUnderWhatLiesOverTheCode() throws Exception {
		merge();
		start();
		// Else they arrive later and close what is opened below; the run
		// takes more than one turn on the queue.
		Object library = ReflectionHelpers.getField(screen.get(), "screen");
		Screens.until("what runs has told its controls", () ->
				((String) ReflectionHelpers.getField(library, "adjustName"))
						.contains("Sun"));
		Frame frame = ReflectionHelpers.getField(screen.get(), "frame");
		frame.setTuning(true);
		Screens.until("it is covered", () -> !shown(R.id.merge_bar));
		frame.setTuning(false);
		Screens.until("it is back", () -> shown(R.id.merge_bar));
		frame.setAdjust(true, false, true, false);
		Screens.until("it is covered", () -> !shown(R.id.merge_bar));
		frame.setAdjust(false, false, false, false);
		Screens.until("it is back", () -> shown(R.id.merge_bar));
	}

	private static final String GLOW = "float a;\nfloat g = x * 4.0;\nfloat b;\n";

	// Sun.frag with the one line in conflict, as before, there and here.
	private void mergeLine(String before, String there, String here)
			throws Exception {
		merge(new String[]{"Sun.frag", GLOW.replace("float g = x * 4.0;",
				before), GLOW.replace("float g = x * 4.0;", there),
				GLOW.replace("float g = x * 4.0;", here)});
	}

	@Test
	public void whatDoesNotTouchIsCombinedAndUndone() throws Exception {
		mergeLine("g = x * 4.0;", "g = x * beat();", "g = y * 4.0;");
		start();
		combines(true);
		assertEquals("Combine", said(R.id.merge_bar_both));
		// What each side changed, by line, from and to.
		assertEquals("[y]", marked(2));
		assertEquals("[beat()]", marked(4));
		assertEquals("[]", marked(1));
		String marks = document().text().toString();
		press(R.id.merge_bar_both);
		assertEquals("No conflicts left", state());
		assertEquals("float a;\ng = y * beat();\nfloat b;\n",
				document().text().toString());
		press(R.id.merge_bar_undo);
		assertEquals(marks, document().text().toString());
		combines(true);
	}

	// A comment above stands as a page, of another height than its lines.
	@Test
	public void underAPageTheWordsAreMarkedAndCombined() throws Exception {
		String docs = "/**\n * # Glow\n * Some words.\n *\n" +
				" * @param x the place\n * @return the light\n */\n";
		String text = docs + GLOW;
		String line = "float g = x * 4.0;";
		merge(new String[]{"Sun.frag", text.replace(line, "g = x * 4.0;"),
				text.replace(line, "g = x * beat();"),
				text.replace(line, "g = y * 4.0;")});
		start();
		combines(true);
		Screens.until("a page", () -> isPage(0));
		assertTrue("it is of another height", lineTop(7) - lineTop(0) !=
				7 * code().getLineHeight());
		String marks = document().text().toString();
		assertUnderlined();
		press(R.id.merge_bar_both);
		assertTrue(isPage(0));
		assertEquals(docs + "float a;\ng = y * beat();\nfloat b;\n",
				document().text().toString());
		press(R.id.merge_bar_undo);
		assertEquals(marks, document().text().toString());
		assertTrue(isPage(0));
		combines(true);
		assertUnderlined();
	}

	// "y" from column 4 of line 9, and "beat()" from column 8 of line 11.
	private void assertUnderlined() {
		assertEquals("[y]", marked(9));
		assertEquals("[beat()]", marked(11));
		Rect y = underline(R.color.merge_yours_word, 9);
		Rect beat = underline(R.color.merge_theirs_end, 11);
		assertEquals(6f, beat.width() / (float) y.width(), .4f);
		assertEquals(4f, (beat.left - y.left) / (float) y.width(), .4f);
	}

	// Where color is in the picture of the code, all at the foot of line.
	private Rect underline(int color, int line) {
		CodeView code = code();
		Bitmap picture = Bitmap.createBitmap(code.getWidth(),
				code.getHeight(), Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(picture);
		canvas.translate(-code.getScrollX(), -code.getScrollY());
		code.draw(canvas);
		Rect found = new Rect();
		for (int y = 0; y < picture.getHeight(); ++y) {
			for (int x = 0; x < picture.getWidth(); ++x) {
				// The band of the conflict's end has the same colour.
				if (picture.getPixel(x, y) == screen.get().getColor(color) &&
						y < lineTop(12) - code.getScrollY()) {
					found.union(x, y, x + 1, y + 1);
				}
			}
		}
		int foot = Math.round(lineTop(line) - code.getScrollY()) +
				code.getLineHeight();
		assertEquals(foot, found.bottom);
		assertTrue(found.top > foot - code.getLineHeight() / 4);
		return found;
	}

	private float lineTop(int line) {
		return ReflectionHelpers.<Float>callInstanceMethod(code(), "lineTop",
				ReflectionHelpers.ClassParameter.from(int.class, line));
	}

	@Test
	public void whatTouchesStaysBoth() throws Exception {
		mergeLine("g = 1;", "g = 2;", "g = 3;");
		start();
		marksArrive();
		combines(false);
		assertEquals("Keep: Both", said(R.id.merge_bar_both));
		press(R.id.merge_bar_both);
		assertEquals("float a;\ng = 3;\ng = 2;\nfloat b;\n",
				document().text().toString());
	}

	@Test
	public void aFileOfWindowsIsCombinedWithItsEnds() throws Exception {
		assertSavedCombined("one = 1; two = 2;\r\nx\r\n",
				"one = 1; two = 5;\r\nx\r\n",
				"one = 7; two = 2;\r\nx\r\n",
				"one = 7; two = 5;\r\nx\r\n");
	}

	@Test
	public void noLineBreakIsAddedToWhatIsCombined() throws Exception {
		assertSavedCombined("one = 1; two = 2;", "one = 1; two = 5;",
				"one = 7; two = 2;", "one = 7; two = 5;");
	}

	private void assertSavedCombined(String base, String there, String mine,
			String combined) throws Exception {
		merge(new String[]{"Sun.frag", base, there, mine});
		start();
		combines(true);
		press(R.id.merge_bar_both);
		press(R.id.merge_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals(combined, read("Sun.frag"));
	}

	// A text about Git: the marks it shows are lines like any others.
	@Test
	public void marksInTheTextDoNotHinder() throws Exception {
		String shown = "<<<<<<< yours\nx\n=======\ny\n>>>>>>> theirs\n";
		merge(new String[]{"Sun.frag", "p = 1; q = 1;\n" + shown,
				"p = 1; q = 2;\n" + shown, "p = 2; q = 1;\n" + shown});
		start();
		combines(true);
		press(R.id.merge_bar_both);
		assertEquals("p = 2; q = 2;\n" + shown,
				document().text().toString());
	}

	// What is reckoned for a text that has changed meanwhile says nothing
	// of the new one.
	@Test
	public void editedWhileItIsReckoned() throws Exception {
		List<Runnable> later = hold();
		mergeLine("g = x * 4.0;", "g = x * beat();", "g = y * 4.0;");
		start();
		combines(false);
		assertEquals("[]", marked(2));
		Screens.until("asked for", () -> !later.isEmpty());
		int line = document().text().lineStart(2);
		document().replace(line, line, Text.of("f"));
		later.remove(0).run();
		Screens.until("asked for again", () -> !later.isEmpty());
		assertEquals("[]", marked(4));
		combines(false);
		later.remove(0).run();
		Screens.until("reckoned", () -> "Combine".equals(
				text(R.id.merge_bar_both)));
		assertEquals("[fg, y]", marked(2));
		press(R.id.merge_bar_both);
		assertEquals("float a;\nfg = y * beat();\nfloat b;\n",
				document().text().toString());
	}

	@Test
	public void theButtonDoesNotChangeUnderAFinger() throws Exception {
		List<Runnable> later = hold();
		mergeLine("g = x * 4.0;", "g = x * beat();", "g = y * 4.0;");
		start();
		Screens.until("asked for", () -> !later.isEmpty());
		View both = view(R.id.merge_bar_both);
		touch(both, MotionEvent.ACTION_DOWN);
		later.remove(0).run();
		Screens.until("the words are there", () -> "[y]".equals(marked(2)));
		assertEquals("Both", text(R.id.merge_bar_both));
		touch(both, MotionEvent.ACTION_UP);
		// What the button said is what it did.
		Screens.until("tapped", () -> "No conflicts left".equals(state()));
		assertEquals("float a;\ng = y * 4.0;\ng = x * beat();\n" +
				"float b;\n", document().text().toString());
	}

	@Test
	public void afterAFingerLeftTheButtonSaysWhatItDoes() throws Exception {
		List<Runnable> later = hold();
		mergeLine("g = x * 4.0;", "g = x * beat();", "g = y * 4.0;");
		start();
		Screens.until("asked for", () -> !later.isEmpty());
		View both = view(R.id.merge_bar_both);
		touch(both, MotionEvent.ACTION_DOWN);
		later.remove(0).run();
		Screens.until("the words are there", () -> "[y]".equals(marked(2)));
		touch(both, MotionEvent.ACTION_CANCEL);
		combines(true);
	}

	private final Executor reckoner = ReflectionHelpers.getStaticField(
			Deciding.class, "reckoner");

	private static void setReckoner(Executor reckoner) {
		ReflectionHelpers.setStaticField(Deciding.class, "reckoner",
				reckoner);
	}

	// Nothing is reckoned until the test runs it.
	private List<Runnable> hold() {
		List<Runnable> later = new CopyOnWriteArrayList<>();
		setReckoner(later::add);
		return later;
	}

	// Of the bar, where the finger is put on button.
	private void touch(View button, int action) {
		View bar = view(R.id.merge_bar);
		int[] at = new int[2];
		int[] of = new int[2];
		button.getLocationInWindow(at);
		bar.getLocationInWindow(of);
		MotionEvent event = MotionEvent.obtain(0, 0, action,
				at[0] - of[0] + button.getWidth() / 2f,
				at[1] - of[1] + button.getHeight() / 2f, 0);
		bar.dispatchTouchEvent(event);
		event.recycle();
	}

	private void combines(boolean combine) {
		if (combine) {
			Screens.until("Combine", () -> "Combine".equals(
					text(R.id.merge_bar_both)));
		} else {
			assertEquals("Both", text(R.id.merge_bar_both));
		}
	}

	private void marksArrive() {
		Screens.until("reckoned", () -> !"[]".equals(marked(2)));
	}

	private String marked(int line) {
		String text = document().text().line(line);
		int[] words = words(line);
		List<String> marked = new ArrayList<>();
		for (int i = 0; words != null && i < words.length; i += 2) {
			marked.add(text.substring(words[i], words[i + 1]));
		}
		return marked.toString();
	}

	private static int[] words(int line) {
		return ReflectionHelpers.callInstanceMethod(git().deciding, "words",
				ReflectionHelpers.ClassParameter.from(int.class, line));
	}

	private static void fill(Menu menu) {
		ReflectionHelpers.callInstanceMethod(git().deciding, "fill",
				ReflectionHelpers.ClassParameter.from(Menu.class, menu));
	}

	private void layout() {
		view(R.id.merge_bar).requestLayout();
		Screens.until("it is laid out", () ->
				!view(R.id.merge_bar).isLayoutRequested());
	}

	// As SoftKeyboard keeps the room of one.
	private void keyboard(boolean open) {
		view(R.id.merge_bar).getRootView().setTag(R.id.keyboard_room,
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
		Screens.until("the first conflict", () -> shown(R.id.merge_bar) &&
				state().startsWith("Conflict 1"));
		// Without a GPU nothing says that it is drawn.
		git().open.setShown(ProjectPath.of("dusk/Sun.frag"), true);
		layout();
	}

	private static DrawerGit git() {
		return DrawerGit.screen;
	}

	private boolean offers(String title) {
		Menu menu = new PopupMenu(screen.get(), code()).getMenu();
		fill(menu);
		for (int i = 0; i < menu.size(); ++i) {
			if (title.contentEquals(menu.getItem(i).getTitle())) {
				return true;
			}
		}
		return false;
	}

	private void menu(String title) {
		Menu menu = new PopupMenu(screen.get(), code()).getMenu();
		fill(menu);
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

	// As with TalkBack.
	private void explore() {
		shadowOf(screen.get().getSystemService(AccessibilityManager.class))
				.setTouchExplorationEnabled(true);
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
		CodeView.Bands bands = ReflectionHelpers.getField(git().deciding,
				"bands");
		return bands.describe(line);
	}

	private String state() {
		return text(R.id.merge_bar_state);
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

	private static final String TWICE =
			"x += 0.1;\nfloat m;\nfloat n;\nx += 0.2;\nfloat b;\n";

	// This phone deleted the line; there its number changed, and is typed
	// over to a line that stands elsewhere.
	@Test
	public void typedIntoALineThatStandsElsewhere() throws Exception {
		List<Runnable> later = hold();
		merge(new String[]{"Sun.frag", TWICE, TWICE.replace("0.2", "0.3"),
				TWICE.replace("x += 0.2;\n", "")});
		start();
		Screens.until("asked for", () -> !later.isEmpty());
		later.remove(0).run();
		int at = document().text().toString().indexOf("0.3");
		document().replace(at + 2, at + 3, Text.of("1"));
		Screens.until("asked again", () -> !later.isEmpty());
		later.remove(0).run();
		combines(false);
		press(R.id.merge_bar_both);
		assertEquals("x += 0.1;\nfloat m;\nfloat n;\nx += 0.1;\nfloat b;\n",
				document().text().toString());
	}

	// Git's mark stands before it, so it is not the first of the text.
	@Test
	public void theWordsBehindAByteOrderMarkAreWhereTheyStand()
			throws Exception {
		merge(new String[]{"Sun.frag", "\uFEFFone = 1; two = 2;\nx\n",
				"\uFEFFone = 1; two = 55;\nx\n",
				"\uFEFFone = 77; two = 2;\nx\n"});
		start();
		combines(true);
		int at = document().text().lineStart(1);
		document().replace(at, at, Text.of("\uFEFF"));
		Screens.until("reckoned", () -> words(1) != null);
		assertEquals("[77]", marked(1));
		assertEquals("[55]", marked(3));
		press(R.id.merge_bar_both);
		press(R.id.merge_bar_next);
		Screens.until("the sheet", () -> git().merge.dialog != null);
		assertEquals("one = 77; two = 55;\nx\n",
				read("Sun.frag").replace("\uFEFF", ""));
	}

	@Test
	public void whatComesLateFindsTheTextAsItIsThen() throws Exception {
		List<Runnable> later = hold();
		String two = "p = 1; q = 1;\nmid\nmid2\nmid3\nr = 1; s = 1;\n";
		merge(new String[]{"Sun.frag", two,
				two.replace("q = 1", "q = 2").replace("s = 1", "s = 2"),
				two.replace("p = 1", "p = 3").replace("r = 1", "r = 3")},
				new String[]{"Tail.frag", "k = 1; l = 1;\n",
						"k = 1; l = 2;\n", "k = 3; l = 1;\n"});
		start();
		Screens.until("asked for", () -> !later.isEmpty());
		// The first by hand.
		String text = document().text().toString();
		int end = text.indexOf('\n', text.indexOf(">>>>>>>")) + 1;
		document().replace(0, end, Text.of("p = 9; q = 9;\n"));
		run(later);
		press(R.id.merge_bar_next);
		combines(true);
		press(R.id.merge_bar_both);
		assertEquals("p = 9; q = 9;\nmid\nmid2\nmid3\nr = 3; s = 2;\n",
				document().text().toString());
		press(R.id.merge_bar_next);
		Screens.until("the next file", () ->
				"Conflict 1 of 1".equals(state()) && document().text()
						.toString().contains("k = "));
		Screens.until("asked", () -> !later.isEmpty());
		combines(false);
		// The screen is made anew while it is out.
		screen.recreate();
		Screens.until("the bar", () -> git() != null && shown(R.id.merge_bar));
		later.remove(0).run();
		Screens.until("the new one asks", () -> !later.isEmpty());
		run(later);
		combines(true);
		press(R.id.merge_bar_both);
		assertEquals("k = 3; l = 2;\n", document().text().toString());
	}

	private static void run(List<Runnable> later) {
		while (!later.isEmpty()) {
			later.remove(0).run();
		}
	}

	// What Git has settled is Git's as long as its merge is open.
	@Test
	public void aSettledFileChangedOutsideHasGitsBarAlone()
			throws Exception {
		String marks = SHOWN.replace("<<<<<<< yours", "<<<<<<< sample");
		merge(new String[]{"Sun.frag", "first\n" + marks,
				"there\n" + marks, "here\n" + marks});
		start();
		press(R.id.merge_bar_yours);
		settle();
		document().replace(0, 0, Text.of("mine\n"));
		write(here, "Sun.frag", "other\n" + read("Sun.frag"));
		git().lookAgain(null);
		Screens.until("outside", () -> shown(R.id.conflict_bar));
		assertTrue(shown(R.id.merge_bar));
		assertFalse(shown(R.id.conflict_merge));
	}
}
