package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// Undo after the screen was left, a Delete that waits while something else
// is asked, and what keeps one file from going without a question.
@RunWith(RobolectricTestRunner.class)
public class DeleteWaitsTest {
	private static final String USER =
			"#include \"common.glsl\"\nvoid main() {}\n";
	private static final ProjectPath COMMON = path("Sun/common.glsl");

	@Rule
	public final Screens screens = new Screens();
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final CountDownLatch held = new CountDownLatch(1);
	private final List<CountDownLatch> blocks = new ArrayList<>();
	private ActivityController<MainActivity> controller;
	private Projects projects;
	private NavigationDrawer drawer;
	private FolderActions actions;
	private OpenProject project;
	private String key;

	@Before
	public void open() {
		controller = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(controller);
		Object screen = ReflectionHelpers.getField(controller.get(), "screen");
		drawer = ReflectionHelpers.getField(screen, "drawer");
		actions = ReflectionHelpers.getField(drawer, "folderActions");
		ProjectFile file = ReflectionHelpers.getField(screen, "open");
		project = file.getProject();
		key = project.id();
		projects = ReflectionHelpers.<ProjectHolds>getField(drawer, "holds")
				.projects();
		write("Sun/main.frag", USER);
		write("Sun/common.glsl", "float one;\n");
	}

	@After
	public void release() {
		held.countDown();
		// A test that failed before it let go would hold the storage, and
		// what ends the test waits for that.
		blocks.forEach(CountDownLatch::countDown);
	}

	private void gone(String path) {
		drawer.delete(key, project, path(path));
		// The answers first: else the half second brings the question.
		drain();
		waited();
		drain();
	}

	private int asideInSun() {
		return new File(root(), "Sun").list((dir, name) ->
				name.startsWith(".shadereditor-deleted-")).length;
	}

	private void asksFor(String path) {
		assertNotNull(read(path));
		gone(path);
		assertNotNull(path + " went without a question", read(path));
		assertNotNull("a question", ShadowDialog.getLatestDialog());
	}

	private ProjectHolds holds() {
		return ReflectionHelpers.getField(drawer, "holds");
	}

	private String asked() {
		AlertDialog a = latest();
		return a == null ? "no question" : said(a);
	}

	// A's Undo stands; B is deleted, Home before B went; back.
	@Test(timeout = 60000)
	public void homeWhileTheSecondGoes() {
		write("Sun/a.glsl", "float a;\n");
		write("Sun/b.glsl", "float b;\n");
		drawer.delete(key, project, path("Sun/a.glsl"));
		awaitOffer();
		drawer.delete(key, project, path("Sun/b.glsl"));
		controller.pause().stop();
		drain();
		waited();
		drain();
		assertNull(read("Sun/b.glsl"));
		assertNotNull("offered while away", holds().offered());
		controller.restart().resume();
		main().idleFor(Duration.ofSeconds(1));
		drain();
		assertNotNull("the offer ended a second after the return",
				holds().offered());
		undo().performClick();
		drain();
		assertNotNull("Undo brings it back", read("Sun/b.glsl"));
	}

	// Two deletions that both end while away.
	@Test(timeout = 60000)
	public void homeWhileTwoGo() {
		write("Sun/a.glsl", "float a;\n");
		write("Sun/b.glsl", "float b;\n");
		drawer.delete(key, project, path("Sun/a.glsl"));
		controller.pause().stop();
		drain();
		drawer.delete(key, project, path("Sun/b.glsl"));
		drain();
		waited();
		drain();
		controller.restart().resume();
		main().idleFor(Duration.ofSeconds(1));
		drain();
		assertNotNull("the offer ended", holds().offered());
	}

	@Test(timeout = 60000)
	public void awayTwiceThenItsTimeRunsOut() {
		write("Sun/a.glsl", "float a;\n");
		drawer.delete(key, project, path("Sun/a.glsl"));
		awaitOffer();
		for (int i = 0; i < 2; ++i) {
			controller.pause().stop();
			main().idleFor(Duration.ofMinutes(1));
			controller.restart().resume();
			for (int at = 0; at < 6; ++at) {
				main().idleFor(Duration.ofSeconds(1));
			}
			assertNotNull("offer " + i, holds().offered());
		}
		main().idleFor(Duration.ofSeconds(12));
		drain();
		assertNull(holds().offered());
		assertEquals(0, asideInSun());
	}

