package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;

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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

// The sheets of "To library" and "Add library" over a turn. Work of the
// storage thread is held where a sheet must be there before it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, shadows = LibrarySheetTurnTest.Keyboard.class)
public class LibrarySheetTurnTest {
	private static final int ROUNDS = 100;
	private static final String CODE = "float soft(float x) { return x; }\n" +
			"void main() { gl_FragColor = vec4(soft(1.0)); }\n";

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
			hold();
			turn();
			// There, with the keys, before anything is read.
			assertTrue(sheet() != before && sheet().isShowing());
			assertShows("glow", 1, 3, true);
		}
		letGo();
		work();
		assertShows("glow", 1, 3, true);
		move();
		assertTrue(new File(folder, "glow/glow.glsl").exists());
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
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		Keyboard.open = false;
		hold();
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
		idle();
		// The file is not read yet; a Move tapped now waits for it.
		assertShows("glow", 4, 4, true);
		button().performClick();
		letGo();
		work();
		assertTrue(new File(folder, "glow/glow.glsl").exists());
	}

	@Test
	public void itGoesWhereTheFunctionIsGoneAndNothingIsWritten()
			throws IOException {
		ask();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		String other = "void main() { gl_FragColor = vec4(1.0); }\n" +
				"// as long as what was selected before\n";
		write("main.frag", other);
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
		work();
		assertFalse(sheet().isShowing());
		assertEquals(other, new String(Files.readAllBytes(
				new File(folder, "main.frag").toPath()),
				StandardCharsets.UTF_8));
		assertFalse(new File(folder, "soft").exists());
	}

	@Test
	public void addLibraryStaysWithItsChoice() {
		ReflectionHelpers.callInstanceMethod(
				field(library(), "libraryPicking"), "pick",
				ClassParameter.from(String.class, files().key()),
				ClassParameter.from(String.class, "noise"));
		work();
		// Not the choice it opens with.
		box(0).setChecked(false);
		for (int i = 0; i < 2; ++i) {
			BottomSheetDialog before = sheet();
			hold();
			turn();
			assertTrue(sheet() != before && sheet().isShowing());
			assertFalse(box(0).isChecked());
			assertFalse(button().isEnabled());
		}
		letGo();
		work();
		assertTrue(sheet().isShowing());
		box(0).setChecked(true);
		move();
		assertTrue(new File(folder, "main/lib/noise/noise.glsl").exists());
	}

	private void ask() {
		document().select(0, CODE.indexOf('\n') + 1);
		ReflectionHelpers.callInstanceMethod(
				field(library(), "movingToLibrary"), "start");
		work();
		assertTrue(sheet().isShowing());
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
