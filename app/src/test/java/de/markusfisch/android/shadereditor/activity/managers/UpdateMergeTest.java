package de.markusfisch.android.shadereditor.activity.managers;

import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.os.Bundle;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.concurrent.Executor;
import java.util.concurrent.CountDownLatch;
import java.time.Duration;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.widget.CodeView;

// The conflicts of a library's update, on the screen: its sheet, the editor,
// and the sheet again.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class UpdateMergeTest {
	private static final String MINE =
			"float hash21(vec2 p) { return 0.5; }\n";
	private static final String FILE = "Sun/lib/noise/noise.glsl";
	private static final String HIDDEN =
			"Sun/lib/noise/.shadereditor-update/noise.glsl";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;

	@Before
	public void open() throws IOException {
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		write("Sun/main.frag", "void main() { gl_FragColor = vec4(1.0); }\n");
		write("Sun/shader-project.json", "{\"libraries\": " +
				"{\"noise\": \"shadereditor/noise@1\"}}\n");
		write(FILE, MINE);
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
	}

	private void write(String file, String text) throws IOException {
		File to = new File(folder, file);
		to.getParentFile().mkdirs();
		Files.write(to.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private String read(String file) throws IOException {
		return new String(Files.readAllBytes(new File(folder, file).toPath()),
				StandardCharsets.UTF_8);
	}

	// As the next task of the queue finds it.
	private <T> T ask(Function<ProjectStore, T> question) {
		AtomicReference<T> answer = new AtomicReference<>();
		boolean[] told = {false};
		ask(store -> {
			answer.set(question.apply(store));
		}, () -> told[0] = true);
		Screens.until("the queue", () -> told[0]);
		return answer.get();
	}

	private void ask(Consumer<ProjectStore> question, Runnable told) {
		new Projects(RuntimeEnvironment.getApplication()).change(files().key(),
				store -> {
					question.accept(store);
					return new ProjectStore.Done(null);
				}, done -> told.run());
	}

	// Asks anew after every no: with the last answer the main thread may have
	// taken all that would wake it again.
	private void until(String what, Predicate<ProjectStore> question) {
		AtomicBoolean yes = new AtomicBoolean();
		ask(store -> yes.set(question.test(store)), new Runnable() {
			@Override
			public void run() {
				if (!yes.get()) {
					ask(store -> yes.set(question.test(store)), this);
				}
			}
		});
		Screens.until(what, yes::get);
	}

	private String draft() {
		return ask(store -> store.read(ProjectPath.of(HIDDEN))
				instanceof ProjectFiles.Content content
				? new String(content.bytes(), StandardCharsets.UTF_8) : null);
	}

	private static boolean waits(ProjectStore store) {
		return HalfUpdate.waits(store, ProjectPath.of("Sun/lib/noise"));
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private ProjectFileManager files() {
		return ReflectionHelpers.getField(library(), "files");
	}

	private CodeView code() {
		return screen.get().findViewById(R.id.code_view);
	}

	private boolean bar() {
		View bar = screen.get().findViewById(R.id.merge_bar);
		return bar != null && bar.getVisibility() == View.VISIBLE;
	}

	private String said(int id) {
		return screen.get().<TextView>findViewById(id).getText().toString();
	}

	private void press(int id) {
		assertTrue(screen.get().findViewById(id).performClick());
	}

	private static TextView button(int id) {
		Dialog dialog = ShadowDialog.getLatestDialog();
		return dialog != null && dialog.isShowing() ? dialog.findViewById(id)
				: null;
	}

	private static void untilSheet(String says) {
		Screens.until("the sheet says " + says, () -> {
			TextView apply = button(R.id.library_apply);
			return apply != null && says.contentEquals(apply.getText());
		});
	}

	private void shows(String path) {
		Screens.until(path, () -> files().file() != null &&
				files().file().getPath().toString().equals(path));
	}

	private void decide() {
		Screens.until("the library", () -> files().key() != null);
		compare();
		untilSheet("Decide");
		button(R.id.library_apply).performClick();
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
	}

	private void compare() {
		ReflectionHelpers.callInstanceMethod(library(), "compareLibrary",
				ClassParameter.from(String.class, files().key()),
				ClassParameter.from(ProjectPath.class,
						ProjectPath.of("Sun/lib/noise")),
				ClassParameter.from(boolean.class, false));
	}

	@Test
	public void aConflictIsDecidedInTheEditorAndTheUpdateIsWritten()
			throws IOException {
		decide();
		assertEquals("Conflict 1 of 1", said(R.id.merge_bar_state));
		assertEquals("Version 2", said(R.id.merge_bar_theirs));
		assertEquals("nothing is decided yet", MINE, read(FILE));
		press(R.id.merge_bar_yours);
		assertFalse(code().getDocument().text().toString().contains("<<<"));
		assertEquals("On to the update", said(R.id.merge_bar_next));
		press(R.id.merge_bar_next);
		untilSheet("Update");
		View row = ((ViewGroup) ShadowDialog.getLatestDialog().findViewById(
				R.id.library_clashes)).getChildAt(0);
		assertEquals("decided", row.<TextView>findViewById(
				R.id.conflict_state).getText().toString());
		String decided = draft();
		button(R.id.library_apply).performClick();
		shows(FILE);
		until("it is over", store -> !waits(store));
		assertEquals(decided, read(FILE));
		assertTrue(read(FILE).contains("return 0.5;"));
		Screens.until("the bar goes", () -> !bar());
	}

	// Both read lib/noise/noise.glsl in the row, alike to the eye.
	@Test
	public void theRowHasTheFileThatWaitsOnce() throws IOException {
		runsTheLibrary();
		decide();
		Screens.until("the folder's files", () -> row().contains(
				"Sun/shader-project.json"));
		Screens.until("the tab", () -> files() != null &&
				files().file() != null && row().contains(HIDDEN));
	}

	// The text that waited was forgotten under the editor, which listed it
	// again: its dead tab stood in place of the library's file.
	@Test
	public void afterTheUpdateTheRowHasTheLibrarysFile() throws IOException {
		runsTheLibrary();
		decide();
		press(R.id.merge_bar_yours);
		press(R.id.merge_bar_next);
		untilSheet("Update");
		button(R.id.library_apply).performClick();
		shows(FILE);
		until("it is over", store -> !waits(store));
		files().open(files().key(), ProjectPath.of("Sun/main.frag"), false);
		shows("Sun/main.frag");
		Screens.until("the library's file alone, " + row(), () ->
				row().contains(FILE) && !row().contains(HIDDEN));
	}

	// The screen that applied it is gone before it can forget the update.
	@Test
	public void aTurnWhileAnUpdateIsAppliedLeavesTheLibrarysFile()
			throws IOException {
		runsTheLibrary();
		decide();
		press(R.id.merge_bar_yours);
		compare();
		untilSheet("Update");
		button(R.id.library_apply).performClick();
		// Some way into it; the end is the same wherever that is.
		var main = shadowOf(Looper.getMainLooper());
		for (int i = 0; i < 6 && !main.isIdle(); ++i) {
			main.runOneTask();
		}
		screen.recreate();
		until("it is over", store -> !waits(store));

		assertTheLibrarysFile();
	}

	// As a process leaves it that ended before it forgot the update.
	@Test
	public void aTextOfNoUpdateInTheSessionIsNoFile() throws IOException {
		runsTheLibrary();
		decide();
		press(R.id.merge_bar_yours);
		compare();
		untilSheet("Update");
		button(R.id.library_apply).performClick();
		until("it is over", store -> !waits(store));
		assertTheLibrarysFile();
		files().file().getProject().look(ProjectPath.of(HIDDEN));
		var saved = new Bundle();
		screen.pause().stop().saveInstanceState(saved).destroy();
		screen = screens.build(MainActivity.class).create(saved).start()
				.restoreInstanceState(saved).postCreate(saved).resume()
				.visible();

		assertTheLibrarysFile();
		files().open(files().key(), ProjectPath.of(HIDDEN), false);
		assertTheLibrarysFile();
	}

	// The row has it, the text that waited is gone, also from the editor.
	private void assertTheLibrarysFile() {
		Screens.until("the library's file", () -> files() != null &&
				files().file() != null &&
				!HIDDEN.equals(files().file().getPath().toString()) &&
				row().contains(FILE) && !row().contains(HIDDEN));
	}

	// The screen has the library's new name before the update's folder
	// follows on the projects' queue: the text waits all along.
	@Test
	public void aLibraryRenamedWhileItsUpdateWaitsKeepsTheText()
			throws IOException {
		runsTheLibrary();
		decide();
		press(R.id.merge_bar_yours);
		rest();
		boolean[] done = {false};
		files().file().getProject().rename(ProjectPath.of("Sun/lib/noise"),
				ProjectPath.of("Sun/lib/noise2"), moved -> done[0] = true);
		// What follows the rename is queued after this.
		var held = new CountDownLatch(1);
		ReflectionHelpers.<Executor>getStaticField(Projects.class, "QUEUE")
				.execute(() -> {
					try {
						held.await();
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				});
		try {
			// Time for an answer given beside the queue.
			for (int i = 0; i < 5; ++i) {
				idle();
				pause();
			}
		} finally {
			held.countDown();
		}
		Screens.until("renamed", () -> done[0]);
		rest();

		String now = "Sun/lib/noise2/.shadereditor-update/noise.glsl";
		assertEquals(now, files().file().getPath().toString());
		assertTrue(row().contains(now));
	}

	@Test
	public void theTabOfATextThatWaitsAnswersWhileTheQueueIsBusy()
			throws IOException {
		runsTheLibrary();
		decide();
		files().switchTo(ProjectPath.of("Sun/main.frag"));
		shows("Sun/main.frag");
		rest();
		var held = new CountDownLatch(1);
		ReflectionHelpers.<Executor>getStaticField(Projects.class, "QUEUE")
				.execute(() -> {
					try {
						held.await();
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				});
		try {
			files().switchTo(ProjectPath.of(HIDDEN));
			shows(HIDDEN);
		} finally {
			held.countDown();
		}
		rest();
		assertEquals(HIDDEN, files().file().getPath().toString());
	}

	// A card that is out, or a provider that is gone, says nothing of
	// what waits in app data.
	@Test
	public void aFolderAwayAtAStartKeepsTheTabOfItsText() throws IOException {
		awayAndBack(false);

		Screens.until("the tab", () -> files() != null &&
				files().file() != null && row().contains(HIDDEN));
	}

	@Test
	public void aFolderAwayAtAStartKeepsTheTextInTheEditor()
			throws IOException {
		awayAndBack(true);

		Screens.until("the text", () -> files().file() != null &&
				HIDDEN.equals(files().file().getPath().toString()) &&
				row().contains(HIDDEN));
	}

	// A folder of its own, whose update waits, is away for one start of the
	// app and back for the next.
	private void awayAndBack(boolean textShown) throws IOException {
		File dir = new File(RuntimeEnvironment.getApplication()
				.getExternalFilesDir(null), "elsewhere");
		folder = dir;
		write("Sun/shader-project.json", "{\"libraries\": " +
				"{\"noise\": \"shadereditor/noise@1\"}}\n");
		write(FILE, MINE);
		write("Sun/main.frag", "precision mediump float;\n" +
				"#include \"lib/noise/noise.glsl\"\n" +
				"void main() { gl_FragColor = vec4(hash21(vec2(0.0))); }\n");
		Projects.Opened[] got = {null};
		new Projects(RuntimeEnvironment.getApplication()).openDirectory(dir,
				opened -> got[0] = opened);
		Screens.until("the folder", () -> got[0] != null);
		files().open(got[0].project().id(), ProjectPath.of("Sun/main.frag"),
				false);
		shows("Sun/main.frag");
		rest();
		decide();
		press(R.id.merge_bar_yours);
		rest();
		if (!textShown) {
			files().open(files().key(), ProjectPath.of("Sun/main.frag"),
					false);
			shows("Sun/main.frag");
			rest();
		}
		File away = new File(dir.getParentFile(), "away");
		assertTrue(dir.renameTo(away));
		// Unsaved, so the file is there to be opened again.
		code().getDocument().replace(0, 0, Text.of("// typed\n"));
		rest();
		restart();
		assertTrue(away.renameTo(dir));
		restart();
	}

	// The process ends and the screen is made again.
	private void restart() {
		var saved = new Bundle();
		screen.pause().stop().saveInstanceState(saved).destroy();
		idle();
		Screens.forgetProjects();
		screen = screens.build(MainActivity.class).create(saved).start()
				.restoreInstanceState(saved).postCreate(saved).resume()
				.visible();
		// The library's start and looks come in turns.
		for (int i = 0; i < 6; ++i) {
			idle();
			pause();
		}
	}

	private static void idle() {
		for (int i = 0; i < 20; ++i) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
		}
	}

	private static void pause() {
		try {
			Thread.sleep(100);
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	// Until the projects' queue and the main thread have nothing left.
	private void rest() {
		for (int i = 0; i < 20; ++i) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
			ask(store -> 0);
		}
	}

	// It was offered in the folder view of lib/noise alone.
	@Test
	public void theMenuOfMyLibrarysFileOffersToCompare() throws IOException {
		write("Sun/shader-project.json",
				"{\"libraries\": {\"noise\": \"../noise\"}}\n");
		write("noise/noise.glsl", MINE);
		runsTheLibrary();
		String compare = screen.get().getString(R.string.library_compare);
		Screens.until("the act", () -> titles(FILE).contains(compare));
		assertFalse(titles("Sun/main.frag").contains(compare));
	}

	// The text that waits is read-only, so it offered only the copy.
	@Test
	public void theMenuOfTheFileThatWaitsOffersToGoOn() throws IOException {
		runsTheLibrary();
		decide();
		files().open(files().key(), ProjectPath.of("Sun/main.frag"), false);
		shows("Sun/main.frag");
		String goOn = screen.get().getString(R.string.library_go_on);
		Screens.until("the tab", () -> row().contains(HIDDEN) ||
				row().contains(FILE));
		Screens.until("the act", () -> titles(HIDDEN).contains(goOn));
	}

	private List<String> titles(String path) {
		Object rowFiles = ReflectionHelpers.getField(ReflectionHelpers.getField(
				ReflectionHelpers.getField(ReflectionHelpers.getField(
						screen.get(), "frame"), "extraKeysManager"), "files"),
				"files");
		if (rowFiles == null) {
			return List.of();
		}
		List<List<Act>> groups = ReflectionHelpers.callInstanceMethod(rowFiles,
				"acts", ClassParameter.from(ProjectPath.class,
						ProjectPath.of(path)),
				ClassParameter.from(boolean.class, false));
		List<String> titles = new ArrayList<>();
		for (List<Act> group : groups) {
			for (Act act : group) {
				titles.add(ReflectionHelpers.getField(act, "title").toString());
			}
		}
		return titles;
	}

	// The paths of the files in the row over the code.
	private List<String> row() {
		Object keys = ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "frame"), "extraKeysManager");
		List<Object> entries = ReflectionHelpers.getField(
				ReflectionHelpers.getField(keys, "files"), "entries");
		List<String> paths = new ArrayList<>();
		for (Object entry : entries) {
			paths.add(ReflectionHelpers.getField(entry, "path").toString());
		}
		return paths;
	}

	@Test
	public void aNewScreenGoesOnAndTheMarksComeBack() {
		decide();
		String marked = code().getDocument().text().toString();
		press(R.id.merge_bar_theirs);
		screen.recreate();
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
		assertEquals("No conflicts left", said(R.id.merge_bar_state));
		merge().bringBack();
		Screens.until("the marks", () -> marked.equals(
				code().getDocument().text().toString()));
	}

	// It would have two bars, and be merged by two at once.
	@Test
	public void whatWaitsIsMergedByTheUpdateAlone() {
		decide();
		code().getDocument().replace(0, 0, Text.of("// mine\n"));
		String stored = draft();
		ask(store -> store.write(ProjectPath.of(HIDDEN),
				("// theirs\n" + stored).getBytes(StandardCharsets.UTF_8),
				ProjectFiles.revision(stored.getBytes(
						StandardCharsets.UTF_8))));
		files().file().getProject().refresh(read -> {
		});
		Screens.until("it is told", () -> {
			View bar = screen.get().findViewById(R.id.conflict_bar);
			return bar != null && bar.getVisibility() == View.VISIBLE;
		});
		assertEquals(View.VISIBLE, screen.get().findViewById(
				R.id.conflict_reload).getVisibility());
		assertEquals(View.GONE, screen.get().findViewById(
				R.id.conflict_merge).getVisibility());
	}

	@Test
	public void itsFolderOffersToGoOnAndShowsNothingOfIt() {
		decide();
		FolderBrowser browser = ReflectionHelpers.getField(
				ReflectionHelpers.getField(library(), "drawer"), "browser");
		browser.go(Level.folder(files().key(), "Sun/lib/noise"));
		Screens.until("the offer", () -> browser.listing() != null &&
				browser.listing().intro() != null);
		assertTrue(browser.listing().intro().waits());
		browser.go(Level.folder(files().key(), "Sun/lib"));
		Screens.until("the libraries", () -> browser.listing() != null &&
				browser.listing().toString().contains("Sun/lib/noise"));
		assertFalse(browser.listing().toString().contains("-update"));
	}

	@Test
	public void itsFolderShowsItAlsoWhereNothingNamesIt() throws IOException {
		decide();
		write("Sun/shader-project.json", "{}\n");
		FolderBrowser browser = ReflectionHelpers.getField(
				ReflectionHelpers.getField(library(), "drawer"), "browser");
		// As on coming back to the app: the drawer may stand in this folder
		// already, read before the manifest changed.
		browser.folder().forget();
		browser.go(Level.folder(files().key(), "Sun/lib/noise"));
		Screens.until("the offer", () -> browser.listing() != null &&
				browser.listing().intro() != null &&
				browser.listing().intro().text().equals(
						"An update or merge of it waits"));
		assertTrue(browser.listing().intro().waits());
		compare();
		Screens.until("the question", () ->
				ShadowDialog.getLatestDialog() instanceof AlertDialog asks &&
						asks.isShowing() && asks.<TextView>findViewById(
						android.R.id.message).getText().toString().endsWith(
						"\n\nWhat you decided is lost."));
		((AlertDialog) ShadowDialog.getLatestDialog()).getButton(
				DialogInterface.BUTTON_POSITIVE).performClick();
		until("it is gone", store -> !waits(store));
		assertEquals(MINE, read(FILE));
	}

	@Test
	public void abortAsksAndLeadsBackToTheLibrarysFile() throws IOException {
		decide();
		compare();
		untilSheet("Decide");
		assertEquals("Abort update",
				button(R.id.library_cancel).getText().toString());
		button(R.id.library_cancel).performClick();
		AlertDialog asks = (AlertDialog) ShadowDialog.getLatestDialog();
		assertEquals("noise stays version 1. What you decided is lost.",
				asks.<TextView>findViewById(android.R.id.message).getText()
						.toString());
		asks.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		shows(FILE);
		until("it is gone", store -> !waits(store));
		assertEquals(MINE, read(FILE));
		Screens.until("the bar goes", () -> !bar());
	}

	@Test
	public void deletingTheLibraryNamesItsUpdateAndUndoBringsBoth()
			throws IOException {
		decide();
		String marked = draft();
		Object drawer = ReflectionHelpers.getField(library(), "drawer");
		FolderActions actions = ReflectionHelpers.getField(drawer,
				"folderActions");
		ProjectHolds holds = ReflectionHelpers.getField(drawer, "holds");
		OpenProject[] project = {null};
		holds.look(files().key(), opened -> project[0] = opened.project());
		Screens.until("the project", () -> project[0] != null);
		actions.delete(files().key(), project[0],
				List.of(ProjectPath.of("Sun/lib/noise")), "noise", true);
		AlertDialog asks = (AlertDialog) ShadowDialog.getLatestDialog();
		Screens.until("it is known what goes", () -> asks.getButton(
				DialogInterface.BUTTON_POSITIVE).isEnabled());
		assertTrue(asks.<TextView>findViewById(android.R.id.message).getText()
				.toString().contains("What you began to update or merge goes too"));
		asks.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		until("both are gone", store ->
				!new File(folder, "Sun/lib/noise").exists() &&
						!waits(store));
		Screens.until("its Undo", () -> screen.get().findViewById(
				com.google.android.material.R.id.snackbar_action) != null);
		press(com.google.android.material.R.id.snackbar_action);
		until("both are back", store ->
				new File(folder, FILE).exists() && waits(store));
		assertEquals(MINE, read(FILE));
		assertEquals(marked, draft());
	}

	private static final ProjectPath NOISE = ProjectPath.of(FILE);

	// main.frag runs and uses the library.
	private void runsTheLibrary() throws IOException {
		write("Sun/main.frag", "precision mediump float;\n" +
				"#include \"lib/noise/noise.glsl\"\n" +
				"void main() { gl_FragColor = vec4(hash21(vec2(0.0))); }\n");
		Screens.until("the library", () -> files().key() != null);
		files().open(files().key(), ProjectPath.of("Sun/main.frag"), false);
		shows("Sun/main.frag");
		untilPicture("the old library", text -> text.equals(MINE), false);
	}

	private String pictured() {
		OpenProject.Build build = files().build();
		ProjectFiles.Content content = build == null ||
				build.preparation() == null ? null
				: build.preparation().files().get(NOISE);
		return content == null ? ""
				: new String(content.bytes(), StandardCharsets.UTF_8);
	}

	private void untilPicture(String what, Predicate<String> library,
			boolean temporary) {
		try {
			// The editor runs after a pause in the typing.
			Screens.untilOnClock(what, () -> library.test(pictured()) &&
					files().build().preparation().temporary() == temporary);
		} catch (AssertionError e) {
			throw new AssertionError(what + ": [" + pictured() + "] text [" +
					code().getDocument().text() + "]", e);
		}
	}

	private boolean drawn() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(merge(),
				"deciding"), "drawn");
	}

	// What the wallpaper is made of.
	private String prepared() {
		OpenProject.Build[] made = {null};
		files().file().getProject().prepare(UniformTable.builtins(),
				build -> made[0] = build);
		Screens.until("the build", () -> made[0] != null);
		assertFalse(made[0].preparation().temporary());
		return new String(made[0].preparation().files().get(NOISE).bytes(),
				StandardCharsets.UTF_8);
	}

	private void type(String line) {
		code().getDocument().replace(0, 0, Text.ofLines(
				Arrays.asList(line, "")));
	}

	@Test
	public void thePictureRunsWhatIsDecidedWhileTheTextIsShown()
			throws IOException {
		runsTheLibrary();
		decide();
		untilPicture("the update", text -> !text.equals(MINE) &&
				text.contains("return 0.5;"), true);
		Screens.until("the band says it", this::drawn);
		type("// typed");
		untilPicture("what is typed", text -> text.startsWith("// typed\n"),
				true);
		press(R.id.merge_bar_theirs);
		untilPicture("their side", text -> !text.contains("return 0.5;") &&
				text.startsWith("// typed\n"), true);
		assertEquals("the wallpaper has the old one", MINE, prepared());
		assertEquals("nothing is written", MINE, read(FILE));
		files().open(files().key(), ProjectPath.of("Sun/main.frag"), false);
		shows("Sun/main.frag");
		untilPicture("the old one again", text -> text.equals(MINE), false);
	}

	@Test
	public void abortBringsTheOldPictureBack() throws IOException {
		runsTheLibrary();
		decide();
		untilPicture("the update", text -> !text.equals(MINE), true);
		compare();
		untilSheet("Decide");
		button(R.id.library_cancel).performClick();
		((AlertDialog) ShadowDialog.getLatestDialog()).getButton(
				DialogInterface.BUTTON_POSITIVE).performClick();
		shows(FILE);
		untilPicture("the old one", text -> text.equals(MINE), false);
	}

	@Test
	public void afterUpdateThePictureIsTheNewOne() throws IOException {
		runsTheLibrary();
		decide();
		untilPicture("the update", text -> !text.equals(MINE), true);
		press(R.id.merge_bar_theirs);
		press(R.id.merge_bar_next);
		untilSheet("Update");
		button(R.id.library_apply).performClick();
		shows(FILE);
		until("it is over", store -> !waits(store));
		untilPicture("the new one", text -> !text.equals(MINE), false);
	}

	@Test
	public void anErrorIsOfTheLineOfTheTextInTheEditor() throws IOException {
		runsTheLibrary();
		decide();
		untilPicture("the update", text -> !text.equals(MINE), true);
		type("#include \"nothing.glsl\"");
		untilPicture("what is typed", text -> text.startsWith("#include"),
				true);
		ProjectDiagnostic error = files().build().placed(files().build()
				.preparation().diagnostics()).get(0);
		assertEquals(ProjectPath.of(HIDDEN), error.file());
		assertEquals(1, error.line());
		assertEquals(FILE + ":1", error.location());
		// As the engine reports it, which draws nothing here.
		tellErrors();
		assertFalse(files().file().getProject()
				.diagnostics(ProjectPath.of(HIDDEN)).isEmpty());
		// "Line 1" in the bar leads there, not to the library's file.
		BarFrame frame = ReflectionHelpers.getField(screen.get(), "frame");
		BarState state = ReflectionHelpers.getField(frame, "state");
		assertTrue(state.goesToLine());
		assertEquals(ProjectPath.of(HIDDEN), state.first().file());
	}

	private void tellErrors() {
		ShaderViewManager pictures = ReflectionHelpers.getField(screen.get(),
				"shaderViewManager");
		ReflectionHelpers.<ShaderViewManager.Listener>getField(pictures,
				"listener").onInfoLog(files().build().preparation()
				.diagnostics());
		ShadowLooper.idleMainLooper();
	}

	@Test
	public void theKeptStateIsReadAndNothingOfThePictureIsWritten()
			throws Exception {
		write("Sun/main.frag", "#version 300 es\n" +
				"#pragma se pass size=4x2\n" +
				"precision mediump float;\n" +
				"#include \"lib/noise/noise.glsl\"\n" +
				"#pragma se output keep=yes\n" +
				"out vec4 color;\n" +
				"void main() { color = vec4(hash21(vec2(0.0))); }\n");
		Screens.until("the library", () -> files().key() != null);
		files().open(files().key(), ProjectPath.of("Sun/main.frag"), false);
		shows("Sun/main.frag");
		untilPicture("the old library", text -> text.equals(MINE), false);
		OpenProject project = files().file().getProject();
		assertEquals(1, states(project));
		ProjectHolds.Picture own = files().picture();
		decide();
		untilPicture("the update", text -> !text.equals(MINE), true);
		ProjectHolds.Picture tried = files().picture();
		assertNotSame(own, tried);
		assertTrue(writesNothing(tried));
		assertFalse(writesNothing(own));
		LibraryLooks looks = ReflectionHelpers.getField(library(), "looks");
		looks.ran(files().key(), project.running(), project,
				files().build());
		assertNull("no picture is taken",
				ReflectionHelpers.getField(looks, "ranBuild"));
		assertEquals("no state is offered, whose tile it would become", 0,
				states(project));
		files().open(files().key(), ProjectPath.of("Sun/main.frag"), false);
		shows("Sun/main.frag");
		untilPicture("the old one", text -> text.equals(MINE), false);
		assertSame(own, files().picture());
		decide();
		untilPicture("the update", text -> !text.equals(MINE), true);
		assertNotSame("it reads what is kept by then", tried,
				files().picture());
	}

	// As ⋮ counts them: a build, the storage, and back.
	private int states(OpenProject project) throws Exception {
		ShaderStates states = ReflectionHelpers.getField(library(),
				"keptStates");
		states.look(() -> {
		});
		boolean[] built = {false};
		project.prepare(UniformTable.builtins(), build -> built[0] = true);
		Screens.until("the build", () -> built[0]);
		ExecutorService disk = ReflectionHelpers.getField(states, "disk");
		disk.submit(() -> {
		}).get();
		ShadowLooper.idleMainLooper();
		return states.count();
	}

	private static boolean writesNothing(ProjectHolds.Picture picture) {
		return ReflectionHelpers.callInstanceMethod(picture.keep(),
				"isReadOnly");
	}

	@Test
	public void aShaderWithoutTheLibraryRunsOn() {
		Screens.until("the library", () -> files().key() != null);
		files().open(files().key(), ProjectPath.of("Sun/main.frag"), false);
		shows("Sun/main.frag");
		Screens.untilOnClock("it runs", () -> files().build() != null &&
				files().build().preparation() != null);
		ProjectHolds.Picture own = files().picture();
		decide();
		OpenProject project = files().file().getProject();
		Screens.until("the update is read", () ->
				project.tries(ProjectPath.of(HIDDEN)));
		type("// typed");
		Screens.untilOnClock("a build of it", () -> files().build().texts()
				.get(ProjectPath.of(HIDDEN)) == code().getDocument().text());
		assertFalse(files().build().preparation().temporary());
		assertSame(own, files().picture());
		assertFalse(drawn());
	}

	@Test
	public void itsPictureStartsAgainOnlyForAChange() throws IOException {
		runsTheLibrary();
		decide();
		untilPicture("the update", text -> !text.equals(MINE), true);
		Screens.until("the band says it", this::drawn);
		Screens.until("the engine has it", () -> handed("got") ==
				handed("handed"));
		int before = handed("handed");
		OpenProject.Build[] last = {files().build()};
		for (int i = 0; i < 3; ++i) {
			merge().look();
			Screens.until("it was read again", () ->
					files().build() != last[0]);
			last[0] = files().build();
			assertTrue(last[0].preparation().temporary());
		}
		// Each look ends in one build, and none asks for another look.
		until("the queue is empty", store -> true);
		assertSame(last[0], files().build());
		assertEquals(before, handed("handed"));
	}

	@Test
	public void anErrorInAnotherTextOfTheUpdateIsListed()
			throws IOException {
		runsTheLibrary();
		decide();
		untilPicture("the update", text -> !text.equals(MINE), true);
		OpenProject project = files().file().getProject();
		ProjectPath text = ProjectPath.of(HIDDEN);
		assertTrue(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				"wrong", text, 1).isAbout(ProjectPath.of("Sun/lib/noise/" +
				".shadereditor-update/other.glsl"), project.running(),
				project::reads));
	}

	private int handed(String number) {
		return ReflectionHelpers.getField(files(), number);
	}

	// As an error in a file that only the new version has: the copy has none.
	@Test
	public void anErrorInAFileThatIsNotThereYetLeavesTheTextOpen()
			throws IOException {
		runsTheLibrary();
		decide();
		String path = "Sun/lib/noise/fresh.glsl";
		ReflectionHelpers.callInstanceMethod(library(), "goToError",
				ClassParameter.from(ProjectPath.class, ProjectPath.of(path)),
				ClassParameter.from(int.class, 1));
		Screens.until("why", () -> screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text)
				instanceof TextView message &&
				message.getText().toString().contains(path));
		until("the queue is empty", store -> true);
		shows(HIDDEN);
		assertTrue(bar());
	}

	private UpdateMerge merge() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				library(), "drawer"), "updateMerge");
	}

	// The copy and the library of one's own have something each.
	private void ownLibrary() throws IOException {
		write("Sun/shader-project.json",
				"{\"libraries\": {\"noise\": \"../noise\"}}\n");
		write(FILE, "float a;\nfloat mine;\nfloat z;\n");
		write("noise/noise.glsl", "float a;\nfloat its;\nfloat z;\n");
		write("noise/more.glsl", "float more;\n");
		Screens.until("the library", () -> files().key() != null);
		compare();
		Screens.until("the sheet", () -> button(R.id.library_both) != null);
	}

	@Test
	public void aCopyAndMyLibraryAreMergedIntoTheCopy() throws IOException {
		ownLibrary();
		assertEquals("Merge both\nThe result goes into Sun. " +
						"My library stays as it is",
				button(R.id.library_both).getText().toString());
		button(R.id.library_both).performClick();
		untilSheet("Decide");
		button(R.id.library_apply).performClick();
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
		assertEquals("Sun", said(R.id.merge_bar_yours));
		assertEquals("Library", said(R.id.merge_bar_theirs));
		assertEquals("Both", said(R.id.merge_bar_both));
		press(R.id.merge_bar_both);
		assertEquals("On to the merge", said(R.id.merge_bar_next));
		// It goes on where another screen left it.
		screen.recreate();
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
		press(R.id.merge_bar_next);
		untilSheet("Merge");
		assertEquals(View.GONE, ShadowDialog.getLatestDialog().findViewById(
				R.id.library_sides).getVisibility());
		button(R.id.library_apply).performClick();
		shows(FILE);
		until("it is over", store -> !waits(store));
		assertEquals("float a;\nfloat mine;\nfloat its;\nfloat z;\n",
				read(FILE));
		assertEquals("float more;\n", read("Sun/lib/noise/more.glsl"));
		assertEquals("float a;\nfloat its;\nfloat z;\n",
				read("noise/noise.glsl"));
		untilMessage("Updated noise");
		press(com.google.android.material.R.id.snackbar_action);
		until("it waits again", UpdateMergeTest::waits);
		Screens.until("the copy", () -> {
			try {
				return read(FILE).equals("float a;\nfloat mine;\nfloat z;\n");
			} catch (IOException e) {
				return false;
			}
		});
	}

	// The sheet after deciding is made anew: what was ticked stays.
	@Test
	public void theTickStaysOverDeciding() throws IOException {
		Screens.until("the library", () -> files().key() != null);
		compare();
		untilSheet("Decide");
		CompoundButton box = ShadowDialog.getLatestDialog()
				.findViewById(R.id.library_keep);
		boolean ticked = !box.isChecked();
		box.performClick();
		button(R.id.library_apply).performClick();
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
		press(R.id.merge_bar_yours);
		press(R.id.merge_bar_next);
		untilSheet("Update");
		assertEquals(ticked, ((CompoundButton) ShadowDialog.getLatestDialog()
				.findViewById(R.id.library_keep)).isChecked());
	}

	// Changed on the sheet of what waits, which is put away: it stays.
	@Test
	public void theTickStaysOverPuttingAway() throws IOException {
		Screens.until("the library", () -> files().key() != null);
		compare();
		untilSheet("Decide");
		button(R.id.library_apply).performClick();
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
		press(R.id.merge_bar_yours);
		press(R.id.merge_bar_next);
		untilSheet("Update");
		CompoundButton box = ShadowDialog.getLatestDialog()
				.findViewById(R.id.library_keep);
		boolean ticked = !box.isChecked();
		box.performClick();
		ShadowDialog.getLatestDialog().cancel();
		idle();
		for (int i = 0; i < 40; ++i) {
			pause();
			idle();
		}
		compare();
		untilSheet("Update");
		assertEquals(ticked, ((CompoundButton) ShadowDialog.getLatestDialog()
				.findViewById(R.id.library_keep)).isChecked());
	}

	@Test
	public void aTurnKeepsTheThirdChoiceAndTheOldFilesAreKept()
			throws IOException {
		ownLibrary();
		button(R.id.library_both).performClick();
		untilSheet("Decide");
		Dialog before = ShadowDialog.getLatestDialog();
		screen.recreate();
		Screens.until("another sheet", () -> ShadowDialog.getLatestDialog() !=
				before && button(R.id.library_both) != null);
		untilSheet("Decide");
		assertTrue(((CompoundButton) button(R.id.library_both)).isChecked());
		button(R.id.library_apply).performClick();
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
		press(R.id.merge_bar_theirs);
		press(R.id.merge_bar_next);
		untilSheet("Merge");
		assertTrue(((CompoundButton) button(R.id.library_keep)).isChecked());
		button(R.id.library_apply).performClick();
		until("it is over", store -> !waits(store));
		assertEquals("float a;\nfloat its;\nfloat z;\n", read(FILE));
		assertEquals("float a;\nfloat mine;\nfloat z;\n",
				read("Sun/lib/noise old/noise.glsl"));
	}

	@Test
	public void aMergeWithMyLibraryIsGivenUp() throws IOException {
		ownLibrary();
		button(R.id.library_both).performClick();
		untilSheet("Decide");
		button(R.id.library_apply).performClick();
		shows(HIDDEN);
		FolderBrowser browser = ReflectionHelpers.getField(
				ReflectionHelpers.getField(library(), "drawer"), "browser");
		browser.go(Level.folder(files().key(), "Sun/lib/noise"));
		Screens.until("the offer", () -> browser.listing() != null &&
				browser.listing().intro() != null &&
				browser.listing().intro().waits());
		assertFalse(browser.listing().intro().published());
		compare();
		untilSheet("Decide");
		assertEquals("Abort merge",
				button(R.id.library_cancel).getText().toString());
		button(R.id.library_cancel).performClick();
		AlertDialog asks = (AlertDialog) ShadowDialog.getLatestDialog();
		assertEquals("noise stays as it is. What you decided is lost.",
				asks.<TextView>findViewById(android.R.id.message).getText()
						.toString());
		asks.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		shows(FILE);
		until("it is gone", store -> !waits(store));
		assertEquals("float a;\nfloat mine;\nfloat z;\n", read(FILE));
	}

	private void untilMessage(String says) {
		Screens.until(says, () -> screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text)
				instanceof TextView message &&
				says.contentEquals(message.getText()));
	}

	@Test
	public void whyItCannotBeDecidedIsSaidInTheReadersLanguage()
			throws Exception {
		decide();
		RuntimeEnvironment.setQualifiers("+de");
		screen.recreate();
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
		Class<?> work = Class.forName(UpdateMerge.class.getName() + "$Work");
		ReflectionHelpers.callInstanceMethod(merge(), "change",
				ClassParameter.from((Class<Object>) work,
						Proxy.newProxyInstance(work.getClassLoader(),
								new Class<?>[]{work}, (proxy, method, given) -> {
									throw new OutOfMemoryError();
								})),
				ClassParameter.from(Runnable.class, null));
		untilMessage("noise bleibt, wie es war: " + screen.get().getString(
				R.string.said_too_large_for_device));
		try (Stream<Path> all = Files.walk(RuntimeEnvironment
				.getApplication().getFilesDir().getParentFile().toPath())) {
			for (Path zip : (Iterable<Path>) all.filter(file ->
					file.endsWith("noise/.shadereditor-update/zip"))
					::iterator) {
				Files.write(zip, new byte[]{1});
			}
		}
		merge().bringBack();
		untilMessage("noise bleibt, wie es war: " +
				"das wartende Update ist beschädigt");
	}

	// Its text is in no folder: all that names or opens one takes that of
	// the library's file.
	@Test
	public void itsFolderIsThatOfTheLibrarysFile() {
		decide();
		press(R.id.bar_names);
		Screens.until("its folder", () -> "noise".equals(said(
				R.id.sheet_folder)));
		press(R.id.sheet_folder);
		FolderBrowser browser = ReflectionHelpers.getField(
				ReflectionHelpers.getField(library(), "drawer"), "browser");
		Screens.until("the library", () -> browser.listing() != null &&
				browser.listing().toString().contains(FILE));
		assertEquals(Level.folder(files().key(), "Sun/lib/noise"),
				browser.level());
		assertFalse(files().file().getSubtitle().contains("-update"));
		ProjectLinks links = ReflectionHelpers.getField(library(), "links");
		assertEquals(ProjectPath.of(HIDDEN), links.file());
		assertEquals(ProjectPath.of(FILE), links.place());
		assertEquals(ProjectPath.of(FILE), InsertTexture.Target.of(
				files().file().getProject(), links.file(), "").place());
		Database.getInstance(RuntimeEnvironment.getApplication())
				.getDataSource().texture.insertTexture("grain",
						Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888));
		String[] added = {null};
		ReflectionHelpers.callInstanceMethod(library(), "bring",
				ClassParameter.from(String.class, files().key()),
				ClassParameter.from(String.class, HIDDEN),
				ClassParameter.from(String.class, "uniform sampler2D grain;"),
				ClassParameter.from(androidx.core.util.Consumer.class,
						(androidx.core.util.Consumer<String>) text ->
								added[0] = text));
		Screens.until("the texture", () -> added[0] != null);
		assertTrue(added[0], added[0].contains("\"../../../textures/"));
		screen.recreate();
		shows(HIDDEN);
		press(R.id.bar_names);
		Screens.until("its folder", () -> "noise".equals(said(
				R.id.sheet_folder)));
	}
}
