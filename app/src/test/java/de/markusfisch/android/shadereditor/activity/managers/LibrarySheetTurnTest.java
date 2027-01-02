package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

// The sheets of Extract and "Add library" over a turn, which ask again
// once the file is shown. Work of the storage thread is held where the gap
// before that is looked at.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, shadows = LibrarySheetTurnTest.Keyboard.class)
public class LibrarySheetTurnTest {
	private static final int ROUNDS = 100;
	private static final String CODE = "float soft(float x) { return x; }\n" +
			"void main() { gl_FragColor = vec4(soft(1.0)); }\n";
	// As long as what was selected before.
	private static final String GONE =
			"void main() { gl_FragColor = vec4(1.0); }\n" +
			"// ........................................\n";

	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private CountDownLatch held;
	private File folder;

	@Before
	public void start() throws IOException {
		Keyboard.open = false;
		autoSave(false);
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		write("main.frag", CODE);
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		ProjectPath path = ProjectPath.parse("main.frag").value();
		files().open(files().key(), path, false);
		work();
		assertEquals(path, files().file().getPath());
	}

	@After
	public void end() {
		letGo();
		autoSave(true);
	}

	@Test
	public void theTypedNameItsSelectionAndTheKeyboardStay() {
		ask();
		field().setText("glow");
		field().setSelection(1, 3);
		Keyboard.open = true;
		for (int i = 0; i < 2; ++i) {
			BottomSheetDialog before = sheet();
			turn();
			work();
			assertTrue(sheet() != before && sheet().isShowing());
			assertShows("glow", 1, 3, true);
		}
		move();
		assertTrue(new File(folder, "glow/glow.glsl").exists());
	}

	@Test
	public void aFileStaysChosenAndIsMadeBesideTheShader()
			throws IOException {
		ask();
		sheet().findViewById(R.id.library_kind_file).performClick();
		// As one that was not turned yet opens it.
		assertShows("soft.glsl", 0, 4, true);
		turn();
		work();
		assertShows("soft.glsl", 0, 4, false);
		move();
		assertEquals("float soft(float x) { return x; }\n",
				read("soft.glsl"));
		assertEquals(CODE.replace("float soft(float x) { return x; }",
				"#include \"soft.glsl\""), document().text().toString());
		// It is still a shader of one file, in no folder of its own.
		assertEquals(path("main.frag"), files().file().getPath());
		assertFalse(new File(folder, "main").exists());
	}

	// The folder of such a text is in no storage, so no file goes there.
	@Test
	public void aTextOfAWaitingUpdateStillGoesToALibrary() throws Exception {
		ProjectPath copy = path("rain/lib/glow");
		assertTrue(new File(folder, copy.toString()).mkdirs());
		write("rain/main.frag", CODE);
		write("rain/shader-project.json",
				"{\"libraries\": {\"glow\": \"mira/glow@1\"}}");
		write("rain/lib/glow/soft.frag", "// mine\n" + CODE);
		OpenProject project = files().file().getProject();
		project.refresh(read -> {
		});
		work();
		OpenProject.FolderTexts[] texts = {null};
		project.folderTexts(() -> true, read -> texts[0] = read);
		work();
		LibraryAdding.Source[] glow = new LibraryAdding.Source[2];
		for (int i = 0; i < 2; ++i) {
			File site = new File(folder.getParentFile(), "site" + i);
			assertTrue(new File(site, "glow").mkdirs());
			Files.write(new File(site, "glow/soft.frag").toPath(),
					("// " + i + "\n" + CODE).getBytes(
							StandardCharsets.UTF_8));
			glow[i] = new LibraryAdding.Source(
					new DirectoryProjectFiles(site), path("glow"), "glow",
					"mira/glow@" + (i + 1), false, Set.of());
		}
		storage().submit(() -> {
			LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(
					project.files(), texts[0], copy, "mira/glow@1", glow[1],
					glow[0], null, 0, "%s old");
			compared.half().write(project.files(),
					compared.take().clashes());
			return null;
		}).get();
		ProjectPath waits = ProjectPath.of(HalfUpdate.folder(copy) +
				"/soft.frag");
		files().open(files().key(), waits, false);
		work();
		assertEquals(waits, files().file().getPath());
		int at = document().text().toString().indexOf("return");
		document().select(at, at + 1);
		start("movingToLibrary");
		work();
		assertTrue(sheet().isShowing());
		assertShows("soft", 0, 4, true);
		move();
		assertTrue(new File(folder, "soft/soft.glsl").exists());
		assertTrue(document().text().toString(), document().text().toString()
				.contains("#include <soft/soft.glsl>"));
	}

	// Until the sheet is back no key reaches the code, also over a second
	// turn.
	@Test
	public void noKeyReachesTheCodeUntilTheSheetIsBack() {
		ask();
		field().setText("glow");
		sheet().dismiss();
		idle();
		code().requestFocus();
		document().select(0, 0);
		type();
		assertEquals("a" + CODE, document().text().toString());
		document().undo();
		ask();
		field().setText("glow");
		field().setSelection(4);
		hold();
		for (int i = 0; i < 2; ++i) {
			turn();
			assertFalse(code().isFocusable());
			assertFalse(code().isFocused());
			type();
			assertEquals(CODE, document().text().toString());
		}
		letGo();
		work();
		assertShows("glow", 4, 4, false);
		assertTrue(code().isFocused());
	}

