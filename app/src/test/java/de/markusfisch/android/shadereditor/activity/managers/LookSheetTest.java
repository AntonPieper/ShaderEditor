package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.RoomBehindSheetTest;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.LookSheet;

// Another file over the one in the editor, on the real screen: what is under
// it stays, whatever ends it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = LookSheetTest.UPRIGHT,
		shadows = {RoomBehindSheetTest.Keyboard.class,
				RoomBehindSheetTest.Input.class})
public class LookSheetTest {
	static final String UPRIGHT = "w411dp-h923dp-port-420dpi";
	private static final String LYING = "w923dp-h411dp-land-420dpi";
	private static final int ROUNDS = 100;
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final ProjectPath LIB =
			ProjectPath.of("lib/noise/noise.glsl");
	private static final String CODE = "#include \"lib/noise/noise.glsl\"\n" +
			"float a = noise(1.0);\n".repeat(300) + "void main() {}\n";
	private static final String NOISE = "// noise\n".repeat(200) +
			"float noise(float x) { return x; }\n" + "// end\n".repeat(200);
	// Of noise() in NOISE, from 1, and of its name.
	private static final int LINE = 201;
	private static final int COLUMN = 6;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;

	@Before
	public void start() throws IOException {
		RoomBehindSheetTest.Input.asked = 0;
		RoomBehindSheetTest.Input.result = InputMethodManager.RESULT_SHOWN;
		var app = RuntimeEnvironment.getApplication();
		PreferenceManager.getDefaultSharedPreferences(app).edit()
				.putBoolean(Preferences.AUTO_SAVE, false).commit();
		ShaderEditorApp.preferences.update(app);
		folder = ReflectionHelpers.callInstanceMethod(new Projects(app)
				.library(), "folder");
		// There is a file for the start to open, whatever the database has.
		write(MAIN, CODE);
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		String library = files().key();
		folder = new File(app.getFilesDir(), "Sunset");
		write(MAIN, CODE);
		write(LIB, NOISE);
		Projects projects = new Projects(app);
		projects.openDirectory(folder, opened -> {
			files().open(opened.id(), MAIN, false);
			opened.project().close();
		});
		until(() -> !library.equals(files().key()));
		if (!editor().isCodeVisible()) {
			library().toggleCode();
		}
		keyboard(0);
	}

	@After
	public void end() {
		RoomBehindSheetTest.Keyboard.open = false;
		PreferenceManager.getDefaultSharedPreferences(
				RuntimeEnvironment.getApplication()).edit()
				.remove(Preferences.AUTO_SAVE).commit();
	}

	@Test
	public void itShowsTheLineAskedForAndYoursStays() {
		Document yours = document(MAIN);
		yours.select(60, 70);
		List<ProjectPath> row = project().row();
		look();
		CodeView shown = sheetCode();
		assertEquals(NOISE, shown.getDocument().text().toString());
		assertEquals(LINE - 1, line(shown));
		int[] marked = ReflectionHelpers.getField(shown, "markedLines");
		assertEquals(LINE - 1, marked[0]);
		frame(dialog().getWindow().getDecorView());
		int y = (LINE - 1) * shown.getLineHeight() - shown.getScrollY();
		assertTrue(y > 0 && y < shown.getHeight() / 2);
		assertEquals("noise.glsl", text(R.id.look_name));
		assertEquals("lib/noise", text(R.id.look_folder));
		assertNull(mark());
		assertEquals(MAIN, files().file().getPath());
		assertSame(yours, code().getDocument());
		assertEquals(new Document.Selection(60, 70), yours.selection());
		dialog().findViewById(R.id.look_close).performClick();
		idle();
		assertClosed();
		assertEquals(MAIN, files().file().getPath());
		assertEquals(row, project().row());
		assertEquals(new Document.Selection(60, 70), yours.selection());
	}

