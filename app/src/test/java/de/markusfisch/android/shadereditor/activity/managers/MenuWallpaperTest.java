package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertTrue;

import android.content.pm.PackageManager;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// The open menu's wallpaper line, when what runs changes under it.
@RunWith(RobolectricTestRunner.class)
public class MenuWallpaperTest {
	private static final int STEPS = 3000;

	@Rule
	public final Screens screens = new Screens();

	private Object library;

	// Ends by steps of the looper, naming what never came.
	private static void until(String what, BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		main.idle();
		for (int step = 0; !done.getAsBoolean(); ++step) {
			assertTrue("never came: " + what, step < STEPS);
			main.poll(10);
			main.idle();
		}
	}

	@Test
	public void theLineSaysWhatRunsNow() {
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getPackageManager()).setSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER, true);
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			// An include file, without main(): a tap on a file that has one
			// makes it the running file, once its text is read.
			store.write(ProjectPath.parse("row/main.frag").value(),
					"void main() {}\n".getBytes(StandardCharsets.UTF_8),
					null);
			store.write(ProjectPath.parse("row/part.glsl").value(),
					"float part;\n".getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		host.onOpenFile(key, ProjectPath.of("row/part.glsl"), false, null,
				null);
		until("row/part.glsl", () ->
				ReflectionHelpers.getField(library, "open")
						instanceof ProjectFile file &&
						"row/part.glsl".equals(file.getPath().toString()));
		ProjectFile part = ReflectionHelpers.getField(library, "open");
		// What a tap on Wallpaper takes, said under it.
		TextView line = activity.findViewById(R.id.sheet_wallpaper_of);

		part.getProject().runThisFile(ProjectPath.of("row/main.frag"));
		until("the line of main.frag", () ->
				line.getVisibility() == View.VISIBLE &&
						line.getText().toString().contains("main.frag"));

		part.getProject().runThisFile(part.getPath());
		until("no line for the open file", () ->
				line.getVisibility() == View.GONE);
	}
}