	@Test
	public void aTakenNameStaysRefused() throws IOException {
		new File(folder, "glow").mkdirs();
		ask();
		field().setText("glow");
		turn();
		work();
		assertEquals("glow", field().getText().toString());
		assertFalse(button().isEnabled());
		assertTrue(((com.google.android.material.textfield.TextInputLayout)
				sheet().findViewById(R.id.library_new_layout))
				.getError() != null);
	}

	@Test
	public void aClosedKeyboardStaysClosed() {
		ask();
		for (int i = 0; i < 2; ++i) {
			turn();
			work();
			assertShows("soft", 0, 4, false);
		}
	}

	@Test
	public void itComesBackAfterTheEndOfTheProcess() {
		ask();
		field().setText("glow");
		field().setSelection(4);
		Keyboard.open = true;
		Bundle state = leave();
		again(state);
		work();
		assertShows("glow", 4, 4, true);
		move();
		assertTrue(new File(folder, "glow/glow.glsl").exists());
	}

	@Test
	public void itGoesWhereTheFunctionIsGoneAndNothingIsWritten()
			throws IOException {
		ask();
		Bundle state = leave();
		write("main.frag", GONE);
		again(state);
		work();
		assertFalse(sheet().isShowing());
		assertTrue(code().isFocusable());
		assertEquals(GONE, read("main.frag"));
		assertFalse(new File(folder, "soft").exists());
	}

	@Test
	public void noSheetComesUpForAFileThatWasGoneAndIsBack()
			throws IOException {
		ask();
		String key = files().key();
		Bundle state = leave();
		assertTrue(new File(folder, "main.frag").delete());
		again(state);
		work();
		write("main.frag", CODE);
		files().open(key, path("main.frag"), false);
		work();
		assertEquals(path("main.frag"), files().file().getPath());
		assertTrue(sheet() == null || !sheet().isShowing());
	}

