package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.eclipse.jgit.api.Git;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DiffPageTest {
	private static final String BEFORE = "void main() {\n\tfloat a = 1.;\n}\n";
	private static final String AFTER = "void main() {\n\tfloat a = 2.;\n}\n";

	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private AppCompatActivity activity;
	private ProjectHolds holds;
	private DrawerGit git;
	private OpenProject project;
	private File here;

	@Before
	public void openTheLibrary() throws Exception {
		forget();
		ShaderEditorApp.preferences.init(RuntimeEnvironment.getApplication());
		open();
		git.discarded.store().mkdirs();
		Discard.forget(git.discarded.store());
		ChangesTest.home(temporary.newFolder("home"));
		here = new File(git.library, "sky");
		Repo.delete(here);
		try (Git repository = Git.init().setDirectory(here).call()) {
			write("Sun.frag", BEFORE);
			write("Old.frag", "old");
			repository.add().addFilepattern(".").call();
			repository.commit().setMessage("Warmer sky").setSign(false)
					.setAuthor("a", "a@example.org")
					.setCommitter("a", "a@example.org").call();
		}
	}

	// Both belong to the process: nothing is left for the next test.
	@After
	public void forget() {
		ReflectionHelpers.setStaticField(CommitSheet.class, "committing", null);
		ReflectionHelpers.setStaticField(DiffPage.class, "reading", null);
		ReflectionHelpers.setStaticField(CommitsPage.class, "commits", null);
	}

	private void open() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		Projects projects = new Projects(activity);
		holds = new ProjectHolds(new ProjectHolds.Shared(projects, 0));
		project = null;
		git = DrawerGit.attach(activity, holds, new GitDrawer.Host() {
			@Override
			public void goTo(Level level) {
			}

			@Override
			public void relist() {
			}

			@Override
			public void readAgain() {
			}

			@Override
			public void edit(ProjectPath path) {
			}

			@Override
			public boolean isCodeCovered() {
				return false;
			}

			@Override
			public void buildAgain() {
			}

			@Override
			public CodeView code() {
				return null;
			}
		});
		projects.openLibrary(library -> {
			holds.hold(library.project());
			project = library.project();
		});
		until("the project opened", () -> project != null);
	}

	@Test
	public void aRowShowsTheLinesAndDiscardingCanBeTakenBack()
			throws Exception {
		write("Sun.frag", AFTER);
		write("Old.frag", "older");
		start();
		openRow(1);
		assertEquals("Sun.frag", title());
		assertEquals("changed since “Warmer sky”", subtitle());
		assertEquals("line 1: void main() {", row(0).getContentDescription());
		assertEquals("removed, line 2: \tfloat a = 1.;",
				row(1).getContentDescription());
		assertEquals("added, line 2: \tfloat a = 2.;",
				row(2).getContentDescription());
		assertEquals("-", text(row(1), R.id.git_sign));
		assertEquals("+", text(row(2), R.id.git_sign));
		// The tab as wide as in the editor.
		assertTrue(text(row(2), R.id.git_code).startsWith("  "));

		action().performClick();
		until("the message", () -> git.discarded.bar != null);
		assertEquals(BEFORE, read("Sun.frag"));
		assertNull(git.diff.dialog);
		until("the file left the list", () -> files().getChildCount() == 1);
		assertEquals("older", read("Old.frag"));
		until("said over the sheet", () -> shows(git.commit.dialog.getWindow()
				.getDecorView(), "Sun.frag is as in the last commit again"));

		press();
		until("back", () -> readNow("Sun.frag").equals(AFTER));
		until("the list has it again",
				() -> files().getChildCount() == 2);
		assertNull(Discard.kept(git.discarded.store()));
	}

	@Test
	public void theLastOneAndItsUndoOutliveTheScreen() throws Exception {
		write("Waves.frag", "waves");
		start();
		openRow(0);
		discardTheLast();
		until("told", () -> shows(activity.getWindow().getDecorView(),
				"Waves.frag is deleted"));
		// Another screen, or another process.
		git.destroy();
		open();
		until("offered again", () -> git.discarded.bar != null);
		press();
		until("back", () -> new File(here, "Waves.frag").exists());
		assertNull(Discard.kept(git.discarded.store()));
	}

	@Test
	public void aMessageThatWentForgetsWhatWasDiscarded() throws Exception {
		write("Sun.frag", AFTER);
		start();
		openRow(0);
		discardTheLast();
		git.discarded.bar.dismiss();
		git.destroy();
		assertNotNull(Discard.kept(git.discarded.store()));
		open();
		until("offered again", () -> git.discarded.bar != null);
		// As by its time running out.
		ReflectionHelpers.callInstanceMethod(git.discarded.bar, "dispatchDismiss",
				ReflectionHelpers.ClassParameter.from(int.class,
						com.google.android.material.snackbar.Snackbar.Callback
								.DISMISS_EVENT_TIMEOUT));
		until("forgotten", () -> Discard.kept(git.discarded.store()) == null);
	}

	@Test
	public void unsavedTextIsSavedShownAndBroughtBack() throws Exception {
		boolean[] loaded = {false};
		ProjectPath sun = ProjectPath.of("sky/Sun.frag");
		project.load(sun, BEFORE.length(), problem -> loaded[0] = true);
		until("the file loaded", () -> loaded[0]);
		project.document(sun).replace(0, 0, Text.of("// warm\n"));
		start();
		assertEquals("Changes in Sun.frag, not saved",
				open(0).getContentDescription());
		// The box beside it says the file alone, so that they differ.
		assertEquals("Sun.frag, not saved", files().getChildAt(0)
				.findViewById(R.id.git_file).getContentDescription());
		open(0).performClick();
		until("the lines", () -> git.diff.dialog != null &&
				list().getAdapter() != null);
		assertEquals("added, line 1: // warm",
				row(0).getContentDescription());
		discardTheLast();
		assertEquals(BEFORE, read("Sun.frag"));
		until("the editor follows", () -> project.document(sun) == null ||
				project.document(sun).text().toString().equals(BEFORE));
		press();
		until("back", () -> readNow("Sun.frag").equals("// warm\n" + BEFORE));
		until("the editor follows", () -> project.document(sun) == null ||
				project.document(sun).text().toString()
						.equals("// warm\n" + BEFORE));
	}

	@Test
	public void changedOutsideWhileShownNothingGoes() throws Exception {
		write("Sun.frag", AFTER);
		start();
		openRow(0);
		write("Sun.frag", "from outside");
		action().performClick();
		until("said", () -> note().contains("changed meanwhile") &&
				list().getAdapter() != null && action().getVisibility() ==
				View.VISIBLE);
		assertEquals("from outside", read("Sun.frag"));
		assertNull(git.discarded.bar);
	}

	@Test
	public void aRefusedUndoKeepsWhatWentAndASecondTapDoesNothing()
			throws Exception {
		write("Sun.frag", AFTER);
		start();
		openRow(0);
		discardTheLast();
		write("Sun.frag", "from outside");
		View first = git.discarded.bar.getView().findViewById(
				com.google.android.material.R.id.snackbar_action);
		first.performClick();
		first.performClick();
		until("refused", () -> git.discarded.bar != null &&
				shows(git.discarded.bar.getView(),
						"Not brought back: Sun.frag was changed meanwhile"));
		org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
				.idleFor(java.time.Duration.ofSeconds(2));
		boolean[] done = {false};
		git.projects.onLibrary(files -> null, p -> null, x -> done[0] = true);
		until("the queue", () -> done[0]);
		assertNotNull(Discard.kept(git.discarded.store()));
		assertEquals("from outside", read("Sun.frag"));
		write("Sun.frag", BEFORE);
		press();
		until("back", () -> readNow("Sun.frag").equals(AFTER));
	}

	@Test
	public void commitRightAfterTheLastDiscardSaysThereIsNothing()
			throws Exception {
		write("Sun.frag", AFTER);
		start();
		openRow(0);
		action().performClick();
		until("the sheet went", () -> git.commit.dialog == null);
		git.commit.start("sky");
		until("said", () -> shows(activity.getWindow().getDecorView(),
				"Nothing to commit"));
	}

	@Test
	public void aDeletedFileWithUnsavedTextIsNotOpened() throws Exception {
		boolean[] loaded = {false};
		ProjectPath sun = ProjectPath.of("sky/Sun.frag");
		project.load(sun, BEFORE.length(), problem -> loaded[0] = true);
		until("the file loaded", () -> loaded[0]);
		project.document(sun).replace(0, 0, Text.of("// warm\n"));
		Files.delete(new File(here, "Sun.frag").toPath());
		start();
		assertFalse(open(0).isClickable());
		assertFalse(new File(here, "Sun.frag").exists());
	}

	@Test
	public void aLineOfTwentyThousandCharactersIsDrawn() throws Exception {
		write("Sun.frag", "a".repeat(20_000) + "\n");
		start();
		openRow(0);
		View row = row(list().getAdapter().getCount() - 1);
		row.measure(View.MeasureSpec.makeMeasureSpec(1080,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		assertEquals(20_000, text(row, R.id.git_code).length());
		assertTrue(row.getMeasuredHeight() > 100);
	}

	@Test
	public void aPictureSaysThatItHasNoLines() throws Exception {
		Files.write(new File(here, "stars.png").toPath(),
				new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 1});
		start();
		openRow(0);
		assertEquals("Not text, so there are no lines to show", note());
		assertEquals(0, list().getAdapter().getCount());
		assertEquals(View.VISIBLE, action().getVisibility());
	}

	@Test
	public void aCommitItsFilesAndTheirLinesWithoutDiscard()
			throws Exception {
		write("Sun.frag", AFTER);
		git.commits.open("sky");
		until("the commits", () -> rows(git.commits.dialog) == 1);
		View first = view(git.commits.dialog.list(), 0);
		assertTrue(first.getContentDescription().toString()
				.startsWith("Warmer sky, a · today, "));
		first.performClick();
		until("its files", () -> rows(git.commits.dialog) == 2);
		assertEquals("Old.frag, new", view(git.commits.dialog.list(), 0)
				.getContentDescription());
		// Over a turn.
		git.destroy();
		open();
		until("the files again", () -> git.commits.dialog != null &&
				rows(git.commits.dialog) == 2);
		view(git.commits.dialog.list(), 1).performClick();
		until("the lines", () -> git.diff.dialog != null &&
				list().getAdapter() != null);
		assertEquals("new in “Warmer sky”", subtitle());
		assertEquals("added, line 1: void main() {",
				row(0).getContentDescription());
		assertEquals(View.GONE, action().getVisibility());
		git.diff.dialog.getOnBackPressedDispatcher().onBackPressed();
		until("back", () -> git.diff.dialog == null);
		git.commits.dialog.getOnBackPressedDispatcher().onBackPressed();
		assertEquals("Commits", text(git.commits.dialog.findViewById(
				R.id.git_page), R.id.git_page_title));
		git.commits.dialog.getOnBackPressedDispatcher().onBackPressed();
		assertNull(git.commits.dialog);
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xxhdpi")
	public void commitsComeAsTheListIsReadAndFitLargeAndSideways()
			throws Exception {
		RuntimeEnvironment.setFontScale(2);
		write("Sun.frag", AFTER);
		try (Git repository = Git.open(here)) {
			for (int i = 0; i < CommitsPage.PAGE + 5; ++i) {
				repository.commit().setMessage("a long title ".repeat(30))
						.setAllowEmpty(true).setSign(false)
						.setAuthor("a", "a@example.org")
						.setCommitter("a", "a@example.org").call();
			}
		}
		git.commits.open("sky");
		until("a piece", () -> rows(git.commits.dialog) == CommitsPage.PAGE);
		view(git.commits.dialog.list(), CommitsPage.PAGE - 1);
		until("the rest", () -> rows(git.commits.dialog) ==
				CommitsPage.PAGE + 6);
		view(git.commits.dialog.list(), 0).performClick();
		View page = git.commits.dialog.findViewById(R.id.git_page);
		TextView note = page.findViewById(R.id.git_page_note);
		until("its files", () -> "No file changed".contentEquals(
				note.getText()));
		page.measure(View.MeasureSpec.makeMeasureSpec(1920,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(1080,
						View.MeasureSpec.EXACTLY));
		page.layout(0, 0, 1920, 1080);
		assertTrue(git.commits.dialog.list().getHeight() > 200);
	}

	@Test
	public void cancelWhileReadingLeavesEverything() throws Exception {
		write("Sun.frag", AFTER);
		start();
		open(0).performClick();
		assertEquals("Cancel", action().getText().toString());
		action().performClick();
		assertNull(git.diff.dialog);
		boolean[] done = {false};
		git.projects.onLibrary(files -> null, p -> null, x -> done[0] = true);
		until("the queue", () -> done[0]);
		assertNull(git.diff.dialog);
		assertEquals(AFTER, read("Sun.frag"));
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xxhdpi")
	public void largeTextAndLandscapeKeepTheAction() throws Exception {
		RuntimeEnvironment.setFontScale(2);
		write("Sun.frag", AFTER);
		start();
		openRow(0);
		View page = git.diff.dialog.findViewById(R.id.git_page);
		page.measure(View.MeasureSpec.makeMeasureSpec(1920,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(1080,
						View.MeasureSpec.EXACTLY));
		page.layout(0, 0, 1920, 1080);
		assertTrue(list().getHeight() > 200);
		assertTrue(action().getBottom() <= 1080);
		assertTrue(action().getHeight() > 0);
	}

	private static int rows(PageDialog dialog) {
		return dialog.list().getAdapter() != null
				? dialog.list().getAdapter().getCount() : 0;
	}

	private View view(ListView list, int at) {
		return list.getAdapter().getView(at, null, new FrameLayout(activity));
	}

	private void start() {
		git.commit.start("sky");
		until("the sheet open", () -> git.commit.dialog != null);
	}

	private View open(int row) {
		return files().getChildAt(row).findViewById(R.id.git_open);
	}

	private void openRow(int row) {
		open(row).performClick();
		until("the lines", () -> git.diff.dialog != null &&
				list().getAdapter() != null);
	}

	// With the last change the sheet goes too. The message shown over it
	// goes with it, and there is none until the screen has its own.
	private void discardTheLast() {
		action().performClick();
		until("the sheet went", () -> git.commit.dialog == null);
		until("the message", () -> git.discarded.bar != null);
	}

	private void press() {
		Button button = git.discarded.bar.getView().findViewById(
				com.google.android.material.R.id.snackbar_action);
		button.performClick();
	}

	private ViewGroup files() {
		return git.commit.dialog.findViewById(R.id.git_files);
	}

	private ListView list() {
		return git.diff.dialog.list();
	}

	private Button action() {
		return git.diff.dialog.action();
	}

	private String note() {
		return git.diff.dialog.note().getText().toString();
	}

	private View row(int at) {
		return list().getAdapter().getView(at, null,
				new FrameLayout(activity));
	}

	private String title() {
		return text(git.diff.dialog.findViewById(R.id.git_page),
				R.id.git_page_title);
	}

	private String subtitle() {
		return text(git.diff.dialog.findViewById(R.id.git_page),
				R.id.git_page_subtitle);
	}

	private static String text(View in, int id) {
		return ((TextView) in.findViewById(id)).getText().toString();
	}

	private static boolean shows(View in, String text) {
		ArrayList<View> found = new ArrayList<>();
		in.findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
		return !found.isEmpty();
	}

	private String read(String path) throws Exception {
		return Files.readString(new File(here, path).toPath());
	}

	private String readNow(String path) {
		try {
			return read(path);
		} catch (Exception e) {
			return "";
		}
	}

	private void write(String path, String text) throws Exception {
		File file = new File(here, path);
		file.getParentFile().mkdirs();
		Files.writeString(file.toPath(), text);
	}
}
