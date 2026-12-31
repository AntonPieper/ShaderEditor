package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.Message;

// Every way to copy says which copy it saved, and the list, where it is
// in sight, scrolls to it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xhdpi")
public class CopySaidTest extends DrawerOnScreen {
	private static final String SHADER = "void main() {}\n";

	// Holds the projects' queue while closed.
	private CountDownLatch gate = new CountDownLatch(0);

	@Test
	public void theOpenShadersCopyIsSaid() throws IOException {
		start();
		ProjectPath example = openExample();

		ReflectionHelpers.<ShaderScreen>getField(screen, "screen").saveCopy();

		awaitSaid("Copy saved: " + nameOf(example));
	}

	// The screen made again while the copy is written says it.
	@Test
	public void aCopyWrittenAcrossATurnIsSaid() throws IOException {
		start();
		ProjectPath example = openExample();
		Object add = libraryAdd();

		ReflectionHelpers.<ShaderScreen>getField(screen, "screen").saveCopy();
		untilHeld("the copy asked for", () -> copying(add));
		turn();
		gate.countDown();

		awaitSaid("Copy saved: " + nameOf(example));
		awaitCopyOpen();
	}

	// Nor is it lost when the screen is made again once it is written, before
	// it is shown.
	@Test
	public void aTurnBeforeTheCopyIsShownStillOpensIt() throws IOException {
		start();
		ProjectPath example = openExample();
		Object add = libraryAdd();

		ReflectionHelpers.<ShaderScreen>getField(screen, "screen").saveCopy();
		untilHeld("the copy asked for", () -> copying(add));
		untilHeld("the copy written", () -> !copying(add));
		turn();
		gate.countDown();

		// What was said, the screen before this one said.
		awaitCopyOpen();
	}

	// Nor when the screen is made again while the copy's file is loaded.
	@Test
	public void aTurnWhileTheCopyIsLoadedStillOpensIt() throws IOException {
		start();
		ProjectPath example = openExample();
		String key = new Projects(screen).libraryKey();

		ReflectionHelpers.<ShaderScreen>getField(screen, "screen").saveCopy();
		// The library's project takes the copy as what runs, then loads it.
		ProjectPath copy = ProjectPath.of(nameOf(example) + "/main.frag");
		untilHeld("the copy to run", () -> {
			OpenProject library = ReflectionHelpers.<Map<String, OpenProject>>
					getField(ReflectionHelpers.<Object>getStaticField(
							Projects.class, "live"), "live").get(key);
			return library != null && copy.equals(library.running());
		});
		turn();
		gate.countDown();

		awaitCopyOpen();
	}

	// Nor once the screen was told of it, before its file is in the editor.
	@Test
	public void aTurnBeforeTheCopyToldOfIsShownStillOpensIt()
			throws IOException {
		start();
		openExample();
		boolean[] told = watch("onCopied");

		ReflectionHelpers.<ShaderScreen>getField(screen, "screen").saveCopy();
		untilHeld("the copy told of", () -> told[0]);
		turn();
		gate.countDown();

		awaitCopyOpen();
	}

	// The second screen is told, too, and turned before it shows the copy.
	@Test
	public void twoTurnsBeforeTheCopyIsShownStillOpenIt() throws IOException {
		start();
		openExample();
		boolean[] told = watch("onCopied");
		ReflectionHelpers.<ShaderScreen>getField(screen, "screen").saveCopy();
		untilHeld("the copy told of", () -> told[0]);
		turn();
		boolean[] again = watch("onAdded");
		untilHeld("told again", () -> again[0]);
		turn();
		gate.countDown();

		awaitCopyOpen();
	}

