package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.PopupWindow;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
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
		var screen = screens.build(MainActivity.class).setup().visible();
		MainActivity activity = screen.get();
		library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			for (String path : new String[]{"row/main.frag",
					"row/part.glsl"}) {
				store.write(ProjectPath.parse(path).value(),
						"void main() {}\n".getBytes(StandardCharsets.UTF_8),
						null);
			}
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		for (String name : new String[]{"main.frag", "part.glsl"}) {
			host.onOpenFile(key, ProjectPath.of("row/" + name), false, null,
					null);
			until(name, () ->
					ReflectionHelpers.getField(library, "open")
							instanceof ProjectFile file &&
							file.getPath().toString().endsWith(name));
		}
		MainMenuManager menu =
				ReflectionHelpers.getField(activity, "mainMenuManager");
		menu.show(activity.findViewById(R.id.menu_btn));
		PopupWindow popup = ReflectionHelpers.getField(menu, "popupWindow");
		View content = popup.getContentView();
		Button line = content.findViewById(R.id.update_wallpaper);
		String before = line.getText().toString();
		assertTrue(before, before.contains("main.frag"));

		((ProjectFile) ReflectionHelpers.getField(library, "open"))
				.getProject().runThisFile(((ProjectFile) ReflectionHelpers
						.<Object>getField(library, "open")).getPath());
		until("the new line", () -> !before.equals(line.getText().toString()));

		assertEquals(activity.getString(R.string.set_as_wallpaper),
				line.getText().toString());
	}
}
