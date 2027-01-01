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
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.CountDownLatch;
import java.time.Duration;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.TextEvents;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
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
		assertEquals("Version 3", said(R.id.merge_bar_theirs));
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

	// The bar says what was kept, and what came back: the marks are not read.
	@Test
	public void aServiceHearsNoMarksOfAConflictThatIsDecided() {
		decide();
		code().requestFocus();
		assertTrue(code().isFocused());
		TextEvents events = TextEvents.of(code());
		press(R.id.merge_bar_yours);
		assertEquals(List.of(), events.changes);
		press(R.id.merge_bar_undo);
		assertTrue(code().getDocument().text().toString().contains("<<<"));
		assertEquals(List.of(), events.changes);
		assertEquals("", events.passed.trim());
	}

	// Full screen hides the screen without a layout, and shows it again
	// without one.
	@Test
	public void theBarIsThereAfterFullScreen() {
		decide();
		ShaderEditorApp.preferences.setFullScreenBarCalled();
		View all = screen.get().findViewById(R.id.main_layout);
		press(R.id.bar_code);
		settle();
		assertEquals(View.INVISIBLE, all.getVisibility());
		// As the keyboard or the window's insets bring one meanwhile.
		code().requestLayout();
		settle();
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
		press(R.id.bar_code);
		settle();
		assertEquals(View.VISIBLE, all.getVisibility());
		assertTrue(bar());
	}

	// The sheet of states, and Go back, set the editor's view aside.
	@Test
	public void theBarGoesWhileASheetHasSetTheCodeAside() {
		decide();
		EditorFragment editor = (EditorFragment) screen.get()
				.getSupportFragmentManager()
				.findFragmentById(R.id.content_frame);
		editor.setAside(true, false);
		settle();
		code().requestLayout();
		settle();
		assertFalse(bar());
		editor.setAside(false, false);
		settle();
		assertTrue(bar());
	}

	private static void settle() {
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
	}

	// The text that waits is never in the editor without its bands.
	@Test
	public void theTextThatWaitsComesWithItsBands() {
		decide();
		leaveTheTextThatWaits();
		files().open(files().key(), ProjectPath.of(HIDDEN), false);
		bandsComeWithTheText();
	}

	// As a tap on its tab goes to it, with its text still in memory.
	@Test
	public void theTextThatWaitsStillInMemoryComesWithItsBands() {
		decide();
		leaveTheTextThatWaits();
		files().switchTo(ProjectPath.of(HIDDEN));
		bandsComeWithTheText();
	}

	private void leaveTheTextThatWaits() {
		files().open(files().key(), ProjectPath.of("Sun/main.frag"), false);
		shows("Sun/main.frag");
		Screens.until("the bar goes", () -> !bar());
	}

	private void bandsComeWithTheText() {
		// One task of the main thread at a time: what is read for the bands
		// arrives in a later one than the text, however fast storage is.
		var main = (org.robolectric.shadows.ShadowPausedLooper) org.robolectric
				.Shadows.shadowOf(android.os.Looper.getMainLooper());
		long end = System.nanoTime() + 60_000_000_000L;
		while (!code().getDocument().text().toString().contains("<<<")) {
			assertTrue("the text never came", System.nanoTime() < end);
			if (!main.getNextScheduledTaskTime().isZero()) {
				main.runOneTask();
			}
		}
		assertTrue("marks without bands", bar());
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

	// All is decided and Update is pressed, the text that waited in the
	// editor or left for main.frag.
	private void update(boolean stays) throws IOException {
		runsTheLibrary();
		decide();
		press(R.id.merge_bar_theirs);
		rest();
		if (!stays) {
			files().switchTo(ProjectPath.of("Sun/main.frag"));
			shows("Sun/main.frag");
			rest();
		}
		compare();
		untilSheet("Update");
		button(R.id.library_apply).performClick();
	}

	// The next task of the main thread alone, once there is one.
	private static void step() {
		var main = shadowOf(Looper.getMainLooper());
		for (long end = System.nanoTime() + 20_000_000_000L; main.isIdle(); ) {
			assertTrue("nothing comes", System.nanoTime() < end);
			Thread.yield();
		}
		main.runOneTask();
	}

	private static void stepUntil(String what, Callable<Boolean> is)
			throws Exception {
		for (long end = System.nanoTime() + 20_000_000_000L; !is.call(); ) {
			assertTrue(what, System.nanoTime() < end);
			step();
		}
	}

	// Until the update has written its file, which the editor does not know.
	private void untilWritten() throws Exception {
		stepUntil("not written", () -> !read(FILE).equals(MINE));
		assertFalse(shown(FILE));
	}

	// A line before each of the first tasks of the main thread and then before
	// some, as each line brings tasks of its own, until the library's file is
	// in the editor.
	private int typeUntilItIsOver() {
		int typed = 0;
		long end = System.nanoTime() + 20_000_000_000L;
		for (int task = 0; !shown(FILE); ++task) {
			assertTrue("not shown", System.nanoTime() < end);
			if (shown(HIDDEN) && (task < 20 || task % 20 == 0)) {
				typeLine(typed++);
			}
			step();
		}
		typeLine(typed++);
		return typed;
	}

	private void typeLine(int number) {
		code().getDocument().replace(0, 0, Text.of("// typed " + number +
				"\n"));
	}

	private boolean shown(String path) {
		return files().file() != null &&
				files().file().getPath().toString().equals(path);
	}

	private String inEditor() {
		return code().getDocument().text().toString();
	}

	private static void assertTyped(int typed, String text) {
		for (int i = 0; i < typed; ++i) {
			assertEquals("line " + i + " of " + typed + " in " + text, 1,
					(text + "\n").split("// typed " + i + "\n", -1).length - 1);
		}
	}

	private void undoUpdate() {
		Screens.until("the message", () -> screen.get().findViewById(
				com.google.android.material.R.id.snackbar_action) != null);
		press(com.google.android.material.R.id.snackbar_action);
		until("it waits again", UpdateMergeTest::waits);
		rest();
	}

	// The text that waited was the editor's until the update was over: what
	// was typed in it was unsaved text of a file that is gone.
	@Test
	public void whatIsTypedWhileAnUpdateIsWrittenIsInTheLibrarysFile()
			throws Exception {
		update(true);
		untilWritten();
		int typed = typeUntilItIsOver();
		rest();

		assertTrue(typed > 1);
		assertEquals(FILE, files().file().getPath().toString());
		assertTyped(typed, inEditor());
		assertFalse(inEditor().contains("<<<<<<<"));
		assertFalse(inEditor().contains("return 0.5;"));
		OpenProject project = files().file().getProject();
		assertFalse(project.unsaved().contains(ProjectPath.of(HIDDEN)));
		assertTrue(project.conflicts().isEmpty());
		assertFalse(ask(store -> waits(store)));
		assertFalse(row().contains(HIDDEN));
	}

	// A key at each task of the main thread, wherever the switch is just
	// then, until the library's file is in the editor.
	private String keysUntilItIsOver(InputConnection keyboard,
			boolean composes) {
		String keys = "";
		long end = System.nanoTime() + 20_000_000_000L;
		for (int task = 0; !shown(FILE); ++task) {
			assertTrue("not shown", System.nanoTime() < end);
			if (task < 20 || task % 20 == 0) {
				keys = key(keyboard, keys, composes);
			}
			step();
		}
		return keys;
	}

	private static String key(InputConnection keyboard, String keys,
			boolean composes) {
		String key = String.valueOf((char) ('a' + keys.length() % 26));
		if (composes) {
			keyboard.setComposingText(keys + key, 1);
		} else {
			keyboard.commitText(key, 1);
		}
		return keys + key;
	}

	private String typedOver;
	private int caret;

	private InputConnection keyboardBefore(String word) {
		typedOver = inEditor();
		int at = caret = typedOver.indexOf(word);
		assertTrue(at > 0);
		code().getDocument().select(at, at);
		return code().onCreateInputConnection(new EditorInfo());
	}

	private void assertKeys(String keys) {
		assertEquals(typedOver.substring(0, caret) + keys +
				typedOver.substring(caret), inEditor());
		assertEquals(caret + keys.length(),
				code().getDocument().selection().head());
	}

	@Test
	public void noKeyIsLostWhileTheLibrarysFileComes() throws Exception {
		update(true);
		untilWritten();
		InputConnection keyboard = keyboardBefore("hash21");
		String keys = keysUntilItIsOver(keyboard, false);
		// Sent before the keyboard could hear of another connection.
		assertKeys(key(keyboard, keys, false));
	}

	@Test
	public void aWordGoesOnWhileTheLibrarysFileComes() throws Exception {
		update(true);
		untilWritten();
		InputConnection keyboard = keyboardBefore("hash21");
		String keys = key(keyboard, keysUntilItIsOver(keyboard, true), true);
		assertKeys(keys);
		keyboard.commitText(keys + "0", 1);
		assertKeys(keys + "0");
	}

	// Else the keyboard begins anew, for code, and again for prose.
	// Laid out for real, as a page to write in needs it.
	@Test
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	@Config(sdk = 35)
	public void aCommentStaysOneWhileTheLibrarysFileComes()
			throws Exception {
		update(true);
		untilWritten();
		InputConnection keyboard = keyboardBefore("smooth value");
		int doc = inEditor().indexOf("/// ");
		code().getDocument().select(doc + 6, doc + 6);
		caret = doc + 6;
		stepUntil("no page", this::isAskedForProse);
		String keys = "";
		long end = System.nanoTime() + 20_000_000_000L;
		for (int task = 0, after = 0; after < 40; ++task) {
			assertTrue("not shown", System.nanoTime() < end);
			after += shown(FILE) ? 1 : 0;
			if (after > 0 || task < 20 || task % 5 == 0) {
				keys = key(keyboard, keys, true);
			}
			step();
			assertTrue("of " + keys, isAskedForProse());
		}
	}

	private boolean isAskedForProse() {
		return ReflectionHelpers.<Boolean>getField(code(), "heardAsProse") &&
				ReflectionHelpers.<Boolean>callInstanceMethod(
						ReflectionHelpers.getField(code(), "docs"),
						"isWriting");
	}

	@Test
	public void theCaretStaysWhereNothingWasTyped() throws Exception {
		update(true);
		untilWritten();
		InputConnection keyboard = keyboardBefore("hash21");
		stepUntil("not shown", () -> shown(FILE));
		keyboard.commitText("x", 1);
		assertKeys("x");
	}

	@Test
	public void theCaretStaysOverATurnAsTheLibrarysFileComes()
			throws Exception {
		update(true);
		untilWritten();
		InputConnection keyboard = keyboardBefore("hash21");
		String keys = "";
		for (int task = 0; task < 10; ++task) {
			keys = key(keyboard, keys, false);
			step();
		}
		screen.recreate();
		shows(FILE);
		rest();
		assertKeys(keys);
	}

	@Test
	public void noKeyIsLostAsAnUpdateIsGivenUp() throws Exception {
		decide();
		rest();
		InputConnection keyboard = keyboardBefore("vec2 p");
		giveUp();
		String keys = keysUntilItIsOver(keyboard, false);
		// The conflict's marks are gone: another text, begun anew.
		keys = key(code().onCreateInputConnection(new EditorInfo()), keys,
				false);
		assertEquals(MINE.replace("vec2 p", keys + "vec2 p"), inEditor());
		assertEquals(MINE.indexOf("vec2 p") + keys.length(),
				code().getDocument().selection().head());
	}

	// What was typed counts as an edit since: the update's Undo says so and is
	// offered again, and works once the edit is undone.
	@Test
	public void undoOfTheUpdateWorksOnceWhatWasTypedIsUndone()
			throws Exception {
		update(true);
		untilWritten();
		typeLine(0);
		shows(FILE);
		rest();
		refusedUndo();
		assertTyped(1, inEditor());
		assertFalse(ask(store -> waits(store)));
		code().getDocument().undo();
		assertFalse(inEditor().contains("typed"));
		undoUpdate();

		assertEquals(MINE, read(FILE));
		assertTrue(files().file().getProject().unsaved().isEmpty());

		// And the next, right after.
		files().open(files().key(), ProjectPath.of(HIDDEN), false);
		shows(HIDDEN);
		compare();
		untilSheet("Update");
		button(R.id.library_apply).performClick();
		untilWritten();
		typeLine(1);
		shows(FILE);
		rest();
		assertTrue(inEditor(), inEditor().startsWith("// typed 1\n"));
	}

	private void refusedUndo() {
		press(com.google.android.material.R.id.snackbar_action);
		untilMessageWith("noise.glsl was changed since");
		rest();
	}

	private void untilMessageWith(String part) {
		Screens.until(part, () -> screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text)
				instanceof TextView message &&
				message.getText().toString().contains(part));
	}

	// Before each of the tasks of an Undo that is refused, too.
	@Test
	public void whatIsTypedWhileUndoOfTheUpdateIsRefusedStays()
			throws Exception {
		update(true);
		untilWritten();
		typeLine(0);
		shows(FILE);
		rest();
		press(com.google.android.material.R.id.snackbar_action);
		int typed = 1;
		for (int task = 0; task < 60; ++task) {
			if (task < 20 || task % 20 == 0) {
				typeLine(typed++);
			}
			step();
		}
		untilMessageWith("noise.glsl was changed since");
		rest();

		assertEquals(FILE, files().file().getPath().toString());
		assertTyped(typed, inEditor());
		assertFalse(ask(store -> waits(store)));
	}

	@Test
	public void whatWasTypedHasItsOwnUndo() throws Exception {
		update(true);
		untilWritten();
		typeLine(0);
		shows(FILE);
		rest();
		assertTyped(1, inEditor());
		code().getDocument().undo();
		assertFalse(inEditor().contains("typed"));
		assertFalse(inEditor().contains("return 0.5;"));
	}

	// The tab of the text is tapped while the update is written.
	@Test
	public void whatIsTypedAfterATapOnTheTabIsInTheLibrarysFile()
			throws Exception {
		update(false);
		untilWritten();
		files().switchTo(ProjectPath.of(HIDDEN));
		int typed = typeUntilItIsOver();
		rest();

		assertTyped(typed, inEditor());
		assertFalse(files().file().getProject().unsaved().contains(
				ProjectPath.of(HIDDEN)));
	}

	@Test
	public void aTurnWhileAnUpdateIsWrittenKeepsWhatIsTyped()
			throws Exception {
		update(true);
		untilWritten();
		typeLine(0);
		screen.recreate();
		until("it is over", store -> !waits(store));
		assertTheLibrarysFile();
		rest();
		files().open(files().key(), ProjectPath.of(FILE), false);
		shows(FILE);

		assertTyped(1, inEditor());
	}

	// Before the update is written it was not shown what it would write.
	@Test
	public void whatIsTypedBeforeAnUpdateIsWrittenIsAskedAbout()
			throws Exception {
		update(true);
		typeLine(0);
		rest();

		assertTrue(ask(store -> waits(store)));
		assertEquals(MINE, read(FILE));
		assertTyped(1, draft());
		untilSheet("Update");
		button(R.id.library_apply).performClick();
		shows(FILE);
		rest();
		assertTyped(1, inEditor());
	}

	// As a process leaves it that ended with the update, before what was
	// typed was carried on.
	@Test
	public void whatAnEndedProcessLeftIsInTheLibrarysFile()
			throws Exception {
		runsTheLibrary();
		decide();
		press(R.id.merge_bar_theirs);
		rest();
		String decided = draft();
		typeLine(0);
		files().file().getProject().persist();
		// The walk below must not meet a file the queue is still writing.
		rest();
		write(FILE, decided);
		try (Stream<Path> all = Files.walk(RuntimeEnvironment
				.getApplication().getFilesDir().getParentFile().toPath())) {
			for (Path file : (Iterable<Path>) all.filter(one ->
					one.getParent().endsWith("noise/.shadereditor-update"))
					::iterator) {
				Files.delete(file);
			}
		}
		restart();
		Screens.until("the file", () -> files() != null &&
				files().file() != null);
		files().open(files().key(), ProjectPath.of(FILE), false);
		shows(FILE);
		rest();

		assertFalse(inEditor().contains("<<<<<<<"));
		assertTyped(1, inEditor());
		assertFalse(files().file().getProject().unsaved().contains(
				ProjectPath.of(HIDDEN)));
	}

	@Test
	public void theTabOfATextThatWaitsAnswersWhileTheQueueIsBusy()
			throws Exception {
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

	@Test
	public void whatIsTypedInTwoTextsIsInBothFiles() throws Exception {
		String second = "Sun/lib/noise/more.glsl";
		String waiting = "Sun/lib/noise/.shadereditor-update/more.glsl";
		write(second, "float b;\nfloat mine;\nfloat y;\n");
		ownLibrary();
		button(R.id.library_both).performClick();
		untilSheet("Decide");
		button(R.id.library_apply).performClick();
		// The first by name.
		shows(waiting);
		Screens.until("the bar", this::bar);
		press(R.id.merge_bar_both);
		rest();
		press(R.id.merge_bar_next);
		shows(HIDDEN);
		Screens.until("the bar", this::bar);
		press(R.id.merge_bar_both);
		rest();
		press(R.id.merge_bar_next);
		untilSheet("Merge");
		String before = read(FILE);
		button(R.id.library_apply).performClick();
		stepUntil("not written", () -> !read(FILE).equals(before));
		OpenProject project = files().file().getProject();
		for (String path : new String[]{HIDDEN, waiting}) {
			project.document(ProjectPath.of(path)).replace(0, 0,
					Text.of("// typed 0\n"));
		}
		rest();

		for (String path : new String[]{FILE, second}) {
			files().open(files().key(), ProjectPath.of(path), false);
			shows(path);
			assertTyped(1, inEditor());
			assertTrue(inEditor(), inEditor().contains("float mine;\n"));
			assertTrue(inEditor(), inEditor().contains(path.equals(FILE)
					? "float its;\n" : "float more;\n"));
		}
		assertTrue(project.unsaved().toString(), project.unsaved().stream()
				.noneMatch(path -> path.toString().contains("-update/")));

		// The other was edited since: Undo is refused as one types on here.
		typeLine(1);
		files().open(files().key(), ProjectPath.of(FILE), false);
		shows(FILE);
		rest();
		press(com.google.android.material.R.id.snackbar_action);
		for (int task = 0; task < 20; ++task) {
			typeLine(task + 1);
			step();
		}
		untilMessageWith("was changed since");
		rest();
		assertTyped(21, inEditor());
	}

	@Test
	public void whatIsTypedAsAnUpdateIsGivenUpIsInTheLibrarysFile()
			throws Exception {
		decide();
		rest();
		giveUp();
		typeLine(0);
		shows(FILE);
		rest();

		assertEquals("// typed 0\n" + MINE, inEditor());
	}

	private void giveUp() throws Exception {
		compare();
		untilSheet("Decide");
		button(R.id.library_cancel).performClick();
		((AlertDialog) ShadowDialog.getLatestDialog()).getButton(
				DialogInterface.BUTTON_POSITIVE).performClick();
		stepUntil("not given up", () -> !waitsOnDisk());
	}

	private static List<Path> appFiles(Predicate<Path> which)
			throws IOException {
		try (Stream<Path> all = Files.walk(RuntimeEnvironment
				.getApplication().getFilesDir().getParentFile().toPath())) {
			return all.filter(Files::isRegularFile).filter(which)
					.collect(Collectors.toList());
		} catch (UncheckedIOException e) {
			// One went meanwhile.
			return appFiles(which);
		}
	}

	private static void drain() throws InterruptedException {
		var done = new CountDownLatch(1);
		ReflectionHelpers.<Executor>getStaticField(Projects.class, "QUEUE")
				.execute(done::countDown);
		done.await();
	}

	private static boolean waitsOnDisk() throws IOException {
		return !appFiles(file -> file.endsWith(
				"noise/.shadereditor-update/zip")).isEmpty();
	}

	// The process ends once the library's files are written and before the
	// update is over, with a line that only its journal has.
	@Test
	public void aProcessEndedInAnUpdateLeavesWhatWasTyped() throws Exception {
		update(true);
		untilWritten();
		typeLine(0);
		files().file().getProject().persist();
		drain();
		assertTrue(waitsOnDisk());
		Predicate<Path> kept = file -> !file.toString().contains(
				"/databases/") && !file.toString().contains("/shared_prefs/");
		var then = new HashMap<Path, byte[]>();
		for (Path file : appFiles(kept)) {
			then.put(file, Files.readAllBytes(file));
		}
		String manifest = read("Sun/shader-project.json");
		String library = read(FILE);

		restart(() -> {
			// What the process still had to do comes before.
			for (int i = 0; i < 20; ++i) {
				idle();
				drain();
			}
			for (Path file : appFiles(kept)) {
				Files.delete(file);
			}
			for (var file : then.entrySet()) {
				Files.createDirectories(file.getKey().getParent());
				Files.write(file.getKey(), file.getValue());
			}
			write("Sun/shader-project.json", manifest);
			write(FILE, library);
			return null;
		});
		// The bundle of the screen is from after the update.
		Screens.until("a file", () -> files() != null &&
				files().file() != null);
		files().open(files().key(), ProjectPath.of(HIDDEN), false);
		shows(HIDDEN);
		assertTyped(1, inEditor());
		rest();
		compare();
		shows(FILE);
		rest();

		assertFalse(ask(store -> waits(store)));
		assertTyped(1, inEditor());
		assertFalse(inEditor().contains("<<<<<<<"));
	}

	// A card that is out, or a provider that is gone, says nothing of
	// what waits in app data.
	@Test
	public void aFolderAwayAtAStartKeepsTheTabOfItsText() throws Exception {
		awayAndBack(false);

		Screens.until("the tab", () -> files() != null &&
				files().file() != null && row().contains(HIDDEN));
	}

	@Test
	public void aFolderAwayAtAStartKeepsTheTextInTheEditor()
			throws Exception {
		awayAndBack(true);

		Screens.until("the text", () -> files().file() != null &&
				HIDDEN.equals(files().file().getPath().toString()) &&
				row().contains(HIDDEN));
	}

	// A folder of its own, whose update waits, is away for one start of the
	// app and back for the next.
	private void awayAndBack(boolean textShown) throws Exception {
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
	private void restart() throws Exception {
		restart(() -> null);
	}

	// between: what storage is made to have as the process is gone.
	private void restart(Callable<?> between)
			throws Exception {
		var saved = new Bundle();
		screen.pause().stop().saveInstanceState(saved).destroy();
		idle();
		Screens.forgetProjects();
		between.call();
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