	// Seen off, the screen is destroyed for good.
	@Test(timeout = 60000)
	public void leftForGoodWhileAway() {
		write("Sun/a.glsl", "float a;\n");
		drawer.delete(key, project, path("Sun/a.glsl"));
		awaitOffer();
		File sun = new File(root(), "Sun");
		controller.pause().stop();
		controller.get().finish();
		controller.destroy();
		until("nothing set aside", () -> sun.list((d, n) -> n.startsWith(
				".shadereditor-deleted-")).length == 0);
	}

	@Test(timeout = 60000)
	public void turnedWhileAway() {
		write("Sun/a.glsl", "float a;\n");
		drawer.delete(key, project, path("Sun/a.glsl"));
		awaitOffer();
		controller.pause().stop();
		main().idleFor(Duration.ofMinutes(1));
		controller.restart().resume();
		controller.recreate();
		until("Undo", () -> undo() != null);
		undo().performClick();
		awaitStored("Sun/a.glsl", true);
	}

	// Move asked within the wait.
	@Test(timeout = 60000)
	public void moveWithinTheWait() {
		write("Sun/one.glsl", "float a;\n");
		write("Sun/two.glsl", "float b;\n");
		hold();
		drawer.delete(key, project, path("Sun/one.glsl"));
		drawer.move(key, project, path("Sun/two.glsl"));
		held.countDown();
		drain();
		waited();
		drain();
		boolean asked = ShadowDialog.getShownDialogs().stream()
				.anyMatch(d -> d instanceof AlertDialog && d.isShowing());
		assertTrue("one.glsl stays and nothing was said",
				read("Sun/one.glsl") == null || asked);
	}

	// The marking that asked for it was all that held the folder, and ends.
	private void deleteOfAMarkingThatEnds(String... files) {
		List<ProjectPath> paths = new ArrayList<>();
		for (String file : files) {
			write(file, "float a;\n");
			paths.add(path(file));
		}
		Object held = ReflectionHelpers.<Map<?, ?>>getField(
				ReflectionHelpers.getField(holds(), "shared"), "held")
				.get(project);
		int others = ReflectionHelpers.getField(held, "count");
		actions.delete(key, project, paths, "", false);
		for (int i = 0; i < others; ++i) {
			holds().release(project);
		}
	}

	@Test(timeout = 60000)
	public void aFolderNobodyElseHasOpenStaysForItsQuestion() {
		File sun = new File(root(), "Sun");
		deleteOfAMarkingThatEnds("Sun/a.glsl", "Sun/b.glsl");
		assertFalse("dropped", project.closed());
		View delete = latest().getButton(DialogInterface.BUTTON_POSITIVE);
		until("who uses them", delete::isEnabled);
		delete.performClick();
		until("both go", () -> !new File(sun, "a.glsl").exists() &&
				!new File(sun, "b.glsl").exists());
	}

	@Test(timeout = 60000)
	public void aCancelledDeleteLetsItsFolderClose() {
		deleteOfAMarkingThatEnds("Sun/one.glsl");
		assertFalse(project.closed());
		actions.cancelDeletion();
		assertTrue(project.closed());
		assertTrue(new File(root(), "Sun/one.glsl").exists());
	}

	// The sheet of a picture began it: the second one leaves nothing behind
	// that would drop the next.
	@Test(timeout = 60000)
	public void theSecondDeleteOfAFileDoesNotStopALaterOne() {
		write("Sun/one.glsl", "float a;\n");
		hold();
		actions.delete(key, project, List.of(path("Sun/one.glsl")),
				"one.glsl", false);
		drawer.delete(key, project, path("Sun/one.glsl"));
		held.countDown();
		until("it goes", () -> read("Sun/one.glsl") == null);
		drain();
		write("Sun/one.glsl", "float a;\n");
		drawer.delete(key, project, path("Sun/one.glsl"));
		until("it goes again", () -> read("Sun/one.glsl") == null);
	}

