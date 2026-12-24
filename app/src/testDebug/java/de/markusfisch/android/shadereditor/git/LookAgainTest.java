package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertFalse;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPausedLooper;

import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class LookAgainTest {
	@Rule
	public final Screens screens = new Screens();

	private OpenProject editors;
	private boolean readAgain;

	// The project the editor has open is the one that is read again: closed,
	// it would keep and save nothing that is typed after a Pull.
	@Test
	public void theEditorsProjectStaysOpen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		Projects projects = new Projects(activity);
		ProjectHolds holds = new ProjectHolds(
				new ProjectHolds.Shared(projects, 0));
		DrawerGit git = DrawerGit.attach(activity, holds,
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
		projects.openLibrary(library -> {
			holds.hold(library.project());
			editors = library.project();
		});
		until(() -> editors != null);
		git.lookAgain(null);
		until(() -> readAgain);
		assertFalse(editors.closed());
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