	@Test
	public void openAtAnIncludeShowsItsTop() {
		// The strip stands over the keyboard.
		code().requestFocus();
		until(LIB);
		keyboard(883);
		document(MAIN).select(15, 15);
		View open = screen.get().findViewById(R.id.reference_open);
		until(open::isShown);
		open.performClick();
		until(this::isShown);
		assertEquals(0, sheetCode().getScrollY());
		assertEquals(0, line(sheetCode()));
		int[] marked = ReflectionHelpers.getField(sheetCode(),
				"markedLines");
		assertEquals(0, marked.length);
		assertEquals(MAIN, files().file().getPath());
	}

	@Test
	public void inTheFileShownTheCaretGoesThere() {
		links().look(MAIN, 5, 2, null);
		idle();
		assertNull(sheet());
		assertEquals(4, line(code()));
	}

	@Test
	public void backClosesIt() {
		look();
		for (int action : new int[]{KeyEvent.ACTION_DOWN,
				KeyEvent.ACTION_UP}) {
			dialog().dispatchKeyEvent(new KeyEvent(action,
					KeyEvent.KEYCODE_BACK));
		}
		idle();
		assertClosed();
		assertFalse(screen.get().isFinishing());
	}

	@Test
	public void aTapBesideItClosesIt() {
		look();
		dialog().findViewById(com.google.android.material.R.id.touch_outside)
				.performClick();
		idle();
		assertClosed();
	}

	@Test
	public void theKeyboardGoesAndComesAndNothingMoves() {
		CodeView code = code();
		code.requestFocus();
		keyboard(883);
		code.getDocument().select(3000, 3000);
		code.bringCaretIntoView();
		int height = code.getHeight();
		int y = code.getScrollY();
		look();
		screen.windowFocusChanged(false);
		keyboard(0);
		assertEquals(height, code.getHeight());
		assertEquals(y, code.getScrollY());
		dialog().findViewById(R.id.look_close).performClick();
		screen.windowFocusChanged(true);
		idle();
		assertEquals(1, RoomBehindSheetTest.Input.asked);
		keyboard(0);
		assertEquals(height, code.getHeight());
		keyboard(883);
		assertEquals(height, code.getHeight());
		assertEquals(y, code.getScrollY());
		assertEquals(3000, code.getDocument().selection().head());
	}

	// Look up's Definition: its sheet went, the keyboard is on its way back.
	@Test
	public void rightAfterAnotherSheetTheRoomIsHeldOn() {
		keyboard(883);
		CodeView code = code();
		int height = code.getHeight();
		SoftKeyboard.holdRoom(code);
		keyboard(0);
		RoomBehindSheetTest.Input.result =
				InputMethodManager.RESULT_UNCHANGED_HIDDEN;
		screen.windowFocusChanged(false);
		SoftKeyboard.refocus(code, true);
		look();
		// What was asked for before is answered only now.
		screen.windowFocusChanged(true);
		idle();
		keyboard(0);
		assertEquals(height, code.getHeight());
		RoomBehindSheetTest.Input.result = InputMethodManager.RESULT_SHOWN;
		int asked = RoomBehindSheetTest.Input.asked;
		dialog().dismiss();
		idle();
		assertEquals(asked + 1, RoomBehindSheetTest.Input.asked);
	}

	@Test
	public void editOpensItAtTheLineWithTheWayBack() {
		look();
		edit();
		until(() -> LIB.equals(files().file().getPath()));
		assertClosed();
		assertEquals(LINE - 1, line(code()));
		assertFalse(code().getDocument().isReadOnly());
		assertTrue(library().toFileBefore());
		until(() -> MAIN.equals(files().file().getPath()));
	}

	@Test
	public void editGoesWhereTheUserTapped() {
		look();
		sheetCode().getDocument().select(12, 12);
		edit();
		until(() -> LIB.equals(files().file().getPath()));
		assertEquals(12, document(LIB).selection().head());
	}

	@Test
	public void unsavedTextIsShownWithTheMark() {
		until(LIB);
		document(LIB).replace(0, 0, Text.of("// typed\n"));
		look();
		assertEquals("// typed\n" + NOISE,
				sheetCode().getDocument().text().toString());
		assertNotNull(mark());
	}

