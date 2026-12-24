package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Looper;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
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
import de.markusfisch.android.shadereditor.widget.PassesSheet;

// A pause is of the picture paused: another shader opened plays.
@RunWith(RobolectricTestRunner.class)
public class PauseFollowsShaderTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	// Runs what the queues post until done.
	private static void until(BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			main.poll(0);
		}
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private boolean paused() {
		return ReflectionHelpers.getField(
				screen.get().findViewById(R.id.preview), "paused");
	}

	// The picture of what runs, by which the engine tells pictures apart.
	private Object running() {
		return ReflectionHelpers.getField((Object) ReflectionHelpers
				.getField(library(), "passes"), "running");
	}

	// A new file of the library that runs, opened as a tap on it does.
	private void open(String name) {
		Object before = running();
		Projects projects = new Projects(screen.get());
		boolean[] written = {false};
		projects.change(projects.libraryKey(), store -> {
			store.write(ProjectPath.of(name), "void main() {}\n"
					.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until(() -> written[0]);
		NavigationDrawer.Host host = ReflectionHelpers.getField(
				(Object) ReflectionHelpers.getField(library(), "drawer"),
				"host");
		host.onOpenFile(projects.libraryKey(), ProjectPath.of(name), false,
				null, null);
		until(() -> running() != before);
	}

	private PassesSheet passes() {
		return ReflectionHelpers.getField(library(), "passes");
	}

	// As a turn does.
	@Test
	public void aPauseStaysOnTheScreenMadeAgain() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		Projects projects = new Projects(screen.get());
		until(() -> projects.libraryKey() != null);
		open("one.frag");
		passes().toggle();
		screen.get().findViewById(R.id.passes_pause).performClick();

		screen.recreate();
		Screens.awaitFirstFile(screen);
		until(() -> running() != null);

		assertTrue(paused());
		assertTrue(passes().isPaused());
		open("two.frag");
		assertFalse(paused());
	}

	private Object openFile() {
		return ReflectionHelpers.getField(library(), "open");
	}

	// A text runs nothing, so the pause is still of the shader before it.
	private void theShaderAfterATextPlays(boolean turn) {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		Projects projects = new Projects(screen.get());
		until(() -> projects.libraryKey() != null);
		open("one.frag");
		passes().toggle();
		screen.get().findViewById(R.id.passes_pause).performClick();
		boolean[] written = {false};
		projects.change(projects.libraryKey(), store -> {
			store.write(ProjectPath.of("notes.md"), "# Notes\n"
					.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until(() -> written[0]);
		Object before = openFile();
		NavigationDrawer.Host host = ReflectionHelpers.getField(
				(Object) ReflectionHelpers.getField(library(), "drawer"),
				"host");
		host.onOpenFile(projects.libraryKey(), ProjectPath.of("notes.md"),
				false, null, null);
		until(() -> openFile() != before);
		if (turn) {
			screen.recreate();
			Screens.awaitFirstFile(screen);
		}
		open("two.frag");
		assertFalse(paused());
	}

	@Test
	public void theShaderOpenedAfterATextPlays() {
		theShaderAfterATextPlays(false);
	}

	@Test
	public void theShaderOpenedAfterATextAndATurnPlays() {
		theShaderAfterATextPlays(true);
	}

	@Test
	public void theNextShaderOpenedPlays() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		Projects projects = new Projects(screen.get());
		until(() -> projects.libraryKey() != null);
		open("one.frag");
		((PassesSheet) ReflectionHelpers.getField(library(), "passes"))
				.toggle();
		screen.get().findViewById(R.id.passes_pause).performClick();
		assertTrue(paused());
		open("two.frag");
		assertFalse(paused());
	}
}
