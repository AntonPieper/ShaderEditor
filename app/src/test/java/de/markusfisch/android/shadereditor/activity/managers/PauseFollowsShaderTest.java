package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;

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
		write(name);
		tap(name);
		awaitPicture(name);
	}

	private void write(String name) {
		Projects projects = new Projects(screen.get());
		boolean[] written = {false};
		projects.change(projects.libraryKey(), store -> {
			store.write(ProjectPath.of(name), "void main() {}\n"
					.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);
	}

	private void tap(String name) {
		NavigationDrawer.Host host = ReflectionHelpers.getField(
				(Object) ReflectionHelpers.getField(library(), "drawer"),
				"host");
		host.onOpenFile(new Projects(screen.get()).libraryKey(),
				ProjectPath.of(name), false, null, null);
	}

	// Its own, not just another: a screen made again may run the one it
	// was paused in only now.
	private void awaitPicture(String name) {
		until(name + " running", () -> running() != null &&
				name.equals(ReflectionHelpers.getField(running(), "path")
						.toString()));
	}

	// Holds what projects do off the main thread until counted down.
	private CountDownLatch hold() {
		CountDownLatch held = new CountDownLatch(1);
		new Projects(screen.get()).onLibrary(library -> {
			try {
				held.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			return null;
		}, problem -> null, ignored -> {
		});
		return held;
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
		until("the library", () -> projects.libraryKey() != null);
		open("one.frag");
		passes().toggle();
		screen.get().findViewById(R.id.passes_pause).performClick();

		screen.recreate();
		Screens.awaitFirstFile(screen);
		// The restore names the picture already: only this tells that the
		// restored shader ran.
		until("its run at the engine", () -> (int) ReflectionHelpers.getField(
				(Object) ReflectionHelpers.getField(library(), "files"),
				"got") > 0);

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
		until("the library", () -> projects.libraryKey() != null);
		open("one.frag");
		passes().toggle();
		screen.get().findViewById(R.id.passes_pause).performClick();
		write("two.frag");
		boolean[] written = {false};
		projects.change(projects.libraryKey(), store -> {
			store.write(ProjectPath.of("notes.md"), "# Notes\n"
					.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the notes written", () -> written[0]);
		Object before = openFile();
		tap("notes.md");
		until("the notes open", () -> openFile() != before);
		if (turn) {
			// The next is tapped while the one paused has yet to run on the
			// screen made again: the held queue keeps it from that.
			CountDownLatch held = hold();
			try {
				screen.recreate();
				Screens.awaitFirstFile(screen);
				tap("two.frag");
			} finally {
				// Held for good, the queue all projects share would let
				// no later test end.
				held.countDown();
			}
		} else {
			tap("two.frag");
		}
		awaitPicture("two.frag");
		assertFalse(paused());
	}

	// A run of the paused shader still under way can be given up for that
	// of one opened since, which is then the first the screen made again
	// hears of.
	@Test
	public void anotherShaderRunningFirstAfterATurnPlays() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		Projects projects = new Projects(screen.get());
		until("the library", () -> projects.libraryKey() != null);
		open("one.frag");
		passes().toggle();
		screen.get().findViewById(R.id.passes_pause).performClick();

		CountDownLatch held = hold();
		try {
			screen.recreate();
			Screens.awaitFirstFile(screen);
			assertTrue(paused());
			ReflectionHelpers.callInstanceMethod(library(), "runs",
					ReflectionHelpers.ClassParameter.from(Object.class,
							new Object()));
		} finally {
			held.countDown();
		}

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
		until("the library", () -> projects.libraryKey() != null);
		open("one.frag");
		((PassesSheet) ReflectionHelpers.getField(library(), "passes"))
				.toggle();
		screen.get().findViewById(R.id.passes_pause).performClick();
		assertTrue(paused());
		open("two.frag");
		assertFalse(paused());
	}
}