	@Test
	public void aFileThatIsNotThereIsSaid() {
		ProjectPath gone = ProjectPath.of("lib/gone.glsl");
		links().look(gone, 1, 0, null);
		until(() -> says("lib/gone.glsl"));
		assertNull(sheet());
		assertEquals(MAIN, files().file().getPath());
	}

	@Test
	public void aFileThatGoesMeanwhileStaysReadableAndEditLeavesYours() {
		Document yours = document(MAIN);
		look();
		assertTrue(new File(folder, LIB.toString()).delete());
		assertEquals(NOISE, sheetCode().getDocument().text().toString());
		edit();
		until(() -> says("noise.glsl"));
		assertClosed();
		assertEquals(MAIN, files().file().getPath());
		assertSame(yours, code().getDocument());
	}

	@Test
	public void anotherFileOpenedBeforeItIsReadComesAlone()
			throws IOException {
		ProjectPath other = ProjectPath.of("other.frag");
		write(other, CODE);
		links().look(LIB, LINE, COLUMN, null);
		files().open(files().key(), other, false);
		until(() -> other.equals(files().file().getPath()));
		idle();
		assertNull(sheet());
	}

	@Test
	public void aTurnKeepsItWhereItWas() {
		look();
		frame(dialog().getWindow().getDecorView());
		sheetCode().getDocument().select(12, 12);
		sheetCode().scrollTo(0, 900);
		for (String way : new String[]{LYING, UPRIGHT}) {
			Dialog before = dialog();
			RuntimeEnvironment.setQualifiers("+" + way);
			screen.recreate();
			assertFalse(before.isShowing());
			until(this::isShown);
			frame(dialog().getWindow().getDecorView());
			assertEquals(900, sheetCode().getScrollY());
			assertEquals(12, sheetCode().getDocument().selection().head());
			int[] marked = ReflectionHelpers.getField(sheetCode(),
					"markedLines");
			assertEquals(LINE - 1, marked[0]);
			assertEquals(MAIN, files().file().getPath());
		}
		dialog().dismiss();
		idle();
		// Closed, it does not come back.
		screen.recreate();
		idle();
		assertNull(sheet());
	}

	@Test
	public void afterATurnTheKeyboardComesBackToo() {
		keyboard(883);
		look();
		screen.windowFocusChanged(false);
		keyboard(0);
		screen.recreate();
		until(this::isShown);
		assertFalse(SoftKeyboard.takesRoom(code()));
		int asked = RoomBehindSheetTest.Input.asked;
		dialog().dismiss();
		screen.windowFocusChanged(true);
		idle();
		assertEquals(asked + 1, RoomBehindSheetTest.Input.asked);
	}

	// A new model, as after the end of the process.
	@Test
	public void theEndOfTheProcessClosesIt() {
		look();
		Dialog before = dialog();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		assertFalse(before.isShowing());
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
		Screens.awaitFirstFile(screen);
		idle();
		assertEquals(MAIN, files().file().getPath());
		assertNull(sheet());
	}

	@Test
	public void aFileOf16MiBIsShownAndStaysOverATurn() throws IOException {
		String line = "// " + "x".repeat(60) + "\n";
		int lines = (16 << 20) / line.length();
		write(LIB, line.repeat(lines));
		links().look(LIB, 200_000, 0, null);
		until(this::isShown);
		for (int turn = 0; turn < 2; ++turn) {
			assertEquals(lines * line.length(),
					sheetCode().getDocument().text().length());
			assertEquals(199_999, line(sheetCode()));
			screen.recreate();
			until(this::isShown);
		}
		dialog().dismiss();
		idle();
		assertClosed();
	}

	@Test
	public void aDragOnTheCodeScrollsItAndOnTheHeadMovesTheSheet() {
		assertDrags(0, 1);
	}

	@Test
	@Config(qualifiers = LYING)
	public void lyingItGoesToTheSide() {
		assertDrags(1, 0);
	}