	// Rename and Move of the very file, asked within the wait.
	@Test(timeout = 60000)
	public void nothingElseOfTheFileWithinTheWait() {
		write("Sun/one.glsl", "float a;\n");
		hold();
		drawer.delete(key, project, path("Sun/one.glsl"));
		drawer.rename(key, project, path("Sun/one.glsl"));
		drawer.move(key, project, path("Sun/one.glsl"));
		assertFalse("a dialog for a file that goes",
				ShadowDialog.getShownDialogs().stream()
						.anyMatch(Dialog::isShowing));
		held.countDown();
		drain();
		waited();
		drain();
		assertNull(read("Sun/one.glsl"));
	}

	@Test(timeout = 60000)
	public void aPassNamedByItsVertexShader() {
		write("Sun/user.frag", "#pragma se input \"blur.vert\"\n" +
				"uniform sampler2D blur;\nvoid main() {}\n");
		write("Sun/blur.frag", "void main() {}\n");
		write("Sun/blur.vert", "void main() {}\n");
		asksFor("Sun/blur.frag");
	}

	@Test(timeout = 60000)
	public void anEntryNamedMainInAFolderBelow() {
		write("Pond/shader-project.json", "{\"entry\": \"src/main.frag\"}");
		write("Pond/src/main.frag", "void main() {}\n");
		asksFor("Pond/src/main.frag");
	}

	@Test(timeout = 60000)
	public void aModelOfALaterVersion() {
		write("Sun/a.frag", "void main() {}\n");
		write("Sun/a.vert", "#pragma se draw triangles model=\"ship.obj\"\n" +
				"void main() {}\n");
		write("Sun/ship.obj", "v 0 0 0\n");
		asksFor("Sun/ship.obj");
	}

	@Test(timeout = 60000)
	public void anUnknownOptionOfAKnownLine() {
		write("Sun/a.frag", "#pragma se input \"p.frag\" mask=\"m.png\"\n" +
				"void main() {}\n");
		write("Sun/p.frag", "void main() {}\n");
		write("Sun/m.png", "x\n");
		asksFor("Sun/m.png");
	}

	// The other way: does it still go without a question?
	private void goes(String name, String text) {
		write("Sun/alone.glsl", "float two;\n");
		write(name, text);
		gone("Sun/alone.glsl");
		assertNull("asked: " + asked(), read("Sun/alone.glsl"));
	}

	@Test(timeout = 60000)
	public void besideForeignPragmas() {
		goes("Sun/f.frag", "#pragma STDGL invariant(all)\n" +
				"#pragma optimize(on)\n#pragma use input\n" +
				"#pragma once\n#pragma sequence\nvoid main() {}\n");
	}

	@Test(timeout = 60000)
	public void besideAFileThatIsNoText() {
		write("Sun/alone.glsl", "float two;\n");
		queued(store -> store.write(path("Sun/song.mp3"), new byte[]{
				'I', 'D', '3', 3, 0, 0, (byte) 0xff, (byte) 0xfb, (byte) 0x90,
				0, 0, (byte) 0xc3, 0, 1}, null));
		gone("Sun/alone.glsl");
		assertNull("asked: " + asked(), read("Sun/alone.glsl"));
	}

	private void asksNaming(String other, String text) {
		write("Sun/alone.glsl", "float two;\n");
		write(other, text);
		asksFor("Sun/alone.glsl");
		String name = other.substring(other.lastIndexOf('/') + 1);
		assertEquals(RuntimeEnvironment.getApplication().getString(
				R.string.nav_not_checked, name), asked());
	}

	@Test(timeout = 60000)
	public void besideAnOldLineElsewhere() {
		asksNaming("Other/old.frag",
				"#pragma se target scale=0.5\nvoid main() {}\n");
	}

	@Test(timeout = 60000)
	public void besideALineHalfTyped() {
		asksNaming("Other/half.frag", "#pragma se \nvoid main() {}\n");
	}

	@Test(timeout = 60000)
	public void besideAFileThatCannotBeRead() {
		write("Sun/alone.glsl", "float two;\n");
		write("Other/shut.frag", "void main() {}\n");
		File shut = new File(root(), "Other/shut.frag");
		assertTrue(shut.setReadable(false));
		try {
			asksFor("Sun/alone.glsl");
			assertEquals(RuntimeEnvironment.getApplication().getString(
					R.string.nav_not_checked, "shut.frag"), asked());
		} finally {
			shut.setReadable(true);
		}
	}

