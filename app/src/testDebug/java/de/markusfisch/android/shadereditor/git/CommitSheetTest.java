package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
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
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class CommitSheetTest {
	private static final ProjectPath SUN = ProjectPath.of("sky/Sun.frag");

	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private ActivityController<AppCompatActivity> controller;
	private AppCompatActivity activity;
	private ProjectHolds holds;
	private DrawerGit git;
	private OpenProject project;
	private File here;
	private int relisted;

	@Before
	public void openTheLibrary() throws Exception {
		// One left by a test that failed would stop all others.
		ReflectionHelpers.setStaticField(CommitSheet.class, "committing", null);
		open();
		ChangesTest.home(temporary.newFolder("home"));
		here = new File(git.library, "sky");
		Repo.delete(here);
		try (Git repository = Git.init().setDirectory(here).call()) {
			write("Sun.frag", "void main() {}\n");
			write("Old.frag", "old");
			repository.add().addFilepattern(".").call();
			repository.commit().setMessage("first").setSign(false)
					.setAuthor("a", "a@example.org")
					.setCommitter("a", "a@example.org").call();
		}
	}

	private void open() {
		open(null);
	}

	private void open(Bundle state) {
		controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = (state == null ? controller.setup() : controller.setup(state))
				.get();
		Projects projects = new Projects(activity);
		holds = new ProjectHolds(new ProjectHolds.Shared(projects, 0));
		project = null;
		git = DrawerGit.attach(activity, holds, new GitDrawer.Host() {
			@Override
			public void goTo(Level level) {
			}

			@Override
			public void relist() {
				++relisted;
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
		// As the editor holds it.
		projects.openLibrary(library -> {
			holds.hold(library.project());
			project = library.project();
		});
		until("the project opened", () -> project != null);
	}

	@Test
	public void aCommitFromTheFirstLookToTheLine() throws Exception {
		write("Waves.frag", "waves");
		write("Old.frag", "older");
		start();
		assertEquals("Old.frag, changed", box(0).getContentDescription());
		assertEquals("Waves.frag, new", box(1).getContentDescription());
		View commit = view(R.id.git_commit);
		assertFalse(commit.isEnabled());
		type(R.id.git_message, "Warmer sky");
		assertFalse("nobody is named", commit.isEnabled());
		type(R.id.git_name, "anna");
		type(R.id.git_mail, "anna@example.org");
		assertTrue(commit.isEnabled());
		box(0).performClick();
		box(1).performClick();
		assertFalse("nothing is chosen", commit.isEnabled());
		box(1).performClick();
		commit.performClick();
		until("the sheet closed", () -> git.commit.dialog == null);
		assertEquals(1, relisted);
		assertEquals("Warmer sky\n", last().getFullMessage());
		assertEquals("anna", last().getAuthorIdent().getName());

		// What was left out is still there, and who commits is known.
		start();
		assertEquals("Old.frag, changed", box(0).getContentDescription());
		assertEquals(View.GONE, view(R.id.git_who).getVisibility());
		assertEquals("Author: anna, anna@example.org",
				((TextView) view(R.id.git_author)).getText().toString());
		cancel();
	}

	@Test
	public void whoWasTypedOutlastsTheProcess() throws Exception {
		write("Waves.frag", "waves");
		start();
		type(R.id.git_name, "anna");
		type(R.id.git_mail, "anna@");

		Bundle state = new Bundle();
		controller.saveInstanceState(state);
		git.destroy();
		EndedProcess.end();
		open(state);

		until("the sheet again", () -> git.commit.dialog != null);
		assertEquals("anna", text(R.id.git_name));
		assertEquals("anna@", text(R.id.git_mail));
		assertEquals(View.VISIBLE, view(R.id.git_who).getVisibility());
		cancel();
	}

	@Test
	public void unsavedTextIsLeftOutOrSaved() throws Exception {
		boolean[] loaded = {false};
		project.load(SUN, 15, problem -> loaded[0] = true);
		until("the file loaded", () -> loaded[0]);
		project.document(SUN).replace(0, 0, Text.of("// warm\n"));
		ProjectPath other = ProjectPath.of("else.frag");
		write("../else.frag", "else");
		loaded[0] = false;
		project.load(other, 4, problem -> loaded[0] = true);
		until("the file loaded", () -> loaded[0]);
		project.document(other).replace(0, 0, Text.of("x"));

		start();
		assertEquals(1, files().getChildCount());
		assertEquals("Sun.frag, not saved", box(0).getContentDescription());
		assertFalse(box(0).isEnabled());
		type(R.id.git_message, "Warm");
		type(R.id.git_name, "anna");
		type(R.id.git_mail, "anna@example.org");
		assertFalse(view(R.id.git_commit).isEnabled());
		files().getChildAt(0).findViewById(R.id.git_save).performClick();
		until("Sun.frag saved", () -> "Sun.frag, changed".contentEquals(
				box(0).getContentDescription()));
		assertTrue(view(R.id.git_commit).isEnabled());
		assertEquals("// warm\nvoid main() {}\n",
				Files.readString(new File(here, "Sun.frag").toPath()));
		// Of the other folder nothing is saved, and the editor goes on.
		assertTrue(project.unsaved().contains(other));
		assertFalse(project.closed());
		cancel();
		project.save(true, saved -> loaded[0] = false);
		until("the save", () -> !loaded[0]);
	}

	@Test
	public void aHalfWrittenMessageOutlivesTheSheetAndTheScreen()
			throws Exception {
		write("Waves.frag", "waves");
		start();
		type(R.id.git_message, "Warmer");
		type(R.id.git_name, "an");
		box(0).performClick();
		// Another screen of the same process, as after a new text size.
		git.commit.dialog.dismiss();
		git.commit.dialog = null;
		git.commit.show();
		assertEquals("Warmer", text(R.id.git_message));
		assertEquals("an", text(R.id.git_name));
		assertFalse(box(0).isChecked());
		cancel();
		// All that is left is what the repository holds.
		start();
		assertEquals("Warmer", text(R.id.git_message));
		cancel();
	}

	@Test
	public void filesChangedMeanwhileAreShownAgain() throws Exception {
		write("Waves.frag", "waves");
		start();
		type(R.id.git_message, "Waves");
		type(R.id.git_name, "anna");
		type(R.id.git_mail, "anna@example.org");
		write("Waves.frag", "other waves");
		view(R.id.git_commit).performClick();
		until("the problem shown", () -> view(R.id.git_commit_problem).getVisibility() ==
				View.VISIBLE);
		assertEquals("first", last().getFullMessage());
		view(R.id.git_commit).performClick();
		until("the sheet closed", () -> git.commit.dialog == null);
		assertEquals("Waves\n", last().getFullMessage());
	}

	// The sheet is swept away right after Commit.
	@Test
	public void theReasonIsSaidAfterTheSheetWent() throws Exception {
		write("Waves.frag", "waves");
		start();
		fill();
		write("Waves.frag", "other waves");
		CountDownLatch wait = hold();
		view(R.id.git_commit).performClick();
		cancel();
		assertEquals("Committing…", bar());
		wait.countDown();
		until("the commit ended", () -> relisted > 0);
		assertNull(git.commit.bar);
		until("why it was not committed", () -> shows("Not committed: files changed meanwhile. " +
				"Look at the list again"));
	}

	@Test
	public void whatIsTypedWhileItCommitsIsNoDraft() throws Exception {
		write("Waves.frag", "waves");
		start();
		fill();
		CountDownLatch wait = hold();
		view(R.id.git_commit).performClick();
		assertEquals("Committing…", text(R.id.git_commit));
		for (int field : new int[]{R.id.git_message, R.id.git_name,
				R.id.git_mail}) {
			assertFalse(view(field).isEnabled());
		}
		// The keyboard may have sent it before the field closed.
		type(R.id.git_message, "Waves.");
		wait.countDown();
		until("the sheet closed", () -> git.commit.dialog == null);
		boolean[] done = {false};
		git.projects.onLibrary(files -> null, p -> null, x -> done[0] = true);
		until("the queue of the projects", () -> done[0]);
		assertEquals("", Changes.draft(here));
	}

	// Deleted by another app under unsaved text.
	@Test
	public void aDeletedFileWithUnsavedTextSaysDeleted() throws Exception {
		boolean[] loaded = {false};
		project.load(SUN, 15, problem -> loaded[0] = true);
		until("the file loaded", () -> loaded[0]);
		project.document(SUN).replace(0, 0, Text.of("// warm\n"));
		Files.delete(new File(here, "Sun.frag").toPath());
		write("Waves.frag", "waves");
		start();
		fill();
		assertEquals("Sun.frag, deleted, not saved",
				box(0).getContentDescription());
		assertFalse(box(0).isChecked());
		// Ticked by hand it stays so when the list is read again.
		box(0).performClick();
		write("Waves.frag", "other waves");
		view(R.id.git_commit).performClick();
		until("the problem shown", () -> view(R.id.git_commit_problem).getVisibility() ==
				View.VISIBLE);
		assertTrue(box(0).isChecked());
		box(0).performClick();
		view(R.id.git_commit).performClick();
		until("the sheet closed", () -> git.commit.dialog == null);
		try (Git repository = Git.open(here)) {
			assertNotNull(repository.getRepository()
					.resolve("HEAD:Sun.frag"));
			assertNotNull(repository.getRepository()
					.resolve("HEAD:Waves.frag"));
		}
	}

	@Test
	public void nothingChangedOpensNoSheet() {
		git.commit.start("sky");
		assertEquals("Looking for changes in sky…", bar());
		until("nothing to commit", () -> relisted > 0);
		assertNull(git.commit.bar);
		assertNull(git.commit.dialog);
		// And it can be asked again.
		git.commit.start("sky");
		until("nothing to commit again", () -> relisted > 1);
	}

	@Test
	public void manyFilesComeAFewAtATime() throws Exception {
		for (int i = 0; i < 5000; ++i) {
			write("many/" + i + ".frag", "" + i);
		}
		start();
		assertEquals(20, files().getChildCount());
		CompoundButton all = (CompoundButton) view(R.id.git_all);
		assertEquals("All files (5000)", all.getText().toString());
		all.performClick();
		assertFalse(box(19).isChecked());
		view(R.id.git_more).performClick();
		assertEquals(120, files().getChildCount());
		assertFalse(box(119).isChecked());
		box(119).performClick();
		type(R.id.git_message, "One");
		type(R.id.git_name, "anna");
		type(R.id.git_mail, "anna@example.org");
		assertTrue(view(R.id.git_commit).isEnabled());
		cancel();
	}

	// The smallest screen at the largest text: the button is there, and all
	// else can be scrolled to.
	@Test
	@Config(qualifiers = "w360dp-h640dp-xhdpi")
	public void theButtonStaysAtLargeText() throws Exception {
		RuntimeEnvironment.setFontScale(2);
		open();
		write("Waves.frag", "waves");
		write("a folder with a long name/and a file with one.frag", "x");
		start();
		View content = (View) view(R.id.git_commit).getParent();
		int width = 720;
		// With the keyboard open.
		int height = 700;
		content.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.AT_MOST));
		content.layout(0, 0, width, content.getMeasuredHeight());
		View commit = view(R.id.git_commit);
		assertTrue(commit.getBottom() <= height);
		assertTrue(commit.getHeight() >= 96);
		View scroll = ((ViewGroup) content).getChildAt(0);
		assertTrue("no room is left", scroll.getHeight() > 200);
		assertTrue(((ViewGroup) scroll).getChildAt(0).getHeight() >
				scroll.getHeight());
		cancel();
	}

	// Sideways, at the largest text, what a keyboard leaves is lower than
	// the field and the button: the button scrolls with the rest.
	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xhdpi")
	public void theFieldShowsSidewaysAboveAKeyboard() throws Exception {
		RuntimeEnvironment.setFontScale(2);
		open();
		write("Waves.frag", "waves");
		start();
		View commit = view(R.id.git_commit);
		ViewGroup content = (ViewGroup) commit.getParent();
		View field = view(R.id.git_message);
		assertTrue(field.requestFocus());
		lay(content, 1280, 170);
		ViewGroup scroll = (ViewGroup) content.getChildAt(0);
		Rect at = new Rect(0, 0, field.getWidth(), field.getHeight());
		content.offsetDescendantRectToMyCoords(field, at);
		assertTrue(field.getHeight() > 0);
		assertTrue("the field is cut: " + at, at.top >= 0 &&
				at.bottom <= content.getHeight());
		assertTrue("the button does not scroll",
				commit.getParent() == scroll.getChildAt(0));
		// Where there is room again, it stays below.
		lay(content, 1280, 700);
		assertTrue(commit.getParent() == content);
		cancel();
	}

	private static void lay(View view, int width, int height) {
		view.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.AT_MOST));
		view.layout(0, 0, width, view.getMeasuredHeight());
	}

	private void fill() {
		type(R.id.git_message, "Waves");
		type(R.id.git_name, "anna");
		type(R.id.git_mail, "anna@example.org");
	}

	// The projects' queue waits until it is let go on.
	private CountDownLatch hold() {
		CountDownLatch wait = new CountDownLatch(1);
		git.projects.onLibrary(files -> {
			try {
				wait.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			return null;
		}, problem -> null, done -> {
		});
		return wait;
	}

	// What the bar says that stands in for the sheet.
	private String bar() {
		return ((TextView) git.commit.bar.getView().findViewById(
				com.google.android.material.R.id.snackbar_text)).getText()
				.toString();
	}

	// Whether the screen under the sheet says text.
	private boolean shows(String text) {
		ArrayList<View> found = new ArrayList<>();
		activity.getWindow().getDecorView().findViewsWithText(found, text,
				View.FIND_VIEWS_WITH_TEXT);
		return !found.isEmpty();
	}

	private void start() {
		git.commit.start("sky");
		until("the sheet open", () -> git.commit.dialog != null);
		assertNull(git.commit.bar);
	}

	// Told by a message to the main thread.
	private void cancel() {
		git.commit.dialog.cancel();
		until("the sheet closed", () -> git.commit.dialog == null);
	}

	private View view(int id) {
		return git.commit.dialog.findViewById(id);
	}

	private ViewGroup files() {
		return (ViewGroup) view(R.id.git_files);
	}

	private CompoundButton box(int row) {
		return files().getChildAt(row).findViewById(R.id.git_file);
	}

	private void type(int id, String text) {
		((TextView) view(id)).setText(text);
	}

	private String text(int id) {
		return ((TextView) view(id)).getText().toString();
	}

	private RevCommit last() throws Exception {
		try (Git repository = Git.open(here)) {
			return repository.log().call().iterator().next();
		}
	}

	private void write(String path, String text) throws Exception {
		File file = new File(here, path);
		file.getParentFile().mkdirs();
		Files.writeString(file.toPath(), text);
	}
}
