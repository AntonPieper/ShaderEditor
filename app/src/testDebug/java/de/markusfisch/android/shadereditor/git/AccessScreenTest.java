package de.markusfisch.android.shadereditor.git;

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

import org.eclipse.jgit.api.Git;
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
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.Projects;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class AccessScreenTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	@Rule
	public final FakeKeyStore keys = new FakeKeyStore();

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
		until(() -> opened);
	}

	@After
	public void forget() {
		endProcess();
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
			until(() -> find(R.id.git_key) != null);
			assertEquals(View.GONE,
					find(R.id.git_key_problem).getVisibility());

			// A turn: the old screen goes, another shows the same.
			first.destroy();
			assertFalse(dialog().isShowing());
			DrawerGit git = attach(activity, projects);
			until(() -> dialog().isShowing());
			PhoneKey key = PhoneKey.of(Address.of(url).repository());
			find(R.id.git_key_copy).performClick();
			assertEquals(key.line(), activity.getSystemService(
					ClipboardManager.class).getPrimaryClip().getItemAt(0)
					.getText());
			find(R.id.git_key_open).performClick();
			assertEquals("https://127.0.0.1/sky", shadowOf(activity)
					.getNextStartedActivity().getDataString());

			// Back to what was typed, then on without having added the key.
			dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
			until(() -> find(R.id.git_address) != null &&
					confirm().isEnabled());
			assertEquals(url, this.<TextView>find(R.id.git_address)
					.getText().toString());
			confirm().performClick();
			until(() -> message().contains("SHA256:"));
			assertTrue(message(), message().contains("ECDSA"));
			confirm().performClick();
			until(() -> find(R.id.git_key) != null);
			assertEquals(View.VISIBLE,
					find(R.id.git_key_problem).getVisibility());

			server.allow(key);
			confirm().performClick();
			until(() -> shown != null);
			assertEquals("sky", shown.path());
			assertTrue(new File(git.library, "sky/.git").isDirectory());
			assertFalse(dialog().isShowing());
		}
	}

	// Whoever added the key to another repository needs it again.
	@Test
	public void aKeyInTheWrongPlaceIsShownAgain() throws Exception {
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			String url = server.url("none.git");
			server.allow(PhoneKey.of(Address.of(url).repository()));
			type(url);
			confirm().performClick();
			until(() -> message().contains("SHA256:"));
			confirm().performClick();
			until(() -> find(R.id.git_key) != null || find(R.id.git_address)
					!= null);
			assertEquals(activity.getString(R.string.git_no_repository_key,
					"127.0.0.1"), this.<TextView>find(R.id.git_key_problem)
					.getText().toString());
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
			until(() -> !told().isEmpty() && !told().equals(pulling));
			// Not what JGit says, which is English and names the address.
			assertFalse(told(), told().contains("127.0.0.1"));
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
		until(() -> find(R.id.git_key) != null);
		Bundle state = new Bundle();
		controller.saveInstanceState(state);
		first.destroy();
		endProcess();

		screen(state);
		attach(activity, projects);
		until(() -> dialog().isShowing());
		assertEquals(url, this.<TextView>find(R.id.git_address).getText()
				.toString());
		assertEquals("mine", this.<TextView>find(R.id.git_folder).getText()
				.toString());
	}

	@Test
	public void aSecondQuestionWaitsForTheFirst() throws Exception {
		List<String> went = new ArrayList<>();
		for (String name : new String[]{"one", "two"}) {
			String url = "git@github.com:anna/" + name;
			try {
				Ssh.of(url);
			} catch (Repo.Failure e) {
				AccessScreen.ask(e, R.string.git_pull, git -> went.add(name));
			}
		}
		confirm().performClick();
		until(() -> went.size() == 1);
		confirm().performClick();
		until(() -> went.size() == 2);
		assertEquals(List.of("one", "two"), went);
		until(() -> !dialog().isShowing());
	}

	private void type(String url) {
		Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
		first.addClone(menu);
		menu.performIdentifierAction(R.string.git_clone_more, 0);
		this.<TextView>find(R.id.git_address).setText(url);
		until(() -> confirm().isEnabled());
	}

	private void screen(Bundle state) {
		controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = (state != null ? controller.setup(state)
				: controller.setup()).get();
	}

	// What a class holds is gone with the process.
	private static void endProcess() {
		for (Class<?> type : new Class<?>[]{CloneScreen.class,
				AccessScreen.class}) {
			for (Field field : type.getDeclaredFields()) {
				if (!Modifier.isStatic(field.getModifiers())) {
					continue;
				}
				Object now = ReflectionHelpers.getStaticField(field);
				if (now instanceof Collection<?> all) {
					all.clear();
				} else if (!Modifier.isFinal(field.getModifiers())) {
					ReflectionHelpers.setStaticField(field,
							field.getType() == boolean.class ? false : null);
				}
			}
		}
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
				});
		FS.DETECTED.setUserHome(temporary.getRoot());
		return git;
	}

	private static AlertDialog dialog() {
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}

	private <T extends View> T find(int id) {
		return dialog().findViewById(id);
	}

	private static View confirm() {
		return dialog().getButton(AlertDialog.BUTTON_POSITIVE);
	}

	private String message() {
		TextView message = find(android.R.id.message);
		return message != null ? message.getText().toString() : "";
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
