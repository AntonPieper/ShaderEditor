package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.os.Looper;
import android.view.Menu;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import com.google.android.material.textfield.TextInputLayout;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;

import java.io.File;
import java.nio.file.Files;
import java.security.UnrecoverableKeyException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class AccessScreenTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	@Rule
	public final FakeKeyStore keys = new FakeKeyStore();

	private static final Repo.Progress QUIET = new Repo.Progress() {
		@Override
		public void step(Repo.Step step, int done, int total) {
		}

		@Override
		public boolean cancelled() {
			return false;
		}
	};

	private boolean opened;
	private Level shown;
	private File served;
	private ActivityController<AppCompatActivity> controller;
	private AppCompatActivity activity;
	private Projects projects;
	private DrawerGit first;

	@Before
	public void open() throws Exception {
		// First, or JGit keeps the configuration of who runs the test.
		FS.DETECTED.setUserHome(temporary.getRoot());
		served = temporary.newFolder("served");
		Git.init().setBare(true).setDirectory(new File(served, "sky.git"))
				.call().close();
		screen(null);
		projects = new Projects(activity);
		first = attach(activity, projects);
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until("the library", () -> opened);
	}

	@After
	public void forget() {
		EndedProcess.end();
	}

	// The whole way of a private repository, with a turn and a Cancel in it.
	@Test
	public void theKeyIsAddedAndTheHostComparedBeforeTheClone()
			throws Exception {
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			String url = server.url("sky.git");
			type(url);
			assertEquals(View.GONE, dialog().getButton(
					AlertDialog.BUTTON_NEUTRAL).getVisibility());
			confirm().performClick();
			until("the key asked for", () -> find(R.id.git_key) != null);
			assertEquals(View.GONE,
					find(R.id.git_key_problem).getVisibility());

			// A turn: the old screen goes, another shows the same.
			first.destroy();
			assertFalse(dialog().isShowing());
			DrawerGit git = attach(activity, projects);
			until("the dialog shown again", () -> dialog().isShowing());
			PhoneKey key = PhoneKey.of();
			find(R.id.git_key_copy).performClick();
			assertEquals(key.line(), activity.getSystemService(
					ClipboardManager.class).getPrimaryClip().getItemAt(0)
					.getText());
			// The app knows no page of this host.
			assertEquals(View.GONE, find(R.id.git_key_open).getVisibility());
			assertEquals(activity.getString(R.string.git_key_add_server,
					"127.0.0.1"), this.<TextView>find(R.id.git_key_how)
					.getText().toString());

			// Back to what was typed, then on without having added the key.
			dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
			until("the address with OK enabled", () -> find(R.id.git_address) != null &&
					confirm().isEnabled());
			assertEquals(url, this.<TextView>find(R.id.git_address)
					.getText().toString());
			confirm().performClick();
			until("the host's key shown", () -> message().contains("SHA256:"));
			assertTrue(message(), message().contains("ECDSA"));
			confirm().performClick();
			until("the key asked for", () -> find(R.id.git_key) != null);
			assertEquals(View.VISIBLE,
					find(R.id.git_key_problem).getVisibility());

			server.allow(key);
			confirm().performClick();
			until("the clone shown", () -> shown != null);
			assertEquals("sky", shown.path());
			assertTrue(new File(git.library, "sky/.git").isDirectory());
			assertFalse(dialog().isShowing());
		}
	}

	@Test
	public void atGitHubTheKeyIsAddedToTheAccount() {
		type("git@github.com:anna/sky");
		// Nothing connects, as the key is new.
		confirm().performClick();
		until("the key asked for", () -> find(R.id.git_key) != null);
		assertEquals(activity.getString(R.string.git_key_add, "GitHub"),
				this.<TextView>find(R.id.git_key_how).getText().toString());
		find(R.id.git_key_open).performClick();
		assertEquals("https://github.com/settings/ssh/new", shadowOf(activity)
				.getNextStartedActivity().getDataString());
	}

	@Test
	public void aKeyDeletedInTheSettingsIsNotShownAnyMore() throws Exception {
		type("git@github.com:anna/sky");
		confirm().performClick();
		until("the key asked for", () -> find(R.id.git_key) != null);
		String before = shownKey();
		AlertDialog page = dialog();
		controller.pause().stop();
		PhoneKey.delete();
		FakeKeyStore.hangs = new CountDownLatch(1);
		controller.start().resume();
		shadowOf(Looper.getMainLooper()).idle();
		// The page does not wait for the key store.
		assertFalse(FakeKeyStore.askedOnMain);
		assertTrue(page.isShowing());
		find(R.id.git_key_copy).performClick();
		assertEquals(before, copied());

		FakeKeyStore.hangs.countDown();
		until("another key shown", () -> !shownKey().equals(before));
		assertFalse(FakeKeyStore.askedOnMain);
		assertEquals(page, dialog());
		assertEquals(activity.getString(R.string.git_key_replaced),
				this.<TextView>find(R.id.git_key_problem).getText().toString());
		assertEquals(View.VISIBLE,
				find(R.id.git_key_problem).getVisibility());
		assertEquals(activity.getString(R.string.git_key_copy),
				this.<TextView>find(R.id.git_key_copy).getText().toString());
		find(R.id.git_key_copy).performClick();
		assertEquals(PhoneKey.of().line(), copied());
	}

	@Test
	public void aKeyStoreThatFailsLeavesTheKeyPageAsItIs() throws Exception {
		type("git@github.com:anna/sky");
		confirm().performClick();
		until("the key asked for", () -> find(R.id.git_key) != null);
		String before = shownKey();
		FakeKeyStore.fault = new UnrecoverableKeyException();
		controller.pause().stop().start().resume();
		// What the page asked for has ended once the next has its turn.
		FakeKeyStore.fault = null;
		assertEquals(before, PhoneKey.of().line());
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(before, shownKey());
	}

	private String copied() {
		return activity.getSystemService(ClipboardManager.class)
				.getPrimaryClip().getItemAt(0).getText().toString();
	}

	private String shownKey() {
		return this.<TextView>find(R.id.git_key).getText().toString();
	}

	@Test
	public void aCloneSaysThatTheKeyStoreDoesNotAnswer() throws Exception {
		String key = PhoneKey.of().line();
		FakeKeyStore.fault = new UnrecoverableKeyException();
		type("git@github.com:anna/sky");
		confirm().performClick();
		until("told", () -> find(R.id.git_problem) != null &&
				activity.getString(R.string.git_key_store_retry).contentEquals(
						this.<TextView>find(R.id.git_problem).getText()));
		FakeKeyStore.fault = null;
		assertEquals(key, PhoneKey.of().line());
	}

	// Adding the key again would not help: the address is asked for.
	@Test
	public void aKnownKeyWithoutTheRepositoryLeadsToTheAddress()
			throws Exception {
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			String url = server.url("none.git");
			server.allow(PhoneKey.of());
			type(url);
			confirm().performClick();
			until("the host's key shown", () -> message().contains("SHA256:"));
			confirm().performClick();
			until("the key or the address asked for", () -> find(R.id.git_key)
					!= null || find(R.id.git_address) != null);
			assertEquals(url, this.<TextView>find(R.id.git_address).getText()
					.toString());
			assertEquals(activity.getString(R.string.git_no_repository_key,
					"127.0.0.1"), String.valueOf(
					this.<TextInputLayout>find(R.id.git_address_layout)
							.getError()));
		}
	}

	@Test
	public void aPullSaysThatTheRepositoryIsGone() throws Exception {
		try (GitServer server = new GitServer(served)) {
			Repo.clone(server.url("sky.git"), new File(first.library, "sky"),
					new Repo.Progress() {
						@Override
						public void step(Repo.Step step, int done, int total) {
						}

						@Override
						public boolean cancelled() {
							return false;
						}
					});
			assertTrue(new File(served, "sky.git").renameTo(
					new File(served, "gone.git")));
			first.pull.start("sky");
			String pulling = activity.getString(R.string.git_pulling, "sky");
			until("the failure told", () -> !told().isEmpty() && !told().equals(pulling));
			// Not what JGit says, which is English and names the address.
			assertFalse(told(), told().contains("127.0.0.1"));
		}
	}

	// The key comes with the first push.
	@Test
	public void aPushLeadsToTheKeyAndGoesOnWithIt() throws Exception {
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			File sea = new File(first.library, "sea");
			Repo.delete(sea);
			try (Git git = Git.init().setDirectory(sea).call()) {
				git.getRepository().getConfig().setString("remote", "origin",
						"url", server.url("sky.git"));
				git.getRepository().getConfig().save();
			}
			Files.writeString(new File(sea, "a.frag").toPath(), "a");
			Changes.commit(sea, Changes.look(sea, Set.of()).files(), "First",
					new Changes.Author("anna", "anna@example.org"));
			first.pull.push("sea");
			until("the key asked for", () -> find(R.id.git_key) != null);
			assertEquals(activity.getString(R.string.git_push),
					((TextView) confirm()).getText().toString());

			// Added to an account that may only read.
			PhoneKey key = PhoneKey.of();
			server.allow(key);
			server.refusal = SshGitServer.READ_ONLY;
			confirm().performClick();
			until("the host's key shown", () -> message().contains("SHA256:"));
			confirm().performClick();
			untilTold("Not pushed");
			assertEquals("Not pushed: Permission to anna/sky.git denied to " +
					"bob.", told());

			server.refusal = null;
			first.pull.push("sea");
			untilTold("Pushed: 1 commit");
		}
	}

	// It may be private, and this account not let in.
	@Test
	public void aFirstPushToWhereTheKeySeesNothingNamesTheKey()
			throws Exception {
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			File reef = new File(first.library, "reef");
			Repo.delete(reef);
			Git.init().setDirectory(reef).call().close();
			commit(reef, "a.frag");
			server.allow(PhoneKey.of());
			new PullMessage.Again("reef", PullMessage.Task.PUSH, false,
					server.url("none.git")).go(first, null, false);
			until("the host's key shown", () -> message().contains("SHA256:"));
			confirm().performClick();
			untilTold("Not pushed");
			assertEquals("Not pushed: 127.0.0.1 has no repository for this " +
					"key at this address", told());
		}
	}

	// Pull alone where the phone has no commits of its own.
	@Test
	public void aPushThatIsBehindOffersWhatHelps() throws Exception {
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			String url = server.url("sky.git");
			for (String name : new String[]{"one", "two"}) {
				File folder = new File(first.library, name);
				Repo.delete(folder);
				try (Git git = Git.init().setDirectory(folder).call()) {
					git.remoteAdd().setName("origin").setUri(new URIish(url))
							.call();
				}
				commit(folder, name);
			}
			server.allow(PhoneKey.of());
			first.pull.push("one");
			until("the host's key shown", () -> message().contains("SHA256:"));
			confirm().performClick();
			untilTold("Pushed");
			first.pull.push("two");
			untilTold("Not pushed");
			assertEquals("Not pushed: 127.0.0.1 and this phone both have new " +
					"commits. Your commits stay here.", told());
			assertEquals("Pull and push", action().getText().toString());
			action().performClick();
			untilTold("Not pulled");
			assertEquals("Not pulled: the history there has no commit in " +
					"common with the one here", told());

			// Without any of its own.
			File one = new File(first.library, "one");
			try (Git git = Git.open(one)) {
				String branch = git.getRepository().getFullBranch();
				commit(one, "more");
				Repo.push(one, QUIET);
				RefUpdate back = git.getRepository().updateRef(branch);
				back.setNewObjectId(git.getRepository().resolve("HEAD~1"));
				back.setForceUpdate(true);
				back.update();
			}
			first.pull.push("one");
			untilTold("Not pushed");
			assertEquals("Not pushed: 127.0.0.1 has newer commits", told());
			assertEquals("Pull", action().getText().toString());
		}
	}

	@Test
	public void onlyAPushThatMovedNothingIsUpToDate() throws Exception {
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			String url = server.url("sky.git");
			File folder = new File(first.library, "tide");
			Repo.delete(folder);
			String branch;
			try (Git git = Git.init().setDirectory(folder).call()) {
				git.remoteAdd().setName("origin").setUri(new URIish(url))
						.call();
				commit(folder, "a.frag");
				branch = git.getRepository().getBranch();
				// Another branch there had it.
				RefUpdate other = git.getRepository().updateRef(
						"refs/remotes/origin/other");
				other.setNewObjectId(git.getRepository().resolve("HEAD"));
				other.update();
			}
			server.allow(PhoneKey.of());
			first.pull.push("tide");
			until("the host's key shown", () -> message().contains("SHA256:"));
			confirm().performClick();
			untilTold("Pushed");
			assertEquals("Pushed: " + branch, told());
			first.pull.push("tide");
			untilTold("Already");
		}
	}

	private static void commit(File folder, String name) throws Exception {
		Files.writeString(new File(folder, name).toPath(), name);
		Changes.commit(folder, Changes.look(folder, Set.of()).files(), name,
				new Changes.Author("anna", "anna@example.org"));
	}

	private TextView action() {
		return activity.findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	// A message comes once the one before has gone, which takes time of the
	// looper's clock: it goes on where nothing else is to be done.
	private void untilTold(String start) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				shadowOf(Looper.getMainLooper());
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
		while (!told().startsWith(start)) {
			assertTrue("told: " + told(), System.nanoTime() < end);
			main.poll(20);
			if (!main.isIdle() ||
					!main.getNextScheduledTaskTime().isZero()) {
				main.runOneTask();
			}
		}
	}

	private String told() {
		TextView text = activity.findViewById(
				com.google.android.material.R.id.snackbar_text);
		return text != null ? text.getText().toString() : "";
	}

	// Android may end the app while the key is added in the browser.
	@Test
	public void whatWasTypedOutlivesTheProcess() throws Exception {
		String url = "git@git.example.org:anna/sky";
		type(url);
		this.<TextView>find(R.id.git_folder).setText("mine");
		confirm().performClick();
		until("the key asked for", () -> find(R.id.git_key) != null);
		Bundle state = new Bundle();
		controller.saveInstanceState(state);
		first.destroy();
		EndedProcess.end();

		screen(state);
		attach(activity, projects);
		// The question stands again; behind it what was typed.
		until("the key asked for again", () -> dialog().isShowing() &&
				find(R.id.git_key) != null);
		dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		until("the form shown", () -> dialog().isShowing() &&
				find(R.id.git_address) != null);
		assertEquals(url, this.<TextView>find(R.id.git_address).getText()
				.toString());
		assertEquals("mine", this.<TextView>find(R.id.git_folder).getText()
				.toString());
	}

	// The fingerprint is compared in the browser, too.
	@Test
	public void theQuestionsOfACloneOverSshOutliveTheProcess()
			throws Exception {
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			String url = server.url("sky.git");
			type(url);
			confirm().performClick();
			until("the key asked for", () -> find(R.id.git_key) != null);
			server.allow(PhoneKey.of());
			confirm().performClick();
			until("the host's key shown",
					() -> message().contains("SHA256:"));
			String asked = this.<TextView>find(android.R.id.message).getText()
					.toString();

			Bundle state = new Bundle();
			controller.saveInstanceState(state);
			first.destroy();
			EndedProcess.end();
			screen(state);
			attach(activity, projects);
			// As in the app, where it stays: the question restored by then
			// trusts into the folder that JGit reads.
			FS.DETECTED.setUserHome(new File(activity.getFilesDir(), "git"));

			until("asked again", () -> dialog().isShowing() &&
					message().contains("SHA256:"));
			assertEquals(asked, this.<TextView>find(android.R.id.message)
					.getText().toString());
			confirm().performClick();
			until("the clone shown", () -> shown != null);
		}
	}

	@Test
	public void aSecondQuestionWaitsForTheFirst() throws Exception {
		List<String> went = new ArrayList<>();
		for (String name : new String[]{"one", "two"}) {
			String url = "git@github.com:anna/" + name;
			try {
				PhoneKey.delete();
				Ssh.of(url);
			} catch (Repo.Failure e) {
				AccessScreen.ask(e, R.string.git_pull, null,
						(git, typed, key) -> went.add(name));
			}
		}
		confirm().performClick();
		until("the first went", () -> went.size() == 1);
		confirm().performClick();
		until("the second went", () -> went.size() == 2);
		assertEquals(List.of("one", "two"), went);
		until("the dialog closed", () -> !dialog().isShowing());
	}

	private void type(String url) {
		Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
		first.addClone(menu);
		menu.performIdentifierAction(R.string.git_clone_more, 0);
		this.<TextView>find(R.id.git_address).setText(url);
		until("OK enabled", () -> confirm().isEnabled());
	}

	private void screen(Bundle state) {
		controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = (state != null ? controller.setup(state)
				: controller.setup()).get();
	}

	private DrawerGit attach(AppCompatActivity activity, Projects projects)
			throws Exception {
		DrawerGit git = DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				new GitDrawer.Host() {
					@Override
					public void goTo(Level level) {
						shown = level;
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
		FS.DETECTED.setUserHome(temporary.getRoot());
		return git;
	}

	private static AlertDialog dialog() {
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}

	private <T extends View> T find(int id) {
		return dialog() != null ? dialog().findViewById(id) : null;
	}

	private static View confirm() {
		return dialog().getButton(AlertDialog.BUTTON_POSITIVE);
	}

	private String message() {
		TextView message = find(android.R.id.message);
		return message != null ? message.getText().toString() : "";
	}
}
