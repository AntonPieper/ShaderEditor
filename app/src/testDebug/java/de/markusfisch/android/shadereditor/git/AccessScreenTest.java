package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ClipboardManager;
import android.os.Looper;
import android.view.Menu;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.util.FS;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;

import java.io.File;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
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

	// The whole way of a private repository, with a turn and a Cancel in it.
	@Test
	public void theKeyIsAddedAndTheHostComparedBeforeTheClone()
			throws Exception {
		File served = temporary.newFolder("served");
		Git.init().setBare(true).setDirectory(new File(served, "sky.git"))
				.call().close();
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		Projects projects = new Projects(activity);
		DrawerGit first = attach(activity, projects);
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until(() -> opened);
		try (SshGitServer server = new SshGitServer(served, "EC", 0)) {
			Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
			first.addClone(menu);
			menu.performIdentifierAction(R.string.git_clone_more, 0);
			String url = server.url("sky.git");
			this.<TextView>find(R.id.git_address).setText(url);
			until(() -> confirm().isEnabled());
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

	private DrawerGit attach(AppCompatActivity activity, Projects projects)
			throws Exception {
		DrawerGit git = DrawerGit.attach(activity, projects,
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