	@Test(timeout = 60000)
	public void threeInOneWait() {
		for (String n : List.of("x", "y", "z")) {
			write("Sun/" + n + ".glsl", "float a;\n");
		}
		hold();
		for (String n : List.of("x", "y", "z")) {
			drawer.delete(key, project, path("Sun/" + n + ".glsl"));
		}
		held.countDown();
		drain();
		waited();
		drain();
		assertEquals(2, ShadowDialog.getShownDialogs().stream()
				.filter(d -> d instanceof AlertDialog && d.isShowing())
				.count());
		assertNull(read("Sun/z.glsl"));
		assertNotNull(read("Sun/x.glsl"));
		assertNotNull(read("Sun/y.glsl"));
	}

	// Storage refuses to set anything aside from here on.
	private void endUndo() {
		ReflectionHelpers.setField(ReflectionHelpers.<Object>getField(
				project, "texts"), "cannotSetAside", true);
	}

	private AlertDialog awaitQuestion(String name) {
		until("the question about " + name, () -> latest() != null &&
				latest().isShowing() && title(latest()).contains(name));
		return latest();
	}

	private static String title(AlertDialog question) {
		return ((TextView) question.findViewById(
				androidx.appcompat.R.id.alertTitle)).getText().toString();
	}

	private static void press(AlertDialog question, int button) {
		question.getButton(button).performClick();
	}

	// Undo goes after it was looked whether there is one, on the one queue.
	@Test(timeout = 60000)
	public void undoEndsAfterItWasLookedFor() {
		write("Sun/alone.glsl", "float two;\n");
		drawer.delete(key, project, path("Sun/alone.glsl"));
		projects.change(key, store -> {
			endUndo();
			return new ProjectStore.Done(null);
		}, done -> {
		});
		AlertDialog asked = awaitQuestion("alone.glsl");
		assertEquals(text(R.string.nav_delete_no_undo), said(asked));
		assertNotNull("deleted unasked", read("Sun/alone.glsl"));
		press(asked, DialogInterface.BUTTON_NEGATIVE);
		drain();
		assertNotNull(read("Sun/alone.glsl"));

		drawer.delete(key, project, path("Sun/alone.glsl"));
		drain();
		waited();
		AlertDialog again = latest();
		assertTrue(said(again).contains(text(R.string.nav_delete_no_undo)));
		press(again, DialogInterface.BUTTON_POSITIVE);
		awaitStored("Sun/alone.glsl", false);
	}

	// The question for a folder did not say so.
	@Test(timeout = 60000)
	public void undoEndsWhileAFolderIsAskedAbout() {
		actions.delete(key, project, List.of(path("Sun")), "Sun", true);
		AlertDialog first = awaitQuestion("Sun");
		View delete = first.getButton(DialogInterface.BUTTON_POSITIVE);
		until("who uses it", delete::isEnabled);
		assertFalse(said(first).contains(text(R.string.nav_delete_no_undo)));
		endUndo();
		delete.performClick();
		until("asked again", () -> latest() != first);
		assertNotNull("deleted unasked", read("Sun/main.frag"));
		assertEquals(text(R.string.nav_delete_no_undo), said(latest()));
		press(latest(), DialogInterface.BUTTON_POSITIVE);
		awaitStored("Sun/main.frag", false);
	}

	// Two are deleted: a.glsl went, and b.glsl is asked about.
	private AlertDialog oneOfTwoStays() {
		write("Sun/a.glsl", "float a;\n");
		write("Sun/b.glsl", "float b;\n");
		actions.delete(key, project, List.of(path("Sun/a.glsl"),
				path("Sun/b.glsl")), "", false);
		AlertDialog first = latest();
		View delete = first.getButton(DialogInterface.BUTTON_POSITIVE);
		until("who uses them", delete::isEnabled);
		delete.performClick();
		awaitDeleted();
		endUndo();
		AlertDialog asked = awaitQuestion("b.glsl");
		assertNotNull("deleted unasked", read("Sun/b.glsl"));
		assertNull(read("Sun/a.glsl"));
		return asked;
	}

