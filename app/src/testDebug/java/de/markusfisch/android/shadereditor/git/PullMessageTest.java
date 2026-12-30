package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static de.markusfisch.android.shadereditor.Screens.untilOnClock;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.PackageManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.snackbar.Snackbar;

import org.eclipse.jgit.api.Git;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.Message;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class PullMessageTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private boolean opened;
	private boolean readAgain;
	private final Semaphore queue = new Semaphore(0);
	private int builds;
	private ActivityController<AppCompatActivity> controller;
	private AppCompatActivity activity;
	private Projects projects;
	private DrawerGit git;
	private File there;
	private File here;

	// Before the screens' end, which waits for the queue.
	@After
	public void letTheQueueGo() {
		queue.release();
	}

	@Test
	public void aCancelTooLateDoesNotKeepTheOldTextOnScreen()
			throws Exception {
		clone("a.frag", "a there");
		holdTheQueue();
		git.pull.start("sky");
		Snackbar going = git.pull.bar;
		View cancel = going.getView().findViewById(
				com.google.android.material.R.id.snackbar_action);
		until("no Cancel", () -> cancel.getVisibility() == View.GONE);
		assertSame("a second one would wait for it", going, git.pull.bar);
		cancel.performClick();
		queue.release();
		until("the files read again", () -> readAgain);
		assertEquals("a there", Files.readString(
				new File(here, "a.frag").toPath()));
		assertNotSame(going, git.pull.bar);
	}

	@Test
	public void aPullOfAnIncludeAloneBuildsThePictureAgain()
			throws Exception {
		clone("colour.glsl", "there");
		git.pull.start("sky");
		until("a build", () -> builds > 0);
	}

	@Test
	public void whatItSaysWaitsForAnotherActionsUndo() throws Exception {
		clone("a.frag", "a there");
		holdTheQueue();
		git.pull.start("sky");
		Snackbar undo = Message.make(activity, "Deleted",
				Snackbar.LENGTH_LONG).setAction("Undo", v -> {
		});
		Message.hold(undo);
		queue.release();
		until("the files read again", () -> readAgain);
		assertTrue("the Undo was taken", undo.isShownOrQueued());
		assertNull(git.pull.bar);
		undo.dismiss();
		untilOnClock("what it says", () -> said().contains(activity.getString(
				R.string.git_up_to_date)) || said().contains("Pulled"));
	}

	@Test
	public void aServerAtHomeAsksForTheNetworkAndSaysWhyNot()
			throws Exception {
		clone("a.frag", "a there");
		answer(askForHome(), PackageManager.PERMISSION_DENIED);
		untilOnClock("why not", () -> said().contains(activity.getString(
				R.string.git_local_network)));
		// Four lines and a button: it is not gone as one line is.
		assertTrue(Message.isHeld());
	}

	@Test
	public void anAnswerAfterATurnOfTheScreenIsHeard() throws Exception {
		clone("a.frag", "a there");
		var asked = askForHome();
		git.destroy();
		controller.recreate();
		activity = controller.get();
		attach();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals("nothing is refused yet", "", said());
		answer(asked, PackageManager.PERMISSION_DENIED);
		untilOnClock("why not", () -> said().contains(activity.getString(
				R.string.git_local_network)));
	}

	// Pull where the remote is at home, until Android asks.
	private ShadowActivity.PermissionsRequest askForHome() throws Exception {
		try (Git repository = Git.open(here)) {
			var config = repository.getRepository().getConfig();
			config.setString("remote", "origin", "url",
					"https://192.168.1.2/sky.git");
			config.save();
		}
		LocalNetworkTest.on(NetworkCapabilities.TRANSPORT_WIFI);
		ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 37);
		assertNull(shadowOf(activity).getLastRequestedPermission());
		git.pull.start("sky");
		until("it asks", () ->
				shadowOf(activity).getLastRequestedPermission() != null);
		var asked = shadowOf(activity).getLastRequestedPermission();
		assertArrayEquals(new String[]{LocalNetwork.PERMISSION},
				asked.requestedPermissions);
		return asked;
	}

	private void answer(ShadowActivity.PermissionsRequest asked, int answer) {
		activity.onRequestPermissionsResult(asked.requestCode,
				asked.requestedPermissions, new int[]{answer});
	}

	@Test
	public void aFileChangedHereOffersItsCommit() throws Exception {
		clone("a.frag", "a there");
		Files.writeString(new File(here, "a.frag").toPath(), "mine");
		git.pull.start("sky");
		untilOnClock("why not", () -> said().equals(activity.getString(
				R.string.git_changed_here, "a.frag")));
		TextView action = shownAction();
		assertEquals(activity.getString(R.string.git_commit_more),
				action.getText().toString());
	}

	// Commit lists no ignored file: the sentence says what helps.
	@Test
	public void anIgnoredFileInTheWayIsNotToBeCommitted() throws Exception {
		clone("notes.txt", "there");
		new File(here, ".git/info").mkdirs();
		Files.writeString(new File(here, ".git/info/exclude").toPath(),
				"notes.txt\n");
		Files.writeString(new File(here, "notes.txt").toPath(), "mine");
		git.pull.start("sky");
		untilOnClock("why not", () -> said().equals(activity.getString(
				R.string.git_not_pulled_move, "notes.txt")));
		assertEquals(View.GONE, shownAction().getVisibility());
		assertEquals("mine", Files.readString(
				new File(here, "notes.txt").toPath()));
	}

	// Where the look for that fails, what stopped the pull is still told.
	@Test
	public void aLookThatFailsDoesNotHideTheRefusal() throws Exception {
		clone("a.frag", "a there");
		Files.writeString(new File(here, "a.frag").toPath(), "mine");
		// The merge does not walk the folders it leaves alone; the look does.
		assertTrue(new File(here, "sub").mkdir());
		Files.writeString(new File(here, "sub/new.txt").toPath(), "new");
		File unreadable = new File(here, "sub/.gitignore");
		Files.writeString(unreadable.toPath(), "x");
		assertTrue(unreadable.setReadable(false));
		git.pull.start("sky");
		untilOnClock("why not", () -> said().equals(activity.getString(
				R.string.git_changed_here, "a.frag")));
	}

	// The drawer lists no dot file, so the sentence says what can.
	@Test
	public void anIgnoredDotFileIsMovedInAFileApp() throws Exception {
		clone(".env", "there");
		new File(here, ".git/info").mkdirs();
		Files.writeString(new File(here, ".git/info/exclude").toPath(),
				".env\n");
		Files.writeString(new File(here, ".env").toPath(), "mine");
		git.pull.start("sky");
		untilOnClock("why not", () -> said().equals(activity.getString(
				R.string.git_not_pulled_hidden, ".env")));
	}

	// The button of the message asked for last.
	private TextView shownAction() {
		List<View> found = new ArrayList<>();
		collect(activity.findViewById(android.R.id.content),
				com.google.android.material.R.id.snackbar_action, found);
		return (TextView) found.get(found.size() - 1);
	}

	@Test
	public void aSecondOneSaysWhatRuns() throws Exception {
		clone("a.frag", "a there");
		holdTheQueue();
		git.pull.start("sky");
		Snackbar undo = Message.make(activity, "Deleted",
				Snackbar.LENGTH_LONG).setAction("Undo", v -> {
		});
		Message.hold(undo);
		untilOnClock("the Undo", () -> !git.pull.bar.isShownOrQueued());
		git.pull.start("sea");
		untilOnClock("what runs", () -> said().equals(activity.getString(
				R.string.git_pulling, "sky")));
		queue.release();
		until("the files read again", () -> readAgain);
	}

	// The text of the message asked for last.
	private String said() {
		View root = activity.findViewById(android.R.id.content);
		List<View> found = new ArrayList<>();
		collect(root, com.google.android.material.R.id.snackbar_text, found);
		return found.isEmpty() ? "" : ((TextView) found.get(
				found.size() - 1)).getText().toString();
	}

	private static void collect(View view, int id, List<View> into) {
		if (view.getId() == id) {
			into.add(view);
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				collect(group.getChildAt(i), id, into);
			}
		}
	}

	// What changes files waits until it is released.
	private void holdTheQueue() {
		projects.onLibrary(files -> {
			queue.acquireUninterruptibly();
			return null;
		}, problem -> null, done -> {
		});
	}

	// sky in the library, cloned from there, which then wrote text to name.
	private void clone(String name, String text) throws Exception {
		controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		attach();
		ChangesTest.home(temporary.newFolder("home"));
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until("the library", () -> opened);

		there = temporary.newFolder("there");
		here = new File(git.library, "sky");
		try (Git author = Git.init().setDirectory(there).call()) {
			commit(author, there, "a.frag", "a");
			commit(author, there, "colour.glsl", "c");
			Git.cloneRepository().setURI(there.getPath()).setDirectory(here)
					.call().close();
			commit(author, there, name, text);
		}
	}

	private void attach() {
		projects = new Projects(activity);
		git = DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				new GitDrawer.Host() {
					@Override
					public void goTo(Level level) {
					}

					@Override
					public void relist() {
					}

					@Override
					public void readAgain() {
						readAgain = true;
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
						++builds;
					}

					@Override
					public CodeView code() {
						return null;
					}
				});
	}

	private static void commit(Git author, File folder, String name,
			String text) throws Exception {
		Files.writeString(new File(folder, name).toPath(), text);
		author.add().addFilepattern(".").call();
		author.commit().setMessage("change").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
	}
}
