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

// What Delete, Rename and Move show while who uses the file is not yet
// read, on the main screen, the reading held on the projects' queue.
@RunWith(RobolectricTestRunner.class)
public class AsksAtOnceTest {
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

	@Test
	public void twoFoldersOfOneNameAreToldApart() {
		List<ProjectPath> users = List.of(ProjectPath.of("a/x/main.frag"),
				ProjectPath.of("b/x/main.frag"));
		assertEquals("a/x/main.frag", FolderActions.named(users, 0));
		assertEquals("b/x/main.frag", FolderActions.named(users, 1));
	}

	@Test(timeout = 60000)
	public void aFileIsAskedAboutAtOnceAndMayBeDeletedBeforeItIsRead() {
		drawer.delete(key, project, COMMON);
		hold();
		AlertDialog question = questioned();
		assertEquals(text(R.string.nav_reading_by), said(question).trim());

		View delete = question.getButton(DialogInterface.BUTTON_POSITIVE);
		until("Delete enabled", delete::isEnabled);
		assertEquals(text(R.string.nav_reading_by), said(question).trim());
		delete.performClick();
		held.countDown();

		awaitStored("Sun/common.glsl", false);
	}

	@Test(timeout = 60000)
	public void theAnswerComesInTheSameDialog() {
		hold();
		drawer.delete(key, project, COMMON);
		AlertDialog question = questioned();
		held.countDown();

		String used = activity(R.string.nav_read_by, "Sun/main.frag");
		until("what uses it", () -> used.equals(said(question)));
		assertEquals(question, latest());
		TextView line = question.findViewById(android.R.id.message);
		assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE,
				line.getAccessibilityLiveRegion());
	}

	@Test(timeout = 60000)
	public void whereNothingUsesItThatIsSaidAndNoRoomIsLeft() {
		write("Sun/alone.glsl", "float two;\n");
		hold();
		drawer.delete(key, project, path("Sun/alone.glsl"));
		AlertDialog question = questioned();
		assertEquals(3, said(question).split("\n", -1).length);
		held.countDown();

		until("that nothing uses it", () -> "Nothing else uses it.".equals(said(question)));
	}

	@Test(timeout = 60000)
	public void whatNothingUsesGoesWithoutAQuestionAndUndoBringsItBack() {
		write("Sun/alone.glsl", "float two;\n");

		drawer.delete(key, project, path("Sun/alone.glsl"));
		awaitOffer();

		assertNull(ShadowDialog.getLatestDialog());
		assertNull(read("Sun/alone.glsl"));
		undo().performClick();
		awaitStored("Sun/alone.glsl", true);
	}

	@Test(timeout = 60000)
	public void aTurnBeforeTheAnswersDeletesNothing() {
		write("Sun/alone.glsl", "float two;\n");
		hold();
		drawer.delete(key, project, path("Sun/alone.glsl"));

		drawer.destroy();
		held.countDown();
		drain();
		waited();

		assertNull(ShadowDialog.getLatestDialog());
		assertNotNull(read("Sun/alone.glsl"));
	}

	@Test(timeout = 60000)
	public void aTapBesideTheQuestionKeepsIt() {
		drawer.delete(key, project, COMMON);

		assertFalse(Shadows.shadowOf((Dialog) questioned())
				.isCancelableOnTouchOutside());
	}

	@Test(timeout = 60000)
	public void aFolderMayBeDeletedBeforeWhoUsesItIsTold() {
		deleteFolder("Sun");
		AlertDialog question = latest();
		hold();
		View delete = question.getButton(DialogInterface.BUTTON_POSITIVE);
		until("Delete enabled", delete::isEnabled);
		held.countDown();
		assertFalse(said(question).contains("cannot be undone"));
	}

	// Its folder cannot be written: nothing in it can be renamed.
	@Test(timeout = 60000)
	public void whatHasNoUndoWaitsUntilWhoUsesItIsTold() {
		write("Sun/in/deep.glsl", "float deep;\n");
		File sun = new File(root(), "Sun");
		assertTrue(sun.setWritable(false));
		try {
			deleteFolder("Sun/in");
			AlertDialog question = latest();
			hold();
			View delete = question.getButton(DialogInterface.BUTTON_POSITIVE);
			until("the warning that it cannot be undone", () -> said(question).contains("cannot be undone"));
			assertFalse(delete.isEnabled());

			held.countDown();

			until("Delete enabled", delete::isEnabled);
		} finally {
			assertTrue(sun.setWritable(true));
		}
	}

	@Test(timeout = 60000)
	public void undoOfAFolderOutlivesATurn() {
		deleteSun();

		controller.recreate();
		until("Undo", () -> undo() != null);
		undo().performClick();

		awaitStored("Sun/common.glsl", true);
		assertEquals(List.of(), aside());
	}

	@Test(timeout = 60000)
	public void aSecondDeletionEndsTheUndoOfTheFirst() {
		write("Moon/x.glsl", "float x;\n");
		deleteSun();
		deleteFolder("Moon");
		confirm();
		until("x.glsl gone", () -> read("Moon/x.glsl") == null);

		until("Undo and one set aside", () -> undo() != null && aside().size() == 1);
		undo().performClick();

		awaitStored("Moon/x.glsl", true);
		assertNull(read("Sun/common.glsl"));
	}

	@Test(timeout = 60000)
	public void theScreenLeftForGoodEndsTheUndo() {
		deleteSun();

		controller.pause().stop().destroy();

		until("nothing set aside", () -> aside().isEmpty());
		assertNull(read("Sun/common.glsl"));
	}

	@Test(timeout = 60000)
	public void aTurnWhileItIsDeletedStillOffersUndo() {
		deleteSunWhileHeld();

		controller.recreate();
		main().idle();
		assertNull(undo());
		held.countDown();
		drain();

		assertNull(read("Sun/common.glsl"));
		undo().performClick();
		awaitStored("Sun/common.glsl", true);
	}

	@Test(timeout = 60000)
	public void anUndoRefusedDuringATurnIsOfferedAgain() {
		deleteSun();
		write("Sun/theirs.glsl", "float theirs;\n");
		hold();
		undo().performClick();

		controller.recreate();
		main().idle();
		held.countDown();
		drain();

		assertNotNull(undo());
		assertEquals(1, aside().size());
	}

	@Test(timeout = 60000)
	public void leftForGoodWhileItIsDeletedKeepsNothing() {
		deleteSunWhileHeld();

		controller.pause().stop().destroy();
		held.countDown();
		drain();

		assertNull(read("Sun/common.glsl"));
		assertEquals(List.of(), aside());
	}

	// Once it is removed the app may not write there anymore.
	@Test(timeout = 60000)
	public void aFolderTakenOffTheListKeepsNothingSetAside()
			throws IOException {
		File folder = temp.newFolder("linked");
		File file = new File(folder, "old/x.glsl");
		assertTrue(file.getParentFile().mkdir() && file.createNewFile());
		String linked = projects.sessions().open(new ProjectSessions.Locator(
				ProjectSessions.Kind.DIRECTORY, folder.getPath()));
		OpenProject[] opened = {null};
		ProjectHolds holds = ReflectionHelpers.getField(drawer, "holds");
		holds.look(linked, it -> opened[0] = it.project());
		until("the project opened", () -> opened[0] != null);
		actions.delete(linked, opened[0], List.of(path("old")), "old",
				true);
		confirm();
		awaitOffer();
		assertEquals(1, folder.list().length);
		holds.release(opened[0]);

		ReflectionHelpers.callInstanceMethod(drawer, "removeNow",
				ClassParameter.from(String.class, linked));
		drain();

		assertEquals(0, folder.list().length);
		assertTrue(opened[0].closed());
		assertNull(projects.sessions().locator(linked));
	}

	// As choose does with a folder: it is always asked about.
	private void deleteFolder(String folder) {
		actions.delete(key, project, List.of(path(folder)),
				path(folder).getFileName(), true);
	}

	private void deleteSunWhileHeld() {
		deleteFolder("Sun");
		View delete = latest().getButton(DialogInterface.BUTTON_POSITIVE);
		until("Delete enabled", delete::isEnabled);
		hold();
		delete.performClick();
		main().idle();
	}

	private void deleteSun() {
		deleteFolder("Sun");
		confirm();
		awaitOffer();
		assertNull(read("Sun/common.glsl"));
		assertEquals(1, aside().size());
	}

	// The deletion has answered and its message is up. Another message may
	// stand there before that, with a button of its own.
	private void awaitOffer() {
		ProjectHolds holds = ReflectionHelpers.getField(drawer, "holds");
		until("Undo", () -> holds.offered() != null && undo() != null);
	}

	private void confirm() {
		View delete = latest().getButton(DialogInterface.BUTTON_POSITIVE);
		until("Delete enabled", delete::isEnabled);
		delete.performClick();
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

	private List<String> aside() {
		List<String> aside = new ArrayList<>();
		for (String name : root().list()) {
			if (name.startsWith(".shadereditor-deleted-")) {
				aside.add(name);
			}
		}
		return aside;
	}

	@Test(timeout = 60000)
	public void aTurnEndsWhatWasAsked() {
		hold();
		drawer.delete(key, project, COMMON);
		AlertDialog question = questioned();
		String reading = said(question);

		drawer.destroy();
		held.countDown();
		drain();

		assertEquals(reading, said(question));
	}

	@Test(timeout = 60000)
	public void anEarlyRenameShowsTheLinesAndWaitsForASecondTap() {
		AlertDialog asked = rename(COMMON, "base.glsl");
		View rename = asked.getButton(DialogInterface.BUTTON_POSITIVE);
		assertFalse(rename.isEnabled());
		assertEquals(text(R.string.nav_reading_by), ((TextView)
				asked.findViewById(R.id.name_message)).getText()
				.toString());

		held.countDown();

		until("Rename enabled", rename::isEnabled);
		drain();
		assertNotNull(read("Sun/common.glsl"));
		assertEquals(View.VISIBLE, asked.findViewById(R.id.also)
				.getVisibility());

		rename.performClick();

		awaitStored("Sun/base.glsl", true);
		// The line that named it followed.
		until("main.frag unsaved", () -> project.unsaved().contains(path("Sun/main.frag")));
		assertFalse(asked.isShowing());
	}

	@Test(timeout = 60000)
	public void anEarlyRenameWithNoLinesGoesOnByItself() {
		write("Sun/alone.glsl", "float two;\n");
		rename(path("Sun/alone.glsl"), "base.glsl");

		held.countDown();

		awaitStored("Sun/base.glsl", true);
	}

	@Test(timeout = 60000)
	public void aRenameCancelledAsTheAnswerComesDoesNothing()
			throws InterruptedException {
		write("Sun/alone.glsl", "float two;\n");
		CountDownLatch one = block();
		AlertDialog asked = ask(path("Sun/alone.glsl"), "base.glsl");
		boolean[] walked = {false};
		projects.change(key, store -> new ProjectStore.Done(null),
				done -> walked[0] = true);
		CountDownLatch two = block();
		one.countDown();
		until("the walk", () -> walked[0]);
		// The second half of the reading is queued behind two.
		CountDownLatch through = new CountDownLatch(1);
		projects.change(key, store -> {
			through.countDown();
			return new ProjectStore.Done(null);
		}, done -> {
		});
		two.countDown();
		through.await();
		// The answer waits on the main thread; Cancel is tapped first.
		asked.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		drain();

		assertNull(read("Sun/base.glsl"));
	}

	@Test(timeout = 60000)
	public void aFolderThatWasLeftIsNotMovedTo() {
		FolderChooser chooser = chooser();
		hold();
		use(chooser).performClick();
		chooser.browser().go(Level.folder(key, "Moon"));
		main().idle();
		use(chooser).performClick();
		chooser.browser().go(Level.folder(key, null));
		main().idle();

		held.countDown();
		drain();

		assertNull(read("common.glsl"));
		assertNull(read("Moon/common.glsl"));
	}

	@Test(timeout = 60000)
	public void theLastChoiceIsMovedOnce() {
		FolderChooser chooser = chooser();
		hold();
		use(chooser).performClick();
		chooser.browser().go(Level.folder(key, "Moon"));
		main().idle();
		chooser.browser().go(Level.folder(key, null));
		until("Use of the chooser enabled", use(chooser)::isEnabled);
		use(chooser).performClick();

		held.countDown();
		drain();

		assertNotNull(read("common.glsl"));
		assertNull(read("Sun/common.glsl"));
	}

	private AlertDialog ask(ProjectPath file, String to) {
		ReflectionHelpers.callInstanceMethod(actions, "rename",
				ClassParameter.from(String.class, key),
				ClassParameter.from(OpenProject.class, project),
				ClassParameter.from(ProjectPath.class, file),
				ClassParameter.from(List.class,
						new ArrayList<>(List.of(file.getFileName()))),
				ClassParameter.from(String.class, null));
		AlertDialog asked = latest();
		((EditText) asked.findViewById(R.id.name)).setText(to);
		asked.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		return asked;
	}

	// The name confirmed while the reading is held.
	private AlertDialog rename(ProjectPath file, String to) {
		CountDownLatch latch = block();
		AlertDialog asked = ask(file, to);
		new Thread(() -> {
			try {
				held.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			latch.countDown();
		}).start();
		return asked;
	}

	private FolderChooser chooser() {
		write("Moon/x.glsl", "float x;\n");
		ReflectionHelpers.callInstanceMethod(actions, "move",
				ClassParameter.from(String.class, key),
				ClassParameter.from(OpenProject.class, project),
				ClassParameter.from(List.class, List.of(COMMON)),
				ClassParameter.from(Level.class, Level.folder(key, "Sun")));
		FolderChooser chooser = ReflectionHelpers.getField(drawer, "chooser");
		View use = use(chooser);
		chooser.browser().go(Level.folder(key, "Moon"));
		until("Use enabled", use::isEnabled);
		chooser.browser().go(Level.folder(key, null));
		until("Use enabled", use::isEnabled);
		return chooser;
	}

	private static View use(FolderChooser chooser) {
		return ReflectionHelpers.<View>getField(chooser, "view")
				.findViewById(R.id.chooser_use);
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
		main().idleFor(Duration.ofMillis(FolderActions.answersMs));
	}

	// The question of a Delete, there by now with or without the answers.
	private static AlertDialog questioned() {
		waited();
		return latest();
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

	private String activity(int id, Object argument) {
		return RuntimeEnvironment.getApplication()
				.getString(id, argument);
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
