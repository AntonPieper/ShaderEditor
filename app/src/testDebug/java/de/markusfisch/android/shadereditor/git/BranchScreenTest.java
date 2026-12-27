package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.DialogInterface;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import android.os.Looper;
import java.time.Duration;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import com.google.android.material.snackbar.Snackbar;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.CodeView;

/** Making and changing branches by the sheet. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class BranchScreenTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final FreshLines lines = new FreshLines();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private AppCompatActivity activity;
	private Projects projects;
	private DrawerGit git;
	private File sky;
	private TextView line;
	private TextView action;

	@Before
	public void open() throws Exception {
		ReflectionHelpers.setStaticField(CommitSheet.class, "committing", null);
		ReflectionHelpers.setStaticField(BranchSheet.class, "shown", null);
		ReflectionHelpers.setStaticField(BranchSheet.class, "naming", null);
		ReflectionHelpers.setStaticField(BranchSheet.class, "refused", null);
		ReflectionHelpers.setStaticField(BranchSheet.class, "changing", false);
		ReflectionHelpers.setStaticField(BranchSheet.class, "gone", null);
		ReflectionHelpers.setStaticField(BranchSheet.class, "asked", null);
		FS.DETECTED.setUserHome(temporary.getRoot());
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		projects = new Projects(activity);
		git = attach();
		ChangesTest.home(temporary.newFolder("home"));
		sky = new File(git.library, "sky");
		Repo.delete(sky);
		sky.mkdirs();
		boolean[] opened = {false};
		projects.openLibrary(library -> {
			library.project().close();
			opened[0] = true;
		});
		until("the library", () -> opened[0]);
		try (Git repository = Git.init().setInitialBranch("main")
				.setDirectory(sky).call()) {
			write("sky.glsl", "main");
			commit(repository, "first");
			repository.checkout().setCreateBranch(true).setName("glow").call();
			write("sky.glsl", "glow");
			commit(repository, "glow");
			repository.checkout().setName("main").call();
		}
		View drawer = activity.getLayoutInflater()
				.inflate(R.layout.navigation_path, null);
		line = drawer.findViewById(R.id.navigation_subtitle);
		action = drawer.findViewById(R.id.navigation_line_action);
	}

	@After
	public void close() throws Exception {
		// The merge that is shown belongs to the process.
		if (git.merge.dialog != null) {
			git.merge.dialog.cancel();
			until("no merge", () -> git.merge.dialog == null);
		}
		git.destroy();
		// What is open belongs to the process too, and would open again
		// in a later test.
		for (String name : List.of("shown", "naming", "refused", "asked",
				"gone")) {
			ReflectionHelpers.setStaticField(BranchSheet.class, name, null);
		}
	}

	@Test
	public void aNewBranchIsMadeByItsNameAndOneTakenIsSaid()
			throws Exception {
		open("sky");
		assertEquals(List.of("glow", "main"), rows());

		git.branches.sheet.findViewById(R.id.git_branch_new).performClick();
		EditText name = git.branches.dialog.findViewById(
				R.id.git_branch_name);
		View make = git.branches.dialog.getButton(
				DialogInterface.BUTTON_POSITIVE);
		assertFalse(make.isEnabled());
		name.setText("glow");
		assertFalse(make.isEnabled());
		name.setText("blue waves");
		assertTrue(make.isEnabled());

		// A turn keeps what was typed.
		git.destroy();
		git = attach();
		until("asked again", () -> git.branches.dialog != null);
		assertEquals("blue waves", ((EditText) git.branches.dialog
				.findViewById(R.id.git_branch_name)).getText().toString());

		git.branches.dialog.getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		until("on it", () -> "blue-waves".equals(Repo.branch(sky)) &&
				git.branches.sheet == null);
	}

	@Test
	public void whatIsInTheWayIsSaidAndCommittedFirst() throws Exception {
		write("sky.glsl", "mine");
		open("sky");
		row("glow").performClick();
		until("refused", () -> git.branches.dialog != null);
		assertEquals("Branch not changed", title());
		assertTrue(((TextView) git.branches.dialog.findViewById(
				android.R.id.message)).getText().toString()
				.startsWith("Changing to glow would overwrite"));
		assertEquals("main", Repo.branch(sky));

		git.branches.dialog.getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		until("the sheet to commit", () -> git.commit.dialog != null);
		((TextView) git.commit.dialog.findViewById(R.id.git_message))
				.setText("mine");
		((TextView) git.commit.dialog.findViewById(R.id.git_name))
				.setText("anna");
		((TextView) git.commit.dialog.findViewById(R.id.git_mail))
				.setText("a@example.org");
		git.commit.dialog.findViewById(R.id.git_commit).performClick();
		until("committed and changed", () -> "glow".equals(Repo.branch(sky)));
		assertEquals("glow", read("sky.glsl"));
	}

	@Test
	public void theLineNamesTheBranchAndOpensTheList() throws Exception {
		until("the branch", () -> "main".equals(String.valueOf(decorate().subtitle())));
		line.performClick();
		until("the list", () -> git.branches.sheet != null);
	}

	@Test
	public void theMenuOfABranchClosedHasAScreenReaderAtItsButton()
			throws Exception {
		readScreen();
		open("sky");
		View more = row("glow").findViewById(R.id.git_branch_more);
		more.performClick();
		shadowOf((Application) activity.getApplicationContext())
				.getLatestPopupWindow().dismiss();
		windowFocused(more);
		assertTrue(more.isAccessibilityFocused());
	}

	// Pull and Push open nothing: all that shows is a bar.
	@Test
	public void afterPullAScreenReaderIsAtTheButtonOfTheMenu()
			throws Exception {
		readScreen();
		try (Git repository = Git.open(sky)) {
			var config = repository.getRepository().getConfig();
			config.setString("remote", "origin", "url",
					temporary.newFolder("there").getPath());
			config.save();
		}
		Level level = Level.folder(projects.libraryKey(), "sky");
		until("the remote", () -> {
			decorate();
			return git.lines.address("sky") != null;
		});
		View button = new View(activity);
		((ViewGroup) activity.findViewById(android.R.id.content))
				.addView(button);
		Menu menu = new PopupMenu(activity, button).getMenu();
		git.addActions(menu, null, level);
		Runnable closed = MenuFocus.opened(button);
		assertTrue(menu.performIdentifierAction(R.string.git_pull, 0));
		closed.run();
		windowFocused(button);
		assertTrue(button.isAccessibilityFocused());
		until("it ends", () -> !git.pull.runs("sky"));
	}

	private void readScreen() {
		AccessibilityManager manager = activity.getSystemService(
				AccessibilityManager.class);
		shadowOf(manager).setEnabled(true);
		shadowOf(manager).setTouchExplorationEnabled(true);
	}

	// As Android gives the window its focus back.
	private static void windowFocused(View view) {
		ReflectionHelpers.callInstanceMethod(view.getViewTreeObserver(),
				"dispatchOnWindowFocusChange",
				ReflectionHelpers.ClassParameter.from(boolean.class, true));
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void aBranchWithCommitsOfItsOwnIsAskedAboutAndCanComeBack()
			throws Exception {
		ReflectionHelpers.setStaticField(BranchSheet.class, "asked", null);
		ReflectionHelpers.setStaticField(BranchSheet.class, "gone", null);
		open("sky");
		row("glow").findViewById(R.id.git_branch_more).performClick();
		git.branches.sheet.dismiss();
		git.branches.open("sky");
		until("the list", () -> git.branches.sheet != null);

		ReflectionHelpers.callInstanceMethod(git.branches, "delete",
				ReflectionHelpers.ClassParameter.from(String.class, "sky"),
				ReflectionHelpers.ClassParameter.from(String.class, "glow"));
		until("asked", () -> git.branches.dialog != null);
		assertEquals("Delete branch?", title());
		assertEquals("1 commit is only on glow. It is lost with it.",
				((TextView) git.branches.dialog.findViewById(
						android.R.id.message)).getText().toString());
		git.branches.dialog.getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		until("gone", () -> rows().equals(List.of("main")));
		TextView undo = git.branches.sheet.findViewById(
				com.google.android.material.R.id.snackbar_action);
		undo.performClick();
		until("back", () -> rows().equals(List.of("glow", "main")));
	}

	@Test
	public void undoOutlastsATurnAndTheSheet() throws Exception {
		ReflectionHelpers.setStaticField(BranchSheet.class, "gone", null);
		open("sky");
		ReflectionHelpers.callInstanceMethod(git.branches, "remove",
				ReflectionHelpers.ClassParameter.from(String.class, "sky"),
				ReflectionHelpers.ClassParameter.from(String.class, "glow"));
		until("gone", () -> rows().equals(List.of("main")));

		git.destroy();
		git = attach();
		until("offered again", () -> git.branches.sheet != null &&
				undoIn(git.branches.sheet.findViewById(
						android.R.id.content)) != null);

		git.branches.sheet.cancel();
		ViewGroup root = activity.findViewById(android.R.id.content);
		until("on the screen", () -> undoIn(root.getRootView()) != null);
		undoIn(root.getRootView()).performClick();
		until("back", () -> {
			try (Git repository = Git.open(sky)) {
				return repository.getRepository()
						.exactRef("refs/heads/glow") != null;
			} catch (Exception e) {
				return false;
			}
		});
	}

	@Test
	public void anotherMessageDoesNotEndUndo() throws Exception {
		open("sky");
		ReflectionHelpers.callInstanceMethod(git.branches, "remove",
				ReflectionHelpers.ClassParameter.from(String.class, "sky"),
				ReflectionHelpers.ClassParameter.from(String.class, "glow"));
		until("gone", () -> rows().equals(List.of("main")));

		ReflectionHelpers.callInstanceMethod(git.branches, "tell",
				ReflectionHelpers.ClassParameter.from(String.class, "other"));

		// It comes back after a while, so the clock goes on.
		Screens.untilOnClock("back", () -> {
			TextView said = git.branches.sheet.findViewById(
					com.google.android.material.R.id.snackbar_text);
			return said != null && said.getText().toString()
					.equals("glow deleted");
		});
	}

	@Test
	public void undoWaitsForAnotherThatOffersSomething() throws Exception {
		open("sky");
		ReflectionHelpers.callInstanceMethod(git.branches, "remove",
				ReflectionHelpers.ClassParameter.from(String.class, "sky"),
				ReflectionHelpers.ClassParameter.from(String.class, "glow"));
		until("gone", () -> rows().equals(List.of("main")));
		Snackbar other = Snackbar.make(
				activity.findViewById(android.R.id.content), "kept",
				Snackbar.LENGTH_LONG);
		other.setAction("Undo", v -> {
		});
		Message.hold(other);
		Message.letGo();

		ReflectionHelpers.callInstanceMethod(git.branches, "show");

		assertTrue(other.isShownOrQueued());
	}

	@Test
	public void aMessageJustBeforeUndoWouldLookHasItsTime() throws Exception {
		open("sky");
		ReflectionHelpers.callInstanceMethod(git.branches, "remove",
				ReflectionHelpers.ClassParameter.from(String.class, "sky"),
				ReflectionHelpers.ClassParameter.from(String.class, "glow"));
		until("gone", () -> rows().equals(List.of("main")));
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3900));

		ReflectionHelpers.callInstanceMethod(git.branches, "tell",
				ReflectionHelpers.ClassParameter.from(String.class, "other"));
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));

		assertEquals("other", ((TextView) git.branches.sheet.findViewById(
				com.google.android.material.R.id.snackbar_text))
				.getText().toString());
	}

	private View undoIn(View root) {
		return root.findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	@Test
	public void aBranchIsMergedFromItsRow() throws Exception {
		open("sky");

		git.branches.merge("sky", "glow", "main");

		until("merged", () -> "glow".equals(readNow("sky.glsl")) &&
				git.branches.sheet == null);
		assertEquals("main", Repo.branch(sky));
	}

	@Test
	public void conflictsOfAMergeAreCalledByTheBranches() throws Exception {
		try (Git repository = Git.open(sky)) {
			write("sky.glsl", "both");
			commit(repository, "main too");
		}
		open("sky");

		git.branches.merge("sky", "glow", "main");

		until("asked which", () -> git.merge.dialog != null &&
				tip(R.id.git_tip_phone).startsWith("main\n"));
		assertTrue(tip(R.id.git_tip_there).startsWith("glow\n"));
	}

	@Test
	public void whyNothingIsMergedOrDeletedIsSaid() throws Exception {
		try (Git repository = Git.open(sky)) {
			repository.checkout().setOrphan(true).setName("alone").call();
			commit(repository, "alone");
			repository.checkout().setName("main").call();
		}
		open("sky");
		git.branches.merge("sky", "alone", "main");
		until("said", () -> said().equals("Not merged: the history there " +
				"has no commit in common with the one here"));

		try (Git repository = Git.open(sky)) {
			write("sky.glsl", "both");
			commit(repository, "main too");
		}
		assertTrue(Branches.merge(sky, "glow", "main", Set.of()).open());
		ReflectionHelpers.callInstanceMethod(git.branches, "delete",
				ReflectionHelpers.ClassParameter.from(String.class, "sky"),
				ReflectionHelpers.ClassParameter.from(String.class, "glow"));
		until("said", () -> said().equals(
				"Not deleted: a merge is open"));
	}

	@Test
	public void undoSaysWhichBranchHasTheNameNow() throws Exception {
		open("sky");
		ReflectionHelpers.callInstanceMethod(git.branches, "remove",
				ReflectionHelpers.ClassParameter.from(String.class, "sky"),
				ReflectionHelpers.ClassParameter.from(String.class, "glow"));
		until("gone", () -> said().equals("glow deleted"));
		try (Git repository = Git.open(sky)) {
			repository.branchCreate().setName("glow/x").call();
		}

		undoIn(git.branches.sheet.findViewById(R.id.git_branch_local)
				.getRootView()).performClick();

		until("said", () -> said().equals(
				"Not brought back: glow/x exists already"));
	}

	@Test
	public void aFileOneBranchDeletedIsNotSaidToBeThePhones()
			throws Exception {
		try (Git repository = Git.open(sky)) {
			repository.rm().addFilepattern("sky.glsl").call();
			write("other.glsl", "main");
			commit(repository, "deleted");
		}
		open("sky");

		git.branches.merge("sky", "glow", "main");

		until("asked which", () -> git.merge.dialog != null &&
				git.merge.dialog.findViewById(R.id.conflict_theirs) != null);
		List<String> said = new ArrayList<>();
		for (int id : new int[]{R.id.conflict_yours, R.id.conflict_theirs}) {
			said.add(((TextView) git.merge.dialog.findViewById(id)).getText()
					.toString().split("\n")[1]);
		}
		assertEquals(List.of("changed at glow", "deleted at main"), said);
	}

	// Of the bar there is, over the sheet or on the screen.
	private String said() {
		for (View root : new View[]{
				activity.findViewById(android.R.id.content),
				git.branches.sheet != null
						? git.branches.sheet.findViewById(
								R.id.git_branch_local).getRootView()
						: null}) {
			TextView text = root != null ? root.findViewById(
					com.google.android.material.R.id.snackbar_text) : null;
			if (text != null) {
				return text.getText().toString();
			}
		}
		return "";
	}

	private String tip(int id) {
		TextView view = git.merge.dialog.findViewById(id);
		return view != null ? view.getText().toString() : "";
	}

	private String readNow(String path) {
		try {
			return read(path);
		} catch (Exception e) {
			return "";
		}
	}

	// The sentence of the bar over a file that only the branch left has.
	@Test
	public void aFileTheBranchHasNotLeadsBackToTheOneThatHas()
			throws Exception {
		try (Git repository = Git.open(sky)) {
			repository.checkout().setName("glow").call();
			write("only.glsl", "glow");
			commit(repository, "only on glow");
		}
		open("sky");
		row("main").performClick();
		until("on main", () -> "main".equals(Repo.branch(sky)));

		GitDrawer.Away away = GitFeature.away(activity,
				ProjectPath.parse("sky/only.glsl").value());

		assertEquals("only.glsl does not exist on main", away.sentence);
		away.go.run();
		until("back", () -> "glow".equals(Repo.branch(sky)));
		assertEquals("glow", read("only.glsl"));
	}

	private void open(String path) throws Exception {
		git.branches.open(path);
		until("the list", () -> git.branches.sheet != null);
	}

	private ViewGroup local() {
		return git.branches.sheet.findViewById(R.id.git_branch_local);
	}

	private List<String> rows() {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < local().getChildCount(); ++i) {
			names.add(((TextView) local().getChildAt(i)
					.findViewById(R.id.git_row_title)).getText().toString());
		}
		return names;
	}

	private View row(String name) {
		return local().getChildAt(rows().indexOf(name));
	}

	private CharSequence title() {
		TextView title = git.branches.dialog.findViewById(
				androidx.appcompat.R.id.alertTitle);
		return title.getText().toString();
	}

	private void write(String path, String text) throws Exception {
		Files.writeString(new File(sky, path).toPath(), text);
	}

	private String read(String path) throws Exception {
		return Files.readString(new File(sky, path).toPath());
	}

	private static void commit(Git repository, String message)
			throws Exception {
		repository.add().addFilepattern(".").call();
		repository.commit().setMessage(message).setSign(false)
				.setAuthor("b", "b@example.org")
				.setCommitter("b", "b@example.org").call();
	}

	private Listing decorate() {
		return git.decorate(Level.folder(projects.libraryKey(), "sky"),
				new Listing("sky", null, false, false, Listing.Bar.NEW, null,
						List.of(), null), line, action);
	}

	private DrawerGit attach() {
		return DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				new GitDrawer.Host() {
					@Override
					public void goTo(Level level) {
					}

					@Override
					public void relist() {
						if (line != null) {
							decorate();
						}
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
}