	// The newest file, which follows a gone one, is looked for on a thread
	// of its own: what is asked for meanwhile stays.
	@Test
	public void theNewestNeverReplacesAFileAskedForMeanwhile()
			throws Exception {
		write("other.frag", CODE);
		// Not the newest.
		assertTrue(new File(folder, "other.frag").setLastModified(1000));
		String key = files().key();
		Bundle state = leave();
		assertTrue(new File(folder, "main.frag").delete());
		// Held, so that nothing is looked for before its thread is.
		hold();
		again(state);
		CountDownLatch looking = new CountDownLatch(1);
		ExecutorService newest = field(library(), "newest");
		newest.execute(() -> {
			try {
				looking.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		letGo();
		work();
		// Asked for, and not read yet when the newest is found.
		hold();
		files().open(key, path("other.frag"), false);
		looking.countDown();
		newest.submit(() -> {
		}).get();
		idle();
		letGo();
		work();
		assertEquals(path("other.frag"), files().file().getPath());
	}

	// A Move tapped on a sheet that was then refused must not run once the
	// functions are there again.
	@Test
	public void noMoveRunsLaterUnasked() throws IOException {
		write("other.frag", CODE);
		ask();
		field().setText("glow");
		Bundle state = leave();
		write("main.frag", GONE);
		hold();
		again(state);
		idle();
		if (sheet().isShowing()) {
			button().performClick();
		}
		letGo();
		work();
		open("other.frag");
		write("main.frag", CODE);
		open("main.frag");
		assertEquals(CODE, read("main.frag"));
		assertFalse(new File(folder, "glow").exists());
	}

	@Test
	public void noSheetStandsOverAnotherFile() throws IOException {
		write("other.frag", CODE);
		ask();
		open("other.frag");
		assertFalse(sheet().isShowing());
	}

	@Test
	public void noSheetComesUpOverAFileChosenWhileItsOwnIsRead()
			throws IOException {
		write("other.frag", CODE);
		document().select(0, CODE.indexOf('\n') + 1);
		hold();
		start("movingToLibrary");
		files().open(files().key(), path("other.frag"), false);
		letGo();
		work();
		assertTrue(sheet() == null || !sheet().isShowing());
	}

	@Test
	public void noSheetForFunctionsTypedOverWhileTheyAreRead() {
		document().select(0, CODE.indexOf('\n') + 1);
		hold();
		start("movingToLibrary");
		document().replace(0, 0, Text.of("// typed\n"));
		letGo();
		work();
		assertTrue(sheet() == null || !sheet().isShowing());
	}

	@Test
	public void theFolderNamedIsTheOneThereIsNow() throws IOException {
		ask();
		Bundle state = leave();
		new File(folder, "main").mkdirs();
		write("main/x.txt", "x");
		again(state);
		work();
		assertEquals("main 2", ((TextView) sheet().findViewById(
				R.id.library_folder)).getText().toString());
	}

	@Test
	public void aNameTakenMeanwhileIsRefused() {
		ask();
		field().setText("glow");
		Bundle state = leave();
		new File(folder, "glow").mkdirs();
		again(state);
		work();
		assertEquals("glow", field().getText().toString());
		assertFalse(button().isEnabled());
	}

	@Test
	public void addLibraryStandsOverNoOtherFile() throws IOException {
		write("other.frag", CODE);
		pickNoise();
		open("other.frag");
		assertFalse(sheet().isShowing());
	}

	@Test
	public void addLibraryStaysWithItsChoice() {
		pickNoise();
		// Not the choice it opens with.
		box(0).setChecked(false);
		for (int i = 0; i < 2; ++i) {
			BottomSheetDialog before = sheet();
			hold();
			turn();
			assertFalse(code().isFocusable());
			letGo();
			work();
			assertTrue(sheet() != before && sheet().isShowing());
			assertFalse(box(0).isChecked());
			assertFalse(button().isEnabled());
		}
		box(0).setChecked(true);
		move();
		assertTrue(new File(folder, "main/lib/noise/noise.glsl").exists());
	}

	private Bundle leave() {
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		Keyboard.open = false;
		return state;
	}

	// A screen made in a new process.
	private void again(Bundle state) {
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
	}

	private void open(String name) {
		files().open(files().key(), path(name), false);
		work();
		assertEquals(path(name), files().file().getPath());
	}

	private static ProjectPath path(String name) {
		return ProjectPath.parse(name).value();
	}

	private String read(String name) throws IOException {
		return new String(Files.readAllBytes(new File(folder, name)
				.toPath()), StandardCharsets.UTF_8);
	}

	private void pickNoise() {
		ReflectionHelpers.callInstanceMethod(
				field(library(), "libraryPicking"), "pick",
				ClassParameter.from(String.class, files().key()),
				ClassParameter.from(String.class, "noise"));
		work();
	}

	private void start(String which) {
		ReflectionHelpers.callInstanceMethod(field(library(), which),
				"start");
	}

	private View code() {
		return ((EditorFragment) field(screen.get(), "editorFragment"))
				.findableCode();
	}

	private void type() {
		screen.get().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_A));
		idle();
	}

	private void ask() {
		document().select(0, CODE.indexOf('\n') + 1);
		start("movingToLibrary");
		work();
		assertTrue(sheet().isShowing());
		sheet().findViewById(R.id.library_kind_library).performClick();
	}

	private void turn() {
		boolean open = Keyboard.open;
		screen.recreate();
		// The window made again has had no keyboard yet.
		Keyboard.open = false;
		idle();
		Keyboard.open = open;
	}

	private void assertShows(String name, int from, int to,
			boolean keyboard) {
		EditText field = field();
		assertEquals(name, field.getText().toString());
		assertEquals(from, field.getSelectionStart());
		assertEquals(to, field.getSelectionEnd());
		assertTrue(field.isFocused());
		assertEquals(keyboard ? WindowManager.LayoutParams
						.SOFT_INPUT_STATE_ALWAYS_VISIBLE
						: WindowManager.LayoutParams
						.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
				sheet().getWindow().getAttributes().softInputMode &
						WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE);
	}

	private void move() {
		button().performClick();
		work();
	}

	private View button() {
		return sheet().findViewById(R.id.library_add);
	}

	private EditText field() {
		return sheet().findViewById(R.id.library_new);
	}

	private CheckBox box(int at) {
		return (CheckBox) ((LinearLayout) sheet().findViewById(
				R.id.library_files)).getChildAt(at);
	}

	private static BottomSheetDialog sheet() {
		return (BottomSheetDialog) ShadowDialog.getLatestDialog();
	}

	// Nothing is read or written until letGo.
	private void hold() {
		if (held != null) {
			return;
		}
		CountDownLatch latch = new CountDownLatch(1);
		held = latch;
		storage().execute(() -> {
			try {
				latch.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
	}

	private void letGo() {
		if (held != null) {
			held.countDown();
			held = null;
		}
	}

	private void work() {
		for (int i = 0; i < ROUNDS; ++i) {
			idle();
			try {
				storage().submit(() -> {
				}).get();
			} catch (InterruptedException | ExecutionException e) {
				throw new AssertionError(e);
			}
			idle();
		}
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static ExecutorService storage() {
		return ReflectionHelpers.getStaticField(Projects.class, "QUEUE");
	}

	private static void autoSave(boolean on) {
		var app = RuntimeEnvironment.getApplication();
		PreferenceManager.getDefaultSharedPreferences(app).edit()
				.putBoolean(Preferences.AUTO_SAVE, on).commit();
		ShaderEditorApp.preferences.update(app);
	}

	private void write(String name, String text) throws IOException {
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	private LibraryScreen library() {
		return field(screen.get(), "screen");
	}

	private ProjectFileManager files() {
		return field(library(), "files");
	}

	private Document document() {
		return files().file().getProject().document(
				files().file().getPath());
	}
}
