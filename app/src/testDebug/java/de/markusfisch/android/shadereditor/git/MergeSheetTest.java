package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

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
import org.robolectric.shadows.ShadowPausedLooper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class MergeSheetTest {
	private static final ProjectPath SUN = ProjectPath.of("sky/Sun.frag");

	@Rule
	public final FreshLines lines = new FreshLines();

	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private ActivityController<AppCompatActivity> controller;
	private AppCompatActivity activity;
	private DrawerGit git;
	private ProjectHolds holds;
	private ProjectHolds.Shared shared;
	private OpenProject project;
	private File served;
	private File there;
	private File here;

	@Before
	public void changeBothSides() throws Exception {
		open();
		ChangesTest.home(temporary.newFolder("home"));
		Changes.keep(new Changes.Author("anna", "anna@example.org"));
		served = temporary.newFolder("sky.git");
		Git.init().setBare(true).setDirectory(served).call().close();
		there = temporary.newFolder("there");
		here = new File(git.library, "sky");
		Repo.delete(here);
		Git.cloneRepository().setURI(served.toURI().toString())
				.setDirectory(there).call().close();
		write(there, "Sun.frag", "sun\n");
		write(there, "Rain.frag", "rain\n");
		publish("First");
		Git.cloneRepository().setURI(served.toURI().toString())
				.setDirectory(here).call().close();
		write(there, "Sun.frag", "sun there\n");
		write(there, "Star.frag", "star\n");
		assertTrue(new File(there, "Rain.frag").delete());
		publish("Pulsing sun");
		write(here, "Sun.frag", "sun here\n");
		write(here, "Rain.frag", "rain here\n");
		Changes.commit(here, Changes.look(here, Set.of()).files(),
				"Warmer sky", new Changes.Author("anna", "anna@example.org"));
	}

	@After
	public void close() {
		// The merge that is shown belongs to the process.
		if (git.merge.dialog != null) {
			git.merge.dialog.cancel();
			until(() -> git.merge.dialog == null);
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
		shared = new ProjectHolds.Shared(projects, 0);
		holds = new ProjectHolds(shared);
		project = null;
		attach();
		// As the editor holds it.
		projects.openLibrary(library -> {
			holds.hold(library.project());
			project = library.project();
		});
		until(() -> project != null);
	}

	private void attach() {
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
	}

	// As a screen ends that another follows, which comes then.
	private void leave() {
		holds.end();
		git.destroy();
		assertNull(DrawerGit.screen);
	}

	private void comeBack() {
		holds = new ProjectHolds(shared);
		attach();
	}

	@Test
	public void turnedWhileItFetchesItGoesOn() throws Exception {
		git.pull.start("sky");
		leave();
		comeBack();
		until(() -> git.merge.dialog != null);
		assertTrue(new File(here, ".git/MERGE_HEAD").exists());
		git.merge.dialog.cancel();
		until(() -> git.merge.dialog == null);
		git.pull.start("sky");
		said("Not pulled: a merge is open", null);
	}

	// Nobody is there from the fetch to the merge: the next screen shows it.
	@Test
	public void awayWhileItMergesTheSheetIsThereOnReturn() throws Exception {
		git.pull.start("sky");
		leave();
		File index = new File(here, ".git/index.lock");
		until(() -> new File(here, ".git/MERGE_HEAD").exists() &&
				!index.exists() && shadowOf(Looper.getMainLooper()).isIdle());
		comeBack();
		until(() -> git.merge.dialog != null);
		assertEquals("open", text(row(0), R.id.conflict_state));
	}

	@Test
	public void whatWasTypedMeanwhileIsAskedAbout() throws Exception {
		git.pull.start("sky");
		until(() -> git.merge.dialog != null);
		// The sheet has not seen it yet.
		write(here, "Rain.frag", "an hour of work\n");
		button(0, R.id.conflict_yours).performClick();
		until(() -> button(0, R.id.conflict_yours).isEnabled());
		assertEquals("Not merged: files changed meanwhile. Look at the list " +
				"again", text(R.id.git_merge_problem));
		assertEquals("open", text(row(0), R.id.conflict_state));
		assertEquals("an hour of work\n", read("Rain.frag"));

		button(0, R.id.conflict_yours).performClick();
		assertTrue(git.merge.asks.isShowing());
		git.merge.asks.getButton(DialogInterface.BUTTON_NEGATIVE)
				.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals("an hour of work\n", read("Rain.frag"));
		button(0, R.id.conflict_yours).performClick();
		git.merge.asks.getButton(DialogInterface.BUTTON_NEUTRAL)
				.performClick();
		until(() -> "merged".equals(text(row(0), R.id.conflict_state)));
		assertEquals("an hour of work\n", read("Rain.frag"));
		button(0, R.id.conflict_yours).performClick();
		git.merge.asks.getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		until(() -> "decided".equals(text(row(0), R.id.conflict_state)));
		assertEquals("rain here\n", read("Rain.frag"));
	}

	@Test
	public void aFileRenamedAfterTheLookIsShownBeforeTheCommit()
			throws Exception {
		git.pull.start("sky");
		until(() -> git.merge.dialog != null);
		choose(0, R.id.conflict_yours);
		choose(1, R.id.conflict_yours);
		assertTrue(new File(here, "Star.frag").renameTo(
				new File(here, "Moon.frag")));
		RevCommit mine = last(here);
		view(R.id.git_commit).performClick();
		until(() -> ((ViewGroup) view(R.id.git_conflicts))
				.getChildCount() == 3 && view(R.id.git_abort).isEnabled());
		assertEquals(mine, last(here));
		assertEquals("Star.frag", text(row(2), R.id.conflict_file));
		assertEquals("deleted", text(row(2), R.id.conflict_state));
		assertFalse(button(2, R.id.conflict_yours).isShown());
		assertEquals(View.VISIBLE,
				view(R.id.git_merge_problem).getVisibility());
		view(R.id.git_commit).performClick();
		said("Merged: 2 commits to push", null);
	}

	@Test
	public void whoCommitsIsAskedWhereNobodyIsKnown() throws Exception {
		git.pull.start("sky");
		until(() -> git.merge.dialog != null);
		assertEquals(View.GONE, view(R.id.git_who).getVisibility());
		git.merge.dialog.cancel();
		until(() -> git.merge.dialog == null);
		Changes.keep(new Changes.Author("", ""));
		git.merge.start("sky");
		until(() -> git.merge.dialog != null);
		choose(0, R.id.conflict_yours);
		choose(1, R.id.conflict_yours);
		assertEquals(View.VISIBLE, view(R.id.git_who).getVisibility());
		assertFalse(view(R.id.git_commit).isEnabled());
		((TextView) view(R.id.git_name)).setText("ben");
		assertFalse(view(R.id.git_commit).isEnabled());
		((TextView) view(R.id.git_mail)).setText("ben@example.org");
		view(R.id.git_commit).performClick();
		said("Merged: 2 commits to push", null);
		assertEquals("ben", last(here).getAuthorIdent().getName());
		assertEquals("ben", Changes.author().name());
	}

	@Test
	public void whoWasTypedOutlastsTheProcess() throws Exception {
		Changes.keep(new Changes.Author("", ""));
		git.pull.start("sky");
		until(() -> git.merge.dialog != null);
		((TextView) view(R.id.git_name)).setText("ben");
		((TextView) view(R.id.git_mail)).setText("ben@");

		Bundle state = new Bundle();
		controller.saveInstanceState(state);
		leave();
		EndedProcess.end();
		open(state);

		until(() -> git.merge.dialog != null);
		assertEquals("ben", text(R.id.git_name));
		assertEquals("ben@", text(R.id.git_mail));
	}

	// Closed while it commits, only the message is left to say why not.
	@Test
	public void theReasonIsNeverEmpty() {
		for (Repo.Problem problem : new Repo.Problem[]{
				Repo.Problem.CHANGED, Repo.Problem.NO_STORAGE,
				Repo.Problem.NO_REPOSITORY}) {
			String reason = MergeSheet.reason(activity,
					new Repo.Failure(problem, null));
			assertTrue(problem.name(), reason != null && !reason.isBlank());
		}
		for (Repo.Problem problem : new Repo.Problem[]{
				Repo.Problem.FILE_AND_FOLDER, Repo.Problem.SUBMODULE,
				Repo.Problem.IN_PLACE_OF_FOLDER}) {
			String reason = MergeSheet.reason(activity,
					new Repo.Failure(problem, new IOException("lib")));
			assertTrue(reason, reason.contains("lib") &&
					reason.contains("again"));
		}
	}

	@Test
	public void fromAPushThatIsBehindToOneThatHasBoth() throws Exception {
		git.pull.push("sky");
		said("Not pushed: origin and this phone both have new commits. Your " +
				"commits stay here.", "Pull and push");
		until(() -> git.merge.dialog != null);

		assertTrue(text(R.id.git_tip_phone).startsWith(
				"Yours\nWarmer sky · "));
		assertTrue(text(R.id.git_tip_there).contains("\nPulsing sun · "));
		assertEquals("1 more file, merged by Git",
				text(R.id.git_merged_files));
		view(R.id.git_merged_files).performClick();
		assertEquals("Star.frag", text(R.id.git_merged_names));
		assertEquals("Rain.frag", text(row(0), R.id.conflict_file));
		assertEquals("open", text(row(0), R.id.conflict_state));
		assertEquals("Keep it\nchanged on this phone",
				text(row(0), R.id.conflict_yours));
		assertTrue(text(row(0), R.id.conflict_theirs).startsWith(
				"Delete it\ndeleted at "));
		assertTrue(text(row(1), R.id.conflict_yours).startsWith("Yours\n"));
		assertFalse(view(R.id.git_commit).isEnabled());
		assertFalse(view(R.id.git_commit_push).isEnabled());
		assertEquals(View.GONE, view(R.id.git_message_box).getVisibility());

		choose(0, R.id.conflict_yours);
		assertEquals("decided", text(row(0), R.id.conflict_state));
		assertFalse(view(R.id.git_commit_push).isEnabled());
		choose(1, R.id.conflict_theirs);
		choose(1, R.id.conflict_yours);
		assertFalse(button(1, R.id.conflict_theirs).isChecked());
		assertTrue(text(R.id.git_message).startsWith("Merge branch '"));
		view(R.id.git_commit_push).performClick();
		said("Merged and pushed", null);
		assertNull(git.merge.dialog);
		RevCommit merge = last(served);
		assertEquals(2, merge.getParentCount());
		assertEquals(last(here), merge);
		assertEquals("sun here\n", read("Sun.frag"));
		assertEquals("star\n", read("Star.frag"));
	}

	@Test
	public void whatIsOpenIsFoundAgainAndCanBeAborted() throws Exception {
		git.pull.start("sky");
		until(() -> git.merge.dialog != null);
		choose(0, R.id.conflict_theirs);
		((TextView) view(R.id.git_message)).setText("Half");
		git.merge.dialog.cancel();
		until(() -> git.merge.dialog == null);

		// The line under the path, where nothing is kept but the repository.
		TextView action = line();
		until(() -> "Continue merge".contentEquals(line(action).getText()));
		action.performClick();
		until(() -> git.merge.dialog != null);
		assertTrue(button(0, R.id.conflict_theirs).isChecked());
		assertEquals("Half", text(R.id.git_message));
		git.merge.dialog.cancel();
		until(() -> git.merge.dialog == null);

		git.pull.start("sky");
		said("Not pulled: a merge is open", "Merge…");
		until(() -> git.merge.dialog != null);
		git.merge.dialog.cancel();
		until(() -> git.merge.dialog == null);
		git.commit.start("sky");
		until(() -> git.merge.dialog != null);

		// Another screen of the same process.
		git.merge.dialog.dismiss();
		git.merge.dialog = null;
		git.merge.show();
		view(R.id.git_abort).performClick();
		git.merge.asks.getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		said("Merge aborted", null);
		assertNull(git.merge.dialog);
		assertEquals("sun here\n", read("Sun.frag"));
		assertEquals("rain here\n", read("Rain.frag"));
		assertFalse(new File(here, "Star.frag").exists());
		until(() -> "Push".contentEquals(line(action).getText()));
	}

	@Test
	public void unsavedTextStopsItAndIsNotLost() throws Exception {
		boolean[] loaded = {false};
		project.load(SUN, 9, problem -> loaded[0] = true);
		until(() -> loaded[0]);
		project.document(SUN).replace(0, 0, Text.of("// typed\n"));
		git.pull.start("sky");
		said("Not pulled: Sun.frag has unsaved text", null);
		assertEquals("sun here\n", read("Sun.frag"));
		assertTrue(project.unsaved().contains(SUN));
		assertFalse(new File(here, ".git/MERGE_HEAD").exists());
		project.save(true, saved -> loaded[0] = false);
		until(() -> !loaded[0]);
	}

	@Test
	public void whatFitsTogetherAsksNothing() throws Exception {
		write(here, "Sun.frag", "sun\n");
		write(here, "Rain.frag", "rain\n");
		write(here, "Moon.frag", "moon\n");
		Changes.commit(here, Changes.look(here, Set.of()).files(), "Moon",
				new Changes.Author("anna", "anna@example.org"));
		git.pull.start("sky");
		said("Pulled and merged: 3 files changed", null);
		assertNull(git.merge.dialog);
		assertEquals("moon\n", read("Moon.frag"));
		assertEquals("sun there\n", read("Sun.frag"));
	}

	// The smallest screen at the largest text: the buttons are there, and
	// all else can be scrolled to.
	@Test
	@Config(qualifiers = "w360dp-h640dp-xhdpi")
	public void theButtonsStayAtLargeText() throws Exception {
		RuntimeEnvironment.setFontScale(2);
		open();
		git.merge.dialog = null;
		git.pull.start("sky");
		until(() -> git.merge.dialog != null);
		View buttons = (View) view(R.id.git_commit).getParent();
		View content = (View) buttons.getParent();
		content.measure(View.MeasureSpec.makeMeasureSpec(720,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(1000,
						View.MeasureSpec.AT_MOST));
		content.layout(0, 0, 720, content.getMeasuredHeight());
		assertTrue(buttons.getBottom() <= 1000);
		assertTrue(view(R.id.git_next).getHeight() >= 96);
		View phone = (View) row(0).findViewById(R.id.conflict_yours_card);
		View other = (View) row(0).findViewById(R.id.conflict_theirs_card);
		assertTrue("one under another", other.getTop() >= phone.getBottom());
		assertEquals(phone.getWidth(), other.getWidth());
		View scroll = ((ViewGroup) content).getChildAt(0);
		assertTrue("no room is left", scroll.getHeight() > 200);
	}

	// The message shown next is text; its action, if any, is clicked.
	private void said(String text, String action) {
		ViewGroup root = activity.findViewById(android.R.id.content);
		until(() -> {
			View bar = root.getRootView().findViewById(
					com.google.android.material.R.id.snackbar_text);
			if (bar == null || !bar.isShown() ||
					!text.contentEquals(((TextView) bar).getText())) {
				return false;
			}
			if (action != null) {
				TextView button = ((View) bar.getParent()).findViewById(
						com.google.android.material.R.id.snackbar_action);
				assertEquals(action, button.getText().toString());
				button.performClick();
			}
			return true;
		});
	}

	private TextView line() {
		return LayoutInflater.from(activity)
				.inflate(R.layout.navigation_path, null)
				.findViewById(R.id.navigation_line_action);
	}

	private TextView line(TextView action) {
		RepoLines.put("sky", "https://github.com/anna/sky");
		git.decorate(Level.folder(git.projects.libraryKey(), "sky"),
				new Listing("sky", null, false, false, Listing.Bar.NEW, null,
						List.of(), null), new TextView(activity), action);
		return action;
	}

	private void choose(int row, int side) {
		button(row, side).performClick();
		until(() -> button(row, side).isEnabled());
		assertTrue(button(row, side).isChecked());
	}

	private CompoundButton button(int row, int side) {
		return row(row).findViewById(side);
	}

	private View row(int row) {
		return ((ViewGroup) view(R.id.git_conflicts)).getChildAt(row);
	}

	private View view(int id) {
		return git.merge.dialog.findViewById(id);
	}

	private String text(int id) {
		return ((TextView) view(id)).getText().toString();
	}

	private static String text(View in, int id) {
		return ((TextView) in.findViewById(id)).getText().toString();
	}

	private String read(String path) throws Exception {
		return Files.readString(new File(here, path).toPath());
	}

	private static void write(File folder, String path, String text)
			throws Exception {
		Files.writeString(new File(folder, path).toPath(), text);
	}

	private void publish(String message) throws Exception {
		try (Git author = Git.open(there)) {
			author.add().addFilepattern(".").call();
			author.add().setUpdate(true).addFilepattern(".").call();
			author.commit().setMessage(message).setSign(false)
					.setAuthor("a", "a@example.org")
					.setCommitter("a", "a@example.org").call();
			author.push().call();
		}
	}

	private static RevCommit last(File folder) throws Exception {
		try (Git repository = Git.open(folder)) {
			return repository.log().call().iterator().next();
		}
	}

	// Runs what is posted to the main thread, as it comes.
	private static void until(BooleanSupplier happened) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				shadowOf(Looper.getMainLooper());
		while (!happened.getAsBoolean()) {
			main.poll(20_000);
			assertFalse("nothing comes any more", main.isIdle());
			main.runOneTask();
		}
	}
}
