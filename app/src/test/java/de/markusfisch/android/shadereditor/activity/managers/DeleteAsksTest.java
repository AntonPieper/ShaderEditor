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
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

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
import de.markusfisch.android.shadereditor.service.TwoScreens;

// Delete of one file goes without a question only where it is known that
// nobody reads it, and waits for that without losing what was asked.
@RunWith(RobolectricTestRunner.class)
public class DeleteAsksTest {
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

	// As choose does with a folder: it is always asked about.
	private void deleteFolder(String folder) {
		actions.delete(key, project, List.of(path(folder)),
				path(folder).getFileName(), true);
	}

	private void gone(String path) {
		drawer.delete(key, project, path(path));
		// The answers first: else the half second brings the question.
		drain();
		waited();
		drain();
	}

	@Test(timeout = 60000)
	public void aControlReadByNothingGoes() {
		write("Sun/alone.glsl", "float two;\n");
		gone("Sun/alone.glsl");
		assertNull(read("Sun/alone.glsl"));
		assertNull(ShadowDialog.getLatestDialog());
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

	@Test(timeout = 60000)
	public void aControlIncludedIsAsked() {
		asksFor("Sun/common.glsl");
	}

	@Test(timeout = 60000)
	public void theVertexShaderOfAPass() {
		write("Sun/blur.frag", "void main() {}\n");
		write("Sun/blur.vert", "void main() {}\n");
		asksFor("Sun/blur.vert");
	}

	@Test(timeout = 60000)
	public void theEntryOfAManifest() {
		write("Pond/shader-project.json", "{\"entry\": \"wide.frag\"}");
		write("Pond/wide.frag", "void main() {}\n");
		asksFor("Pond/wide.frag");
	}

	@Test(timeout = 60000)
	public void readByPassSoundAndImageLines() {
		write("Sun/a.frag", "#pragma se input \"p.frag\"\n" +
				"#pragma se sound \"t.frag\"\n" +
				"#pragma se input \"i.png\"\nvoid main() {}\n");
		for (String name : List.of("p.frag", "t.frag", "i.png")) {
			write("Sun/" + name, "void main() {}\n");
			ShadowDialog.reset();
			asksFor("Sun/" + name);
		}
	}

	@Test(timeout = 60000)
	public void aLineThisVersionDoesNotKnow() {
		write("Sun/a.frag", "#pragma se follow \"p.frag\"\nvoid main() {}\n");
		write("Sun/p.frag", "void main() {}\n");
		asksFor("Sun/p.frag");
	}

	@Test(timeout = 60000)
	public void aManifestThatCannotBeUnderstood() {
		write("Pond/shader-project.json", "{\"entry\": ");
		write("Pond/wide.frag", "void main() {}\n");
		asksFor("Pond/wide.frag");
	}

	// The first is settled by the question while the second waits.
	@Test(timeout = 60000)
	public void theQuestionForTheFirstStillGetsItsAnswer() {
		write("Sun/two.glsl", "float b;\n");
		hold();
		drawer.delete(key, project, COMMON);
		drawer.delete(key, project, path("Sun/two.glsl"));
		AlertDialog asked = latest();
		held.countDown();
		until("what uses it", () -> said(asked).contains("main.frag"));
	}

	@Test(timeout = 60000)
	public void theReaderCannotBeRead() {
		File main = new File(root(), "Sun/main.frag");
		assertTrue(main.setReadable(false));
		try {
			asksFor("Sun/common.glsl");
		} finally {
			main.setReadable(true);
		}
	}

	@Test(timeout = 60000)
	public void theFolderOfTheReaderCannotBeListed() {
		write("Sun/in/user.frag",
				"#include \"../other.glsl\"\nvoid main() {}\n");
		write("Sun/other.glsl", "float o;\n");
		File in = new File(root(), "Sun/in");
		assertTrue(in.setReadable(false));
		try {
			asksFor("Sun/other.glsl");
		} finally {
			in.setReadable(true);
		}
	}

	@Test(timeout = 60000)
	public void unsavedTextThatReadsIt() {
		write("Sun/other.glsl", "float o;\n");
		write("Sun/user.frag", "void main() {}\n");
		ProjectPath user = path("Sun/user.frag");
		boolean[] loaded = {false};
		project.load(user, 0, said -> loaded[0] = true);
		until("loaded", () -> loaded[0]);
		var document = project.document(user);
		document.replace(0, 0, de.markusfisch.android.shadereditor.editor.Text.of("#include \"other.glsl\"\n"));
		asksFor("Sun/other.glsl");
	}

	// Deleted, and Delete tapped again before the list is without it. The
	// half second may end before or after the answer that says it is gone:
	// no question stands either way.
	@Test(timeout = 60000)
	public void aSecondTapAsksNothingAboutWhatWent() {
		write("Sun/alone.glsl", "float two;\n");
		ProjectPath alone = path("Sun/alone.glsl");
		drawer.delete(key, project, alone);
		awaitOffer();
		drawer.delete(key, project, alone);
		waited();
		drain();
		AlertDialog asked = latest();
		assertTrue(asked == null || !asked.isShowing());
		assertEquals(1, asideInSun());
		assertNotNull(undo());
	}

	@Test(timeout = 60000)
	public void twoTapsAtOnceDeleteOnce() {
		write("Sun/alone.glsl", "float two;\n");
		ProjectPath alone = path("Sun/alone.glsl");
		drawer.delete(key, project, alone);
		drawer.delete(key, project, alone);
		awaitOffer();
		waited();
		drain();
		assertNull(ShadowDialog.getLatestDialog());
		undo().performClick();
		awaitStored("Sun/alone.glsl", true);
	}

	// Two files, one after the other, the answers slow.
	@Test(timeout = 60000)
	public void anotherDeleteWithinTheWait() {
		write("Sun/one.glsl", "float a;\n");
		write("Sun/two.glsl", "float b;\n");
		hold();
		drawer.delete(key, project, path("Sun/one.glsl"));
		drawer.delete(key, project, path("Sun/two.glsl"));
		held.countDown();
		drain();
		waited();
		drain();
		assertNull(read("Sun/two.glsl"));
		assertTrue("one.glsl is still there and nothing was said",
				read("Sun/one.glsl") == null ||
						ShadowDialog.getLatestDialog() != null);
	}

	// Back ends the marking, which held the folder: only the X ends Delete.
	@Test(timeout = 60000)
	public void theFolderIsLetGoWithinTheWait() throws IOException {
		File folder = temp.newFolder("linked");
		assertTrue(new File(folder, "x.glsl").createNewFile());
		String linked = projects.sessions().open(new ProjectSessions.Locator(
				ProjectSessions.Kind.DIRECTORY, folder.getPath()));
		OpenProject[] opened = {null};
		ProjectHolds holds = ReflectionHelpers.getField(drawer, "holds");
		holds.look(linked, it -> opened[0] = it.project());
		until("the project opened", () -> opened[0] != null);
		hold();
		drawer.delete(linked, opened[0], path("x.glsl"));
		holds.release(opened[0]);
		assertFalse("dropped", opened[0].closed());
		held.countDown();
		drain();
		waited();
		drain();
		AlertDialog asked = latest();
		assertFalse(new File(folder, "x.glsl").exists());
		assertNull("a question", asked);
		undo().performClick();
		until("it is back", () -> new File(folder, "x.glsl").exists());
		until("the folder closes", opened[0]::closed);
	}

	// Home right after the tap, back after a while.
	@Test(timeout = 60000)
	public void leftAndBackAfterAMinute() {
		write("Sun/alone.glsl", "float two;\n");
		drawer.delete(key, project, path("Sun/alone.glsl"));
		controller.pause().stop();
		drain();
		waited();
		drain();
		main().idleFor(Duration.ofMinutes(1));
		drain();
		controller.start().resume();
		main().idle();
		assertTrue(read("Sun/alone.glsl") != null || undo() != null);
	}

	@Test(timeout = 60000)
	public void turnedWhileItGoes() {
		write("Sun/alone.glsl", "float two;\n");
		drawer.delete(key, project, path("Sun/alone.glsl"));
		awaitOffer();
		controller.recreate();
		until("Undo", () -> undo() != null);
		undo().performClick();
		awaitStored("Sun/alone.glsl", true);
	}

	@Test(timeout = 60000)
	@Config(shadows = TwoScreens.class)
	public void theWallpaper() throws Exception {
		installed("wallpaper", "Sun/wall.frag");
		TwoScreens.show(TwoScreens.On.OURS, TwoScreens.On.SAME);
		asksFor("Sun/wall.frag");
		assertSays(R.string.delete_is_wallpaper, true);
		assertSays(R.string.delete_is_lock_screen, false);
	}

	@Test(timeout = 60000)
	@Config(shadows = TwoScreens.class)
	public void theLockScreensOwn() throws Exception {
		installed("wallpaper", "Sun/wall.frag");
		installed("lockscreen", "Sun/locked.frag");
		TwoScreens.show(TwoScreens.On.OURS, TwoScreens.On.SAME);
		asksFor("Sun/locked.frag");
		assertSays(R.string.delete_is_lock_screen, true);
		assertSays(R.string.delete_is_wallpaper, false);

		ShadowDialog.reset();
		actions.delete(key, project, List.of(path("Sun/locked.frag"),
				path("Sun/wall.frag")), "2", false);
		until("the question", () -> ShadowDialog.getLatestDialog() != null);
		until("both", () -> said(latest()).contains(text(
				R.string.delete_has_lock_screen)) && said(latest()).contains(
				text(R.string.delete_has_wallpaper)));
	}

	// Its copy is there, and Android shows another picture.
	@Test(timeout = 60000)
	@Config(shadows = TwoScreens.class)
	public void whatTheLockScreenDoesNotShowIsNotAsked() throws Exception {
		installed("lockscreen", "Sun/locked.frag");
		TwoScreens.show(TwoScreens.On.OURS, TwoScreens.On.OTHER);
		gone("Sun/locked.frag");
		assertNull(read("Sun/locked.frag"));
	}

	private void assertSays(int text, boolean says) {
		until("the question", () -> says ==
				said(latest()).contains(text(text)));
	}

	// path runs as what is kept in the folder name.
	private void installed(String name, String path) throws IOException {
		write(path, "void main() {}\n");
		File snapshots = new File(RuntimeEnvironment.getApplication()
				.getFilesDir(), name);
		assertTrue(new File(snapshots, "1").mkdirs());
		java.nio.file.Files.write(new File(snapshots, "current").toPath(),
				("1\n1\nmain.frag\n" + path + "\n\n0\n1\n1\n")
						.getBytes(StandardCharsets.UTF_8));
	}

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