	// The first of them went, and nothing of what follows was done.
	private void awaitDeleted() {
		Screens.untilJust("a went", () -> project.events(0).stream()
				.anyMatch(event -> event.change() instanceof
						OpenProject.Deleted));
	}

	private void undoBringsBackA() {
		awaitOffer();
		undo().performClick();
		awaitStored("Sun/a.glsl", true);
	}

	// The question covers the message: its time begins with the answer.
	@Test(timeout = 60000)
	public void undoOfTheOthersOutlastsTheQuestion() {
		AlertDialog asked = oneOfTwoStays();
		main().idleFor(Duration.ofSeconds(30));
		drain();
		press(asked, DialogInterface.BUTTON_NEGATIVE);
		undoBringsBackA();
		assertNotNull(read("Sun/b.glsl"));
	}

	// Storage can rename again: one Undo brings back both.
	@Test(timeout = 60000)
	public void undoOfTheRestKeepsThatOfTheOthers() {
		AlertDialog asked = oneOfTwoStays();
		ReflectionHelpers.setField(ReflectionHelpers.<Object>getField(
				project, "texts"), "cannotSetAside", false);
		press(asked, DialogInterface.BUTTON_POSITIVE);
		awaitStored("Sun/b.glsl", false);
		undoBringsBackA();
		awaitStored("Sun/b.glsl", true);
	}

	@Test(timeout = 60000)
	public void undoOfTheOthersStandsWhereTheRestGoesForGood() {
		AlertDialog asked = oneOfTwoStays();
		press(asked, DialogInterface.BUTTON_POSITIVE);
		awaitStored("Sun/b.glsl", false);
		undoBringsBackA();
		assertNull(read("Sun/b.glsl"));
	}

	@Test(timeout = 60000)
	public void undoOfTheOthersIsOnTheScreenMadeUnderTheQuestion() {
		AlertDialog asked = oneOfTwoStays();
		controller.recreate();
		assertFalse(asked.isShowing());
		until("Undo", () -> undo() != null);
		undo().performClick();
		awaitStored("Sun/a.glsl", true);
		assertNotNull(read("Sun/b.glsl"));
	}

	@Test(timeout = 60000)
	public void undoOfTheOthersWaitsWhileTheAppIsLeftUnderTheQuestion() {
		AlertDialog asked = oneOfTwoStays();
		controller.pause().stop();
		main().idleFor(Duration.ofMinutes(5));
		controller.restart().resume();
		assertTrue(asked.isShowing());
		press(asked, DialogInterface.BUTTON_NEGATIVE);
		undoBringsBackA();
	}

	// Nobody can ask for it anymore: nothing hidden stays.
	@Test(timeout = 60000)
	public void leftForGoodUnderTheQuestion() {
		oneOfTwoStays();
		File sun = new File(root(), "Sun");
		controller.get().finish();
		controller.pause().stop().destroy();
		until("nothing set aside", () -> sun.list((d, n) -> n.startsWith(
				".shadereditor-deleted-")).length == 0);
		assertTrue(new File(sun, "b.glsl").exists());
	}

	// As above, under the question about unsaved text.
	@Test(timeout = 60000)
	public void undoOfTheOthersIsOnTheScreenMadeUnderTheUnsavedText() {
		write("Sun/a.glsl", "float a;\n");
		write("Sun/b.glsl", "float b;\n");
		boolean[] loaded = {false};
		project.load(path("Sun/b.glsl"), 0, said -> loaded[0] = true);
		until("loaded", () -> loaded[0]);
		actions.delete(key, project, List.of(path("Sun/a.glsl"),
				path("Sun/b.glsl")), "", false);
		AlertDialog first = latest();
		View delete = first.getButton(DialogInterface.BUTTON_POSITIVE);
		until("who uses them", delete::isEnabled);
		delete.performClick();
		awaitDeleted();
		project.document(path("Sun/b.glsl")).replace(0, 0,
				de.markusfisch.android.shadereditor.editor.Text.of("// "));
		until("the text", () -> latest() != first);
		controller.recreate();
		until("Undo", () -> undo() != null);
		undo().performClick();
		awaitStored("Sun/a.glsl", true);
	}

