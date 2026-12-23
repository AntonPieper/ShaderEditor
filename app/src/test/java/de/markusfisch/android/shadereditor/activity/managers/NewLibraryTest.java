package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.NewSheet;

// New, Library, in the app's own storage.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class NewLibraryTest {
	@Rule
	public final Screens screens = new Screens();

	private ProjectPath opened;

	// Runs what the queue of the projects posts until done.
	private static void until(BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			main.poll(0);
		}
	}

	// The process keeps its open projects and which one is the library, in
	// the storage of whoever asked first, as a test before this one.
	@Before
	public void aProcessOfItsOwn() throws ReflectiveOperationException {
		for (String name : new String[]{"live", "libraryId"}) {
			Field field = Projects.class.getDeclaredField(name);
			field.setAccessible(true);
			field.set(null, null);
		}
	}

	@Test
	public void itsFunctionsOpenAndItsSmallShaderRuns() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		Projects projects = new Projects(activity);
		ProjectHolds holds = new ProjectHolds(
				new ProjectHolds.Shared(projects, 0));
		projects.openLibrary(library -> holds.release(hold(holds,
				library.project())));
		until(() -> projects.libraryKey() != null);

		NewFile made = new NewFile(activity, holds, Runnable::run,
				new Handler(Looper.getMainLooper()), new NewFile.Created() {
			@Override
			public void onFile(@NonNull String key,
					@NonNull ProjectPath path) {
				opened = path;
			}

			@Override
			public void onFolder(@NonNull String key,
					@NonNull ProjectPath path) {
				throw new AssertionError(path);
			}

			@Override
			public void onFailed(@NonNull String message) {
				throw new AssertionError(message);
			}
		});
		NewSheet sheet = new NewSheet(activity, NewSheet.Kind.LIBRARY,
				(NewSheet.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NewSheet.Listener.class},
						(proxy, method, args) -> null));
		made.show(sheet, Level.folder(projects.libraryKey(), null));
		Dialog dialog = ShadowDialog.getLatestDialog();
		until(() -> dialog.findViewById(R.id.new_create).isEnabled());
		made.create(NewSheet.Kind.LIBRARY, "glow");
		until(() -> opened != null);

		assertEquals("glow/glow.glsl", opened.toString());
		// As the editor opens it next.
		OpenProject[] editor = {null};
		holds.open(projects.libraryKey(), it -> editor[0] = it.project());
		until(() -> editor[0] != null);
		assertEquals("glow/main.frag", editor[0].running().toString());
	}

	private static OpenProject hold(ProjectHolds holds, OpenProject project) {
		holds.hold(project);
		return project;
	}
}
