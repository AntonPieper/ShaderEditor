package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.snackbar.Snackbar;

import org.eclipse.jgit.api.Git;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPausedLooper;

import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;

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
public class PullMessageTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private boolean opened;
	private boolean readAgain;

	// The bar with Cancel is still going away when the files are changed.
	@Test
	public void aCancelTooLateDoesNotKeepTheOldTextOnScreen()
			throws Exception {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		Projects projects = new Projects(activity);
		DrawerGit git = DrawerGit.attach(activity,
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
					public CodeView code() {
						return null;
					}
				});
		ChangesTest.home(temporary.newFolder("home"));
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until(() -> opened);

		File there = temporary.newFolder("there");
		File here = new File(git.library, "sky");
		try (Git author = Git.init().setDirectory(there).call()) {
			commit(author, there, "a");
			Git.cloneRepository().setURI(there.getPath()).setDirectory(here)
					.call().close();
			commit(author, there, "a there");
		}
		Semaphore cancelled = new Semaphore(0);
		projects.onLibrary(files -> {
			cancelled.acquireUninterruptibly();
			return null;
		}, problem -> null, done -> {
		});
		git.pull.start("sky");
		Snackbar going = git.pull.bar;
		View cancel = going.getView().findViewById(
				com.google.android.material.R.id.snackbar_action);
		until(() -> git.pull.bar != going);
		cancel.performClick();
		cancelled.release();
		until(() -> readAgain);
		assertEquals("a there", Files.readString(
				new File(here, "a.frag").toPath()));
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

	private static void commit(Git author, File folder, String text)
			throws Exception {
		Files.writeString(new File(folder, "a.frag").toPath(), text);
		author.add().addFilepattern(".").call();
		author.commit().setMessage("change").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
	}
}