	// a.glsl has no Undo anymore, and b.glsl is typed in before it goes.
	@Test(timeout = 60000)
	public void keepingTheTextOfOneStillAsksAboutTheOther() {
		write("Sun/a.glsl", "float a;\n");
		write("Sun/b.glsl", "float b;\n");
		boolean[] loaded = {false};
		project.load(path("Sun/b.glsl"), 0, said -> loaded[0] = true);
		until("loaded", () -> loaded[0]);
		actions.delete(key, project, List.of(path("Sun/a.glsl"),
				path("Sun/b.glsl")), "", false);
		AlertDialog first = latest();
		View delete = first.getButton(DialogInterface.BUTTON_POSITIVE);
		until("who uses them", delete::isEnabled);
		endUndo();
		CountDownLatch storage = block();
		delete.performClick();
		main().idle();
		project.document(path("Sun/b.glsl")).replace(0, 0,
				de.markusfisch.android.shadereditor.editor.Text.of("// "));
		storage.countDown();
		until("the text", () -> latest() != first);
		AlertDialog text = latest();
		press(text, DialogInterface.BUTTON_NEGATIVE);
		until("asked about a", () -> latest() != text);
		assertTrue(title(latest()).contains("a.glsl"));
		assertEquals(text(R.string.nav_delete_no_undo), said(latest()));
		press(latest(), DialogInterface.BUTTON_POSITIVE);
		awaitStored("Sun/a.glsl", false);
		assertNotNull(read("Sun/b.glsl"));
	}

	private void awaitOffer() {
		ProjectHolds holds = ReflectionHelpers.getField(drawer, "holds");
		until("Undo", () -> holds.offered() != null && undo() != null);
	}

	// The Undo of the message shown, or null.
	@Nullable
	private View undo() {
		for (View root : ReflectionHelpers.<List<View>>getField(
				ReflectionHelpers.callStaticMethod(ReflectionHelpers.loadClass(
						getClass().getClassLoader(),
						"android.view.WindowManagerGlobal"), "getInstance"),
				"mViews")) {
			View action = root.findViewById(
					com.google.android.material.R.id.snackbar_action);
			if (action != null && action.isShown() && text(R.string.undo)
					.contentEquals(((TextView) action).getText())) {
				return action;
			}
		}
		return null;
	}

	private File root() {
		return new File(ReflectionHelpers.<File>callInstanceMethod(
				projects.library(), "folder").getPath());
	}

	// What the queue and the main thread have for each other is run.
	private void drain() {
		for (int i = 0; i < 20; ++i) {
			read("Sun/main.frag");
		}
	}

	private CountDownLatch block() {
		CountDownLatch latch = new CountDownLatch(1);
		blocks.add(latch);
		projects.change(key, store -> {
			try {
				latch.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return new ProjectStore.Done(null);
		}, done -> {
		});
		return latch;
	}

	private void hold() {
		projects.change(key, store -> {
			try {
				held.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return new ProjectStore.Done(null);
		}, done -> {
		});
	}

	// Each look is a task of the queue, so it waits for what is before it.
	private void awaitStored(String path, boolean there) {
		while ((read(path) != null) != there) {
			main().idle();
		}
	}

	private static ShadowPausedLooper main() {
		return (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
	}

	private static void waited() {
		main().idleFor(Duration.ofMillis(FolderActions.ANSWERS_MS));
	}

	private static AlertDialog latest() {
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}

	private static String said(AlertDialog question) {
		return ((TextView) question.findViewById(android.R.id.message))
				.getText()
				.toString();
	}

	private String text(int id) {
		return RuntimeEnvironment.getApplication()
				.getString(id);
	}

	private <T> T queued(java.util.function.Function<ProjectStore, T> task) {
		List<T> made = new ArrayList<>();
		boolean[] ran = {false};
		projects.change(key, store -> {
			made.add(task.apply(store));
			return new ProjectStore.Done(null);
		}, done -> ran[0] = true);
		until("the run", () -> ran[0]);
		return made.get(0);
	}

	private void write(String path, String text) {
		queued(store -> store.write(path(path),
				text.getBytes(StandardCharsets.UTF_8), null));
	}

	@Nullable
	private String read(String path) {
		return queued(store -> store.read(path(path))
				instanceof ProjectFiles.Content content
				? new String(content.bytes(), StandardCharsets.UTF_8)
				: null);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.of(path);
	}
}