	@Test
	public void twoQuickTurnsKeepIt() {
		look();
		screen.recreate();
		screen.recreate();
		until(this::isShown);
	}

	@Test
	public void tabReachesTheButtons() {
		look();
		frame(dialog().getWindow().getDecorView());
		for (int action : new int[]{KeyEvent.ACTION_DOWN,
				KeyEvent.ACTION_UP}) {
			assertFalse(sheetCode().dispatchKeyEvent(
					new KeyEvent(action, KeyEvent.KEYCODE_TAB)));
		}
	}

	@Test
	public void askedTwiceTheKeyboardStillComesBack() {
		code().requestFocus();
		keyboard(883);
		int height = code().getHeight();
		look();
		screen.windowFocusChanged(false);
		keyboard(0);
		LookSheet first = sheet();
		links().look(LIB, LINE, COLUMN, null);
		until(() -> sheet() != first && isShown());
		keyboard(0);
		assertEquals(height, code().getHeight());
		int asked = RoomBehindSheetTest.Input.asked;
		dialog().dismiss();
		screen.windowFocusChanged(true);
		idle();
		assertEquals(asked + 1, RoomBehindSheetTest.Input.asked);
	}

	@Test
	public void anotherFileOpenedAfterEditStays() throws IOException {
		ProjectPath other = ProjectPath.of("other.frag");
		write(other, CODE);
		until(other);
		look();
		edit();
		files().open(files().key(), other, false);
		for (int i = 0; i < 10; ++i) {
			until(LIB);
		}
		assertEquals(other, files().file().getPath());
	}

	@Test
	public void editAfterOpenGoesWhereTheFileWasLeft() {
		until(LIB);
		document(LIB).select(700, 700);
		links().look(LIB, 0, 0, null);
		until(this::isShown);
		edit();
		until(() -> LIB.equals(files().file().getPath()));
		assertEquals(700, code().getDocument().selection().head());
	}

	@Test
	public void editAfterOpenGoesWhereTheUserTapped() {
		until(LIB);
		document(LIB).select(700, 700);
		links().look(LIB, 0, 0, null);
		until(this::isShown);
		sheetCode().getDocument().select(12, 12);
		edit();
		until(() -> LIB.equals(files().file().getPath()));
		assertEquals(12, code().getDocument().selection().head());
	}