	// Whether what says what became of a copy has told the screen name.
	private boolean[] watch(String name) {
		Object add = libraryAdd();
		boolean[] told = {false};
		Object real = ReflectionHelpers.getField(add, "listener");
		ReflectionHelpers.setField(add, "listener", Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[]{LibraryAdd.Listener.class},
				(proxy, method, args) -> {
					told[0] |= method.getName().equals(name);
					method.setAccessible(true);
					return method.invoke(real, args);
				}));
		return told;
	}

	// Run one message at a time until done, with the projects' queue held
	// behind what it has before each: what the last message asks of that
	// queue, as to write the copy or to show it, waits for the gate.
	private void untilHeld(String what, BooleanSupplier done) {
		Screens.untilJust(what, () -> {
			if (done.getAsBoolean()) {
				return true;
			}
			gate.countDown();
			CountDownLatch next = new CountDownLatch(1);
			ReflectionHelpers.<Executor>getStaticField(Projects.class, "QUEUE")
					.execute(() -> {
						try {
							next.await();
						} catch (InterruptedException e) {
							throw new AssertionError(e);
						}
					});
			gate = next;
			return false;
		});
	}

	// Also for a test that failed: its end waits for the queue.
	@After
	public void openGate() {
		gate.countDown();
	}

	private Object libraryAdd() {
		return ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "libraryAdd");
	}

	private static boolean copying(Object add) {
		return ReflectionHelpers.getField(add, "copying");
	}

	private void turn() {
		controller.recreate();
		screen = controller.get();
	}

	private void awaitCopyOpen() {
		Screens.until("the copy open", () -> {
			work();
			return ReflectionHelpers.getField(ReflectionHelpers
					.<Object>getField(screen, "screen"), "open") instanceof
					ProjectFile shown && shown.getProject().id()
					.equals(new Projects(screen).libraryKey());
		});
	}

	private ProjectPath openExample() throws IOException {
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		ProjectPath example = ExamplesTest.shaders().stream()
				.filter(path -> path.getFileName().equals("main.frag"))
				.findFirst().orElseThrow(AssertionError::new);
		drawer.openFile(key, example, null);
		Object world = ReflectionHelpers.getField(screen, "screen");
		Screens.until("the example open", () -> ReflectionHelpers
				.<Object>getField(world, "open") instanceof ProjectFile shown &&
				shown.getPath().equals(example) &&
				shown.can(OpenItem.Action.SAVE_COPY) &&
				example.equals(shown.getProject().running()));
		return example;
	}

	private static String nameOf(ProjectPath example) {
		return example.getFolder()
				.substring(example.getFolder().lastIndexOf('/') + 1);
	}

	// One the database still holds is copied into the library.
	@Test
	public void theCopyOfAShaderNotMovedIsSaid() throws IOException {
		start();
		Object world = ReflectionHelpers.getField(screen, "screen");
		DataSource data = ReflectionHelpers.getField(world, "dataSource");
		long id = data.shader.insertShader(SHADER, "Old one", null, 1f);
		ShaderManager shaders = ReflectionHelpers.getField(world,
				"shaderManager");
		shaders.selectShader(id);
		Screens.until("the shader open", () -> {
			work();
			return ReflectionHelpers.getField(world, "open") == shaders &&
					shaders.can(OpenItem.Action.SAVE_COPY);
		});

		((ShaderScreen) world).saveCopy();

		awaitSaid("Copy saved: Old one.frag");
	}

	@Test
	public void theListScrollsToTheCopyBeside() throws IOException {
		start();
		// The copy sorts to the end of a list longer than the screen.
		for (int i = 0; i < 30; ++i) {
			file("Box/a" + i + ".frag", SHADER, 1);
		}
		file("Box/z.frag", SHADER, 1);
		enter("Box");
		open("Box/a0.frag");
		enter("Box");
		NavigationDrawer list = drawer;
		FolderActions folders = ReflectionHelpers.getField(list,
				"folderActions");
		ProjectFile edited = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "open");

		folders.saveCopyOf(edited.getProject().id(), edited.getProject(),
				ProjectPath.of("Box/z.frag"));

		awaitSaid("Copy saved: z copy.frag");
		Screens.until("the copy in sight", () -> {
			work();
			return inSight("z copy.frag");
		});
	}

	// Who drags the list after the copy is made stays where that leads.
	@Test
	public void aDraggedListStays() throws IOException {
		start();
		for (int i = 0; i < 30; ++i) {
			file("Box/a" + i + ".frag", SHADER, 1);
		}
		enter("Box");
		browser.comes("Box/z copy.frag");
		file("Box/z copy.frag", SHADER, 0);
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		for (int state : new int[]{RecyclerView.SCROLL_STATE_DRAGGING,
				RecyclerView.SCROLL_STATE_IDLE}) {
			ReflectionHelpers.callInstanceMethod(RecyclerView.class, list,
					"setScrollState", ReflectionHelpers.ClassParameter.from(
							int.class, state));
		}

		drawer.reread(new Projects(screen).libraryKey(),
				ProjectPath.of("Box/z copy.frag"));
		work();

		assertTrue(names().contains("z copy.frag"));
		assertFalse(inSight("z copy.frag"));
	}

	// Nor the one dragged while the copy was still being made.
	@Test
	public void aListDraggedWhileCopyingStays() throws IOException {
		start();
		for (int i = 0; i < 30; ++i) {
			file("Box/a" + i + ".frag", SHADER, 1);
		}
		file("Box/z.frag", SHADER, 1);
		enter("Box");
		open("Box/a0.frag");
		enter("Box");
		FolderActions folders = ReflectionHelpers.getField(drawer,
				"folderActions");
		ProjectFile edited = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "open");

		folders.saveCopyOf(edited.getProject().id(), edited.getProject(),
				ProjectPath.of("Box/z.frag"));
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		for (int state : new int[]{RecyclerView.SCROLL_STATE_DRAGGING,
				RecyclerView.SCROLL_STATE_IDLE}) {
			ReflectionHelpers.callInstanceMethod(RecyclerView.class, list,
					"setScrollState", ReflectionHelpers.ClassParameter.from(
							int.class, state));
		}

		awaitSaid("Copy saved: z copy.frag");
		work();
		assertFalse(inSight("z copy.frag"));
	}

	private void open(String path) {
		drawer.openFile(new Projects(screen).libraryKey(), ProjectPath.of(path), null);
		Object world = ReflectionHelpers.getField(screen, "screen");
		Screens.until(path + " open", () -> ReflectionHelpers
				.<Object>getField(world, "open") instanceof ProjectFile shown &&
				shown.getPath().equals(ProjectPath.of(path)));
	}

	// By frames: a clock that moves with every frame drawn, as in
	// Screens.until, can be past the message's time before the first look. A
	// failure names what was there instead: another message, a held one,
	// which drops the copy's, or a copy that never answered.
	private void awaitSaid(String said) {
		try {
			untilByFrames(said, () -> said.contentEquals(message()));
		} catch (AssertionError e) {
			Object world = ReflectionHelpers.getField(screen, "screen");
			Object add = ReflectionHelpers.getField(world, "libraryAdd");
			throw new AssertionError(e.getMessage() + "; the message is \"" +
					message() + "\", held " + Message.isHeld() +
					", still copying " +
					ReflectionHelpers.<Object>getField(add, "copying"), e);
		}
	}

	private String message() {
		TextView text = screen.findViewById(
				com.google.android.material.R.id.snackbar_text);
		return text == null ? "" : text.getText().toString();
	}

	private boolean inSight(String name) {
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		for (int i = 0; i < list.getChildCount(); ++i) {
			TextView said = list.getChildAt(i)
					.findViewById(R.id.navigation_name);
			if (said != null && String.valueOf(said.getText())
					.replace("\n", "").equals(Naming.shown(name))) {
				return true;
			}
		}
		return false;
	}
}