	@Test
	public void closedSheetsAreForgotten() {
		List<WeakReference<Object>> kept = new ArrayList<>();
		for (int i = 0; i < 6; ++i) {
			look();
			frame(dialog().getWindow().getDecorView());
			kept.add(new WeakReference<>(sheetCode()));
			kept.add(new WeakReference<>(sheetCode().getDocument()));
			ExecutorService thread = field(field(sheetCode(), "work"),
					"thread");
			dialog().dismiss();
			// What is still to be analysed holds the code until it is done.
			Screens.finish(thread);
			idle();
			assertClosed();
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofSeconds(5));
		}
		// Robolectric keeps every dialog shown.
		ShadowDialog.reset();
		System.gc();
		int alive = 0;
		for (WeakReference<Object> one : kept) {
			alive += one.get() != null ? 1 : 0;
		}
		// The last one may still be on its way out.
		assertTrue(alive + " alive", alive <= 2);
	}

	private void assertDrags(int dx, int dy) {
		look();
		View root = dialog().getWindow().getDecorView();
		frame(root);
		View code = sheetCode();
		int[] at = new int[2];
		code.getLocationInWindow(at);
		drag(root, at[0] + 200, at[1] + 100, dx, dy);
		lift(root);
		int[] now = new int[2];
		code.getLocationInWindow(now);
		assertEquals(at[0], now[0]);
		assertEquals(at[1], now[1]);
		assertTrue(isShown());
		View folderLine = dialog().findViewById(R.id.look_folder);
		folderLine.getLocationInWindow(at);
		drag(root, at[0] + 20, at[1] + 5, dx, dy);
		code.getLocationInWindow(now);
		folderLine.getLocationInWindow(now);
		assertTrue(now[0] - at[0] + now[1] - at[1] > 100);
		lift(root);
	}

	// A finger left down would keep the screen in memory after its test.
	private static void lift(View root) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now,
				MotionEvent.ACTION_CANCEL, 0, 0, 0);
		root.dispatchTouchEvent(event);
		event.recycle();
	}

	private static void drag(View root, int x, int y, int dx, int dy) {
		long down = SystemClock.uptimeMillis();
		for (int i = 0; i <= 10; ++i) {
			MotionEvent event = MotionEvent.obtain(down, down + i * 10L,
					i == 0 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_MOVE,
					x + dx * i * 30, y + dy * i * 30, 0);
			root.dispatchTouchEvent(event);
			event.recycle();
		}
	}

	private void look() {
		links().look(LIB, LINE, COLUMN, null);
		until(this::isShown);
	}

	private void edit() {
		dialog().findViewById(R.id.look_edit).performClick();
	}

	private LookSheet sheet() {
		return field(library(), "look");
	}

	private Dialog dialog() {
		assertNotNull(sheet());
		return field(sheet(), "dialog");
	}

	private boolean isShown() {
		return sheet() != null && dialog().isShowing();
	}

	private void assertClosed() {
		assertNull(sheet());
	}

	private CodeView sheetCode() {
		return dialog().findViewById(R.id.look_code);
	}

	private Object mark() {
		return ((TextView) dialog().findViewById(R.id.look_name))
				.getCompoundDrawablesRelative()[2];
	}

	private String text(int id) {
		return ((TextView) dialog().findViewById(id)).getText().toString();
	}

	private static int line(CodeView code) {
		Document document = code.getDocument();
		return document.text().lineOf(document.selection().head());
	}

	private boolean says(String part) {
		TextView message = screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text);
		return message != null && message.getText().toString()
				.contains(part);
	}

	// Until path is in memory.
	private void until(ProjectPath path) {
		boolean[] done = {false};
		links().load(List.of(path), problem -> done[0] = true);
		until(() -> done[0]);
	}

	// Looked for after each round of the app's work, for more rounds than any
	// chain of it is long.
	private void until(BooleanSupplier done) {
		for (int i = 0; i < ROUNDS && !done.getAsBoolean(); ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(100));
			for (ExecutorService thread : List.<ExecutorService>of(
					ReflectionHelpers.getStaticField(Projects.class, "QUEUE"),
					field(links(), "listings"))) {
				try {
					thread.submit(() -> {
					}).get();
				} catch (InterruptedException | ExecutionException e) {
					throw new AssertionError(e);
				}
			}
			idle();
		}
		assertTrue(done.getAsBoolean());
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private void keyboard(int height) {
		RoomBehindSheetTest.Keyboard.open = height > 0;
		// Robolectric's own, which know no keyboard, do not reach the screen.
		screen.get().findViewById(android.R.id.content)
				.setOnApplyWindowInsetsListener(
						(v, insets) -> insets.consumeSystemWindowInsets());
		screen.get().findViewById(R.id.main_layout)
				.dispatchApplyWindowInsets(RoomBehindSheetTest.insets(height));
		frame(screen.get().getWindow().getDecorView());
	}

	private static void frame(View root) {
		var metrics = root.getResources().getDisplayMetrics();
		root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,
						View.MeasureSpec.EXACTLY));
		root.layout(0, 0, metrics.widthPixels, metrics.heightPixels);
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

	private ProjectLinks links() {
		return field(library(), "links");
	}

	private OpenProject project() {
		return files().file().getProject();
	}

	private Document document(ProjectPath path) {
		return project().document(path);
	}

	private EditorFragment editor() {
		return field(screen.get(), "editorFragment");
	}

	private CodeView code() {
		return editor().findableCode();
	}

	private void write(ProjectPath path, String text) throws IOException {
		File file = new File(folder, path.toString());
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
